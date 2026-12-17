package com.jeroenvdg.tntwars.commands

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.commands.CommandData
import com.jeroenvdg.minigame_utilities.commands.CommandError
import com.jeroenvdg.minigame_utilities.commands.CommandHandler
import com.jeroenvdg.minigame_utilities.commands.builders.CommandBuilder
import com.jeroenvdg.tntwars.commands.parameters.userParam
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.MatchEndReason
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.Bastion
import com.jeroenvdg.tntwars.interfaces.BastionUpgradeInterface
import com.jeroenvdg.tntwars.managers.PollManager
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import org.bukkit.Bukkit
import org.bukkit.entity.Player

class BastionCommand : CommandHandler() {
    init {
        builder(
                CommandBuilder("bastion") {
                    validator { _, sender ->
                        if (GameManager.instance.activeGamemode !is Bastion) {
                            throw CommandError("This command can only be used on maps configured for &pBastion&r!")
                        }

                        val player =
                                PlayerManager.instance.get(sender)
                                        ?: throw CommandError("You need to be in game!")
                        if (!player.team.isGameTeam) {
                            throw CommandError("You cannot use these commands as a spectator")
                        }
                    }
                    helpCommand()
                    subCommand("upgrades") { execute(::openUpgradesGUI) }
                }
        )
    }

    private fun openUpgradesGUI(data: CommandData, sender: Player) {
        BastionUpgradeInterface.open(sender)
    }
}
