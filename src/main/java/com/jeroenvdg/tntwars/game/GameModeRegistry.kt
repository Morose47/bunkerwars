package com.jeroenvdg.tntwars.game

import com.jeroenvdg.tntwars.game.gamemodes.CoreDefense.CoreDefense
import com.jeroenvdg.tntwars.game.gamemodes.BunkerWars.BunkerWars
import com.jeroenvdg.tntwars.game.gamemodes.TestRound.TestRound
import com.jeroenvdg.tntwars.game.gamemodes.Siege.Siege
import com.jeroenvdg.tntwars.game.gamemodes.QuadChaos.QuadChaos
import com.jeroenvdg.tntwars.game.gamemodes.Attrition.Attrition
import com.jeroenvdg.tntwars.game.gamemodes.TurfWars.TurfWars
import com.jeroenvdg.tntwars.game.gamemodes.Scavenge.Scavenge
import com.jeroenvdg.tntwars.game.gamemodes.CTF.CTF
import com.jeroenvdg.tntwars.game.gamemodes.ArtilleryDefense.ArtilleryDefense

object GamemodeRegistry {
    private val registry = mutableMapOf<String, () -> Gamemode>()

    init {
        // The key must match whatever string activeMap.getMapData().gamemodeName returns
        register("Core Defense") { CoreDefense() }
        register("Bunker Wars")  { BunkerWars() }
        register("Test Round") { TestRound() }
        register("Siege") { Siege() }
        register("Quad Chaos") { QuadChaos() }
        register("Attrition") { Attrition() }
        register("Turf Wars") { TurfWars() }
        register("Scavenge") { Scavenge() }
        register("Capture the Flag") { CTF() }
        register("Artillery Defense") { ArtilleryDefense() }
    }

    fun register(id: String, factory: () -> Gamemode) {
        registry[id] = factory
    }

    fun create(id: String): Gamemode? {
        return registry[id]?.invoke()
    }

    fun getModes(): List<String> {
        val modes = registry.keys.toMutableList()
        modes.add(0, "TNTWars")
        return modes.sorted()
    }

    fun find(nameOrId: String): Gamemode? {
        val trimmed = nameOrId.trim()
        if (trimmed.equals("TNTWars", ignoreCase = true)) {
            return null // Standard TNTWars has no custom gamemode rules
        }

        val matchedKey = registry.keys.firstOrNull { it.equals(trimmed, ignoreCase = true) }
            ?: return null

        return registry[matchedKey]?.invoke()
    }
}