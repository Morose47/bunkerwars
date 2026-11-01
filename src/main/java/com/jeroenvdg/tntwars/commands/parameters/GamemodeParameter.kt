package com.jeroenvdg.tntwars.commands.parameters

import com.jeroenvdg.minigame_utilities.commands.CommandData
import com.jeroenvdg.minigame_utilities.commands.builders.SingleCommandBuilder
import com.jeroenvdg.minigame_utilities.commands.builders.params.CommandParameter
import com.jeroenvdg.tntwars.game.GamemodeRegistry
import org.bukkit.entity.Player

class GamemodeParameter(
        name: String,
        required: Boolean,
) : CommandParameter(name, required) {

    private val availableModes: List<String>
        get() = GamemodeRegistry.getModes()

    override fun execute(data: CommandData, sender: Player) {
        // Collect all remaining words to reconstruct multi-word names ("Bunker Wars")
        val words = mutableListOf<String>()
        while (data.consumer.hasNext()) {
            val word = nextWord(data) ?: break
            words.add(word)
        }

        if (words.isEmpty()) {
            if (required) throw error("Missing required parameter: $name")
            return
        }

        val fullInput = words.joinToString(" ")
        val lowerInput = fullInput.lowercase()

        // Match case-insensitively against registered gamemode names
        val gamemode = availableModes.firstOrNull { it.lowercase() == lowerInput }
                ?: throw error("&p$fullInput &rIs not a valid gamemode")

        data.setParam("Gamemode", gamemode)
    }

    override fun tabComplete(data: CommandData, sender: Player): List<String>? {
        // Collect all consumed words up to the cursor point
        val words = mutableListOf<String>()
        while (data.consumer.hasNext()) {
            val word = data.consumer.consumeWord()
            if (word.isNotEmpty()) words.add(word)
        }

        val typedSoFar = words.joinToString(" ").lowercase()

        // Filter all matching gamemodes
        val matches = availableModes.filter { it.lowercase().startsWith(typedSoFar) }
        if (matches.isEmpty()) return emptyList()

        // If the user has already typed a space (e.g., "Bunker "), 
        // Bukkit expects completion tokens relative to the current cursor position word.
        val wordOffset = if (words.isEmpty()) 0 else words.size - 1
        return matches.map { mode ->
            val modeWords = mode.split(" ")
            if (modeWords.size > wordOffset) {
                modeWords.subList(wordOffset, modeWords.size).joinToString(" ")
            } else {
                mode
            }
        }
    }
}

fun SingleCommandBuilder.gamemodeParam(
        name: String,
        required: Boolean,
) {
    add(GamemodeParameter(name, required))
}