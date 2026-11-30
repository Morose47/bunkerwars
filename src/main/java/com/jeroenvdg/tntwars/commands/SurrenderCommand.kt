package com.jeroenvdg.tntwars.commands

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.commands.CommandData
import com.jeroenvdg.minigame_utilities.commands.CommandHandler
import com.jeroenvdg.minigame_utilities.commands.CommandError
import com.jeroenvdg.minigame_utilities.commands.builders.SingleCommandBuilder
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.MatchEndReason
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.DefenseGameMode
import com.jeroenvdg.tntwars.game.gamemodes.QuadChaos.QuadChaos
import com.jeroenvdg.tntwars.game.gamemodes.TestRound.TestRound
import com.jeroenvdg.tntwars.managers.PollManager
import com.jeroenvdg.tntwars.player.PlayerManager
import org.bukkit.Bukkit
import org.bukkit.entity.Player

class SurrenderCommand : CommandHandler() {
    init {
        builder(
            SingleCommandBuilder("surrender") {
                validator { _, sender ->
                        if (GameManager.instance.activeGamemode is TestRound || GameManager.instance.activeGamemode is QuadChaos) {
                            throw CommandError("This gamemode does not support team surrender")
                        }

                        val player = PlayerManager.instance.get(sender) ?: throw CommandError("You need to be in game!")
                        if (!player.team.isGameTeam) {
                            throw CommandError("You cannot use these commands as a spectator")
                        }
                    }
                execute(::surrenderVote)
            }
        )
    }

    private fun surrenderVote(data: CommandData, sender: Player) {
        val player = PlayerManager.instance.get(sender) ?: return
        val senderTeam = player.team

        if (GameManager.instance.activeMap.startedTime <= 0) {
            sender.sendMessage(data.format("There is either no game or it already ended"))
            return
        }

        val pollId = "surrender_${senderTeam.name.lowercase()}"

        // If this team's surrender poll is already running, re-open the dialog for the sender
        PollManager.getPoll(pollId)?.let { active ->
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

        val activePlayers = PlayerManager.instance.findUsersInTeam(senderTeam).map { it.bukkitPlayer }

        PollManager.startPoll(
            id = pollId,
            title = "Team Surrender",
            question = "&7Surrender the match for your team?",
            yesDescription = "&aVote to surrender and end the match!",
            noDescription = "&cVote to keep fighting.",
            participants = activePlayers,
            durationSeconds = 15,
            failCooldownSeconds = 60,
            shouldCancelEarly = { GameManager.instance.activeMap.startedTime <= 0 },
            onPass = { yesVotes, noVotes ->
                Bukkit.broadcast(
                    Textial.bc.format(
                        "&aTeam surrender vote PASSED! (&p$yesVotes&r YES / &p$noVotes&r NO)"
                    )
                )

                val teamSurrendering = if (GameManager.instance.activeGamemode is DefenseGameMode) {
                    if (senderTeam == Team.Red) {
                        MatchEndReason.AttackersSurrendered
                    } else {
                        MatchEndReason.DefendersSurrendered
                    }
                } else {
                    when (senderTeam) {
                        Team.Red -> MatchEndReason.RedSurrendered
                        Team.Blue -> MatchEndReason.BlueSurrendered
                        else -> throw IllegalArgumentException("Unknown team")
                    }
                }
                GameManager.instance.endMatch(teamSurrendering)
            },
            onFail = { yesVotes, noVotes ->
                Bukkit.broadcast(
                    Textial.bc.format(
                        "&cTeam surrender vote FAILED. (&a$yesVotes YES &r/ &c$noVotes&r NO)"
                    )
                )
            }
        )
    }
}