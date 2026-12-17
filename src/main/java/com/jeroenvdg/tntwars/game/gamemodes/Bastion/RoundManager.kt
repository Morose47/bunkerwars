package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.MatchEndReason
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.player.PlayerManager
import kotlin.math.roundToInt
import org.bukkit.Bukkit
import org.bukkit.boss.BarColor
import org.bukkit.boss.BarStyle
import org.bukkit.boss.BossBar
import org.bukkit.entity.Player

enum class HoldoutDifficulty(
    val displayName: String,
    val startingLives: Int,
    val maxWaves: Int,
    val bountyMultiplier: Double,
    val speedMultiplier: Double = 1.0,
    val spawnIntervalMultiplier: Double = 1.0
) {
    EASY("&aEasy", 200, 40, 1.2, 0.95, 1.1),
    NORMAL("&eNormal", 150, 60, 1.0, 1.0, 1.0),
    HARD("&cHard", 100, 80, 0.85, 1.05, 0.9),
    EXTREME("&4Extreme", 1, 80, 0.8, 1.08, 0.85)
}

enum class RoundPhase {
    IDLE,
    INTERMISSION,
    SPAWNING,
    CLEARING,
    COMPLETE
}

class RoundManager(
    private val gearManager: PlayerGearManager,
    private val onSpawnMob: (MobArchetype) -> Unit,
    private val onRoundCleared: (round: Int, bonus: Int) -> Unit,
    private val onAllRoundsCleared: () -> Unit,
    private val activeMobCount: () -> Int,
    private val onClearMobs: (() -> Unit)? = null,
    private val difficulty: HoldoutDifficulty = HoldoutDifficulty.NORMAL,
    private val livesProvider: () -> Int = { Bastion.instance?.lives ?: 0 },
) {
    companion object {
        const val INITIAL_BUILD_SECONDS = 60
        const val INTERMISSION_SECONDS = 60
        const val CHAT_COUNTDOWN_THRESHOLD = 5
        const val BOSS_SPAWN_DELAY_TICKS = 60
    }

    var currentRound: Int = 0
        private set

    var phase: RoundPhase = RoundPhase.IDLE
        private set

    private var phaseSecondsRemaining: Int = 0
    private var currentPhaseTotalSeconds: Int = 0
    private var roundTotalSpawns: Int = 0
    private val spawnQueue: ArrayDeque<QueuedSpawn> = ArrayDeque()
    private val introducedArchetypes: MutableSet<MobArchetype> = mutableSetOf()
    private val spawnedBossRounds: MutableSet<String> = mutableSetOf()
    private var bossBar: BossBar? = null

    private data class QueuedSpawn(
        val archetype: MobArchetype,
        var delayTicks: Int
    )

    // =========================================================================
    // 📊 BOSS BAR & PLACEHOLDER GETTERS
    // =========================================================================

    fun getMobsRemaining(): Int = activeMobCount() + spawnQueue.size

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
                    org.bukkit.ChatColor.translateAlternateColorCodes(
                        '&',
                        "&e&lPrep Time &8| &7Round &6${currentRound + 1} &7in &e${remaining}s"
                    )
                )
                bar.progress = progress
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
                    org.bukkit.ChatColor.translateAlternateColorCodes(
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
        val viewers = onlineBluePlayers().toSet()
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
    // 🔄 ROUND LIFECYCLE
    // =========================================================================

    fun start() {
        currentRound = 0
        roundTotalSpawns = 0
        introducedArchetypes.clear()
        spawnedBossRounds.clear()
        spawnQueue.clear()
        ensureBossBar()
        enterIntermission(INITIAL_BUILD_SECONDS)
        updateBossBar()
    }

    fun stop() {
        spawnQueue.clear()
        spawnedBossRounds.clear()
        roundTotalSpawns = 0
        phase = RoundPhase.IDLE
        destroyBossBar()
    }

    fun skipIntermission() {
        if (phase == RoundPhase.INTERMISSION) {
            phaseSecondsRemaining = 0
        }
    }

    /** Jumps directly to [targetRound] (1-based) and starts it immediately. */
    fun jumpToRound(targetRound: Int): Boolean {
        val clampedRound = targetRound.coerceIn(1, difficulty.maxWaves)
        onClearMobs?.invoke()
        spawnQueue.clear()
        roundTotalSpawns = 0
        currentRound = clampedRound - 1
        beginNextRound()
        return true
    }

    /** Clears remaining wave spawns/mobs and finishes the active round. */
    fun skipCurrentRound(): Boolean {
        if (phase != RoundPhase.SPAWNING && phase != RoundPhase.CLEARING) return false
        spawnQueue.clear()
        onClearMobs?.invoke()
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

            RoundPhase.CLEARING -> {
                if (activeMobCount() <= 0) {
                    finishCurrentRound()
                }
            }

            else -> Unit
        }
        updateBossBar()
    }

    /** Called every game tick (20 TPS) from the movement/spawn task */
    fun tickFast() {
        if (phase != RoundPhase.SPAWNING) {
            updateBossBar()
            return
        }

        val next = spawnQueue.firstOrNull()
        if (next == null) {
            phase = RoundPhase.CLEARING
        } else if (--next.delayTicks <= 0) {
            spawnQueue.removeFirst()
            onSpawnMob(next.archetype)
            if (spawnQueue.isEmpty()) {
                phase = RoundPhase.CLEARING
            }
        }

        if (phase == RoundPhase.CLEARING && activeMobCount() <= 0) {
            finishCurrentRound()
        }
        updateBossBar()
    }

    private fun enterIntermission(seconds: Int) {
        phase = RoundPhase.INTERMISSION
        currentPhaseTotalSeconds = seconds.coerceAtLeast(1)
        phaseSecondsRemaining = seconds.coerceAtLeast(0)
        broadcast("&ePrep phase started: &6${phaseSecondsRemaining}s &ebefore Round &6${currentRound + 1}&e.")
        updateBossBar()
    }

    private fun beginNextRound() {
        currentRound++
        val definition = RoundSchedule.forRound(currentRound) ?: return
        val scheduledBosses = MobArchetype.bossesForRound(difficulty, currentRound)
            .filter { spawnedBossRounds.add("$currentRound:${it.name}") }

        onlineBluePlayers().forEach { gearManager.topUpWaveConsumables(it) }

        val newIntros = (definition.groups.map { it.archetype } + scheduledBosses)
            .distinct()
            .filter { it.introDescription != null && introducedArchetypes.add(it) }

        broadcast("&6&lRound $currentRound &8/ &7${difficulty.maxWaves} &ehas started! &7(&e${difficulty.displayName}&7)")
        for (archetype in newIntros) {
            broadcast("&c&lNEW ENEMY - ${archetype.displayName}: &7${archetype.introDescription}")
        }
        for (boss in scheduledBosses) {
            broadcast("&4&lBOSS INCOMING: ${boss.displayName}&4&l!")
        }

        Soundial.playAll(Soundial.MatchStarted, 1f)

        spawnQueue.clear()
        roundTotalSpawns = 0
        for (group in definition.groups) {
            val scaledInterval = (group.intervalTicks * difficulty.spawnIntervalMultiplier)
                .roundToInt()
                .coerceAtLeast(1)

            repeat(group.count) { index ->
                val delay = if (index == 0) {
                    group.delayBeforeTicks + scaledInterval
                } else {
                    scaledInterval
                }
                spawnQueue.addLast(QueuedSpawn(group.archetype, delay))
                roundTotalSpawns++
            }
        }

        for (boss in scheduledBosses) {
            spawnQueue.addLast(QueuedSpawn(boss, BOSS_SPAWN_DELAY_TICKS))
            roundTotalSpawns++
        }

        phase = RoundPhase.SPAWNING
        updateBossBar()
    }

    private fun finishCurrentRound() {
        broadcast("&a&lRound $currentRound Cleared!")
        Soundial.playAll(Soundial.RoundOver, 1f)
        onRoundCleared(currentRound, 0)

        if (currentRound >= difficulty.maxWaves) {
            phase = RoundPhase.COMPLETE
            roundTotalSpawns = 0
            updateBossBar()
            broadcast("&6&lVICTORY! &eAll ${difficulty.maxWaves} rounds cleared!")
            GameManager.instance.endMatch(MatchEndReason.BastionWin)
            onAllRoundsCleared()
        } else {
            enterIntermission(INTERMISSION_SECONDS)
        }
    }

    private fun onlineBluePlayers(): List<Player> =
        PlayerManager.instance.findUsersInTeam(Team.Blue)
            .mapNotNull { it.bukkitPlayer }

    private fun broadcast(message: String) {
        onlineBluePlayers().forEach { it.sendMessage(Textial.info.format(message)) }
    }
}