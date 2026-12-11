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
import com.jeroenvdg.tntwars.game.gamemodes.TestRound.TestRound
import com.jeroenvdg.tntwars.managers.PollManager
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import org.bukkit.Bukkit
import org.bukkit.entity.Player

class TestRoundCommand : CommandHandler() {
    init {
        builder(
                CommandBuilder("testround") {
                    validator { _, sender ->
                        if (GameManager.instance.activeGamemode !is TestRound) {
                            throw CommandError("This command can only be used in a test round!")
                        }

                        val player =
                                PlayerManager.instance.get(sender)
                                        ?: throw CommandError("You need to be in game!")
                        if (!player.team.isGameTeam) {
                            throw CommandError("You cannot use these commands as a spectator")
                        }
                    }
                    helpCommand()
                    subCommand("regenTargets") { execute(::regenTargets) }
                    subCommand("regenWall") { execute(::regenWall) }
                    subCommand("endGame") { execute(::endGame) }
                    subCommand("selfTimer") { execute(::startTimer) }
                    subCommand("heal") { execute(::healPlayer) }
                    subCommand("fly") { execute(::toggleFlight) }
                    subCommand("setFuseTime") {
                        intParam("Seconds", false, min = 1)
                        execute(::setFuseTime)
                    }
                    subCommand("tp") {
                        userParam("Player", true, allowAll = false)
                        execute(::tpPlayer)
                    }
                }
        )
    }

    private fun startTestRoundVote(
            data: CommandData,
            sender: Player,
            pollId: String,
            title: String,
            question: String,
            yesDescription: String,
            noDescription: String,
            notStartedMessage: String,
            participants: List<Player>,
            shouldCancelEarly: () -> Boolean,
            onPass: (yesVotes: Int, noVotes: Int) -> Unit
    ) {
        if (GameManager.instance.activeMap.startedTime <= 0) {
            sender.sendMessage(data.format(notStartedMessage))
            return
        }

        // Solo bypass: if there's only 1 eligible participant, run immediately without a dialog or
        // cooldown
        if (participants.size <= 1) {
            onPass(1, 0)
            return
        }

        // If this exact poll is already running, re-open the dialog for the sender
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
                    data.format(
                            "You must wait &p${remainingCooldown}&r seconds before starting another vote."
                    )
            )
            return
        }

        PollManager.startPoll(
                id = pollId,
                title = title,
                question = question,
                yesDescription = yesDescription,
                noDescription = noDescription,
                participants = participants,
                durationSeconds = 15,
                failCooldownSeconds = 60,
                shouldCancelEarly = shouldCancelEarly,
                onPass = onPass,
                onFail = { yesVotes, noVotes ->
                    Bukkit.broadcast(
                            Textial.bc.format(
                                    "&c$title vote FAILED. (&a$yesVotes&r YES &r/ &c$noVotes&r NO)"
                            )
                    )
                }
        )
    }

    private fun regenTargets(data: CommandData, sender: Player) {
        val testers = Team.Red.usersInTeam().map { it.bukkitPlayer }

        startTestRoundVote(
                data = data,
                sender = sender,
                pollId = "testround_regen_targets",
                title = "Regenerating targets",
                question = "&7Regenerate the test round targets?",
                yesDescription = "&aRegenerate the targets now!",
                noDescription = "&cKeep the current targets.",
                notStartedMessage = "The game either hasn't started or already ended",
                participants = testers,
                shouldCancelEarly = { GameManager.instance.getTimeLeft() <= 0 },
                onPass = { yesVotes, noVotes ->
                    Bukkit.broadcast(
                            Textial.bc.format(
                                    "&aRegenerating targets vote PASSED! (&p$yesVotes&r YES / &p$noVotes&r NO)"
                            )
                    )
                    TestRound.instance?.regenTargets()
                }
        )
    }

    private fun regenWall(data: CommandData, sender: Player) {
        val testers = Team.Red.usersInTeam().map { it.bukkitPlayer }

        startTestRoundVote(
                data = data,
                sender = sender,
                pollId = "testround_regen_wall",
                title = "Regenerating wall",
                question = "&7Regenerate the test round wall?",
                yesDescription = "&aRegenerate the wall now!",
                noDescription = "&cKeep the current wall.",
                notStartedMessage = "The game either hasn't started or already ended",
                participants = testers,
                shouldCancelEarly = { GameManager.instance.getTimeLeft() <= 0 },
                onPass = { yesVotes, noVotes ->
                    Bukkit.broadcast(
                            Textial.bc.format(
                                    "&aRegenerating wall vote PASSED! (&p$yesVotes&r YES / &p$noVotes&r NO)"
                            )
                    )
                    TestRound.instance?.regenWall()
                }
        )
    }

    private fun endGame(data: CommandData, sender: Player) {
        val testers = Team.Red.usersInTeam().map { it.bukkitPlayer }

        startTestRoundVote(
                data = data,
                sender = sender,
                pollId = "testround_end_game",
                title = "End test round",
                question = "&7End the current test round early?",
                yesDescription = "&aEnd the test round now!",
                noDescription = "&cContinue the test round.",
                notStartedMessage = "There is either no test round or it already ended",
                participants = testers,
                shouldCancelEarly = { GameManager.instance.activeMap.startedTime <= 0 },
                onPass = { yesVotes, noVotes ->
                    Bukkit.broadcast(
                            Textial.bc.format(
                                    "&aEnd test round vote PASSED! (&p$yesVotes&r YES / &p$noVotes&r NO)"
                            )
                    )
                    GameManager.instance.endMatch(MatchEndReason.TestRoundOver)
                }
        )
    }

    private fun startTimer(data: CommandData, sender: Player) {
        val testRound = TestRound.instance
        if (testRound == null || !testRound.isActive) {
            sender.sendMessage(data.format("&cSelf timer is only available during a Test Round."))
            return
        }

        val wasActive = testRound.isTimerActive(sender.uniqueId)
        testRound.toggleSelfTimer(sender.uniqueId)

        if (wasActive) {
            sender.sendMessage(data.format("&cCancelled timer!"))
        } else {
            sender.sendMessage(
                    data.format(
                            "&aPrimed timer! &7Place a block to start, and activate a lever, button, or powering redstone torch to finish."
                    )
            )
        }
    }

    private fun healPlayer(data: CommandData, sender: Player) {
        val player = PlayerManager.instance.get(sender) ?: return
        player.heal()
        sender.sendMessage(data.format("You have now been fully healed"))
    }

    private fun toggleFlight(data: CommandData, sender: Player) {
        sender.allowFlight = !sender.allowFlight

        if (sender.allowFlight) {
            sender.sendMessage(data.format("Flight has been &aenabled"))
        } else {
            sender.sendMessage(data.format("Flight has been &cdisabled"))
        }
    }

    private fun setFuseTime(data: CommandData, sender: Player) {
        val rawParam = data.getParam<Any?>("Seconds")
        val fuseTime = rawParam as? Int

        if (fuseTime != null) {
            TestRound.instance?.setFuseTime(sender.uniqueId, fuseTime)
        } else {
            TestRound.instance?.setFuseTime(sender.uniqueId, -1)
        }
    }

    private fun tpPlayer(data: CommandData, sender: Player) {
        val player = data.getParam<TNTWarsPlayer>("Player")
        sender.teleport(player.bukkitPlayer)
        sender.sendMessage(data.format("You have been teleported to &c${player.bukkitPlayer.name}"))
    }
}
