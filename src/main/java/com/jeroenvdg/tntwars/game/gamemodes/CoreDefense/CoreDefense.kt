package com.jeroenvdg.tntwars.game.gamemodes.CoreDefense

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Gamemode
import com.jeroenvdg.tntwars.game.MatchEndReason
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.DefenseGameMode
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getTeam
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.jeroenvdg.tntwars.player.PlayerManager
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

class CoreDefense : DefenseGameMode(), Listener {
    companion object {
        var instance: CoreDefense? = null
            private set
    }

    override val id = "Core Defense"
    override val displayName = "§6§lCore Defense"

    override val isActive: Boolean
        get() = instance == this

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
                        " &e&l▶ SHIELD GENERATORS (#1 & #2)",
                        " &7- Protect the &cMain Core &7from incoming fire.",
                        " &7- While &bBOTH &7are active, the Main Core is completely &cIMMUNE &7to all damage.",
                        " &7- Take these down first to expose the &cMain Core&7!",
                        "",
                        " &6&l■ THE MAIN CORE",
                        " &7- The ultimate defense target located at the center of the base.",
                        " &7- Destroying the &cMain Core &7wins the match for &cAttackers &7immediately.",
                        " &7- &e1 Shield Down: &cMain Core &7takes &b50% less damage &7from explosions.",
                        " &7- &cBoth Shields Down: &cMain Core &7takes &cfull damage&7.",
                        "",
                        " &c&l⚔ DIRECT STRIKES",
                        " &7- Hitting any active core directly with a &cpayload &7deals a massive &c&l40 HP critical strike&7!",
                        " &7- The surrounding water will get evaporated!",
                        " &7- If only one shield is left standing, direct hits deal &e20 HP&7 to the &cMain Core.",
                        "",
                        " &a&l⚡ OVERCHARGE PLATFORMS",
                        " &7- After every glow period, a fragile energy platform spawns within 20-40 blocks of a random player.",
                        " &7- It avoids any water or structures, making it a high risk high reward target",
                        " &7- If TNT touches or explodes near it, the platform instantly shatters.",
                        " &7- If a &9Defender &7stands on it within &e30 seconds&7, they get an overcharge star!",
                        " &7- Incoming TNT within 5 blocks of the defender gets zapped but drains energy.",
                        " &7- Bringing that star back to any active core within &e30 seconds &7restores health!",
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
        super.onStart(map, world)
        this.showBossBars = false

        // Managers are already generated safely, run their data mapping assignments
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

        super.onTick()

        for (player in Bukkit.getOnlinePlayers()) {
            this.coreManager.applyGlowTeamsToScoreboard(player.scoreboard)
            this.overchargeManager.applyGlowTeamsToScoreboard(player.scoreboard)
        }
    }

    override fun onGracePeriodEnd() {
        if (!isActive) return
        super.onGracePeriodEnd()

        this.revealBossBars()
        this.overchargeManager.startPlatformLoop()
    }

    override fun onEnd() {
        this.coreManager.cleanup()
        this.overchargeManager.cleanup()

        HandlerList.unregisterAll(coreManager)
        HandlerList.unregisterAll(overchargeManager)
        HandlerList.unregisterAll(this)
        
        super.onEnd()
        
        // Only clear the global companion pointer if WE are the ones holding it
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
        if (this.coreManager.hitCore(blockVector) || this.overchargeManager.hitPlatform(blockVector)
        ) {
            event.isCancelled = true
        }
    }

    @EventHandler
    fun onPlayerPunchCore(event: BlockDamageEvent) {
        if (!isActive || instance != this || matchWorld == null || event.block.world != matchWorld)
                return

        val blockVector = Vector(event.block.x, event.block.y, event.block.z)
        if (this.coreManager.hitCore(blockVector) || this.overchargeManager.hitPlatform(blockVector)
        ) {
            event.isCancelled = true
        }
    }

    fun isTeamIsland(loc: Location, team: Team?): Boolean {
        if (matchWorld == null || loc.world != matchWorld) return true
        // 1. Safely retrieve the region
        val region = activeMap?.teams?.get(team)?.teamRegion ?: return false

        // 2. Convert Location to the Vector type the region expects
        // .toBlockPoint() or .toVector() is usually the standard conversion
        val vector = BukkitAdapter.adapt(loc).toBlockPoint()

        // 3. Perform the check
        return region.contains(vector)
    }

    @EventHandler(priority = EventPriority.LOWEST)
    fun onExplodeInWater(event: EntityExplodeEvent) {
        val team = event.entity.getTeam()
        if (isTeamIsland(event.location, team)) return

        if (event.blockList().isEmpty()) {
            val center = event.location
            val radius = 4 // Adjust to your desired explosion size

            // Populate the list with nearby blocks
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

                    // Anything tougher than resistance 6 is fully protected from a 25% blast
                    resistance > 6.0f -> true
                    else -> random.nextDouble() > 0.20
                }
            }
        }
    }

    // Check with a larger radius to actually find the wall
    private fun isExplosionDampened(loc: Location, radius: Int, playerTeam: Team?): Boolean {
        if (isTeamIsland(loc, playerTeam)) return false

        for (x in -radius..radius) {
            for (y in -radius..radius) {
                for (z in -radius..radius) {
                    val block = loc.clone().add(x.toDouble(), y.toDouble(), z.toDouble()).block

                    // Check for Water or Waterlogged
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

    fun isDefender(player: Player?): Boolean {
        if (player == null) return false
        val tntPlayer = PlayerManager.instance.get(player)
        return tntPlayer?.team == Team.Blue
    }
}
