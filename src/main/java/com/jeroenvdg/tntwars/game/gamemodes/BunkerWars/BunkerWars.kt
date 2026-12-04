package com.jeroenvdg.tntwars.game.gamemodes.BunkerWars

import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GamemodeRuleEntry
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.DefenseGameMode
import com.jeroenvdg.tntwars.managers.mapManager.BWMapData
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.jeroenvdg.tntwars.player.PlayerManager
import org.bukkit.Bukkit
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.event.HandlerList

class BunkerWars : DefenseGameMode() {
    companion object {
        var instance: BunkerWars? = null
            private set
    }

    override val id = "Bunker Wars"
    override val displayName = "§c§lBunker Wars"

    override val isActive: Boolean
        get() = instance == this

    private var fatigueTaskId: Int? = null

    override val rules: List<GamemodeRuleEntry> =
            listOf(
                    GamemodeRuleEntry(
                            header = "&f&lTeam Objectives",
                            description =
                                    "&c&lAttackers &7have to eliminate all the &9&lDefenders &7to win\n&9&lDefenders &7have to survive 30 minutes to win"
                    ),
                    GamemodeRuleEntry(
                            header = "&6&lGlow Periods",
                            description =
                                    "Every &e2 minutes &9&lDefenders &7glow for 45 seconds, exposing their location through walls across the map"
                    ),
                    GamemodeRuleEntry(
                            header = "&e&lBlock Changes",
                            description =
                                    "&eSponges &7have double the absorption radius, can unwaterlog blocks, and remove bubble columns"
                    ),
                    GamemodeRuleEntry(
                            header = "&b&lItem Changes",
                            description =
                                    "&9&lDefenders &7have access to TNT dispensers so they can shoot down incoming flying machines\nDespite having them, &c&lthey cannot shoot across the wall\n&9&lDefenders &cdo not have access to TNT, TNT Minecarts, TNT Minecart Dispensers &7to make missiles"
                    )
            )

    override fun getMatchTime(): Int {
        val playerCount = Team.Blue.usersInTeam().size + Team.Red.usersInTeam().size

        return when {
            playerCount <= 6 -> 15 * 60
            playerCount <= 10 -> 20 * 60
            else -> 30 * 60
        }
    }

    private fun startFatigueTask() {
        stopFatigueTask()
        fatigueTaskId =
                Bukkit.getScheduler()
                        .runTaskTimer(
                                TNTWars.instance,
                                Runnable {
                                    if (!isActive) return@Runnable
                                    Team.Blue.usersInTeam().forEach { defender ->
                                        undergroundPenalty(defender.bukkitPlayer)
                                    }
                                },
                                20L,
                                20L
                        )
                        .taskId
    }

    private fun stopFatigueTask() {
        fatigueTaskId?.let { Bukkit.getScheduler().cancelTask(it) }
        fatigueTaskId = null
    }

    override fun onStart(map: TNTWarsMap, world: World) {
        if (instance != null && instance != this) {
            instance?.onEnd()
        }

        instance = this
        super.onStart(map, world)
        Bukkit.getPluginManager().registerEvents(this, TNTWars.instance)
        startFatigueTask()
        
        val activePlayers = Team.Blue.usersInTeam() + Team.Red.usersInTeam()

        activePlayers.forEach { user ->
            graceSpeed(user.bukkitPlayer)
        }
    }

    override fun onGracePeriodEnd() {
        val activePlayers = Team.Blue.usersInTeam() + Team.Red.usersInTeam()
        activePlayers.forEach { user ->
            user.bukkitPlayer.removePotionEffect(org.bukkit.potion.PotionEffectType.SPEED)
        }
        
        stopFatigueTask()
        super.onGracePeriodEnd()
    }

    override fun onEnd() {
        stopFatigueTask()
        super.onEnd()

        // Only clear the global companion pointer if WE are the ones holding it
        if (instance == this) {
            instance = null
        }

        HandlerList.unregisterAll(this)
    }

    override fun onTick() {
        super.onTick()
        Team.Blue.usersInTeam().forEach { defender -> undergroundPenalty(defender.bukkitPlayer) }
    }

    fun undergroundPenalty(player: Player) {
        val user = PlayerManager.instance.get(player)
        val bwData = activeMap?.modeData<BWMapData>()

        if (user?.team != Team.Blue) return

        if (player.location.y <= (bwData?.mapSurface!!.minus(3))) {
            player.addPotionEffect(
                    org.bukkit.potion.PotionEffect(
                            org.bukkit.potion.PotionEffectType.MINING_FATIGUE,
                            5 * 20,
                            2,
                            false,
                            false
                    )
            )
        }
    }

    fun graceSpeed(player: Player) {
        player.removePotionEffect(org.bukkit.potion.PotionEffectType.SPEED)
        player.addPotionEffect(
                    org.bukkit.potion.PotionEffect(
                            org.bukkit.potion.PotionEffectType.SPEED,
                            activeMap!!.gracePeriodTicks,
                            0,
                            false,
                            false
                    )
            )
    }
}