package com.jeroenvdg.tntwars.commands

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.commands.CommandData
import com.jeroenvdg.minigame_utilities.commands.CommandHandler
import com.jeroenvdg.minigame_utilities.commands.builders.SingleCommandBuilder
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.DefenseGameMode
import com.jeroenvdg.tntwars.managers.PollManager
import com.jeroenvdg.tntwars.player.PlayerManager
import org.bukkit.Bukkit
import org.bukkit.entity.Player

class OvertimeCommand : CommandHandler() {
    init {
        builder(
            SingleCommandBuilder("overtime") {
                execute(::overtimeVote)
            }
        )
    }

    private fun overtimeVote(data: CommandData, sender: Player) {
        val player = PlayerManager.instance.get(sender)
        if (player?.team == Team.Spectator || player?.team == Team.Queue || player?.team == null) {
            sender.sendMessage(data.format("You are not in game to call a vote"))
            return
        }
        
        if (GameManager.instance.hasOvertime) {
            sender.sendMessage(data.format("The match already called for overtime"))
            return
        }

        if (GameManager.instance.getTimeLeft() <= 0) {
            sender.sendMessage(data.format("There is either no game or it already ended"))
            return
        }

        if (GameManager.instance.getTimeLeft() > 300) {
            sender.sendMessage(
                data.format("You can only call for overtime if there is at least 5 minutes of match time left!")
            )
            return
        }

        // If this poll is already running, re-open the dialog for the sender
        PollManager.getPoll("overtime")?.let { active ->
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
            PlayerManager.instance.findUsersInTeam(Team.Blue) +
            PlayerManager.instance.findUsersInTeam(Team.Red)
        ).map { it.bukkitPlayer }

        PollManager.startPoll(
            id = "overtime",
            title = "Match Overtime",
            question = "&7Extend the match into &eovertime&7?",
            yesDescription = "&aVote to enter overtime!",
            noDescription = "&cVote to end the match normally.",
            participants = activePlayers,
            durationSeconds = 15,
            failCooldownSeconds = 60,
            weightProvider = { voter ->
                val voterUser = PlayerManager.instance.get(voter)
                val isDefender = GameManager.instance.activeGamemode is DefenseGameMode &&
                    voterUser?.team == Team.Blue

                if (isDefender) {
                    maxOf(2, PollManager.getVoteWeight(voter))
                } else {
                    PollManager.getVoteWeight(voter)
                }
            },
            shouldCancelEarly = { GameManager.instance.getTimeLeft() <= 0 },
            onPass = { yesVotes, noVotes ->
                Bukkit.broadcast(
                    Textial.bc.format(
                        "&aMatch overtime vote PASSED! (&p$yesVotes&r YES / &p$noVotes&r NO)"
                    )
                )
                GameManager.instance.overtime()
            },
            onFail = { yesVotes, noVotes ->
                Bukkit.broadcast(
                    Textial.bc.format(
                        "&cMatch overtime vote FAILED. (&a$yesVotes YES &r/ &c$noVotes&r NO)"
                    )
                )
            }
        )
    }
}