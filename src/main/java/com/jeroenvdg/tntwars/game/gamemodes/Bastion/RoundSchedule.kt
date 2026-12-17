package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import kotlin.math.pow

data class SpawnGroup(
    val archetype: MobArchetype,
    val count: Int,
    val intervalTicks: Int,
    val delayBeforeTicks: Int = 0
)

data class RoundDefinition(
    val roundNumber: Int,
    val groups: List<SpawnGroup>,
    val clearBonus: Int = 25
)

private data class MobWaveProfile(
    val archetype: MobArchetype,
    val introRound: Int,
    val baseCount: Int,
    val perRoundGrowth: Int,
    val maxCount: Int,
    val intervalTicks: Int,
    val baseDelayTicks: Int,
    val spotlightMultiplier: Double = 1.6
)

object RoundSchedule {
    const val totalRounds: Int = 80

    private val profiles: List<MobWaveProfile> = listOf(
        MobWaveProfile(MobArchetype.GRUNT, introRound = 1, baseCount = 5, perRoundGrowth = 2, maxCount = 32, intervalTicks = 14, baseDelayTicks = 0, spotlightMultiplier = 1.2),
        MobWaveProfile(MobArchetype.SWARMER, introRound = 5, baseCount = 10, perRoundGrowth = 2, maxCount = 28, intervalTicks = 6, baseDelayTicks = 20),
        MobWaveProfile(MobArchetype.SPRINTER, introRound = 7, baseCount = 7, perRoundGrowth = 1, maxCount = 20, intervalTicks = 9, baseDelayTicks = 20),
        MobWaveProfile(MobArchetype.BOOMER, introRound = 10, baseCount = 4, perRoundGrowth = 1, maxCount = 16, intervalTicks = 20, baseDelayTicks = 25),
        MobWaveProfile(MobArchetype.BREACHER, introRound = 10, baseCount = 4, perRoundGrowth = 1, maxCount = 16, intervalTicks = 20, baseDelayTicks = 25),
        MobWaveProfile(MobArchetype.SHIFTER, introRound = 15, baseCount = 5, perRoundGrowth = 1, maxCount = 16, intervalTicks = 19, baseDelayTicks = 25),
        MobWaveProfile(MobArchetype.BRUTE, introRound = 18, baseCount = 3, perRoundGrowth = 1, maxCount = 12, intervalTicks = 30, baseDelayTicks = 25),
        MobWaveProfile(MobArchetype.CARRIER, introRound = 20, baseCount = 2, perRoundGrowth = 1, maxCount = 8, intervalTicks = 52, baseDelayTicks = 30),
        MobWaveProfile(MobArchetype.BOMBARDIER, introRound = 25, baseCount = 3, perRoundGrowth = 1, maxCount = 10, intervalTicks = 40, baseDelayTicks = 30),
        MobWaveProfile(MobArchetype.SCORCHER, introRound = 25, baseCount = 6, perRoundGrowth = 1, maxCount = 18, intervalTicks = 21, baseDelayTicks = 25)
    )

    val introRoundByArchetype: Map<MobArchetype, Int> =
        profiles.associate { it.archetype to it.introRound }

    fun getPowerMultiplier(archetype: MobArchetype, round: Int): Double {
        if (archetype.isFinalBoss) {
            val baseRound = when (archetype) {
                MobArchetype.BOSS_WITCH -> 40
                MobArchetype.BOSS_EVOKER -> 60
                MobArchetype.BOSS_WARDEN, MobArchetype.BOSS_WITHER -> 80
                else -> 40
            }
            if (round <= baseRound) return 1.0
            val repeatSteps = ((round - baseRound) / 20).coerceAtLeast(0)
            return 2.0.pow(repeatSteps)
        }

        val introRound = introRoundByArchetype[archetype] ?: return 1.0
        if (round < introRound) return 1.0
        val doublingSteps = ((round - introRound) / 10).coerceAtLeast(0)
        return 2.0.pow(doublingSteps)
    }

    fun forRound(round: Int, maxRound: Int = totalRounds): RoundDefinition? {
        val effectiveMax = maxRound.coerceIn(1, totalRounds)
        if (round !in 1..effectiveMax) return null

        val activeProfiles = profiles.filter { it.introRound <= round }
        val groups = activeProfiles.mapIndexed { idx, profile ->
            val roundsActive = round - profile.introRound
            val isSpotlight = round == profile.introRound || round == effectiveMax
            val rawCount = profile.baseCount + (roundsActive * profile.perRoundGrowth)
            val scaledCount = if (isSpotlight) {
                (rawCount * profile.spotlightMultiplier).toInt().coerceAtLeast(profile.baseCount)
            } else {
                rawCount
            }

            SpawnGroup(
                archetype = profile.archetype,
                count = scaledCount.coerceAtMost(profile.maxCount),
                intervalTicks = profile.intervalTicks,
                delayBeforeTicks = profile.baseDelayTicks + (idx * 5)
            )
        }

        val clearBonus = 20 + (round * 12) + if (round % 5 == 0) round * 5 else 0
        return RoundDefinition(
            roundNumber = round,
            groups = groups,
            clearBonus = clearBonus
        )
    }
}