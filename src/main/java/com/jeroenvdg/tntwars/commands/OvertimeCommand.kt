package com.jeroenvdg.tntwars.commands

import com.jeroenvdg.minigame_utilities.commands.CommandData
import com.jeroenvdg.minigame_utilities.commands.CommandHandler
import com.jeroenvdg.minigame_utilities.commands.builders.SingleCommandBuilder
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.MatchEndReason
import com.jeroenvdg.tntwars.interfaces.Overtime
import com.jeroenvdg.tntwars.interfaces.OvertimeOption
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.TNTWars
import java.util.HashMap
import org.bukkit.entity.Player
import org.bukkit.Bukkit
import com.jeroenvdg.tntwars.game.gamemodes.DefenseGameMode


class OvertimeCommand : CommandHandler() {
    private var isVoting = false
    private var cooldownEndTime: Long = 0L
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
            sender.sendMessage(
                    data.format(
                            "You are not in game to call a vote"
                    )
            )
            return
        }

        if (GameManager.instance.getTimeLeft() <= 0) {
            sender.sendMessage(
                    data.format(
                            "There is either no game or it already ended"
                    )
            )
            return
        }

        if (GameManager.instance.getTimeLeft() > 300) {
            sender.sendMessage(
                    data.format(
                            "You can only call for overtime if there is at least 5 minutes of match time left!"
                    )
            )
            return
        }

        if (isVoting) {
            Overtime.open(sender)
            return
        }

        val remainingCooldown = (cooldownEndTime - System.currentTimeMillis()) / 1000
        if (remainingCooldown > 0) {
            sender.sendMessage(
                    data.format(
                            "You must wait &p${remainingCooldown}&r seconds before starting another vote."
                    )
            )
            return
        }

        isVoting = true
        Overtime.instance.votes.clear()

        val activePlayers = PlayerManager.instance.findUsersInTeam(Team.Blue) + PlayerManager.instance.findUsersInTeam(Team.Red)
        activePlayers.forEach { user -> Overtime.open(user.bukkitPlayer) }

        Bukkit.getScheduler().runTaskLater(TNTWars.instance, Runnable {

            // Make sure grace period didn't naturally end during the vote
            if (GameManager.instance.getTimeLeft() <= 0) {
                isVoting = false
                Overtime.instance.votes.clear()
                return@Runnable
            }

            // Tally weighted votes from Overtime
            val skipVotes = Overtime.instance.votes.values

            val yesVotes = skipVotes
                .filter { it.option == OvertimeOption.YES }
                .sumOf { it.amount }

            val noVotes = skipVotes
                .filter { it.option == OvertimeOption.NO }
                .sumOf { it.amount }

            // Vote passes if YES votes strictly outnumber NO votes and there is at least 1 YES vote
            val passed = yesVotes > noVotes && yesVotes > 0

            if (passed) {
                Bukkit.broadcast(
                    Textial.bc.format("&aMatch overtime vote PASSED! (&p$yesVotes&r YES / &p$noVotes&r NO)")
                )
    
                GameManager.instance.overtime()
            } else {
                Bukkit.broadcast(
                    Textial.bc.format("&cMatch overtime vote FAILED. (&a$yesVotes YES &r/ &c$noVotes&r NO)")
                )
                // Set 60-second cooldown
                cooldownEndTime = System.currentTimeMillis() + (60 * 1000)
            }

            isVoting = false
            Overtime.instance.votes.clear()
        }, 15 * 20L) // Delay: 15 seconds (300 ticks)
    }
}
