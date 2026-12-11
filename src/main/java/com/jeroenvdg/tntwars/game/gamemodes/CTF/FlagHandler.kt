package com.jeroenvdg.tntwars.game.gamemodes.CTF

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.intersects
import com.jeroenvdg.tntwars.EventBus
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.MatchEndReason
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.managers.mapManager.CTFMapData
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.player.gameContexts.FlagCapturedContext
import com.sk89q.worldedit.math.BlockVector3
import java.util.UUID
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockExplodeEvent
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.event.player.PlayerInteractEntityEvent
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType

class FlagHandler(
    private val ctf: CTF,
    private val visuals: FlagDisplayManager
) : Listener {

    val flagLocations = HashMap<BlockVector3, Team>()
    val remainingFlags = HashMap<Team, MutableList<BlockVector3>>()
    val flagCarriers = HashMap<UUID, Team>()
    val carrierFlagVectors = HashMap<UUID, BlockVector3>()
    val teamCaptures = HashMap<Team, Int>()
    val totalFlags = HashMap<Team, Int>()

    fun register() {
        Bukkit.getPluginManager().registerEvents(this, TNTWars.instance)
    }

    fun unregister() {
        HandlerList.unregisterAll(this)
    }

    fun flagMaterialFor(team: Team): Material = when (team) {
        Team.Red -> Material.RED_STAINED_GLASS
        Team.Blue -> Material.BLUE_STAINED_GLASS
        else -> Material.WHITE_STAINED_GLASS
    }

    fun getCapturedFlagsString(team: Team): String {
        val captured = teamCaptures[team] ?: 0
        val total = totalFlags[team] ?: 0
        return "$captured/$total"
    }

    fun setupFlags(world: World, map: TNTWarsMap) {
        resetState()

        teamCaptures[Team.Red] = 0
        teamCaptures[Team.Blue] = 0

        val ctfData = map.modeData<CTFMapData>() ?: run {
            Bukkit.getLogger().warning("[CTF] Map is missing CTFMapData!")
            return
        }

        for ((team, locations) in ctfData.ctfFlags) {
            totalFlags[team] = locations.size
            remainingFlags[team] = ArrayList()
            val flagMaterial = flagMaterialFor(team)

            for (loc in locations) {
                val configLoc = loc.toLocation(world)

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

                visuals.spawnFlagDisplay(blockLoc, flagMaterial, team, vec)
            }
        }
    }

    fun carryFlag(player: Player, flagTeam: Team, flagLoc: BlockVector3, message: String) {
        flagCarriers[player.uniqueId] = flagTeam
        carrierFlagVectors[player.uniqueId] = flagLoc
        visuals.assignPlayerToFlagTeam(player, flagTeam)
        visuals.setFlagCarrierBossBar(player, flagTeam)

        player.addPotionEffect(
            PotionEffect(PotionEffectType.GLOWING, 999999, 0, false, false, false)
        )

        val activePlayers = Team.Blue.usersInTeam().size + Team.Red.usersInTeam().size
        if (activePlayers > 3) {
            player.addPotionEffect(
                PotionEffect(PotionEffectType.SLOWNESS, 999999, 0, false, false, false)
            )
        }

        Bukkit.broadcast(Textial.info.format(message))
        Soundial.playAll(Soundial.TookFlag, 1f)
    }

    fun clearCarrierEffects(player: Player) {
        flagCarriers.remove(player.uniqueId)
        carrierFlagVectors.remove(player.uniqueId)
        visuals.removeFlagCarrierBossBar(player.uniqueId)
        player.removePotionEffect(PotionEffectType.GLOWING)
        player.removePotionEffect(PotionEffectType.SLOWNESS)
    }

    fun passFlag(fromPlayer: Player, toPlayer: Player) {
        val fromUser = PlayerManager.instance.get(fromPlayer) ?: return
        val toUser = PlayerManager.instance.get(toPlayer) ?: return
        if (toUser.team != fromUser.team) return

        if (flagCarriers.containsKey(toPlayer.uniqueId)) {
            fromPlayer.sendMessage(
                Textial.info.format("&${toUser.team.primaryColor.char}&l${toPlayer.name} &c&lis already holding a flag!")
            )
            return
        }

        val flagTeam = flagCarriers[fromPlayer.uniqueId] ?: return
        val flagPos = carrierFlagVectors[fromPlayer.uniqueId] ?: return
        val message =
            "&${fromUser.team.primaryColor.char}&l${fromPlayer.name} &7passed a &${flagTeam.primaryColor.char}&l${flagTeam.name} &7flag to their teammate &${fromUser.team.primaryColor.char}&l${toPlayer.name}!"

        clearCarrierEffects(fromPlayer)
        visuals.removePlayerFromScoreboardTeams(fromPlayer)
        carryFlag(toPlayer, flagTeam, flagPos, message)
    }

    fun flagCarrierDied(player: Player, matchWorld: World?) {
        if (matchWorld == null || matchWorld != player.world) return

        val flagTeam = flagCarriers.remove(player.uniqueId)
        val originalVec = carrierFlagVectors.remove(player.uniqueId)
        visuals.removeFlagCarrierBossBar(player.uniqueId)

        if (flagTeam != null && originalVec != null) {
            player.removePotionEffect(PotionEffectType.GLOWING)
            player.removePotionEffect(PotionEffectType.SLOWNESS)
            visuals.removePlayerFromScoreboardTeams(player)

            val flagMaterial = flagMaterialFor(flagTeam)
            val blockLoc = Location(
                matchWorld,
                originalVec.blockX.toDouble(),
                originalVec.blockY.toDouble(),
                originalVec.blockZ.toDouble()
            )
            matchWorld.getBlockAt(blockLoc.blockX, blockLoc.blockY, blockLoc.blockZ)
                .setType(flagMaterial, false)

            flagLocations[originalVec] = flagTeam
            visuals.spawnFlagDisplay(blockLoc, flagMaterial, flagTeam, originalVec)

            val tntWarsPlayer = PlayerManager.instance.get(player)
            val colorChar = tntWarsPlayer?.team?.primaryColor?.char ?: 'f'
            Bukkit.broadcast(
                Textial.info.format(
                    "&${colorChar}&l${player.name} &7died, the &${flagTeam.primaryColor.char}&l${flagTeam.name} &7flag was returned to its post!"
                )
            )

            Soundial.playAll(Soundial.DiedWithFlag, 1f)
        }
    }

    fun checkIfCaptured(activeMap: TNTWarsMap?) {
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
                val capturedVec = carrierFlagVectors[uuid]
                clearCarrierEffects(player)
                visuals.removePlayerFromScoreboardTeams(player)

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
                    val playerTeamName = playerTeam.name.uppercase()
                    Bukkit.broadcast(
                        Textial.bc.format(
                            "&${playerTeam.primaryColor.char}&l${playerTeamName} TEAM &c&lHAS CAPTURED ALL ENEMY FLAGS AND WON THE MATCH!"
                        )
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

    fun refreshCarrierGlow() {
        for ((uuid, _) in flagCarriers) {
            val player = Bukkit.getPlayer(uuid)
            if (player != null && player.isOnline && !player.isDead) {
                player.addPotionEffect(
                    PotionEffect(PotionEffectType.GLOWING, 40, 0, false, false, false)
                )
            }
        }
    }

    fun resetState() {
        flagLocations.clear()
        remainingFlags.clear()
        flagCarriers.clear()
        carrierFlagVectors.clear()
        teamCaptures.clear()
        totalFlags.clear()
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    fun onBlockBreak(event: BlockBreakEvent) {
        if (!ctf.isActive) return
        if (ctf.matchWorld != event.block.world) return

        val tntPlayer = PlayerManager.instance.get(event.player) ?: return
        val playerTeam = tntPlayer.team

        val vec = BlockVector3.at(event.block.x, event.block.y, event.block.z)
        val flagTeam = flagLocations[vec] ?: return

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

        event.block.type = Material.AIR
        flagLocations.remove(vec)
        visuals.removeFlagDisplay(vec)

        val carryMessage =
            "&${playerTeam.primaryColor.char}&l${event.player.name} &7stole a &${flagTeam.primaryColor.char}&l${flagTeam.name} &7flag!"
        carryFlag(event.player, flagTeam, vec, carryMessage)
    }

    @EventHandler
    fun onEntityDeath(event: EntityDeathEvent) {
        if (!ctf.isActive) return
        val player = event.entity as? Player ?: return
        flagCarrierDied(player, ctf.matchWorld)
    }

    @EventHandler
    fun onEntityExplode(event: EntityExplodeEvent) {
        if (!ctf.isActive) return
        if (ctf.matchWorld != event.location.world) return

        event.blockList().removeIf { block ->
            val vec = BlockVector3.at(block.x, block.y, block.z)
            flagLocations.containsKey(vec)
        }
    }

    @EventHandler
    fun onBlockExplode(event: BlockExplodeEvent) {
        if (!ctf.isActive) return
        if (ctf.matchWorld != event.block.world) return

        event.blockList().removeIf { block ->
            val vec = BlockVector3.at(block.x, block.y, block.z)
            flagLocations.containsKey(vec)
        }
    }

    @EventHandler
    fun onFlagPass(event: PlayerInteractEntityEvent) {
        if (!ctf.isActive) return
        val player = event.player
        if (!flagCarriers.containsKey(player.uniqueId)) return

        val target = event.rightClicked as? Player ?: return
        passFlag(player, target)
    }
}