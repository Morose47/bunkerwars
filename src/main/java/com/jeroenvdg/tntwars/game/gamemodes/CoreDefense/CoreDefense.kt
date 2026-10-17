package com.jeroenvdg.tntwars.game.gamemodes.CoreDefense

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.Gamemode
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getTeam
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.sk89q.worldedit.bukkit.BukkitAdapter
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
import org.bukkit.event.block.BlockDamageEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.util.Vector

class CoreDefense : Gamemode, Listener {
    companion object {
        var instance: CoreDefense? = null
            private set
    }

    override val id = "Core Defense"
    override val displayName = "§6§lCore Defense"

    override val isActive: Boolean
        get() = instance == this

    var activeMap: TNTWarsMap? = null
    var matchWorld: World? = null

    val coreManager = CoreManager(this)
    val overchargeManager = OverchargeManager(this)

    var showBossBars = false

    private fun broadcastMatchRules() {
        val lines =
                arrayOf(
                        "&b&m===================================================",
                        "                  &6&l✦ CORE DEFENSE OBJECTIVES ✦",
                        "",
                        " &b&l▶ WATER",
                        " &7- When TNT explodes in water, &c95% &7of the damage is reduced instead of 100%",
                        " &7- If a core is submerged in water it takes &c50% &7less damage.",
                        " &7- This only affects TNT from enemies, your cannons are safe.",
                        "",
                        " &6&l■ THE CORE",
                        " &7- The ultimate defense target located at the center of each team's base.",
                        " &7- Destroying the enemy team's &cCore &7wins the match!",
                        "",
                        " &c&l⚔ DIRECT STRIKES",
                        " &7- Hitting a core directly with a &cpayload &7deals a massive &c&l40 HP critical strike&7!",
                        " &7- The surrounding water will get evaporated!",
                        "",
                        " &a&l⚡ OVERCHARGE PLATFORMS",
                        " &7- Every 2 minutes, a fragile energy platform spawns in both team bases.",
                        " &7- If a player stands on their team's platform within &e30 seconds&7, they get an overcharge star!",
                        " &7- Bringing that star back to the team core within &e30 seconds &7restores health!",
                        "&b&m==================================================="
                )

        for (line in lines) {
            Bukkit.broadcast(Textial.bc.format(line))
        }
    }

    override fun onStart(map: TNTWarsMap, world: World) {
        if (instance != null && instance != this) {
            instance?.onEnd()
        }

        instance = this
        this.activeMap = map
        this.matchWorld = world
        this.showBossBars = false

        this.coreManager.setup(map, world)
        this.overchargeManager.setup(map)
        this.coreManager.updateBossBarValues()

        val pm = Bukkit.getPluginManager()
        pm.registerEvents(this.coreManager, TNTWars.instance)
        pm.registerEvents(this.overchargeManager, TNTWars.instance)
        pm.registerEvents(this, TNTWars.instance)

        broadcastMatchRules()
    }

    override fun onTick() {
        if (!isActive || instance != this || matchWorld == null) return

        for (player in Bukkit.getOnlinePlayers()) {
            this.coreManager.applyGlowTeamsToScoreboard(player.scoreboard)
            this.overchargeManager.applyGlowTeamsToScoreboard(player.scoreboard)
        }
    }

    override fun onGracePeriodEnd() {
        if (!isActive) return

        this.revealBossBars()
        this.overchargeManager.startPlatformLoop()
    }

    override fun onEnd() {
        this.coreManager.cleanup()
        this.overchargeManager.cleanup()

        HandlerList.unregisterAll(coreManager)
        HandlerList.unregisterAll(overchargeManager)
        HandlerList.unregisterAll(this)

        matchWorld = null
        activeMap = null

        if (instance == this) {
            instance = null
        }
    }

    fun revealBossBars() {
        if (!isActive || instance != this) return
        this.showBossBars = true
        updateAllPlayersVisibility()
    }

    fun updateAllPlayersVisibility() {
        if (!isActive || instance != this) return
        Bukkit.getOnlinePlayers().forEach {
            this.coreManager.updatePlayerVisibility(it)
            this.overchargeManager.updatePlayerVisibility(it)
        }
    }

    @EventHandler
    fun onPlayerJoin(event: PlayerJoinEvent) {
        if (!isActive || instance != this || matchWorld == null) return

        this.coreManager.applyGlowTeamsToScoreboard(event.player.scoreboard)
        this.overchargeManager.applyGlowTeamsToScoreboard(event.player.scoreboard)
        this.coreManager.updatePlayerVisibility(event.player)
        this.overchargeManager.updatePlayerVisibility(event.player)
    }

    @EventHandler
    fun onBlockBreak(event: BlockBreakEvent) {
        if (!isActive || instance != this) return

        val blockVector = Vector(event.block.x, event.block.y, event.block.z)
        if (this.coreManager.hitCore(blockVector) || this.overchargeManager.hitPlatform(blockVector)) {
            event.isCancelled = true
        }
    }

    @EventHandler
    fun onPlayerPunchCore(event: BlockDamageEvent) {
        if (!isActive || instance != this || matchWorld == null || event.block.world != matchWorld)
            return

        val blockVector = Vector(event.block.x, event.block.y, event.block.z)
        if (this.coreManager.hitCore(blockVector) || this.overchargeManager.hitPlatform(blockVector)) {
            event.isCancelled = true
        }
    }

    fun isTeamIsland(loc: Location, team: Team?): Boolean {
        if (matchWorld == null || loc.world != matchWorld) return true
        val region = activeMap?.teams?.get(team)?.teamRegion ?: return false
        val vector = BukkitAdapter.adapt(loc).toBlockPoint()
        return region.contains(vector)
    }

    @EventHandler(priority = EventPriority.LOWEST)
    fun onExplodeInWater(event: EntityExplodeEvent) {
        val team = event.entity.getTeam()
        if (isTeamIsland(event.location, team)) return

        if (event.blockList().isEmpty()) {
            val center = event.location
            val radius = 4

            for (x in -radius..radius) {
                for (y in -radius..radius) {
                    for (z in -radius..radius) {
                        val block =
                                center.clone().add(x.toDouble(), y.toDouble(), z.toDouble()).block
                        if (block.type != Material.AIR && block.type != Material.WATER) {
                            event.blockList().add(block)
                        }
                    }
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    fun onDampenExplosion(event: EntityExplodeEvent) {
        val team = event.entity.getTeam()
        if (isTeamIsland(event.location, team)) return

        if (isExplosionDampened(event.location, radius = 2, team)) {
            val random = java.util.concurrent.ThreadLocalRandom.current()

            event.blockList().removeIf { block ->
                val resistance = block.type.blastResistance

                when {
                    block.type == Material.END_STONE_BRICKS -> random.nextDouble() > 0.02
                    resistance == 6.0f -> random.nextDouble() > 0.05
                    resistance >= 3.0f -> random.nextDouble() > 0.10
                    resistance > 6.0f -> true
                    else -> random.nextDouble() > 0.20
                }
            }
        }
    }

    private fun isExplosionDampened(loc: Location, radius: Int, playerTeam: Team?): Boolean {
        if (isTeamIsland(loc, playerTeam)) return false

        for (x in -radius..radius) {
            for (y in -radius..radius) {
                for (z in -radius..radius) {
                    val block = loc.clone().add(x.toDouble(), y.toDouble(), z.toDouble()).block

                    val isWater =
                            block.type == Material.WATER ||
                                    (block.blockData as? org.bukkit.block.data.Waterlogged)
                                            ?.isWaterlogged == true

                    if (isWater) {
                        val blockTeam = block.getTeam()

                        if (playerTeam != null && blockTeam != null && blockTeam == playerTeam) {
                            continue
                        }

                        return true
                    }
                }
            }
        }
        return false
    }
}