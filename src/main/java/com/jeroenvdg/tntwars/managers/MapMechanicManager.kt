package com.jeroenvdg.tntwars.managers

import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.MapMechanic
import com.jeroenvdg.tntwars.player.PlayerManager
import org.bukkit.Bukkit
import org.bukkit.event.HandlerList
import org.bukkit.scheduler.BukkitRunnable

class MapMechanicManager(private val plugin: TNTWars) {

    private val allMechanics = ArrayList<MapMechanic>()
    private val activeMechanics = ArrayList<MapMechanic>()
    private var tickTask: BukkitRunnable? = null

    init {
        startMasterTicker()
    }

    fun registerMechanic(mechanic: MapMechanic) {
        allMechanics.add(mechanic)
    }

    // Call this inside your GameManager right after the new map is loaded/assigned
    fun handleMatchStart(mapName: String) {
        // 1. Cleanup anything lingering
        handleMatchEnd()

        // 2. Filter out and activate mechanics for this specific map
        activeMechanics.addAll(allMechanics.filter { it.mapName.equals(mapName, ignoreCase = true) })

        // 3. Register Bukkit events dynamically ONLY for active mechanics
        for (mechanic in activeMechanics) {
            mechanic.onMatchStart()
            Bukkit.getPluginManager().registerEvents(mechanic, plugin)
        }
    }

    // Call this inside your GameManager when a match finishes or the server changes states
    fun handleMatchEnd() {
        for (mechanic in activeMechanics) {
            mechanic.onMatchEnd()
            HandlerList.unregisterAll(mechanic) // Pulls them out of Bukkit's event execution pathways
        }
        activeMechanics.clear()
    }

    private fun startMasterTicker() {
        tickTask = object : BukkitRunnable() {
            override fun run() {
                val gameManager = GameManager.instance
                if (!gameManager.isActive || activeMechanics.isEmpty()) return

                // Run a single master player loop across all active mechanics
                for (player in Bukkit.getOnlinePlayers()) {
                    val user = PlayerManager.instance.get(player) ?: continue
                    
                    for (mechanic in activeMechanics) {
                        mechanic.onPlayerTick(player, user)
                    }
                }
            }
        }
        tickTask?.runTaskTimer(plugin, 0L, 1L)
    }
}