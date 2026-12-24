package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.MatchEndReason
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.managers.PollManager
import com.jeroenvdg.tntwars.player.PlayerManager
import java.util.UUID
import kotlin.math.roundToInt
import org.bukkit.Bukkit
import org.bukkit.ChatColor
import org.bukkit.boss.BarColor
import org.bukkit.boss.BarStyle
import org.bukkit.boss.BossBar
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player

enum class HoldoutDifficulty(
    val displayName: String,
    val startingLives: Int,
    val maxWaves: Int,
    val bountyMultiplier: Double,
    val speedMultiplier: Double = 1.0,
    val spawnIntervalMultiplier: Double = 1.0,
    val maxIntermissionSeconds: Int = 25,
    val initialBuildSeconds: Int = 25,
    val intermissionSeconds: Int = 12,
    val preBossIntermissionSeconds: Int = 22
) {
    EASY("&aEasy", 200, 20, 1.05, 1.0, 1.05, 20, 20, 10, 18),
    NORMAL("&eNormal", 150, 30, 1.1, 1.08, 0.9, 25, 25, 12, 22),
    HARD("&cHard", 100, 40, 1.0, 1.15, 0.8, 30, 30, 15, 26),
    EXTREME("&4Extreme", 1, 50, 0.95, 1.2, 0.72, 35, 35, 18, 30)
}

enum class RoundPhase {
    IDLE,
    INTERMISSION,
    SPAWNING,
    CLEARING,
    FREEPLAY_VOTE,
    COMPLETE
}

class RoundManager(
    private val gearManager: PlayerGearManager,
    private val onSpawnMob: (MobArchetype) -> Unit,
    private val onRoundCleared: (round: Int, bonus: Int) -> Unit,
    private val onAllRoundsCleared: () -> Unit,
    private val activeMobCount: () -> Int,
    private val activeMobEntities: () -> List<LivingEntity> = { emptyList() },
    private val onClearMobs: (() -> Unit)? = null,
    private val difficulty: HoldoutDifficulty = HoldoutDifficulty.NORMAL,
    private val freeplayPollSeconds: Int = 25
) {
    companion object {
        const val CHAT_COUNTDOWN_THRESHOLD = 5
        const val BOSS_SPAWN_DELAY_TICKS = 40
        const val MAX_INITIAL_GROUP_DELAY_TICKS = 40
        const val MAX_SPAWN_INTERVAL_TICKS = 24
        const val LAST_MOBS_GLOW_THRESHOLD = 5
        const val FREEPLAY_POLL_ID = "bastion_freeplay"
    }

    var currentRound: Int = 0
        private set

    var phase: RoundPhase = RoundPhase.IDLE
        private set

    var freeplayEnabled: Boolean = false
        private set

    private var phaseSecondsRemaining: Int = 0
    private var currentPhaseTotalSeconds: Int = 0
    private var roundTotalSpawns: Int = 0
    private val activeSpawnGroups: MutableList<ActiveSpawnGroup> = mutableListOf()
    private val introducedArchetypes: MutableSet<MobArchetype> = mutableSetOf()
    private val announcedBossPrepRounds: MutableSet<String> = mutableSetOf()
    private val spawnedBossRounds: MutableSet<String> = mutableSetOf()
    private val glowingEntityIds: MutableSet<UUID> = mutableSetOf()
    private var bossBar: BossBar? = null

    private data class ActiveSpawnGroup(
        val archetype: MobArchetype,
        var remainingCount: Int,
        val intervalTicks: Int,
        var cooldownTicks: Int
    )

    // =========================================================================
    // 📊 BOSS BAR & PLACEHOLDER GETTERS
    // =========================================================================

    fun getMobsRemaining(): Int =
        activeMobCount() + activeSpawnGroups.sumOf { it.remainingCount }

    fun getIntermissionSeconds(): Int =
        if (phase == RoundPhase.INTERMISSION) phaseSecondsRemaining.coerceAtLeast(0) else 0

    private fun ensureBossBar(): BossBar {
        val existing = bossBar
        if (existing != null) return existing
        return Bukkit.createBossBar(
            "&c&lMobs Remaining: &f0",
            BarColor.RED,
            BarStyle.SEGMENTED_10
        ).also { bossBar = it }
    }

    private fun updateBossBar() {
        val bar = bossBar ?: return

        when (phase) {
            RoundPhase.INTERMISSION -> {
                val remaining = phaseSecondsRemaining.coerceAtLeast(0)
                val total = currentPhaseTotalSeconds.coerceAtLeast(1)
                val progress = (remaining.toDouble() / total.toDouble()).coerceIn(0.0, 1.0)
                bar.color = BarColor.YELLOW
                bar.style = BarStyle.SOLID
                bar.setTitle(
                    ChatColor.translateAlternateColorCodes(
                        '&',
                        "&e&lPrep Time &8| &7Round &6${currentRound + 1} &7in &e${remaining}s"
                    )
                )
                bar.progress = progress
                bar.isVisible = true
                syncBossBarViewers(bar)
            }

            RoundPhase.FREEPLAY_VOTE -> {
                bar.color = BarColor.PURPLE
                bar.style = BarStyle.SOLID
                bar.setTitle(
                    ChatColor.translateAlternateColorCodes(
                        '&',
                        "&d&lFreeplay Vote in Progress"
                    )
                )
                bar.progress = 1.0
                bar.isVisible = true
                syncBossBarViewers(bar)
            }

            RoundPhase.SPAWNING, RoundPhase.CLEARING -> {
                val alive = getMobsRemaining()
                val total = roundTotalSpawns.coerceAtLeast(alive).coerceAtLeast(1)
                val progress = (alive.toDouble() / total.toDouble()).coerceIn(0.0, 1.0)
                bar.color = BarColor.RED
                bar.style = BarStyle.SEGMENTED_10
                bar.setTitle(
                    ChatColor.translateAlternateColorCodes(
                        '&',
                        "&c&lRound $currentRound &8| &eMobs Alive: &f$alive"
                    )
                )
                bar.progress = progress
                bar.isVisible = true
                syncBossBarViewers(bar)
            }

            RoundPhase.IDLE, RoundPhase.COMPLETE -> {
                bar.isVisible = false
                bar.players.toList().forEach { bar.removePlayer(it) }
            }
        }
    }

    private fun syncBossBarViewers(bar: BossBar) {
        val viewers = getDefenders().toSet()
        bar.players.filter { it !in viewers }.forEach { bar.removePlayer(it) }
        viewers.filter { it !in bar.players }.forEach { bar.addPlayer(it) }
    }

    private fun destroyBossBar() {
        bossBar?.let { bar ->
            bar.isVisible = false
            bar.removeAll()
        }
        bossBar = null
    }

    // =========================================================================
    // ✨ LAST-5-MOBS GLOW
    // =========================================================================

    private fun updateLastFiveGlow() {
        val aliveEntities = activeMobEntities().filter { it.isValid && !it.isDead }
        val shouldGlowIds: Set<UUID> = if (
            phase == RoundPhase.CLEARING &&
            aliveEntities.size in 1..LAST_MOBS_GLOW_THRESHOLD
        ) {
            aliveEntities.map { it.uniqueId }.toSet()
        } else {
            emptySet()
        }

        for (entity in aliveEntities) {
            val wantGlow = entity.uniqueId in shouldGlowIds
            if (entity.isGlowing != wantGlow) {
                entity.isGlowing = wantGlow
            }
        }

        val staleIds = glowingEntityIds - shouldGlowIds
        if (staleIds.isNotEmpty()) {
            aliveEntities.filter { it.uniqueId in staleIds }.forEach { it.isGlowing = false }
            glowingEntityIds.removeAll(staleIds)
        }
        glowingEntityIds.addAll(shouldGlowIds)
    }

    private fun clearGlowingMobs() {
        activeMobEntities().forEach { entity ->
            if (entity.uniqueId in glowingEntityIds || entity.isGlowing) {
                entity.isGlowing = false
            }
        }
        glowingEntityIds.clear()
    }

    // =========================================================================
    // 🔄 ROUND LIFECYCLE
    // =========================================================================

    fun start() {
        currentRound = 0
        freeplayEnabled = false
        roundTotalSpawns = 0
        introducedArchetypes.clear()
        announcedBossPrepRounds.clear()
        spawnedBossRounds.clear()
        activeSpawnGroups.clear()
        clearGlowingMobs()
        ensureBossBar()
        enterIntermission(difficulty.initialBuildSeconds)
        updateBossBar()
    }

    fun stop() {
        activeSpawnGroups.clear()
        announcedBossPrepRounds.clear()
        spawnedBossRounds.clear()
        freeplayEnabled = false
        roundTotalSpawns = 0
        phase = RoundPhase.IDLE
        clearGlowingMobs()
        destroyBossBar()
    }

    fun skipIntermission() {
        if (phase == RoundPhase.INTERMISSION) {
            phaseSecondsRemaining = 0
        }
    }

    /** Jumps directly to [targetRound] (1-based) and starts it immediately. */
    fun jumpToRound(targetRound: Int): Boolean {
        val maxAllowed = if (freeplayEnabled) RoundSchedule.MAX_FREEPLAY_ROUND else difficulty.maxWaves
        val clampedRound = targetRound.coerceIn(1, maxAllowed)
        onClearMobs?.invoke()
        clearGlowingMobs()
        activeSpawnGroups.clear()
        roundTotalSpawns = 0
        currentRound = clampedRound - 1
        beginNextRound()
        return true
    }

    /** Clears remaining wave spawns/mobs and finishes the active round. */
    fun skipCurrentRound(): Boolean {
        if (phase != RoundPhase.SPAWNING && phase != RoundPhase.CLEARING) return false
        activeSpawnGroups.clear()
        onClearMobs?.invoke()
        clearGlowingMobs()
        finishCurrentRound()
        return true
    }

    /** Called once per second from Bastion.onTick() */
    fun tickSecond() {
        when (phase) {
            RoundPhase.INTERMISSION -> {
                if (phaseSecondsRemaining > 0) {
                    if (phaseSecondsRemaining <= CHAT_COUNTDOWN_THRESHOLD) {
                        broadcast("&eRound &6${currentRound + 1} &estarts in &c${phaseSecondsRemaining}s&e!")
                        Soundial.playAll(Soundial.Countdown, 1f)
                    }
                    phaseSecondsRemaining--
                } else {
                    beginNextRound()
                }
            }

            RoundPhase.FREEPLAY_VOTE -> {
                if (PollManager.getPoll(FREEPLAY_POLL_ID) == null && !PollManager.isVoting) {
                    endCampaignVictory()
                }
            }

            RoundPhase.CLEARING -> {
                if (activeMobCount() <= 0) {
                    finishCurrentRound()
                }
            }

            else -> Unit
        }
        updateLastFiveGlow()
        updateBossBar()
    }

    /** Called every game tick (20 TPS) from the movement/spawn task */
    fun tickFast() {
        if (phase != RoundPhase.SPAWNING) {
            updateLastFiveGlow()
            updateBossBar()
            return
        }

        val iterator = activeSpawnGroups.iterator()
        while (iterator.hasNext()) {
            val group = iterator.next()
            if (--group.cooldownTicks <= 0) {
                onSpawnMob(group.archetype)
                group.remainingCount--
                if (group.remainingCount <= 0) {
                    iterator.remove()
                } else {
                    group.cooldownTicks = group.intervalTicks
                }
            }
        }

        if (activeSpawnGroups.isEmpty()) {
            phase = RoundPhase.CLEARING
        }

        if (phase == RoundPhase.CLEARING && activeMobCount() <= 0) {
            finishCurrentRound()
        }
        updateLastFiveGlow()
        updateBossBar()
    }

    private fun enterIntermission(seconds: Int) {
        val clamped = seconds.coerceIn(1, difficulty.maxIntermissionSeconds)
        val upcomingRound = currentRound + 1
        phase = RoundPhase.INTERMISSION
        currentPhaseTotalSeconds = clamped
        phaseSecondsRemaining = clamped
        broadcast("&ePrep phase started: &6${phaseSecondsRemaining}s &ebefore Round &6${upcomingRound}&e.")

        val upcomingBosses = (
            MobArchetype.bossesForRound(difficulty, upcomingRound) +
                RoundSchedule.bossEncoresForRound(difficulty, upcomingRound)
            ).distinct()
            .filter { announcedBossPrepRounds.add("$upcomingRound:${it.name}") }
        for (boss in upcomingBosses) {
            broadcast("&4&lBOSS INCOMING (Round $upcomingRound): ${boss.displayName}&4&l!")
            boss.introDescription?.let { broadcast("&7$it") }
        }

        updateBossBar()
    }

    private fun beginNextRound() {
        if (currentRound >= RoundSchedule.MAX_FREEPLAY_ROUND) {
            endCampaignVictory()
            return
        }

        currentRound++
        val definition = RoundSchedule.forRound(currentRound, difficulty.maxWaves, difficulty) ?: return
        val scheduledBosses = (
            MobArchetype.bossesForRound(difficulty, currentRound) +
                RoundSchedule.bossEncoresForRound(difficulty, currentRound)
            ).distinct()
            .filter { spawnedBossRounds.add("$currentRound:${it.name}") }

        getDefenders().forEach { gearManager.topUpWaveConsumables(it) }

        val newIntros = (definition.groups.map { it.archetype } + scheduledBosses)
            .distinct()
            .filter { it.introDescription != null && introducedArchetypes.add(it) }

        val totalLabel = if (freeplayEnabled || currentRound > difficulty.maxWaves) {
            "Freeplay (${RoundSchedule.MAX_FREEPLAY_ROUND})"
        } else {
            difficulty.maxWaves.toString()
        }
        broadcast("&6&lRound $currentRound &8/ &7$totalLabel &ehas started! &7(&e${difficulty.displayName}&7)")
        for (archetype in newIntros) {
            if (archetype.isFinalBoss) continue

            broadcast("&c&lNEW ENEMY - ${archetype.displayName}: &7${archetype.introDescription}")
        }
        for (boss in scheduledBosses) {
            if (announcedBossPrepRounds.add("$currentRound:${boss.name}")) {
                broadcast("&4&lBOSS INCOMING: ${boss.displayName}&4&l!")
                boss.introDescription?.let { broadcast("&7$it") }
            }
        }

        Soundial.playAll(Soundial.MatchStarted, 1f)

        activeSpawnGroups.clear()
        roundTotalSpawns = 0

        for (group in definition.groups) {
            val scaledInterval = (group.intervalTicks * difficulty.spawnIntervalMultiplier)
                .roundToInt()
                .coerceIn(1, MAX_SPAWN_INTERVAL_TICKS)

            val initialDelay = (group.delayBeforeTicks / 2)
                .coerceAtMost(MAX_INITIAL_GROUP_DELAY_TICKS)

            activeSpawnGroups.add(
                ActiveSpawnGroup(
                    archetype = group.archetype,
                    remainingCount = group.count,
                    intervalTicks = scaledInterval,
                    cooldownTicks = initialDelay
                )
            )
            roundTotalSpawns += group.count
        }

        for (boss in scheduledBosses) {
            activeSpawnGroups.add(
                ActiveSpawnGroup(
                    archetype = boss,
                    remainingCount = 1,
                    intervalTicks = BOSS_SPAWN_DELAY_TICKS,
                    cooldownTicks = BOSS_SPAWN_DELAY_TICKS
                )
            )
            roundTotalSpawns += 1
        }

        phase = RoundPhase.SPAWNING
        updateBossBar()
    }

    private fun startFreeplayPoll() {
        val participants = getDefenders()
        if (participants.isEmpty()) {
            endCampaignVictory()
            return
        }

        phase = RoundPhase.FREEPLAY_VOTE
        roundTotalSpawns = 0
        updateBossBar()

        PollManager.startPoll(
            id = FREEPLAY_POLL_ID,
            title = "Enter Freeplay?",
            question = "&7Continue to Round &d${currentRound + 1}–${RoundSchedule.MAX_FREEPLAY_ROUND} &7or claim Victory?",
            yesDescription = "&aStart Freeplay!",
            noDescription = "&cClaim Victory & end match.",
            participants = participants,
            durationSeconds = freeplayPollSeconds.coerceAtLeast(5),
            failCooldownSeconds = 0,
            shouldCancelEarly = {
                phase != RoundPhase.FREEPLAY_VOTE
            },
            onPass = { yesVotes, noVotes ->
                freeplayEnabled = true
                Bukkit.broadcast(
                    Textial.bc.format(
                        "&6&lFreeplay vote PASSED! &7(&a$yesVotes&r YES / &c$noVotes&r NO)"
                    )
                )
                enterIntermission(difficulty.intermissionSeconds)
            },
            onFail = { yesVotes, noVotes ->
                Bukkit.broadcast(
                    Textial.bc.format(
                        "&e&lFreeplay declined! &7Claiming Victory. (&a$yesVotes&r YES / &c$noVotes&r NO)"
                    )
                )
                endCampaignVictory()
            }
        )
    }

    private fun endCampaignVictory() {
        phase = RoundPhase.COMPLETE
        roundTotalSpawns = 0
        updateBossBar()
        broadcast("&6&lVICTORY! &eAll ${difficulty.maxWaves} rounds cleared!")
        GameManager.instance.endMatch(MatchEndReason.BastionWin)
        onAllRoundsCleared()
    }

    private fun finishCurrentRound() {
        clearGlowingMobs()
        broadcast("&a&lRound $currentRound Cleared!")
        Soundial.playAll(Soundial.RoundOver, 1f)
        onRoundCleared(currentRound, 0)

        when {
            currentRound >= RoundSchedule.MAX_FREEPLAY_ROUND -> endCampaignVictory()
            currentRound >= difficulty.maxWaves && !freeplayEnabled -> startFreeplayPoll()
            else -> {
                val nextIntermission = if (currentRound + 1 == difficulty.maxWaves) {
                    difficulty.preBossIntermissionSeconds
                } else {
                    difficulty.intermissionSeconds
                }
                enterIntermission(nextIntermission)
            }
        }
    }
}