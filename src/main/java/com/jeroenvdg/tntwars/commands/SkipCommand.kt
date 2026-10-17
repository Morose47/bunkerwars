package com.jeroenvdg.tntwars.commands

import com.jeroenvdg.minigame_utilities.commands.CommandData
import com.jeroenvdg.minigame_utilities.commands.CommandHandler
import com.jeroenvdg.minigame_utilities.commands.builders.CommandBuilder
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.interfaces.SkipGracePeriod
import com.jeroenvdg.tntwars.interfaces.GracePeriodSkipOption
import com.jeroenvdg.tntwars.interfaces.SkipMap
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.TNTWars
import java.util.HashMap
import org.bukkit.entity.Player
import org.bukkit.Bukkit


class SkipCommand : CommandHandler() {
    private var isVoting = false
    private var cooldownEndTime: Long = 0L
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
            sender.sendMessage(
                    data.format(
                            "You are not in game to call a vote"
                    )
            )
            return
        }

        if (GameManager.instance.activeMap.gracePeriodTicks <= 0) {
            sender.sendMessage(
                    data.format(
                            "The game either had no grace period, or grace period has already passed"
                    )
            )
            return
        }

        if (isVoting) {
            SkipGracePeriod.open(sender)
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
        SkipGracePeriod.instance.votes.clear()

        val activePlayers =
                PlayerManager.instance.findUsersInTeam(Team.Red) +
                        PlayerManager.instance.findUsersInTeam(Team.Blue)
        activePlayers.forEach { user -> SkipGracePeriod.open(user.bukkitPlayer) }

        Bukkit.getScheduler().runTaskLater(TNTWars.instance, Runnable {

            // Make sure grace period didn't naturally end during the vote
            if (GameManager.instance.activeMap.gracePeriodTicks <= 0) {
                isVoting = false
                SkipGracePeriod.instance.votes.clear()
                return@Runnable
            }

            // Tally weighted votes from SkipGracePeriod
            val skipVotes = SkipGracePeriod.instance.votes.values

            val yesVotes = skipVotes
                .filter { it.option == GracePeriodSkipOption.YES }
                .sumOf { it.amount }

            val noVotes = skipVotes
                .filter { it.option == GracePeriodSkipOption.NO }
                .sumOf { it.amount }

            // Vote passes if YES votes strictly outnumber NO votes and there is at least 1 YES vote
            val passed = yesVotes > noVotes && yesVotes > 0

            if (passed) {
                Bukkit.broadcast(
                    Textial.bc.format("&aGrace period skip vote PASSED! (&p$yesVotes&r YES / &p$noVotes&r NO)")
                )
                // Skip remaining grace period
                GameManager.instance.activeMap.gracePeriodTicks = 100
            } else {
                Bukkit.broadcast(
                    Textial.bc.format("&cGrace period skip vote FAILED. (&p$yesVotes&r YES / &p$noVotes&r NO)")
                )
                // Set 60-second cooldown
                cooldownEndTime = System.currentTimeMillis() + (60 * 1000)
            }

            isVoting = false
            SkipGracePeriod.instance.votes.clear()
        }, 15 * 20L) // Delay: 15 seconds (300 ticks)
    }
}
