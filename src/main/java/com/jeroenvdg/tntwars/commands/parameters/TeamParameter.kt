package com.jeroenvdg.tntwars.commands.parameters

import com.jeroenvdg.minigame_utilities.commands.CommandData
import com.jeroenvdg.minigame_utilities.commands.builders.SingleCommandBuilder
import com.jeroenvdg.minigame_utilities.commands.builders.params.CommandParameter
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.QuadChaos.QuadChaos
import org.bukkit.entity.Player

class TeamParameter(
        name: String,
        required: Boolean,
        private val includeSpectatorTeam: Boolean = true
) : CommandParameter(name, required) {

    // Evaluated dynamically on every command execution or tab-complete
    private val availableTeams: Map<String, Team>
        get() {
            val teams = mutableMapOf("red" to Team.Red, "blue" to Team.Blue)

            if (GameManager.instance.activeGamemode is QuadChaos) {
                teams["green"] = Team.Green
                teams["yellow"] = Team.Yellow
            }

            if (includeSpectatorTeam) {
                teams["spectator"] = Team.Spectator
            }

            return teams
        }

    override fun execute(data: CommandData, sender: Player) {
        val s = (nextWord(data) ?: return).lowercase()
        val team = availableTeams[s] ?: throw error("&p$s &rIs not a valid team")

        data.setParam("Team", team)
    }

    override fun tabComplete(data: CommandData, sender: Player): List<String>? {
        val s = data.consumer.consumeWord().lowercase()
        if (data.consumer.hasNext()) return null

        return availableTeams.keys.filter { it.lowercase().startsWith(s) }
    }
}

fun SingleCommandBuilder.teamParam(
        name: String,
        required: Boolean,
        includeSpectatorTeam: Boolean = true
) {
    add(TeamParameter(name, required, includeSpectatorTeam))
}
