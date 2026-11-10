package com.jeroenvdg.tntwars.commands

import com.jeroenvdg.minigame_utilities.commands.CommandData
import com.jeroenvdg.minigame_utilities.commands.CommandHandler
import com.jeroenvdg.minigame_utilities.commands.builders.SingleCommandBuilder
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.MatchEndReason
import com.jeroenvdg.tntwars.interfaces.TeamSurrender
import com.jeroenvdg.tntwars.interfaces.TSSkipOption
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.TNTWars
import java.util.HashMap
import org.bukkit.entity.Player
import org.bukkit.Bukkit
import com.jeroenvdg.tntwars.game.gamemodes.DefenseGameMode
import com.jeroenvdg.tntwars.game.gamemodes.TestRound.TestRound
import com.jeroenvdg.tntwars.game.gamemodes.QuadChaos.QuadChaos


class SurrenderCommand : CommandHandler() {
    private var isVoting = false
    private var cooldownEndTime: Long = 0L
    init {
        builder(
                SingleCommandBuilder("surrender") {
                    execute(::surrenderVote)
                }
        )
    }

    private fun surrenderVote(data: CommandData, sender: Player) {
        val player = PlayerManager.instance.get(sender)
        if (GameManager.instance.activeGamemode is TestRound || GameManager.instance.activeGamemode is QuadChaos) {
            sender.sendMessage(
                    data.format(
                            "This gamemode does not support team surrender"
                    )
            )
            return
        }
        
        if (player?.team == Team.Spectator || player?.team == Team.Queue || player?.team == null) {
            sender.sendMessage(
                    data.format(
                            "You are not in game to call a vote"
                    )
            )
            return
        }

        if (GameManager.instance.activeMap.startedTime <= 0) {
            sender.sendMessage(
                    data.format(
                            "There is either no game or it already ended"
                    )
            )
            return
        }


        if (isVoting) {
            TeamSurrender.open(sender)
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
        TeamSurrender.instance.votes.clear()

        val activePlayers = PlayerManager.instance.findUsersInTeam(player.team)
        activePlayers.forEach { user -> TeamSurrender.open(user.bukkitPlayer) }

        Bukkit.getScheduler().runTaskLater(TNTWars.instance, Runnable {

            // Make sure grace period didn't naturally end during the vote
            if (GameManager.instance.activeMap.startedTime <= 0) {
                isVoting = false
                TeamSurrender.instance.votes.clear()
                return@Runnable
            }

            // Tally weighted votes from TeamSurrender
            val skipVotes = TeamSurrender.instance.votes.values

            val yesVotes = skipVotes
                .filter { it.option == TSSkipOption.YES }
                .sumOf { it.amount }

            val noVotes = skipVotes
                .filter { it.option == TSSkipOption.NO }
                .sumOf { it.amount }

            // Vote passes if YES votes strictly outnumber NO votes and there is at least 1 YES vote
            val passed = yesVotes > noVotes && yesVotes > 0

            if (passed) {
                Bukkit.broadcast(
                    Textial.bc.format("&aTeam surrender vote PASSED! (&p$yesVotes&r YES / &p$noVotes&r NO)")
                )
    
                val teamSurrendering = if (GameManager.instance.activeGamemode is DefenseGameMode) { // Or whatever checks for your defense mode
                    // Map Red/Blue to Attackers/Defenders for defense modes
                    if (player.team == Team.Red) {
                        MatchEndReason.AttackersSurrendered
                    } else {
                        MatchEndReason.DefendersSurrendered
                    }
                } else {
                    // Standard Red/Blue mapping for normal modes
                    when (player.team) {
                        Team.Red -> MatchEndReason.RedSurrendered
                        Team.Blue -> MatchEndReason.BlueSurrendered
                        else -> throw IllegalArgumentException("Unknown team")
                    }
                }
                GameManager.instance.endMatch(teamSurrendering)
            } else {
                Bukkit.broadcast(
                    Textial.bc.format("&cTeam surrender vote FAILED. (&a$yesVotes YES &r/ &c$noVotes&r NO)")
                )
                // Set 60-second cooldown
                cooldownEndTime = System.currentTimeMillis() + (60 * 1000)
            }

            isVoting = false
            TeamSurrender.instance.votes.clear()
        }, 15 * 20L) // Delay: 15 seconds (300 ticks)
    }
}
