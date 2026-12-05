package com.jeroenvdg.tntwars.game.gamemodes.CTF

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.intersects
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Gamemode
import com.jeroenvdg.tntwars.game.MatchEndReason
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.PVPGameMode
import com.jeroenvdg.tntwars.game.GamemodeRuleEntry
import com.jeroenvdg.tntwars.managers.mapManager.CTFMapData
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.jeroenvdg.tntwars.managers.mapManager.GamemodeMapData
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.player.gameContexts.FlagCapturedContext
import com.jeroenvdg.tntwars.EventBus
import com.sk89q.worldedit.math.BlockVector3
import java.util.UUID
import org.bukkit.Bukkit
import org.bukkit.Color
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.boss.BarColor
import org.bukkit.boss.BarStyle
import org.bukkit.boss.BossBar
import org.bukkit.entity.BlockDisplay
import org.bukkit.entity.EntityType
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockExplodeEvent
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.event.player.PlayerInteractEntityEvent
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import org.bukkit.scoreboard.Scoreboard
import org.bukkit.scoreboard.Team as BukkitTeam

class CTF : Gamemode, PVPGameMode {
    companion object {
        var instance: CTF? = null
            private set
    }

    override val id = "Capture the Flag"
    override val displayName = "§c§lCTF"

    override val isActive: Boolean
        get() = instance == this

    var activeMap: TNTWarsMap? = null
    var matchWorld: World? = null

    // Track flag locations and their respective teams
    val flagLocations = HashMap<BlockVector3, Team>()

    // Track remaining active flags per team during the match without mutating map data
    val remainingFlags = HashMap<Team, MutableList<BlockVector3>>()

    // Track BlockDisplay entities spawned at each flag block location for team-colored glowing outlines
    val flagDisplays = HashMap<BlockVector3, BlockDisplay>()

    // Track which player is currently holding which flag team's flag
    val flagCarriers = HashMap<UUID, Team>()

    // Track which specific flag vector was stolen by which player UUID to restore it precisely on death
    val carrierFlagVectors = HashMap<UUID, BlockVector3>()

    // Track active boss bars per flag carrier UUID
    val flagBossBars = HashMap<UUID, BossBar>()

    // Track total successful captures per team
    val teamCaptures = HashMap<Team, Int>()

    // Track total starting flags per team for fractional display (e.g., 1/2)
    val totalFlags = HashMap<Team, Int>()

    fun getCapturedFlagsString(team: Team): String {
        val captured = teamCaptures[team] ?: 0
        val total = totalFlags[team] ?: 0
        return "$captured/$total"
    }

    override val rules: List<GamemodeRuleEntry> = listOf(
        GamemodeRuleEntry(
            header = "&f&lTeam Objectives",
            description = "Both teams have to steal the other's flags to win"
        ),
        GamemodeRuleEntry(
            header = "&b&lMap Changes",
            description = "&c&l&nANTI-GRIEF IS TURNED OFF&7, be careful where you blow stuff up, you could kill your own teammates"
        ),
        GamemodeRuleEntry(
            header = "&e&lThe Flags",
            description = "Two flags are at the back of each team island\nStop the enemy from getting a flag and returning to their flag post\nKilling the enemy with your flag returns it to your base\nThe enemy who has your flag will be glowing your &e&lTEAM &7color"
        ),
        GamemodeRuleEntry(
            header = "&fFlag Passing",
            description = "A flag carrier can pass the flag they are carrying to another teammate who isn't carrying a flag by right clicking them"
        ),
        GamemodeRuleEntry(
            header = "&c&lArsenal",
            description = "Both teams will have access to &fStone Swords, Punch I Bow, 16 arrows, 4 golden apples, Knockback II Wooden Spears, and Fishing Rods&7\nGolden Apples and Arrows are replenished on respawn\nArmor points are made to match &f&lIron Armor&7 for increased durability"
        ),
        GamemodeRuleEntry(
            header = "&b&lItem Changes",
            description = "Spear knockback is capped to &f&lKnockback II"
        )
    )

    override fun canAccessItem(team: Team?, item: Material): Boolean = item != Material.WOODEN_SPEAR

    private fun getFlagBarColor(flagTeam: Team): BarColor = when (flagTeam) {
        Team.Red -> BarColor.RED
        Team.Blue -> BarColor.BLUE
        else -> BarColor.WHITE
    }

    private fun setFlagCarrierBossBar(carrier: Player, flagTeam: Team) {
        removeFlagCarrierBossBar(carrier.uniqueId)

        val title = org.bukkit.ChatColor.translateAlternateColorCodes(
            '&',
            "&${flagTeam.primaryColor.char}&l${flagTeam.name} Flag Carrier: &f${carrier.name}"
        )

        val bossBar = Bukkit.createBossBar(title, getFlagBarColor(flagTeam), BarStyle.SOLID).apply {
            progress = 1.0
            isVisible = true
        }

        val viewers = Team.Blue.usersInTeam() + Team.Red.usersInTeam()
        viewers.forEach { bossBar.addPlayer(it.bukkitPlayer) }

        flagBossBars[carrier.uniqueId] = bossBar
    }

    private fun removeFlagCarrierBossBar(carrierUuid: UUID) {
        flagBossBars.remove(carrierUuid)?.let { bar ->
            bar.isVisible = false
            bar.removeAll()
        }
    }

    private fun clearFlagBossBars() {
        flagBossBars.values.forEach { bar ->
            bar.isVisible = false
            bar.removeAll()
        }
        flagBossBars.clear()
    }

    private fun getOrCreateScoreboardTeam(sb: Scoreboard, team: Team): BukkitTeam {
        val teamName = "CTF_${team.name}"
        val teamColor =
            if (team == Team.Blue) net.kyori.adventure.text.format.NamedTextColor.BLUE
            else net.kyori.adventure.text.format.NamedTextColor.RED
        return sb.getTeam(teamName)
            ?: sb.registerNewTeam(teamName).apply {
                setAllowFriendlyFire(true)
                setOption(
                    BukkitTeam.Option.COLLISION_RULE,
                    BukkitTeam.OptionStatus.FOR_OWN_TEAM
                )
                color(teamColor)
            }
    }

    private fun cleanupScoreboardTeams() {
        val gameTeams = listOf(Team.Red, Team.Blue)
        for (onlinePlayer in Bukkit.getOnlinePlayers()) {
            val sb = onlinePlayer.scoreboard
            for (team in gameTeams) {
                sb.getTeam("CTF_${team.name}")?.unregister()
            }
        }
    }

    fun assignPlayerToFlagTeam(player: Player, flagTeam: Team) {
        for (onlinePlayer in Bukkit.getOnlinePlayers()) {
            val sb = onlinePlayer.scoreboard
            val targetTeam = getOrCreateScoreboardTeam(sb, flagTeam)

            for (team in listOf(Team.Red, Team.Blue)) {
                sb.getTeam("CTF_${team.name}")?.removeEntry(player.name)
            }

            if (!targetTeam.hasEntry(player.name)) {
                targetTeam.addEntry(player.name)
            }
        }
    }

    fun assignEntityToFlagTeam(entity: org.bukkit.entity.Entity, flagTeam: Team) {
        for (onlinePlayer in Bukkit.getOnlinePlayers()) {
            val sb = onlinePlayer.scoreboard
            val targetTeam = getOrCreateScoreboardTeam(sb, flagTeam)
            if (!targetTeam.hasEntry(entity.uniqueId.toString())) {
                targetTeam.addEntry(entity.uniqueId.toString())
            }
        }
    }

    private fun removePlayerFromScoreboardTeams(player: Player) {
        for (onlinePlayer in Bukkit.getOnlinePlayers()) {
            val sb = onlinePlayer.scoreboard
            for (team in listOf(Team.Red, Team.Blue)) {
                sb.getTeam("CTF_${team.name}")?.removeEntry(player.name)
            }
        }
    }

    private fun setupFlags(world: World, map: TNTWarsMap) {
        flagLocations.clear()
        remainingFlags.clear()
        clearFlagDisplays()
        clearFlagBossBars()
        teamCaptures.clear()
        totalFlags.clear()

        teamCaptures[Team.Red] = 0
        teamCaptures[Team.Blue] = 0

        val ctfData = map.modeData<CTFMapData>() ?: run {
            Bukkit.getLogger().warning("[CTF] Map is missing CTFMapData!")
            return
        }

        for ((team, locations) in ctfData.ctfFlags) {
            totalFlags[team] = locations.size
            remainingFlags[team] = ArrayList()

            val flagMaterial =
                when (team) {
                    Team.Red -> Material.RED_STAINED_GLASS
                    Team.Blue -> Material.BLUE_STAINED_GLASS
                    else -> Material.WHITE_STAINED_GLASS
                }

            for (loc in locations) {
                val configLoc = loc.toLocation(world)

                // Search for the existing stained glass block at or near the configured location
                var actualBlockLoc = configLoc
                if (configLoc.block.type != flagMaterial) {
                    val radius = 2
                    var found = false
                    for (x in -radius..radius) {
                        for (y in -radius..radius) {
                            for (z in -radius..radius) {
                                val checkLoc = configLoc.clone().add(x.toDouble(), y.toDouble(), z.toDouble())
                                if (checkLoc.block.type == flagMaterial) {
                                    actualBlockLoc = checkLoc
                                    found = true
                                    break
                                }
                            }
                            if (found) break
                        }
                        if (found) break
                    }

                    if (!found) {
                        configLoc.block.setType(flagMaterial, false)
                        actualBlockLoc = configLoc
                    }
                }

                val blockLoc = Location(
                    world,
                    actualBlockLoc.blockX.toDouble(),
                    actualBlockLoc.blockY.toDouble(),
                    actualBlockLoc.blockZ.toDouble()
                )

                val vec = BlockVector3.at(blockLoc.blockX, blockLoc.blockY, blockLoc.blockZ)
                flagLocations[vec] = team
                remainingFlags[team]?.add(vec)

                spawnFlagDisplay(blockLoc, flagMaterial, team, vec)
            }
        }
    }

    private fun spawnFlagDisplay(loc: Location, material: Material, team: Team, vec: BlockVector3) {
        val world = loc.world ?: return
        val blockDisplay = world.spawnEntity(loc, EntityType.BLOCK_DISPLAY) as BlockDisplay
        blockDisplay.block = Bukkit.createBlockData(material)
        blockDisplay.isGlowing = true
        blockDisplay.glowColorOverride = if (team == Team.Blue) Color.BLUE else Color.RED

        // Increased view range for glowing outline visibility from a distance
        blockDisplay.viewRange = 32.0f

        blockDisplay.transformation = blockDisplay.transformation.apply {
            scale.set(1.02f, 1.02f, 1.02f)
            translation.set(-0.01f, -0.01f, -0.01f)
        }

        assignEntityToFlagTeam(blockDisplay, team)
        flagDisplays[vec] = blockDisplay
    }

    private fun clearFlagDisplays() {
        for (display in flagDisplays.values) {
            if (display.isValid) {
                display.remove()
            }
        }
        flagDisplays.clear()
    }

    override fun onStart(map: TNTWarsMap, world: World) {
        if (instance != null && instance != this) {
            instance?.onEnd()
        }

        instance = this
        this.activeMap = map
        this.matchWorld = world

        setupFlags(world, map)

        Bukkit.getPluginManager().registerEvents(this, TNTWars.instance)
    }

    fun checkIfCaptured() {
        val map = activeMap ?: return
        val ctfData = map.modeData<CTFMapData>() ?: return

        for ((uuid, flagTeam) in flagCarriers.entries.toList()) {
            val player = Bukkit.getPlayer(uuid) ?: continue
            if (!player.isOnline || player.isDead) continue

            val tntUser = PlayerManager.instance.get(player) ?: continue
            val playerTeam = tntUser.team ?: continue

            val targetPost = ctfData.ctfFlagPosts[playerTeam] ?: continue
            val region = targetPost.teamRegion ?: continue

            if (region.intersects(player.location)) {
                flagCarriers.remove(uuid)
                val capturedVec = carrierFlagVectors.remove(uuid)
                removeFlagCarrierBossBar(uuid)
                player.removePotionEffect(PotionEffectType.GLOWING)
                removePlayerFromScoreboardTeams(player)

                val currentCaptures = (teamCaptures[playerTeam] ?: 0) + 1
                teamCaptures[playerTeam] = currentCaptures

                Bukkit.broadcast(
                    Textial.info.format(
                        "&${playerTeam.primaryColor.char}&l${player.name} &7captured a &${flagTeam.primaryColor.char}&l${flagTeam.name} &7flag!"
                    )
                )

                Soundial.playAll(Soundial.CapturedFlag, 1f)

                EventBus.onPlayerCaptureFlag.invoke(
                    FlagCapturedContext(
                        capturer = tntUser,
                        team = flagTeam
                    )
                )

                val teamFlagList = remainingFlags[flagTeam]
                if (teamFlagList != null) {
                    if (capturedVec != null) {
                        teamFlagList.remove(capturedVec)
                    } else if (teamFlagList.isNotEmpty()) {
                        teamFlagList.removeAt(0)
                    }
                }

                val remainingEnemyFlags = remainingFlags[flagTeam]?.size ?: 0
                if (remainingEnemyFlags <= 0) {
                    Bukkit.broadcast(
                        Textial.bc.format("&${playerTeam.primaryColor.char}&l${playerTeam.name} TEAM &c&lHAS CAPTURED ALL ENEMY FLAGS AND WON THE MATCH!")
                    )

                    if (playerTeam == Team.Blue) {
                        GameManager.instance.endMatch(MatchEndReason.BlueTeamWon)
                    } else {
                        GameManager.instance.endMatch(MatchEndReason.RedTeamWon)
                    }
                    break
                }
            }
        }
    }

    override fun onTimeOut() {
        val redCaptures = teamCaptures[Team.Red] ?: 0
        val blueCaptures = teamCaptures[Team.Blue] ?: 0

        when {
            redCaptures > blueCaptures -> {
                Bukkit.broadcast(
                    Textial.bc.format("&c&lRED TEAM &7won on time limit with &c&l$redCaptures &7flags captured!")
                )
                GameManager.instance.endMatch(MatchEndReason.RedTeamWon)
            }
            blueCaptures > redCaptures -> {
                Bukkit.broadcast(
                    Textial.bc.format("&9&lBLUE TEAM &7won on time limit with &9&l$blueCaptures &7flags captured!")
                )
                GameManager.instance.endMatch(MatchEndReason.BlueTeamWon)
            }
            else -> {
                GameManager.instance.endMatch(MatchEndReason.TimeLimitReached)
            }
        }
    }

    override fun onTick() {
        checkIfCaptured()

        for ((uuid, _) in flagCarriers) {
            val player = Bukkit.getPlayer(uuid)
            if (player != null && player.isOnline && !player.isDead) {
                player.addPotionEffect(
                    PotionEffect(PotionEffectType.GLOWING, 40, 0, false, false, false)
                )
            }
        }
    }

    override fun onEnd() {
        cleanupScoreboardTeams()
        clearFlagDisplays()
        clearFlagBossBars()
        flagLocations.clear()
        remainingFlags.clear()
        flagCarriers.clear()
        carrierFlagVectors.clear()
        teamCaptures.clear()
        totalFlags.clear()
        org.bukkit.event.HandlerList.unregisterAll(this)
        matchWorld = null
        activeMap = null

        if (instance == this) {
            instance = null
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    fun onBlockBreak(event: BlockBreakEvent) {
        val ctf = instance ?: return
        if (ctf.matchWorld != event.block.world) return

        val tntPlayer = PlayerManager.instance.get(event.player) ?: return
        val playerTeam = tntPlayer.team

        val vec = BlockVector3.at(event.block.x, event.block.y, event.block.z)
        val flagTeam = ctf.flagLocations[vec] ?: return

        event.isCancelled = true

        if (flagCarriers.containsKey(event.player.uniqueId)) {
            event.player.sendMessage(
                Textial.info.format("&cYou are already carrying a flag! Deliver it to your post first.")
            )
            return
        }

        if (playerTeam == flagTeam) {
            event.player.sendMessage(
                Textial.info.format("&cYou cannot break your own team's flag!")
            )
            return
        }

        // Remove the block and its corresponding glowing BlockDisplay entity
        event.block.type = Material.AIR
        flagLocations.remove(vec)
        flagDisplays.remove(vec)?.remove()

        val carryMessage = "&${tntPlayer?.team?.primaryColor?.char}&l${event.player.name} &7stole a &${flagTeam.primaryColor.char}&l${flagTeam.name} &7flag!"
        carryFlag(event.player, flagTeam, vec, carryMessage)
    }

    fun carryFlag(player: Player, flagTeam: Team, flagLoc: BlockVector3, message: String) {
        flagCarriers[player.uniqueId] = flagTeam
        carrierFlagVectors[player.uniqueId] = flagLoc
        assignPlayerToFlagTeam(player, flagTeam)
        setFlagCarrierBossBar(player, flagTeam)

        player.addPotionEffect(
            PotionEffect(PotionEffectType.GLOWING, 999999, 0, false, false, false)
        )

        Bukkit.broadcast(Textial.info.format(message))
        Soundial.playAll(Soundial.TookFlag, 1f)
    }

    fun flagCarrierDied(player: Player) {
        val ctf = instance ?: return
        val world = ctf.matchWorld ?: return
        if (ctf.matchWorld != player.world) return

        val flagTeam = flagCarriers.remove(player.uniqueId)
        val originalVec = carrierFlagVectors.remove(player.uniqueId)
        removeFlagCarrierBossBar(player.uniqueId)

        if (flagTeam != null && originalVec != null) {
            player.removePotionEffect(PotionEffectType.GLOWING)
            removePlayerFromScoreboardTeams(player)

            val flagMaterial = when (flagTeam) {
                Team.Red -> Material.RED_STAINED_GLASS
                Team.Blue -> Material.BLUE_STAINED_GLASS
                else -> Material.WHITE_STAINED_GLASS
            }

            val blockLoc = Location(world, originalVec.blockX.toDouble(), originalVec.blockY.toDouble(), originalVec.blockZ.toDouble())
            val block = world.getBlockAt(blockLoc.blockX, blockLoc.blockY, blockLoc.blockZ)
            block.setType(flagMaterial, false)

            flagLocations[originalVec] = flagTeam

            // Re-spawn the glowing BlockDisplay entity when the flag returns to its post
            spawnFlagDisplay(blockLoc, flagMaterial, flagTeam, originalVec)

            val tntWarsPlayer = PlayerManager.instance.get(player)
            Bukkit.broadcast(
                Textial.info.format("&${tntWarsPlayer!!.team.primaryColor.char}&l${player.name} &7died, the &${flagTeam.primaryColor.char}&l${flagTeam.name} &7flag was returned to its post!")
            )

            Soundial.playAll(Soundial.DiedWithFlag, 1f)
        }
    }

    @EventHandler
    fun onEntityDeath(event: EntityDeathEvent) {
        val player = event.entity as? Player ?: return
        flagCarrierDied(player)
    }

    @EventHandler
    fun onEntityExplode(event: EntityExplodeEvent) {
        val ctf = instance ?: return
        if (ctf.matchWorld != event.location.world) return

        event.blockList().removeIf { block ->
            val vec = BlockVector3.at(block.x, block.y, block.z)
            ctf.flagLocations.containsKey(vec)
        }
    }

    @EventHandler
    fun onBlockExplode(event: BlockExplodeEvent) {
        val ctf = instance ?: return
        if (ctf.matchWorld != event.block.world) return

        event.blockList().removeIf { block ->
            val vec = BlockVector3.at(block.x, block.y, block.z)
            ctf.flagLocations.containsKey(vec)
        }
    }

    @EventHandler
    fun onFlagPass(event: PlayerInteractEntityEvent) {
        val player = event.player

        if (flagCarriers[player.uniqueId] == null) return

        val flagCarrier = PlayerManager.instance.get(player) ?: return

        val target = event.rightClicked as? Player ?: return

        val targetPlayer = PlayerManager.instance.get(target) ?: return

        if (targetPlayer.team == flagCarrier.team && flagCarriers[target.uniqueId] != null) {
            player.sendMessage(Textial.info.format("&${targetPlayer.team.primaryColor.char}&l${target.name} &c&lis already holding a flag!"))
            return
        }

        if (targetPlayer.team == flagCarrier.team) {
            val flagTeam = flagCarriers[player.uniqueId] ?: return
            val flagPos = carrierFlagVectors[player.uniqueId] ?: return
            val message = "&${flagCarrier.team.primaryColor.char}&l${player.name} &7passed a &${flagTeam.primaryColor.char}&l${flagTeam.name} &7flag to their teammate &${flagCarrier.team.primaryColor.char}&l${target.name}!"
            flagCarriers.remove(player.uniqueId)
            carrierFlagVectors.remove(player.uniqueId)
            removeFlagCarrierBossBar(player.uniqueId)
            player.removePotionEffect(PotionEffectType.GLOWING)
            carryFlag(target, flagTeam, flagPos, message)
        }
    }
}