package com.jeroenvdg.tntwars.commands

import com.jeroenvdg.minigame_utilities.commands.CommandData
import com.jeroenvdg.minigame_utilities.commands.CommandHandler
import com.jeroenvdg.minigame_utilities.commands.builders.SingleCommandBuilder
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.GamemodeRegistry
import com.jeroenvdg.tntwars.interfaces.RulesDialog
import org.bukkit.entity.Player
import com.jeroenvdg.tntwars.commands.parameters.gamemodeParam


class RulesCommand : CommandHandler() {

    init {
        builder(SingleCommandBuilder("rules") {
            gamemodeParam("Gamemode", false)
            execute(::openRules)
        })
    }

    private fun openRules(data: CommandData, player: Player) {
        val rawParam = data.getParam<Any?>("Gamemode")
        val requestedMode = rawParam as? String
        val activeGamemode = GameManager.instance.activeGamemode

        if (requestedMode != null) {
            if (requestedMode.equals("TNTWars", ignoreCase = true)) {
                RulesDialog.open(
                    player = player,
                    activeGamemode = activeGamemode,
                    targetGamemode = null,
                    includeGamemodeRules = false
                )
                return
            }

            val targetGamemode = GamemodeRegistry.find(requestedMode)
            if (targetGamemode == null) {
                player.sendMessage(data.format("&cUnknown gamemode &p$requestedMode&c!"))
                return
            }

            RulesDialog.open(
                player = player,
                activeGamemode = activeGamemode,
                targetGamemode = targetGamemode,
                includeGamemodeRules = true
            )
            return
        }

        RulesDialog.open(
            player = player,
            activeGamemode = activeGamemode,
            targetGamemode = activeGamemode,
            includeGamemodeRules = true
        )
    }
}