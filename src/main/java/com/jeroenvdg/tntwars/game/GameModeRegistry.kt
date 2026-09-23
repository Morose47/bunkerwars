package com.jeroenvdg.tntwars.game

import com.jeroenvdg.tntwars.game.gamemodes.CoreDefense.CoreDefense
import com.jeroenvdg.tntwars.game.gamemodes.BunkerWars.BunkerWars

object GamemodeRegistry {
    private val registry = mutableMapOf<String, () -> Gamemode>()

    init {
        // The key must match whatever string activeMap.getMapData().gamemodeName returns
        register("Core Defense") { CoreDefense() }
        register("Bunker Wars")  { BunkerWars() }
    }

    fun register(id: String, factory: () -> Gamemode) {
        registry[id] = factory
    }

    fun create(id: String): Gamemode? {
        return registry[id]?.invoke()
    }
}