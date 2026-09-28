package com.jeroenvdg.tntwars.game.gamemodes.QuadWars

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Gamemode
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.jeroenvdg.tntwars.player.PlayerManager

import org.bukkit.Bukkit
import org.bukkit.World

class QuadWars : Gamemode {
    companion object {
        var instance: QuadWars? = null
            private set
    }

    override val id = "Quad Wars"
    override val displayName = "§8Quad Wars"
    override val isActive: Boolean
        get() = instance == this

    var activeMap: TNTWarsMap? = null
    var matchWorld: World? = null

    var isFirstTick = true

    override fun onStart(map: TNTWarsMap, world: World) {
        if (instance != null && instance != this) {
            instance?.onEnd()
        }

        instance = this

        this.activeMap = map
        this.matchWorld = world
    }

    override fun onEnd() {
        matchWorld = null
        activeMap = null
        if (instance == this) {
            instance = null
        }
    }
}
