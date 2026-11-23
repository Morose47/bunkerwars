package com.jeroenvdg.tntwars.commands

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.commands.CommandData
import com.jeroenvdg.minigame_utilities.commands.CommandHandler
import com.jeroenvdg.minigame_utilities.commands.builders.CommandBuilder
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.managers.PollManager
import com.jeroenvdg.tntwars.player.PlayerManager
import org.bukkit.Bukkit
import org.bukkit.entity.Player

class SkipCommand : CommandHandler() {
    init {
        builder(
            CommandBuilder("skip") {
                helpCommand()
                subCommand("gracePeriod") { execute(::skipGracePeriodVote) }
            }
        )
    }

    private fun skipGracePeriodVote(data: CommandData, sender: Player) {
        val player = PlayerManager.instance.get(sender)
        if (player?.team == Team.Spectator || player?.team == Team.Queue || player?.team == null) {
            sender.sendMessage(data.format("You are not in game to call a vote"))
            return
        }

        if (GameManager.instance.activeMap.gracePeriodTicks <= 0) {
            sender.sendMessage(
                data.format("The game either had no grace period, or grace period has already passed")
            )
            return
        }

        // If this poll is already running, re-open the dialog for the sender
        PollManager.getPoll("skip_grace_period")?.let { active ->
            active.openFor(sender)
            return
        }

        if (PollManager.isVoting) {
            sender.sendMessage(data.format("Another vote is already in progress!"))
            return
        }

        val remainingCooldown = PollManager.remainingCooldownSeconds()
        if (remainingCooldown > 0) {
            sender.sendMessage(
                data.format("You must wait &p${remainingCooldown}&r seconds before starting another vote.")
            )
            return
        }

        val activePlayers = (
            PlayerManager.instance.findUsersInTeam(Team.Red) +
            PlayerManager.instance.findUsersInTeam(Team.Blue)
        ).map { it.bukkitPlayer }

        PollManager.startPoll(
            id = "skip_grace_period",
            title = "Skip Grace Period",
            question = "&7Skip the grace period and start the match in &a5 seconds&7?",
            yesDescription = "&aSkip the grace period to start the match in 5s!",
            noDescription = "&cDon't skip the grace period, start the match normally!",
            participants = activePlayers,
            durationSeconds = 15,
            failCooldownSeconds = 60,
            shouldCancelEarly = { GameManager.instance.activeMap.gracePeriodTicks <= 0 },
            onPass = { yesVotes, noVotes ->
                Bukkit.broadcast(
                    Textial.bc.format(
                        "&aGrace period skip vote PASSED! (&p$yesVotes&r YES / &p$noVotes&r NO)"
                    )
                )
                GameManager.instance.activeMap.gracePeriodTicks = 100
            },
            onFail = { yesVotes, noVotes ->
                Bukkit.broadcast(
                    Textial.bc.format(
                        "&cGrace period skip vote FAILED. (&a$yesVotes&r YES &r/ &c$noVotes NO) &r"
                    )
                )
            }
        )
    }
}