package com.jeroenvdg.tntwars.game.gamemodes.Siege

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.EventBus
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.MatchEndReason
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.managers.mapManager.SiegeMapData
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.player.gameContexts.CoreDamageContext
import org.bukkit.Bukkit
import org.bukkit.ChatColor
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
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockDamageEvent
import org.bukkit.plugin.Plugin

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

data class SiegeSettings(val coreHealth: Int, val matchSeconds: Int)

class CoreController(
    private val isMatchActive: () -> Boolean,
    private val matchWorldProvider: () -> World?
) : Listener {
    var blueCore: Core? = null
        private set

    private var coreBossBar: BossBar? = null

    fun register(plugin: Plugin) {
        Bukkit.getPluginManager().registerEvents(this, plugin)
    }

    fun setupBlueCore(world: World, map: TNTWarsMap, settings: SiegeSettings) {
        clearCore()

        val siegeData =
                map.modeData<SiegeMapData>()
                        ?: run {
                            Bukkit.getLogger().warning("[Siege] Map is missing SiegeMapData!")
                            return
                        }

        val configLoc =
                siegeData.siegeCoreLocation?.toLocation(world)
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
                Core(Team.Blue, blockLoc, settings.coreHealth).apply {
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

    fun setupBossBar(settings: SiegeSettings) {
        if (coreBossBar != null) return

        val initialHp = settings.coreHealth
        coreBossBar =
                Bukkit.createBossBar(
                                ChatColor.translateAlternateColorCodes(
                                        '&',
                                        "&9&lDefender Core HP: &e$initialHp/$initialHp"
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

    fun addPlayerToBossBar(player: Player) {
        coreBossBar?.addPlayer(player)
    }

    fun updateBossBar() {
        val core = blueCore ?: return
        val bar = coreBossBar ?: return

        val healthRatio = (core.health.toDouble() / core.maxHealth.toDouble()).coerceIn(0.0, 1.0)
        bar.progress = healthRatio
        bar.setTitle(
                ChatColor.translateAlternateColorCodes(
                        '&',
                        "&9&lDefender Core HP: &e${core.health}/${core.maxHealth}"
                )
        )

        bar.color =
                when {
                    healthRatio <= 0.25 -> BarColor.RED
                    healthRatio <= 0.60 -> BarColor.YELLOW
                    else -> BarColor.BLUE
                }
    }

    fun ensureCoreBlockIntact() {
        blueCore?.let { core ->
            if (!core.isDestroyed && core.location.block.type != Material.CRYING_OBSIDIAN) {
                core.location.block.type = Material.CRYING_OBSIDIAN
            }
        }
    }

    private fun isCoreBlock(core: Core, loc: Location): Boolean {
        return loc.blockX == core.location.blockX &&
                loc.blockY == core.location.blockY &&
                loc.blockZ == core.location.blockZ
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    fun onBlockBreak(event: BlockBreakEvent) {
        val world = matchWorldProvider() ?: return
        if (!isMatchActive() || event.block.world != world) return

        val core = blueCore ?: return
        if (!isCoreBlock(core, event.block.location)) return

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
                CoreDamageContext(attacker = tntPlayer!!, damage = 1)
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

    @EventHandler(priority = EventPriority.HIGH)
    fun onBlockDamage(event: BlockDamageEvent) {
        val world = matchWorldProvider() ?: return
        if (!isMatchActive() || event.block.world != world) return

        val core = blueCore ?: return
        if (!isCoreBlock(core, event.block.location)) return

        val tntPlayer = PlayerManager.instance.get(event.player)
        if (tntPlayer?.team == Team.Blue) {
            event.isCancelled = true // Prevent defenders from starting mining animation
        }
    }

    fun clearBossBar() {
        coreBossBar?.removeAll()
        coreBossBar = null
    }

    fun clearCore() {
        blueCore?.glowEntity?.remove()
        blueCore = null
    }

    fun cleanup() {
        HandlerList.unregisterAll(this)
        clearBossBar()
        clearCore()
    }
}