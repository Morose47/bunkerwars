package com.jeroenvdg.tntwars.game.mechanics

import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.MapMechanic
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import org.bukkit.Bukkit
import org.bukkit.Sound
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.player.PlayerMoveEvent
import org.bukkit.event.HandlerList
import kotlin.math.max
import kotlin.math.min

class Stadium: MapMechanic {

    override val mapName: String = "Boxing Ring"
    // Normalized bounds based on your coordinates: 72,49,72 to -72,94,72
    private val minX = min(72.0, -72.0)
    private val maxX = max(72.0, -72.0)
    private val minY = min(-64.0, 320.0)
    private val maxY = max(-64.0, 320.0)
    private val minZ = min(72.0, -72.0)
    private val maxZ = max(72.0, -72.0)

    override fun onMatchStart() {
        // Automatically register the event listener when the match begins
        Bukkit.getPluginManager().registerEvents(this, TNTWars.instance)
        println("Stadium Enabled!")
    }

    override fun onMatchEnd() {
        // Cleanly unregister the listener when the match wraps up
       HandlerList.unregisterAll(this)
    }

    @EventHandler
    fun onPlayerMove(event: PlayerMoveEvent) {
        val player = event.player
        val user = TNTWars.instance.playerManager.get(player) ?: return

        // Only restrict the Red Team (Attackers)
        if (user.team != Team.Red) return

        if (user.ignoreTeamBounds) return

        // Optimization: Skip if the player didn't actually cross into a new block
        if (event.from.blockX == event.to.blockX && 
            event.from.blockY == event.to.blockY && 
            event.from.blockZ == event.to.blockZ) return


        val to = event.to

        // Check if destination enters the defender box
        if (to.x in minX..maxX && to.y in minY..maxY && to.z in minZ..maxZ) {
            event.isCancelled = true
            player.teleport(event.from)
        }
    }
}