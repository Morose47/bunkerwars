package com.jeroenvdg.tntwars.game.gamemodes.ArtilleryDefense

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.player.PlayerManager
import org.bukkit.entity.Player
import kotlin.math.roundToInt

enum class HoldoutDifficulty(
    val displayName: String,
    val startingLives: Int,
    val maxWaves: Int,
    val bountyMultiplier: Double,
    val speedMultiplier: Double = 1.0,
    val spawnIntervalMultiplier: Double = 1.0
) {
    EASY("Easy", 200, 40, 1.2, 0.95, 1.1),
    MEDIUM("Medium", 150, 60, 1.0, 1.0, 1.0),
    HARD("Hard", 100, 80, 0.85, 1.05, 0.9),
    EXTREME("Extreme", 1, 80, 0.8, 1.08, 0.85)
}

data class TestSpawnGroup(
    val archetype: MobArchetype,
    val count: Int,
    val intervalTicks: Int,
    val delayBeforeTicks: Int = 0
)

data class TestRoundDefinition(
    val roundNumber: Int,
    val groups: List<TestSpawnGroup>,
    val clearBonus: Int = 25
)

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
    private val difficulty: HoldoutDifficulty = HoldoutDifficulty.MEDIUM
) {
    companion object {
        const val INITIAL_BUILD_SECONDS = 5
        const val INTERMISSION_SECONDS = 4

        private val TEST_ROUNDS: Map<Int, TestRoundDefinition> = mapOf(
            1 to TestRoundDefinition(
                roundNumber = 1,
                groups = listOf(
                    TestSpawnGroup(archetype = MobArchetype.GRUNT, count = 4, intervalTicks = 12),
                    TestSpawnGroup(archetype = MobArchetype.SWARMER, count = 4, intervalTicks = 6, delayBeforeTicks = 20)
                ),
                clearBonus = 20
            ),
            2 to TestRoundDefinition(
                roundNumber = 2,
                groups = listOf(
                    TestSpawnGroup(archetype = MobArchetype.SPRINTER, count = 3, intervalTicks = 12),
                    TestSpawnGroup(archetype = MobArchetype.BOOMER, count = 2, intervalTicks = 25, delayBeforeTicks = 20),
                    TestSpawnGroup(archetype = MobArchetype.SCORCHER, count = 1, intervalTicks = 15, delayBeforeTicks = 25)
                ),
                clearBonus = 35
            ),
            3 to TestRoundDefinition(
                roundNumber = 3,
                groups = listOf(
                    TestSpawnGroup(archetype = MobArchetype.BRUTE, count = 1, intervalTicks = 15),
                    TestSpawnGroup(archetype = MobArchetype.SHIFTER, count = 2, intervalTicks = 20, delayBeforeTicks = 20),
                    TestSpawnGroup(archetype = MobArchetype.BOMBARDIER, count = 1, intervalTicks = 15, delayBeforeTicks = 25),
                    TestSpawnGroup(archetype = MobArchetype.CARRIER, count = 1, intervalTicks = 15, delayBeforeTicks = 30)
                ),
                clearBonus = 50
            )
        )
    }

    var currentRound: Int = 0
        private set

    var phase: RoundPhase = RoundPhase.IDLE
        private set

    private var phaseSecondsRemaining: Int = 0
    private val spawnQueue: ArrayDeque<QueuedSpawn> = ArrayDeque()
    private val introducedArchetypes: MutableSet<MobArchetype> = mutableSetOf()

    private data class QueuedSpawn(
        val archetype: MobArchetype,
        var delayTicks: Int
    )

    fun start() {
        currentRound = 0
        introducedArchetypes.clear()
        spawnQueue.clear()
        enterIntermission(INITIAL_BUILD_SECONDS)
    }

    fun stop() {
        spawnQueue.clear()
        phase = RoundPhase.IDLE
    }

    fun skipIntermission() {
        if (phase == RoundPhase.INTERMISSION) {
            phaseSecondsRemaining = 0
        }
    }

    /** Called once per second from ArtilleryDefense.onTick() */
    fun tickSecond() {
        when (phase) {
            RoundPhase.INTERMISSION -> {
                if (phaseSecondsRemaining > 0) {
                    broadcast("&eRound &6${currentRound + 1} &estarts in &c${phaseSecondsRemaining}s&e!")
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
    }

    /** Called every game tick (20 TPS) from the movement/spawn task */
    fun tickFast() {
        if (phase != RoundPhase.SPAWNING) return

        val next = spawnQueue.firstOrNull()
        if (next == null) {
            phase = RoundPhase.CLEARING
            return
        }

        if (--next.delayTicks <= 0) {
            spawnQueue.removeFirst()
            onSpawnMob(next.archetype)
        }
    }

    private fun enterIntermission(seconds: Int) {
        phase = RoundPhase.INTERMISSION
        phaseSecondsRemaining = seconds
    }

    private fun beginNextRound() {
        currentRound++
        val definition = TEST_ROUNDS[currentRound] ?: return

        onlineBluePlayers().forEach { gearManager.topUpWaveConsumables(it) }

        val newIntros = definition.groups
            .map { it.archetype }
            .distinct()
            .filter { it.introDescription != null && introducedArchetypes.add(it) }

        broadcast("&6&lRound $currentRound &8/ &7${TEST_ROUNDS.size} &ehas started! &7(&e${difficulty.displayName}&7)")
        for (archetype in newIntros) {
            broadcast("&c&lNEW ENEMY - ${archetype.displayName}: &7${archetype.introDescription}")
        }

        Soundial.playAll(Soundial.MatchStarted, 1f)

        spawnQueue.clear()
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
            }
        }

        phase = RoundPhase.SPAWNING
    }

    private fun finishCurrentRound() {
        val definition = TEST_ROUNDS[currentRound] ?: return
        val scaledBonus = (definition.clearBonus * difficulty.bountyMultiplier).roundToInt()

        broadcast("&a&lRound $currentRound Cleared! &e+${scaledBonus}g &7round bonus")
        Soundial.playAll(Soundial.RoundOver, 1f)
        onRoundCleared(currentRound, scaledBonus)

        if (currentRound >= TEST_ROUNDS.size) {
            phase = RoundPhase.COMPLETE
            broadcast("&6&lTEST COMPLETE! &eAll ${TEST_ROUNDS.size} test rounds cleared!")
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