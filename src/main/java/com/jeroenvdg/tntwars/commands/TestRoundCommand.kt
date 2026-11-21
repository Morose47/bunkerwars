package com.jeroenvdg.tntwars.commands

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.commands.CommandData
import com.jeroenvdg.minigame_utilities.commands.CommandError
import com.jeroenvdg.minigame_utilities.commands.CommandHandler
import com.jeroenvdg.minigame_utilities.commands.builders.CommandBuilder
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.MatchEndReason
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.TestRound.TestRound
import com.jeroenvdg.tntwars.interfaces.ETRSkipOption
import com.jeroenvdg.tntwars.interfaces.EndTestRound
import com.jeroenvdg.tntwars.interfaces.RTSkipOption
import com.jeroenvdg.tntwars.interfaces.RWSkipOption
import com.jeroenvdg.tntwars.interfaces.RegenTargets
import com.jeroenvdg.tntwars.interfaces.RegenWall
import com.jeroenvdg.tntwars.player.PlayerManager
import org.bukkit.Bukkit
import org.bukkit.entity.Player

class TestRoundCommand : CommandHandler() {
    private var isVoting = false
    private var cooldownEndTime: Long = 0L
    init {
        builder(
                CommandBuilder("testround") {
                    validator { _, _ ->
                        if (GameManager.instance.activeGamemode !is TestRound
                        ) { // or TestRound.instance == null
                            throw CommandError("This command can only be used in a test round!")
                        }
                    }
                    helpCommand()
                    subCommand("regenTargets") { execute(::regenTargets) }
                    subCommand("regenWall") { execute(::regenWall) }
                    subCommand("endGame") { execute(::endGame) }
                    subCommand("selfTimer") { execute(::startTimer) }
                }
        )
    }

    private fun regenTargets(data: CommandData, sender: Player) {
        val player = PlayerManager.instance.get(sender)
        if (player?.team == Team.Spectator || player?.team == Team.Queue || player?.team == null) {
            sender.sendMessage(data.format("You are not in game to call a vote"))
            return
        }

        if (GameManager.instance.activeMap.startedTime <= 0) {
            sender.sendMessage(data.format("The game either hasn't started or already ended"))
            return
        }

        if (isVoting) {
            RegenTargets.open(sender)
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
        RegenTargets.instance.votes.clear()

        val activePlayers =
                PlayerManager.instance.findUsersInTeam(Team.Red) +
                        PlayerManager.instance.findUsersInTeam(Team.Blue)
        activePlayers.forEach { user -> RegenTargets.open(user.bukkitPlayer) }

        Bukkit.getScheduler()
                .runTaskLater(
                        TNTWars.instance,
                        Runnable {

                            // Make sure grace period didn't naturally end during the vote
                            if (GameManager.instance.getTimeLeft() <= 0) {
                                isVoting = false
                                RegenTargets.instance.votes.clear()
                                return@Runnable
                            }

                            // Tally weighted votes from RegenTargets
                            val skipVotes = RegenTargets.instance.votes.values

                            val yesVotes =
                                    skipVotes.filter { it.option == RTSkipOption.YES }.sumOf {
                                        it.amount
                                    }

                            val noVotes =
                                    skipVotes.filter { it.option == RTSkipOption.NO }.sumOf {
                                        it.amount
                                    }

                            // Vote passes if YES votes strictly outnumber NO votes and there is at
                            // least 1 YES vote
                            val passed = yesVotes > noVotes && yesVotes > 0

                            if (passed) {
                                Bukkit.broadcast(
                                        Textial.bc.format(
                                                "&aRegenerating targets vote PASSED! (&p$yesVotes&r YES / &p$noVotes&r NO)"
                                        )
                                )
                                // Skip remaining grace period
                                TestRound.instance?.regenTargets()
                            } else {
                                Bukkit.broadcast(
                                        Textial.bc.format(
                                                "&cRegenerating targets vote FAILED. (&a$yesVotes&r YES &r/ &c$noVotes&r NO)"
                                        )
                                )
                                // Set 60-second cooldown
                                cooldownEndTime = System.currentTimeMillis() + (60 * 1000)
                            }

                            isVoting = false
                            RegenTargets.instance.votes.clear()
                        },
                        15 * 20L
                ) // Delay: 15 seconds (300 ticks)
    }

    private fun regenWall(data: CommandData, sender: Player) {
        val player = PlayerManager.instance.get(sender)
        if (player?.team == Team.Spectator || player?.team == Team.Queue || player?.team == null) {
            sender.sendMessage(data.format("You are not in game to call a vote"))
            return
        }

        if (GameManager.instance.activeMap.startedTime <= 0) {
            sender.sendMessage(data.format("The game either hasn't started or already ended"))
            return
        }

        if (isVoting) {
            RegenWall.open(sender)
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
        RegenWall.instance.votes.clear()

        val activePlayers =
                PlayerManager.instance.findUsersInTeam(Team.Red) +
                        PlayerManager.instance.findUsersInTeam(Team.Blue)
        activePlayers.forEach { user -> RegenWall.open(user.bukkitPlayer) }

        Bukkit.getScheduler()
                .runTaskLater(
                        TNTWars.instance,
                        Runnable {

                            // Make sure grace period didn't naturally end during the vote
                            if (GameManager.instance.getTimeLeft() <= 0) {
                                isVoting = false
                                RegenWall.instance.votes.clear()
                                return@Runnable
                            }

                            // Tally weighted votes from RegenWall
                            val skipVotes = RegenWall.instance.votes.values

                            val yesVotes =
                                    skipVotes.filter { it.option == RWSkipOption.YES }.sumOf {
                                        it.amount
                                    }

                            val noVotes =
                                    skipVotes.filter { it.option == RWSkipOption.NO }.sumOf {
                                        it.amount
                                    }

                            // Vote passes if YES votes strictly outnumber NO votes and there is at
                            // least 1 YES vote
                            val passed = yesVotes > noVotes && yesVotes > 0

                            if (passed) {
                                Bukkit.broadcast(
                                        Textial.bc.format(
                                                "&aRegenerating targets vote PASSED! (&p$yesVotes&r YES / &p$noVotes&r NO)"
                                        )
                                )
                                // Skip remaining grace period
                                TestRound.instance?.regenWall()
                            } else {
                                Bukkit.broadcast(
                                        Textial.bc.format(
                                                "&cRegenerating targets vote FAILED. (&a$yesVotes&r YES &r/ &c$noVotes&r NO)"
                                        )
                                )
                                // Set 60-second cooldown
                                cooldownEndTime = System.currentTimeMillis() + (60 * 1000)
                            }

                            isVoting = false
                            RegenWall.instance.votes.clear()
                        },
                        15 * 20L
                ) // Delay: 15 seconds (300 ticks)
    }

    private fun endGame(data: CommandData, sender: Player) {
        val player = PlayerManager.instance.get(sender)

        if (player?.team == Team.Spectator || player?.team == Team.Queue || player?.team == null) {
            sender.sendMessage(data.format("You are not in game to call a vote"))
            return
        }

        if (GameManager.instance.activeMap.startedTime <= 0) {
            sender.sendMessage(data.format("There is either no test round or it already ended"))
            return
        }

        if (isVoting) {
            EndTestRound.open(sender)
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
        EndTestRound.instance.votes.clear()

        val activePlayers = PlayerManager.instance.findUsersInTeam(player.team)
        activePlayers.forEach { user -> EndTestRound.open(user.bukkitPlayer) }

        Bukkit.getScheduler()
                .runTaskLater(
                        TNTWars.instance,
                        Runnable {
                            if (GameManager.instance.activeMap.startedTime <= 0) {
                                isVoting = false
                                EndTestRound.instance.votes.clear()
                                return@Runnable
                            }

                            // Tally weighted votes from EndTestRound
                            val skipVotes = EndTestRound.instance.votes.values

                            val yesVotes =
                                    skipVotes.filter { it.option == ETRSkipOption.YES }.sumOf {
                                        it.amount
                                    }

                            val noVotes =
                                    skipVotes.filter { it.option == ETRSkipOption.NO }.sumOf {
                                        it.amount
                                    }

                            // Vote passes if YES votes strictly outnumber NO votes and there is at
                            // least 1 YES vote
                            val passed = yesVotes > noVotes && yesVotes > 0

                            if (passed) {
                                Bukkit.broadcast(
                                        Textial.bc.format(
                                                "&aEnd test round vote PASSED! (&p$yesVotes&r YES / &p$noVotes&r NO)"
                                        )
                                )

                                GameManager.instance.endMatch(MatchEndReason.TestRoundOver)
                            } else {
                                Bukkit.broadcast(
                                        Textial.bc.format(
                                                "&cEnd test round vote FAILED. (&a$yesVotes YES &r/ &c$noVotes&r NO)"
                                        )
                                )
                                // Set 60-second cooldown
                                cooldownEndTime = System.currentTimeMillis() + (60 * 1000)
                            }

                            isVoting = false
                            EndTestRound.instance.votes.clear()
                        },
                        15 * 20L
                ) // Delay: 15 seconds (300 ticks)
    }

    private fun startTimer(data: CommandData, sender: Player) {
        val user = PlayerManager.instance.get(sender)
        val timerOn = user?.testRoundTimerOn ?: false
        if (timerOn) {
            user?.testRoundTimerOn = false
            user?.testRoundTimerStarted = false
            user?.testRoundStartTimestamp = null
            sender.sendMessage(data.format("&cCancelled timer!"))
        } else {
            user?.testRoundTimerOn = true
        }
    }
}
