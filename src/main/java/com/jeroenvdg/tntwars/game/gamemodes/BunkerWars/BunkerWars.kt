package com.jeroenvdg.tntwars.game.gamemodes.BunkerWars

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.game.gamemodes.DefenseGameMode
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import org.bukkit.Bukkit
import org.bukkit.World
import org.bukkit.event.EventHandler

class BunkerWars : DefenseGameMode() {
    companion object {
        var instance: BunkerWars? = null
            private set
    }

    override val id = "Bunker Wars"
    override val displayName = "§c§lBunker Wars"

    override val isActive: Boolean
        get() = instance == this

    private fun broadcastMatchRules() {
        val lines =
                arrayOf(
                        "&b&m===================================================",
                        "                  &c&l✦ BUNKER WARS OBJECTIVES ✦",
                        "",
                        " &f&l 🏴 TEAM OBJECTIVES",
                        " &7 - &c&lAttackers &7have to eliminate all the &9&lDefenders &7to win",
                        " &7 - &9&lDefenders &7have to survive 30 minutes to win",
                        "",
                        " &6&l GLOW PERIODS",
                        " &7 - Every &e2 minutes &9&lDefenders &7glow for 45 seconds, exposing their location through walls across the map",
                        "",
                        " &e&l ✍️ BLOCK CHANGES",
                        " &7 - &eSponges &7have double the absorption radius, can unwaterlog blocks, and remove bubble columns",
                        "",
                        " &b&l ✍️ ITEM CHANGES",
                        " &7 - &9&lDefenders &7have access to TNT dispensers so they can shoot down incoming flying machines",
                        " &7 - Despite having them, &c&lthey cannot shoot across the wall",
                        " &7 - &9&lDefenders &cdo not have access to TNT, TNT Minecarts, TNT Minecart Dispensers &7to make missiles",
                        "&b&m==================================================="
                )

        for (line in lines) {
            Bukkit.broadcast(Textial.bc.format(line))
        }
    }

    override fun onStart(map: TNTWarsMap, world: World) {
        println("Bunker Wars initiated! on ${map.worldName}")
        if (instance != null && instance != this) {
            instance?.onEnd()
        }

        instance = this
        super.onStart(map, world)

        broadcastMatchRules()
    }

    override fun onEnd() {
        super.onEnd()

        // Only clear the global companion pointer if WE are the ones holding it
        if (instance == this) {
            instance = null
        }
    }
}
