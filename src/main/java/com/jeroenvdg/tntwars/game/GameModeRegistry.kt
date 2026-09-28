package com.jeroenvdg.tntwars.game

import com.jeroenvdg.tntwars.game.gamemodes.CoreDefense.CoreDefense
import com.jeroenvdg.tntwars.game.gamemodes.BunkerWars.BunkerWars
import com.jeroenvdg.tntwars.game.gamemodes.TestRound.TestRound
import com.jeroenvdg.tntwars.game.gamemodes.Siege.Siege
import com.jeroenvdg.tntwars.game.gamemodes.QuadWars.QuadWars


object GamemodeRegistry {
    private val registry = mutableMapOf<String, () -> Gamemode>()

    init {
        // The key must match whatever string activeMap.getMapData().gamemodeName returns
        register("Core Defense") { CoreDefense() }
        register("Bunker Wars")  { BunkerWars() }
        register("Test Round") { TestRound() }
        register("Siege") { Siege() }
        register("Quad Wars") { QuadWars() }
    }

    fun register(id: String, factory: () -> Gamemode) {
        registry[id] = factory
    }

    fun create(id: String): Gamemode? {
        return registry[id]?.invoke()
    }
}