package com.jeroenvdg.tntwars.game.mechanics

import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.MapMechanic
import org.bukkit.Bukkit
import org.bukkit.block.BlockFace
import org.bukkit.event.EventHandler
import org.bukkit.event.HandlerList
import org.bukkit.event.block.BlockPistonExtendEvent
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getTeam
import com.jeroenvdg.tntwars.game.Team

class Piston : MapMechanic {

    override val mapName: String = "The Undercroft"

    override fun onMatchStart() {
        Bukkit.getPluginManager().registerEvents(this, TNTWars.instance)
        println("This is active yo")
    }

    override fun onMatchEnd() {
        HandlerList.unregisterAll(this)
    }

    @EventHandler
    fun onPistonPush(event: BlockPistonExtendEvent) {
        // Only enforce rule when piston pushes East (+X direction)
        if (event.block.getTeam() != Team.Blue) return
        if (event.direction != BlockFace.EAST) return

        val limitX = -10

        // 1. Prevent the piston head itself from extending past x: -8
        if (event.block.x >= limitX) {
            event.isCancelled = true
            return
        }

        // 2. Prevent any pushed block from ending up past x: -8 (i.e. currently at >= -8)
        val pushesPastLimit = event.blocks.any { block -> block.x >= limitX }

        if (pushesPastLimit) {
            event.isCancelled = true
        }
    }
}