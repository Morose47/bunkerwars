package com.jeroenvdg.tntwars.game.gamemodes.Siege

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.intersects
import com.jeroenvdg.minigame_utilities.makeItem
import com.jeroenvdg.tntwars.EventBus
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.MatchEndReason
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.DefenseGameMode
import com.jeroenvdg.tntwars.listeners.GenericItemListener
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import com.jeroenvdg.tntwars.player.gameContexts.CoreDamageContext
import java.util.UUID
import org.bukkit.Bukkit
import org.bukkit.Color
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.boss.BarColor
import org.bukkit.boss.BarStyle
import org.bukkit.boss.BossBar
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.BlockDisplay
import org.bukkit.entity.EntityType
import org.bukkit.entity.Player
import org.bukkit.entity.Projectile
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockDamageEvent
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntitySpawnEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.bukkit.potion.PotionEffectType
import org.bukkit.scoreboard.Scoreboard
import org.bukkit.scoreboard.Team as BukkitTeam

class Core(val team: Team, val location: Location, val core_health: Int) {
    var health: Int = core_health
        private set

    var glowEntity: BlockDisplay? = null
    var lastDamageTime: Long = 0L
    var lastDirectHitTime: Long = 0L

    var maxHealth: Int = core_health

    val isDestroyed: Boolean
        get() = health <= 0

    fun takeDamage(amount: Int): Boolean {
        if (isDestroyed) return false
        health = (health - amount).coerceAtLeast(0)

        if (isDestroyed) {
            glowEntity?.remove()
            glowEntity = null
        }
        return true
    }

    fun getStatus(): String {
        if (isDestroyed) return "&4&lDESTROYED"

        val percentage = (health.toDouble() / maxHealth.toDouble()) * 100.0

        return when {
            percentage <= 25.0 -> "&c&lCRITICAL" // 25% health or lower
            percentage <= 60.0 -> "&e&lDAMAGED" // 60% health or lower
            else -> "&a&lSECURE"
        }
    }

    fun setHealth(amount: Int) {
        if (amount > maxHealth) {
            maxHealth = amount
        }

        health = amount
    }
}

class Siege : DefenseGameMode() {
    companion object {
        var instance: Siege? = null
            private set
    }

    override val id = "Siege"
    override val displayName = "§c§lSiege"

    override val isActive: Boolean
        get() = instance == this

    override val glowingDuration = 15

    var blueCore: Core? = null
        private set

    private var coreBossBar: BossBar? = null

    // Tracks timestamp (ms) until which Speed I is suppressed after PvP combat
    private val combatSpeedSuppressUntil = mutableMapOf<UUID, Long>()
    private val combatSuppressDurationMs = 4000L // 4 seconds after dealing or taking PvP damage

    private fun markCombatSuppressed(player: Player) {
        combatSpeedSuppressUntil[player.uniqueId] = System.currentTimeMillis() + combatSuppressDurationMs
        player.removePotionEffect(PotionEffectType.SPEED)
    }

    private fun isSpeedSuppressed(uuid: UUID): Boolean {
        val expiry = combatSpeedSuppressUntil[uuid] ?: return false
        if (System.currentTimeMillis() >= expiry) {
            combatSpeedSuppressUntil.remove(uuid)
            return false
        }
        return true
    }

    private fun broadcastMatchRules() {
        val lines =
                listOf(
                        "&b&m===================================================",
                        "                  &c&l✦ SIEGE OBJECTIVES ✦",
                        "",
                        " &f&l 🏴 TEAM OBJECTIVES",
                        " &7 - &c&lAttackers &7have to destroy the &9&lDefender's Core &7to win",
                        " &7 - &9&lDefenders &7have to protect their core for 15 minutes to win",
                        "",
                        " &b&l MAP CHANGES",
                        " &7 - &c&lANTI-GRIEF IS TURNED OFF&7, be careful where you blow stuff up, you could kill your own teammates",
                        " &7 - &c&lAttackers &7get &eResistance III &7and &eStrength III &7inside their base",
                        " &7 - Defenders &7get &eSpeed I &7inside their base (paused in combat) and &eWeakness III &7in the &9&lAttacker &7base",
                        "",
                        " &9&l THE CORE",
                        " &7 - The ultimate defense target inside the defender base",
                        " &7 - The core has 24 HP and &c&lMUST BE MINED BY HAND &7explosions cannot damage the core!",
                        "",
                        " &c&l ⚔️ WEAPONS",
                        " &7 - Both teams will have access to Stone Swords, &f&lPunch I Bow&7, 16 arrows, 4 golden apples, &f&lKnockback II Wooden Spears, and Flint & Steel",
                        " &7 - Enemies don't drop weapons",
                        "",
                        " &6&l GLOW PERIODS",
                        " &7 - Every &e2 minutes&7 everybody glows for 15 seconds, exposing their location through walls across the map",
                        "",
                        " &e&l ✍️ BLOCK CHANGES",
                        " &7 - &eSponges &7have double the absorption radius, can unwaterlog blocks, and remove bubble columns",
                        "",
                        " &b&l ✍️ ITEM CHANGES",
                        " &7 - Spear knockback is capped to &f&lKnockback II",
                        " &7 - You regenerate golden apples and arrows when you respawn",
                        "&b&m==================================================="
                )

        lines.forEach { Bukkit.broadcast(Textial.bc.format(it)) }
    }

    override fun canAccessItem(team: Team?, item: Material): Boolean = item != Material.WOODEN_SPEAR

    fun giveWeapons(player: Player) {
        // --- 1. WEAPONS (Guarded against duplication if already in inventory) ---
        val sword =
                makeItem(Material.STONE_SWORD) {
                    withPersistentData(
                            GenericItemListener.droppableKey,
                            PersistentDataType.BOOLEAN,
                            false
                    )
                    meta.isUnbreakable = true
                }

        val bow =
                makeItem(Material.BOW) {
                    withPersistentData(
                            GenericItemListener.droppableKey,
                            PersistentDataType.BOOLEAN,
                            false
                    )
                    enchant(Enchantment.PUNCH, 1)
                    meta.isUnbreakable = true
                }

        val spear =
                makeItem(Material.WOODEN_SPEAR) {
                    withPersistentData(
                            GenericItemListener.droppableKey,
                            PersistentDataType.BOOLEAN,
                            false
                    )
                    enchant(Enchantment.KNOCKBACK, 2)
                    meta.isUnbreakable = true
                }

        val rod =
                makeItem(Material.FISHING_ROD) {
                    withPersistentData(
                            GenericItemListener.droppableKey,
                            PersistentDataType.BOOLEAN,
                            false
                    )
                    meta.isUnbreakable = true
                }

        if (!player.inventory.contains(Material.STONE_SWORD)) player.inventory.addItem(sword)
        if (!player.inventory.contains(Material.BOW)) player.inventory.addItem(bow)
        if (!player.inventory.contains(Material.WOODEN_SPEAR)) player.inventory.addItem(spear)
        if (!player.inventory.contains(Material.FISHING_ROD)) player.inventory.addItem(rod)

        // --- 2. CONSUMABLES (Off-hand priority refilling & main inventory cleanup) ---

        // Handle Golden Apples
        player.inventory.remove(Material.GOLDEN_APPLE) // Clears main inventory
        if (player.inventory.itemInOffHand.type == Material.GOLDEN_APPLE) {
            // Refill directly in off-hand if they were already using it there
            player.inventory.setItemInOffHand(ItemStack(Material.GOLDEN_APPLE, 4))
        } else {
            // Otherwise, if offhand is empty or holding something else, give to main inventory (if
            // not already present)
            if (!player.inventory.contains(Material.GOLDEN_APPLE)) {
                player.inventory.addItem(ItemStack(Material.GOLDEN_APPLE, 4))
            }
        }

        // Handle Arrows
        player.inventory.remove(Material.ARROW) // Clears main inventory
        if (player.inventory.itemInOffHand.type == Material.ARROW) {
            // Refill directly in off-hand if they were already using it there
            player.inventory.setItemInOffHand(ItemStack(Material.ARROW, 16))
        } else {
            // Otherwise, if offhand is empty or holding something else, give to main inventory (if
            // not already present)
            if (!player.inventory.contains(Material.ARROW)) {
                player.inventory.addItem(ItemStack(Material.ARROW, 16))
            }
        }
    }

    fun meleeReward(player: Player) {
        player.sendMessage(Textial.info.format("&aYou have been given an extra golden apple and 4 arrows for this melee kill"))
        player.inventory.addItem(ItemStack(Material.GOLDEN_APPLE, 1))
        player.inventory.addItem(ItemStack(Material.ARROW, 4))
    }

    private fun getOrCreateScoreboardTeam(sb: Scoreboard, team: Team): BukkitTeam {
        val teamName = "Siege_${team.name}"
        return sb.getTeam(teamName)
                ?: sb.registerNewTeam(teamName).apply {
                    setAllowFriendlyFire(true)
                    setOption(
                            BukkitTeam.Option.COLLISION_RULE,
                            BukkitTeam.OptionStatus.FOR_OWN_TEAM
                    )
                    color(team.primaryColor.namedColor)
                }
    }

    private fun setupScoreboardTeams() {
        val gameTeams = listOf(Team.Red, Team.Blue)

        for (onlinePlayer in Bukkit.getOnlinePlayers()) {
            val sb = onlinePlayer.scoreboard
            for (team in gameTeams) {
                val sbTeam = getOrCreateScoreboardTeam(sb, team)
                PlayerManager.instance.findUsersInTeam(team).forEach { user ->
                    val entry = user.bukkitPlayer.name
                    if (!sbTeam.hasEntry(entry)) sbTeam.addEntry(entry)
                }
            }
        }
    }

    private fun cleanupScoreboardTeams() {
        val gameTeams = listOf(Team.Red, Team.Blue)
        for (onlinePlayer in Bukkit.getOnlinePlayers()) {
            val sb = onlinePlayer.scoreboard
            for (team in gameTeams) {
                sb.getTeam("Siege_${team.name}")?.unregister()
            }
        }
    }

    fun addPlayerToScoreboardTeam(player: Player, team: Team) {
        val targetTeamName = "Siege_${team.name}"

        for (onlinePlayer in Bukkit.getOnlinePlayers()) {
            val sb = onlinePlayer.scoreboard
            val targetTeam = getOrCreateScoreboardTeam(sb, team)

            val currentTeam = sb.getEntryTeam(player.name)
            if (currentTeam != null && currentTeam.name != targetTeamName) {
                currentTeam.removeEntry(player.name)
            }

            if (!targetTeam.hasEntry(player.name)) {
                targetTeam.addEntry(player.name)
            }
        }
    }

    private fun setupBossBar() {
        if (coreBossBar != null) return

        coreBossBar =
                Bukkit.createBossBar(
                                org.bukkit.ChatColor.translateAlternateColorCodes(
                                        '&',
                                        "&9&lDefender Core HP: &e18/18"
                                ),
                                BarColor.BLUE,
                                BarStyle.SEGMENTED_12
                        )
                        .apply {
                            progress = 1.0
                            isVisible = true
                            Bukkit.getOnlinePlayers().forEach { addPlayer(it) }
                        }
        updateBossBar()
    }

    fun updateBossBar() {
        val core = blueCore ?: return
        val bar = coreBossBar ?: return

        val healthRatio = (core.health.toDouble() / core.maxHealth.toDouble()).coerceIn(0.0, 1.0)
        bar.progress = healthRatio
        bar.setTitle(
                org.bukkit.ChatColor.translateAlternateColorCodes(
                        '&',
                        "&9&lDefender Core HP: &e${core.health}/${core.maxHealth}"
                )
        )

        bar.color =
                when {
                    core.health <= 8 -> BarColor.RED
                    core.health <= 16 -> BarColor.YELLOW
                    else -> BarColor.BLUE
                }
    }

    private fun setupBlueCore(world: World, map: TNTWarsMap) {
        val configLoc =
                map.siegeCoreLocation?.toLocation(world)
                        ?: run {
                            Bukkit.getLogger()
                                    .warning(
                                            "[Siege] Blue team core location is not defined in map config!"
                                    )
                            return
                        }

        // Find the actual Crying Obsidian block at or directly around the configured location
        var actualCoreLoc = configLoc
        if (configLoc.block.type != Material.CRYING_OBSIDIAN) {
            val radius = 2
            var found = false
            for (x in -radius..radius) {
                for (y in -radius..radius) {
                    for (z in -radius..radius) {
                        val checkLoc =
                                configLoc.clone().add(x.toDouble(), y.toDouble(), z.toDouble())
                        if (checkLoc.block.type == Material.CRYING_OBSIDIAN) {
                            actualCoreLoc = checkLoc
                            found = true
                            break
                        }
                    }
                    if (found) break
                }
                if (found) break
            }

            if (!found) {
                Bukkit.getLogger()
                        .warning(
                                "[Siege] Crying Obsidian not found near $configLoc, forcing placement."
                        )
                configLoc.block.type = Material.CRYING_OBSIDIAN
                actualCoreLoc = configLoc
            }
        }

        val blockLoc =
                Location(
                        world,
                        actualCoreLoc.blockX.toDouble(),
                        actualCoreLoc.blockY.toDouble(),
                        actualCoreLoc.blockZ.toDouble()
                )

        blueCore =
                Core(Team.Blue, blockLoc, map.siegeCoreHealth).apply {
                    glowEntity =
                            (world.spawnEntity(blockLoc, EntityType.BLOCK_DISPLAY) as BlockDisplay)
                                    .apply {
                                        this.block =
                                                Bukkit.createBlockData(
                                                        Material.LIGHT_BLUE_STAINED_GLASS
                                                )
                                        isGlowing = true
                                        viewRange = 20.0f
                                        glowColorOverride = Color.BLUE
                                        transformation =
                                                transformation.apply {
                                                    scale.set(1.02f, 1.02f, 1.02f)
                                                    translation.set(-0.01f, -0.01f, -0.01f)
                                                }
                                    }
                }
    }

    fun applyPerk(user: TNTWarsPlayer, effect: PotionEffectType, strength: Int) {
        user.bukkitPlayer.addPotionEffect(
                org.bukkit.potion.PotionEffect(effect, 1 * 20, strength, false, false)
        )
    }

    fun attackerBasePerks() {
        val attackers = Team.Red.usersInTeam()
        val defenders = Team.Blue.usersInTeam()

        attackers.forEach { user ->
            if (activeMap!!.siegeTeams[Team.Red]!!.teamRegion!!.intersects(
                            user.bukkitPlayer.location
                    )
            ) {
                applyPerk(user, PotionEffectType.RESISTANCE, 2)
                applyPerk(user, PotionEffectType.STRENGTH, 2)
            }
        }

        defenders.forEach { user ->
            if (activeMap!!.siegeTeams[Team.Red]!!.teamRegion!!.intersects(
                            user.bukkitPlayer.location
                    )
            ) {
                applyPerk(user, PotionEffectType.WEAKNESS, 2)
            }
        }
    }

    fun defenderBasePerks() {
        val defenders = Team.Blue.usersInTeam()
        val blueRegion = activeMap?.siegeTeams?.get(Team.Blue)?.teamRegion ?: return

        defenders.forEach { user ->
            val bukkitPlayer = user.bukkitPlayer
            if (blueRegion.intersects(bukkitPlayer.location)) {
                if (isSpeedSuppressed(bukkitPlayer.uniqueId)) {
                    bukkitPlayer.removePotionEffect(PotionEffectType.SPEED)
                } else {
                    applyPerk(user, PotionEffectType.SPEED, 0)
                }
            }
        }
    }

    override fun onStart(map: TNTWarsMap, world: World) {
        if (instance != null && instance != this) {
            instance?.onEnd()
        }

        instance = this
        this.activeMap = map
        this.matchWorld = world
        combatSpeedSuppressUntil.clear()

        setupBlueCore(world, map)
        setupScoreboardTeams()
        broadcastMatchRules()

        Bukkit.getPluginManager().registerEvents(this, TNTWars.instance)
    }

    override fun onGracePeriodEnd() {
        super.onGracePeriodEnd()
        setupBossBar()
    }

    override fun onTick() {
        attackerBasePerks()
        defenderBasePerks()
        val timeLeft = GameManager.instance.getTimeLeft()
        val activePlayers =
                PlayerManager.instance.findUsersInTeam(Team.Blue) +
                        PlayerManager.instance.findUsersInTeam(Team.Red)

        // Verify the Core block is Crying Obsidian while active
        blueCore?.let { core ->
            if (!core.isDestroyed && core.location.block.type != Material.CRYING_OBSIDIAN) {
                core.location.block.type = Material.CRYING_OBSIDIAN
            }
        }

        activePlayers.forEach { user ->
            addPlayerToScoreboardTeam(user.bukkitPlayer, user.team)
            coreBossBar?.addPlayer(user.bukkitPlayer)
        }

        if ((isFirstTick || (timeLeft >= 0 && timeLeft % glowingInterval == 0)) && canGlow) {
            isFirstTick = false

            activePlayers.forEach { user -> applyGlowEffect(user, glowingDuration) }

            isGlowing = true
            glowingUntil = timeLeft - glowingDuration

            Bukkit.broadcast(
                    Textial.info.format("&bEverybody is glowing for $glowingDuration seconds!")
            )
            Soundial.playAll(Soundial.Bit)
        }

        if (timeLeft <= glowingUntil) {
            isGlowing = false
        }
    }

    override fun getMatchTime(): Int {
        return activeMap!!.siegeMatchTime
    }

    override fun getRespawnTime(): Int {
        return 6
    }

    override fun onEnd() {
        combatSpeedSuppressUntil.clear()

        coreBossBar?.removeAll()
        coreBossBar = null

        blueCore?.glowEntity?.remove()
        blueCore = null

        cleanupScoreboardTeams()
        org.bukkit.event.HandlerList.unregisterAll(this)
        matchWorld = null
        activeMap = null

        if (instance == this) {
            instance = null
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onPlayerPvpDamage(event: EntityDamageByEntityEvent) {
        if (!isActive || matchWorld == null || event.entity.world != matchWorld) return

        val victim = event.entity as? Player ?: return
        val attacker = when (val damager = event.damager) {
            is Player -> damager
            is Projectile -> damager.shooter as? Player
            else -> null
        } ?: return

        if (victim.uniqueId == attacker.uniqueId) return

        val victimTntPlayer = PlayerManager.instance.get(victim)
        val attackerTntPlayer = PlayerManager.instance.get(attacker)

        if (victimTntPlayer?.team == Team.Blue) {
            markCombatSuppressed(victim)
        }
        if (attackerTntPlayer?.team == Team.Blue) {
            markCombatSuppressed(attacker)
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    fun onBlockBreak(event: BlockBreakEvent) {
        if (!isActive || matchWorld == null || event.block.world != matchWorld) return

        val core = blueCore ?: return
        val loc = event.block.location

        if (loc.blockX == core.location.blockX &&
                        loc.blockY == core.location.blockY &&
                        loc.blockZ == core.location.blockZ
        ) {
            // Cancel physical block removal
            event.isCancelled = true

            // Force the block back to Crying Obsidian to prevent client ghost block
            event.block.type = Material.CRYING_OBSIDIAN

            val tntPlayer = PlayerManager.instance.get(event.player)
            if (tntPlayer?.team == Team.Blue) {
                event.player.sendMessage(
                        Textial.info.format("&cYou cannot damage your own team's core!")
                )
                return
            }

            if (core.isDestroyed) {
                event.block.type = Material.AIR
                return
            }

            // Debounce / Tick guard to prevent dual listener invocation taking 2 HP per tick
            val now = System.currentTimeMillis()
            if (now - core.lastDamageTime < 100L) {
                return
            }
            core.lastDamageTime = now

            // Deduct exactly 1 HP
            core.takeDamage(1)
            updateBossBar()
            Soundial.playAll(Soundial.CoreBreak, 1f)

            Bukkit.broadcast(
                    Textial.info.format(
                            "&c&l${event.player.name} &7damaged the &9Defender Core&7! (&e${core.health}/${core.maxHealth} HP&7)"
                    )
            )


            EventBus.onPlayerDamageCore.invoke(
                CoreDamageContext(
                    attacker = tntPlayer!!,
                    damage = 1
                )
            )

            if (core.isDestroyed) {
                event.block.type = Material.AIR
                Bukkit.broadcast(
                        Textial.bc.format(
                                "&4&lThe Defender Core has been destroyed! Attackers win!"
                        )
                )
                GameManager.instance.endMatch(MatchEndReason.AttackersWon)
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    fun onBlockDamage(event: BlockDamageEvent) {
        if (!isActive || matchWorld == null || event.block.world != matchWorld) return
        val core = blueCore ?: return
        val loc = event.block.location

        if (loc.blockX == core.location.blockX &&
                        loc.blockY == core.location.blockY &&
                        loc.blockZ == core.location.blockZ
        ) {

            val tntPlayer = PlayerManager.instance.get(event.player)
            if (tntPlayer?.team == Team.Blue) {
                event.isCancelled = true // Prevent defenders from starting mining animation
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH) override fun onTntSpawn(event: EntitySpawnEvent) {}

    @EventHandler override fun onInventoryClick(event: InventoryClickEvent) {}
}