package com.jeroenvdg.tntwars.commands

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.commands.CommandData
import com.jeroenvdg.minigame_utilities.commands.CommandError
import com.jeroenvdg.minigame_utilities.commands.CommandHandler
import com.jeroenvdg.minigame_utilities.commands.builders.CommandBuilder
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.Bastion
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.RoundPhase
import com.jeroenvdg.tntwars.interfaces.BastionUpgradeInterface
import com.jeroenvdg.tntwars.managers.PollManager
import com.jeroenvdg.tntwars.managers.mapManager.BastionMapData
import com.jeroenvdg.tntwars.player.PlayerManager
import java.util.UUID
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.entity.Player

class BastionCommand : CommandHandler() {
    companion object {
        private const val WARP_COOLDOWN_MS = 2500L
        private val warpCooldowns = mutableMapOf<UUID, Long>()
        private val lastWarpTarget = mutableMapOf<UUID, WarpTarget>()

        fun clearCooldowns() {
            clearAllWarpState()
        }

        fun clearCooldown(playerId: UUID) {
            clearWarpState(playerId)
        }

        fun clearWarpState(playerId: UUID) {
            warpCooldowns.remove(playerId)
            lastWarpTarget.remove(playerId)
        }

        fun clearAllWarpState() {
            warpCooldowns.clear()
            lastWarpTarget.clear()
        }
    }

    init {
        builder(
            CommandBuilder("bastion") {
                validator { _, sender ->
                    if (GameManager.instance.activeGamemode !is Bastion) {
                        throw CommandError(
                            "This command can only be used on maps configured for &pBastion&r!"
                        )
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
                subCommand("ready") { execute(::handleReady) }
                subCommand("warp") {
                    enumParam<WarpTarget>("Location", false)
                    execute(::handleWarp)
                }
            }
        )
    }

    private enum class WarpTarget {
        ENTRANCE,
        MIDDLE,
        EXIT
    }

    private fun openUpgradesGUI(data: CommandData, sender: Player) {
        BastionUpgradeInterface.open(sender)
    }

    private fun handleReady(data: CommandData, sender: Player) {
        val bastion = GameManager.instance.activeGamemode as? Bastion
            ?: throw CommandError("This command can only be used on maps configured for &pBastion&r!")
        val roundManager = bastion.roundManager
            ?: throw CommandError("Bastion rounds have not started yet!")

        if (roundManager.phase != RoundPhase.INTERMISSION) {
            throw CommandError("You can only ready up during the prep phase!")
        }

        val participants = Team.Blue.usersInTeam().mapNotNull { it.bukkitPlayer }
        val nextRound = roundManager.currentRound + 1

        startBastionVote(
            data = data,
            sender = sender,
            pollId = "bastion_ready",
            title = "Skip prep phase",
            question = "&7Start Round &6$nextRound &7early?",
            yesDescription = "&aStart Round $nextRound now!",
            noDescription = "&cKeep preparing.",
            notStartedMessage = "There is no active Bastion match right now.",
            participants = participants,
            shouldCancelEarly = {
                GameManager.instance.activeMap.startedTime <= 0 ||
                    GameManager.instance.activeGamemode !is Bastion ||
                    bastion.roundManager?.phase != RoundPhase.INTERMISSION
            },
            onPass = { yesVotes, noVotes ->
                if (participants.size <= 1) {
                    sender.sendMessage(data.format("&aReadied up! Starting &fRound $nextRound&a..."))
                } else {
                    Bukkit.broadcast(
                        Textial.bc.format(
                            "&aSkip prep vote PASSED! (&p$yesVotes&r YES / &p$noVotes&r NO)"
                        )
                    )
                }
                roundManager.skipIntermission()
            }
        )
    }

    private fun startBastionVote(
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

        // Solo bypass: skip dialog and cooldown when only 1 player is in the match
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

    private fun handleWarp(data: CommandData, sender: Player) {
        val now = System.currentTimeMillis()
        val expiresAt = warpCooldowns[sender.uniqueId] ?: 0L
        if (now < expiresAt) {
            val remainingSec = ((expiresAt - now + 999L) / 1000L).coerceAtLeast(1L)
            throw CommandError("Warp is on cooldown for &e${remainingSec}s&r!")
        }

        val world =
            GameManager.instance.activeMap.managedWorld.world
                ?: throw CommandError("Active Bastion world is not loaded.")
        val map = GameManager.instance.activeMap.getMapData()
        val modeData =
            map.modeData<BastionMapData>()
                ?: throw CommandError("Bastion warp data is not configured on this map.")

        val entrance = modeData.warpEntrance?.toLocation(world)
        val middle = modeData.warpMiddle?.toLocation(world)
        val exit = modeData.warpExit?.toLocation(world)

        val explicitTarget = parseWarpTarget(data.getParam<Any?>("Location"))

        val (resolvedTarget, destination, label) =
            when (explicitTarget) {
                WarpTarget.ENTRANCE -> {
                    val loc =
                        entrance
                            ?: throw CommandError(
                                "Bastion warpEntrance is not configured on this map."
                            )
                    Triple(WarpTarget.ENTRANCE, loc, "entrance")
                }
                WarpTarget.MIDDLE -> {
                    val loc =
                        middle
                            ?: throw CommandError(
                                "Bastion warpMiddle is not configured on this map."
                            )
                    Triple(WarpTarget.MIDDLE, loc, "middle")
                }
                WarpTarget.EXIT -> {
                    val loc =
                        exit
                            ?: throw CommandError(
                                "Bastion warpExit is not configured on this map."
                            )
                    Triple(WarpTarget.EXIT, loc, "exit")
                }
                null -> {
                    if (entrance == null || exit == null) {
                        throw CommandError(
                            "Both warpEntrance and warpExit must be configured to toggle."
                        )
                    }
                    chooseToggleDestination(sender.uniqueId, sender.location, entrance, middle, exit)
                }
            }

        sender.teleport(destination)
        lastWarpTarget[sender.uniqueId] = resolvedTarget
        warpCooldowns[sender.uniqueId] = now + WARP_COOLDOWN_MS
        sender.sendMessage(data.format("&aWarped to the Bastion &f$label&a!"))
    }

    private fun parseWarpTarget(rawParam: Any?): WarpTarget? =
        when (rawParam) {
            is WarpTarget -> rawParam
            is String -> WarpTarget.entries.firstOrNull { it.name.equals(rawParam, ignoreCase = true) }
            else -> null
        }

    private fun chooseToggleDestination(
        playerId: UUID,
        current: Location,
        entrance: Location,
        middle: Location?,
        exit: Location
    ): Triple<WarpTarget, Location, String> {
        val cycle =
            if (middle != null) {
                listOf(
                    Triple(WarpTarget.ENTRANCE, entrance, "entrance"),
                    Triple(WarpTarget.MIDDLE, middle, "middle"),
                    Triple(WarpTarget.EXIT, exit, "exit")
                )
            } else {
                listOf(
                    Triple(WarpTarget.ENTRANCE, entrance, "entrance"),
                    Triple(WarpTarget.EXIT, exit, "exit")
                )
            }

        val previous = lastWarpTarget[playerId]
        if (previous != null) {
            val idx = cycle.indexOfFirst { it.first == previous }
            if (idx >= 0) {
                return cycle[(idx + 1) % cycle.size]
            }
        }

        val candidates =
            if (middle != null) {
                listOf(
                    Triple(WarpTarget.ENTRANCE, entrance, "entrance"),
                    Triple(WarpTarget.MIDDLE, middle, "middle"),
                    Triple(WarpTarget.EXIT, exit, "exit")
                )
            } else {
                listOf(
                    Triple(WarpTarget.ENTRANCE, entrance, "entrance"),
                    Triple(WarpTarget.EXIT, exit, "exit")
                )
            }

        val nearest =
            candidates.minByOrNull { (_, loc, _) ->
                if (current.world == loc.world) current.distanceSquared(loc)
                else Double.MAX_VALUE
            } ?: candidates.first()

        val nearestIdx = candidates.indexOfFirst { it.first == nearest.first }
        return candidates[(nearestIdx + 1) % candidates.size]
    }
}