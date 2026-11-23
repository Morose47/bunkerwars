package com.jeroenvdg.tntwars.managers

import com.jeroenvdg.minigame_utilities.Debug
import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.TNTWars
import io.papermc.paper.dialog.Dialog
import io.papermc.paper.registry.data.dialog.ActionButton
import io.papermc.paper.registry.data.dialog.DialogBase
import io.papermc.paper.registry.data.dialog.action.DialogAction
import io.papermc.paper.registry.data.dialog.body.DialogBody
import io.papermc.paper.registry.data.dialog.type.DialogType
import net.kyori.adventure.text.event.ClickCallback
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.scheduler.BukkitTask
import java.util.UUID

class ActivePoll(
    val id: String,
    val title: String,
    val question: String,
    val yesDescription: String,
    val noDescription: String,
    val participants: Set<UUID>,
    val failCooldownSeconds: Int,
    val weightProvider: (Player) -> Int,
    val shouldCancelEarly: () -> Boolean,
    val onPass: (yesVotes: Int, noVotes: Int) -> Unit,
    val onFail: ((yesVotes: Int, noVotes: Int) -> Unit)?
) {
    // playerUUID -> (votedYes, voteWeight)
    private val votes = mutableMapOf<UUID, Pair<Boolean, Int>>()
    private val openDialogViewers = mutableSetOf<UUID>()
    private var timeoutTask: BukkitTask? = null
    private var monitorTask: BukkitTask? = null

    val yesCount: Int
        get() = votes.values.filter { it.first }.sumOf { it.second }
    
    val noCount: Int
        get() = votes.values.filter { !it.first }.sumOf { it.second }
        
    var isFinished = false
        private set

    fun start(durationSeconds: Int) {
        participants.mapNotNull { Bukkit.getPlayer(it) }.forEach { openFor(it) }

        // Check every second if the match state invalidated this vote early
        monitorTask = Bukkit.getScheduler().runTaskTimer(TNTWars.instance, Runnable {
            if (!isFinished && shouldCancelEarly()) {
                cancel()
            }
        }, 20L, 20L)
        
        // Automatically resolve and close any remaining dialogs after durationSeconds
        timeoutTask = Bukkit.getScheduler().runTaskLater(TNTWars.instance, Runnable {
            finish()
        }, durationSeconds * 20L)
    }

    fun openFor(player: Player) {
        if (isFinished) return

        if (votes.containsKey(player.uniqueId)) {
            Soundial.play(player, Soundial.Fail)
            player.sendMessage(Textial.deserialize("&cYou have already voted in this poll."))
            return
        }

        val yesButton = ActionButton.create(
            Textial.deserialize("&aYES"),
            Textial.deserialize(yesDescription),
            160,
            DialogAction.customClick(
                { _, audience ->
                    if (audience is Player) castVote(audience, votedYes = true)
                },
                ClickCallback.Options.builder().uses(1).build()
            )
        )

        val noButton = ActionButton.create(
            Textial.deserialize("&cNO"),
            Textial.deserialize(noDescription),
            160,
            DialogAction.customClick(
                { _, audience ->
                    if (audience is Player) castVote(audience, votedYes = false)
                },
                ClickCallback.Options.builder().uses(1).build()
            )
        )

        val dialog = Dialog.create { builder ->
            builder.empty()
                .base(
                    DialogBase.builder(Textial.deserialize(title))
                        .canCloseWithEscape(false)
                        .pause(false)
                        .body(listOf(DialogBody.plainMessage(Textial.deserialize(question))))
                        .build()
                )
                .type(DialogType.confirmation(yesButton, noButton))
        }

        openDialogViewers.add(player.uniqueId)
        player.showDialog(dialog)
        Soundial.play(player, Soundial.UIOpen)
    }

    private fun castVote(player: Player, votedYes: Boolean) {
        openDialogViewers.remove(player.uniqueId)

        if (isFinished) return
        if (votes.containsKey(player.uniqueId)) {
            Soundial.play(player, Soundial.Fail)
            player.sendMessage(Textial.deserialize("&cYou have already voted for an option."))
            return
        }

        val weight = weightProvider(player)
        votes[player.uniqueId] = votedYes to weight

        val label = if (votedYes) "&aYes" else "&cNo"
        Soundial.play(player, Soundial.Success)
        player.sendMessage(Textial.deserialize("&7ℹ &aYou voted $label&7. &7($weight votes)"))

        // Finish immediately if every online participant has voted
        val onlineParticipants = participants.filter { Bukkit.getPlayer(it) != null }
        if (onlineParticipants.isNotEmpty() && votes.keys.containsAll(onlineParticipants)) {
            finish()
        }
    }

    fun finish() {
        if (isFinished) return
        cleanup()

        val yesVotes = votes.values.filter { it.first }.sumOf { it.second }
        val noVotes = votes.values.filter { !it.first }.sumOf { it.second }

        if (yesVotes > noVotes && yesVotes > 0) {
            onPass(yesVotes, noVotes)
        } else {
            if (onFail != null) {
                onFail.invoke(yesVotes, noVotes)
            } else {
                Bukkit.broadcast(
                    Textial.bc.format(
                        "&c$title vote FAILED. (&a$yesVotes&r YES &r/ &c$noVotes&r NO)"
                    )
                )
            }
            if (failCooldownSeconds > 0) {
                PollManager.setCooldown(failCooldownSeconds)
            }
        }
    }

    fun cancel() {
        if (isFinished) return
        cleanup()
    }

    private fun cleanup() {
        isFinished = true
        timeoutTask?.cancel()
        monitorTask?.cancel()

        // Force-close the dialog on any client that still hasn't voted
        openDialogViewers.mapNotNull { Bukkit.getPlayer(it) }.forEach { player ->
            player.closeDialog()
        }
        openDialogViewers.clear()
        PollManager.clearPoll(id)
    }
}
// Inside ActivePoll:

// Inside PollManager:
object PollManager {
    private val activePolls = mutableMapOf<String, ActivePoll>()
    private var cooldownEndTime: Long = 0L
    
    val isVoting: Boolean
    get() = activePolls.values.any { !it.isFinished }

    fun remainingCooldownSeconds(): Long =
    ((cooldownEndTime - System.currentTimeMillis()) / 1000).coerceAtLeast(0L)
    
    fun setCooldown(seconds: Int) {
        cooldownEndTime = System.currentTimeMillis() + (seconds * 1000L)
    }
    
    fun getPoll(id: String): ActivePoll? = activePolls[id]?.takeUnless { it.isFinished }
    
    fun getActivePollFor(player: Player): ActivePoll? =
        activePolls.values.firstOrNull { !it.isFinished && player.uniqueId in it.participants }

    fun startPoll(
        id: String,
        title: String,
        question: String,
        yesDescription: String,
        noDescription: String,
        participants: Collection<Player>,
        durationSeconds: Int = 15,
        failCooldownSeconds: Int = 60,
        weightProvider: (Player) -> Int = ::getVoteWeight,
        shouldCancelEarly: () -> Boolean = { false },
        onPass: (yesVotes: Int, noVotes: Int) -> Unit,
        onFail: ((yesVotes: Int, noVotes: Int) -> Unit)? = null
    ): ActivePoll {
        activePolls[id]?.cancel()
        val poll = ActivePoll(
            id = id,
            title = title,
            question = question,
            yesDescription = yesDescription,
            noDescription = noDescription,
            participants = participants.map { it.uniqueId }.toSet(),
            failCooldownSeconds = failCooldownSeconds,
            weightProvider = weightProvider,
            shouldCancelEarly = shouldCancelEarly,
            onPass = onPass,
            onFail = onFail
        )
        activePolls[id] = poll
        poll.start(durationSeconds)
        return poll
    }

    fun cancelAll() {
        activePolls.values.toList().forEach { it.cancel() }
    }

    internal fun clearPoll(id: String) {
        activePolls.remove(id)
    }

    fun getVoteWeight(player: Player): Int {
        var value = 1
        for (permission in player.effectivePermissions.filter {
            it.permission.startsWith("cubedcraft.mapvotes.")
        }) {
            val num = permission.permission.substring("cubedcraft.mapvotes.".length)
            num.toIntOrNull()?.let { value = it }
                ?: Debug.error(Exception("num $num is not a valid number"))
        }
        return value
    }
}