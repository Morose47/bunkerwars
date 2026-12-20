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
    val clearBonus: Int = 30
)

data class DifficultyModifiers(
    val healthMult: Double,
    val damageMult: Double,
    val speedMult: Double,
    val bonusArmor: Double,
    val knockbackResist: Double,
    val bossCritDamageMult: Double
)

private data class MobWaveProfile(
    val archetype: MobArchetype,
    val introByDifficulty: Map<HoldoutDifficulty, Int>,
    val baseCount: Int,
    val perRoundGrowth: Int,
    val maxCount: Int,
    val intervalTicks: Int,
    val baseDelayTicks: Int,
    val spotlightMultiplier: Double = 1.4
) {
    val minDifficulty: HoldoutDifficulty
        get() = introByDifficulty.keys.minByOrNull { it.ordinal } ?: HoldoutDifficulty.EASY

    fun introRound(difficulty: HoldoutDifficulty): Int? = introByDifficulty[difficulty]
}

object RoundSchedule {
    const val totalRounds: Int = 50

    private val profiles: List<MobWaveProfile> = listOf(
        MobWaveProfile(
            archetype = MobArchetype.GRUNT,
            introByDifficulty = mapOf(
                HoldoutDifficulty.EASY to 1,
                HoldoutDifficulty.NORMAL to 1,
                HoldoutDifficulty.HARD to 1,
                HoldoutDifficulty.EXTREME to 1
            ),
            baseCount = 5, perRoundGrowth = 1, maxCount = 24, intervalTicks = 9, baseDelayTicks = 0, spotlightMultiplier = 1.2
        ),
        MobWaveProfile(
            archetype = MobArchetype.SWARMER,
            introByDifficulty = mapOf(
                HoldoutDifficulty.EASY to 4,
                HoldoutDifficulty.NORMAL to 4,
                HoldoutDifficulty.HARD to 5,
                HoldoutDifficulty.EXTREME to 6
            ),
            baseCount = 6, perRoundGrowth = 1, maxCount = 18, intervalTicks = 5, baseDelayTicks = 10
        ),
        MobWaveProfile(
            archetype = MobArchetype.SPRINTER,
            introByDifficulty = mapOf(
                HoldoutDifficulty.EASY to 7,
                HoldoutDifficulty.NORMAL to 8,
                HoldoutDifficulty.HARD to 10,
                HoldoutDifficulty.EXTREME to 12
            ),
            baseCount = 4, perRoundGrowth = 1, maxCount = 14, intervalTicks = 7, baseDelayTicks = 15
        ),
        MobWaveProfile(
            archetype = MobArchetype.BOOMER,
            introByDifficulty = mapOf(
                HoldoutDifficulty.NORMAL to 13,
                HoldoutDifficulty.HARD to 15,
                HoldoutDifficulty.EXTREME to 18
            ),
            baseCount = 3, perRoundGrowth = 1, maxCount = 8, intervalTicks = 16, baseDelayTicks = 15
        ),
        MobWaveProfile(
            archetype = MobArchetype.BREACHER,
            introByDifficulty = mapOf(
                HoldoutDifficulty.EASY to 15,
                HoldoutDifficulty.NORMAL to 18,
                HoldoutDifficulty.HARD to 21,
                HoldoutDifficulty.EXTREME to 25
            ),
            baseCount = 3, perRoundGrowth = 1, maxCount = 8, intervalTicks = 16, baseDelayTicks = 25
        ),
        MobWaveProfile(
            archetype = MobArchetype.SHIFTER,
            introByDifficulty = mapOf(
                HoldoutDifficulty.NORMAL to 22,
                HoldoutDifficulty.HARD to 26,
                HoldoutDifficulty.EXTREME to 30
            ),
            baseCount = 3, perRoundGrowth = 1, maxCount = 10, intervalTicks = 14, baseDelayTicks = 15
        ),
        MobWaveProfile(
            archetype = MobArchetype.BRUTE,
            introByDifficulty = mapOf(
                HoldoutDifficulty.NORMAL to 26,
                HoldoutDifficulty.HARD to 30,
                HoldoutDifficulty.EXTREME to 35
            ),
            baseCount = 2, perRoundGrowth = 1, maxCount = 6, intervalTicks = 22, baseDelayTicks = 20
        ),
        MobWaveProfile(
            archetype = MobArchetype.CARRIER,
            introByDifficulty = mapOf(
                HoldoutDifficulty.HARD to 34,
                HoldoutDifficulty.EXTREME to 40
            ),
            baseCount = 2, perRoundGrowth = 1, maxCount = 4, intervalTicks = 32, baseDelayTicks = 25
        ),
        MobWaveProfile(
            archetype = MobArchetype.SCORCHER,
            introByDifficulty = mapOf(
                HoldoutDifficulty.HARD to 37,
                HoldoutDifficulty.EXTREME to 44
            ),
            baseCount = 3, perRoundGrowth = 1, maxCount = 10, intervalTicks = 16, baseDelayTicks = 25
        ),
        MobWaveProfile(
            archetype = MobArchetype.BOMBARDIER,
            introByDifficulty = mapOf(
                HoldoutDifficulty.EXTREME to 47
            ),
            baseCount = 2, perRoundGrowth = 1, maxCount = 6, intervalTicks = 26, baseDelayTicks = 20
        )
    )

    private val profileByArchetype: Map<MobArchetype, MobWaveProfile> =
        profiles.associateBy { it.archetype }

    val introRoundByArchetype: Map<MobArchetype, Int> =
        profiles.associate { it.archetype to it.introByDifficulty.values.min() }

    fun introRoundFor(archetype: MobArchetype, difficulty: HoldoutDifficulty): Int? =
        profileByArchetype[archetype]?.introRound(difficulty)

    fun isArchetypeAllowed(archetype: MobArchetype, difficulty: HoldoutDifficulty): Boolean =
        introRoundFor(archetype, difficulty) != null

    fun modifiersFor(difficulty: HoldoutDifficulty): DifficultyModifiers = when (difficulty) {
        HoldoutDifficulty.EASY -> DifficultyModifiers(
            healthMult = 1.0,
            damageMult = 1.0,
            speedMult = 0.95,
            bonusArmor = 0.0,
            knockbackResist = 0.0,
            bossCritDamageMult = 1.0
        )
        HoldoutDifficulty.NORMAL -> DifficultyModifiers(
            healthMult = 1.35,
            damageMult = 1.3,
            speedMult = 1.05,
            bonusArmor = 2.0,
            knockbackResist = 0.3,
            bossCritDamageMult = 0.85
        )
        HoldoutDifficulty.HARD -> DifficultyModifiers(
            healthMult = 1.75,
            damageMult = 1.65,
            speedMult = 1.15,
            bonusArmor = 4.0,
            knockbackResist = 0.55,
            bossCritDamageMult = 0.75
        )
        HoldoutDifficulty.EXTREME -> DifficultyModifiers(
            healthMult = 2.25,
            damageMult = 2.1,
            speedMult = 1.25,
            bonusArmor = 6.0,
            knockbackResist = 0.8,
            bossCritDamageMult = 0.65
        )
    }

    fun bossEncoreRounds(archetype: MobArchetype, difficulty: HoldoutDifficulty): Set<Int> {
        if (difficulty != HoldoutDifficulty.EXTREME) return emptySet()
        return when (archetype) {
            MobArchetype.BOSS_WITCH -> setOf(35, 45)
            MobArchetype.BOSS_EVOKER -> setOf(42)
            MobArchetype.BOSS_VINDICATOR -> setOf(48)
            else -> emptySet()
        }
    }

    fun bossEncoresForRound(difficulty: HoldoutDifficulty, round: Int): List<MobArchetype> {
        if (difficulty != HoldoutDifficulty.EXTREME) return emptyList()
        return listOf(
            MobArchetype.BOSS_WITCH,
            MobArchetype.BOSS_EVOKER,
            MobArchetype.BOSS_VINDICATOR
        ).filter { round in bossEncoreRounds(it, difficulty) }
    }

    fun getPowerMultiplier(
        archetype: MobArchetype,
        round: Int,
        maxRound: Int = totalRounds,
        difficulty: HoldoutDifficulty = HoldoutDifficulty.EXTREME
    ): Double {
        if (archetype.isFinalBoss) {
            val baseRound = when (archetype) {
                MobArchetype.BOSS_WITCH -> 20
                MobArchetype.BOSS_EVOKER -> 30
                MobArchetype.BOSS_VINDICATOR -> 40
                MobArchetype.BOSS_PHANTOM -> 50
                else -> maxRound
            }
            if (round <= baseRound) return 1.0
            val encoreIndex = bossEncoreRounds(archetype, difficulty).count { it <= round }
            return if (encoreIndex > 0) 1.2.pow(encoreIndex) else 1.0
        }

        val introRound = introRoundFor(archetype, difficulty) ?: return 1.0
        if (round < introRound) return 1.0

        val stepInterval = when {
            maxRound <= 20 -> 5
            maxRound <= 30 -> 6
            maxRound <= 40 -> 7
            else -> 8
        }
        val steps = ((round - introRound) / stepInterval).coerceAtLeast(0)
        return 1.25.pow(steps)
    }

    fun forRound(
        round: Int,
        maxRound: Int = totalRounds,
        difficulty: HoldoutDifficulty = HoldoutDifficulty.EXTREME
    ): RoundDefinition? {
        val effectiveMax = maxRound.coerceAtLeast(1)
        if (round !in 1..effectiveMax) return null

        val activeProfiles = profiles.mapNotNull { profile ->
            val intro = profile.introRound(difficulty)
            if (intro != null && intro <= round) profile to intro else null
        }

        val groups = activeProfiles.mapIndexed { idx, (profile, intro) ->
            val roundsActive = round - intro
            val isSpotlight = round == intro || round == effectiveMax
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
                delayBeforeTicks = profile.baseDelayTicks + (idx * 3)
            )
        }

        val clearBonus = 30 + (round * 16) + if (round % 5 == 0) round * 8 else 0
        return RoundDefinition(
            roundNumber = round,
            groups = groups,
            clearBonus = clearBonus
        )
    }
}