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
        MobWaveProfile(MobArchetype.GRUNT, introRound = 1, baseCount = 5, perRoundGrowth = 1, maxCount = 40, intervalTicks = 14, baseDelayTicks = 0, spotlightMultiplier = 1.2),
        MobWaveProfile(MobArchetype.SWARMER, introRound = 5, baseCount = 8, perRoundGrowth = 1, maxCount = 22, intervalTicks = 7, baseDelayTicks = 20),
        MobWaveProfile(MobArchetype.SPRINTER, introRound = 7, baseCount = 5, perRoundGrowth = 1, maxCount = 16, intervalTicks = 10, baseDelayTicks = 35),
        MobWaveProfile(MobArchetype.BOOMER, introRound = 9, baseCount = 3, perRoundGrowth = 1, maxCount = 10, intervalTicks = 24, baseDelayTicks = 40),
        MobWaveProfile(MobArchetype.BREACHER, introRound = 12, baseCount = 3, perRoundGrowth = 1, maxCount = 10, intervalTicks = 24, baseDelayTicks = 65),
        MobWaveProfile(MobArchetype.SHIFTER, introRound = 15, baseCount = 4, perRoundGrowth = 1, maxCount = 12, intervalTicks = 20, baseDelayTicks = 30),
        MobWaveProfile(MobArchetype.BRUTE, introRound = 20, baseCount = 2, perRoundGrowth = 1, maxCount = 8, intervalTicks = 34, baseDelayTicks = 45),
        MobWaveProfile(MobArchetype.CARRIER, introRound = 22, baseCount = 2, perRoundGrowth = 1, maxCount = 5, intervalTicks = 58, baseDelayTicks = 55),
        MobWaveProfile(MobArchetype.SCORCHER, introRound = 25, baseCount = 4, perRoundGrowth = 1, maxCount = 14, intervalTicks = 24, baseDelayTicks = 65),
        MobWaveProfile(MobArchetype.BOMBARDIER, introRound = 28, baseCount = 2, perRoundGrowth = 1, maxCount = 8, intervalTicks = 42, baseDelayTicks = 35)
    )

    val introRoundByArchetype: Map<MobArchetype, Int> =
        profiles.associate { it.archetype to it.introRound }

    fun getPowerMultiplier(archetype: MobArchetype, round: Int): Double {
        if (archetype.isFinalBoss) {
            val baseRound = when (archetype) {
                MobArchetype.BOSS_WITCH -> 40
                MobArchetype.BOSS_EVOKER -> 60
                MobArchetype.BOSS_VINDICATOR, MobArchetype.BOSS_PHANTOM -> 80
                else -> 40
            }
            if (round <= baseRound) return 1.0
            val repeatSteps = ((round - baseRound) / 20).coerceAtLeast(0)
            return 1.5.pow(repeatSteps)
        }

        val introRound = introRoundByArchetype[archetype] ?: return 1.0
        if (round < introRound) return 1.0
        val doublingSteps = ((round - introRound) / 10).coerceAtLeast(0)
        return 1.25.pow(doublingSteps)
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