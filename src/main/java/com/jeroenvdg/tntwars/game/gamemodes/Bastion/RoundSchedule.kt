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
            baseCount = 5, perRoundGrowth = 1, maxCount = 24, intervalTicks = 8, baseDelayTicks = 0, spotlightMultiplier = 1.2
        ),
        MobWaveProfile(
            archetype = MobArchetype.SWARMER,
            introByDifficulty = mapOf(
                HoldoutDifficulty.EASY to 4,
                HoldoutDifficulty.NORMAL to 4,
                HoldoutDifficulty.HARD to 5,
                HoldoutDifficulty.EXTREME to 6
            ),
            baseCount = 6, perRoundGrowth = 1, maxCount = 18, intervalTicks = 4, baseDelayTicks = 8
        ),
        MobWaveProfile(
            archetype = MobArchetype.SPRINTER,
            introByDifficulty = mapOf(
                HoldoutDifficulty.EASY to 7,
                HoldoutDifficulty.NORMAL to 8,
                HoldoutDifficulty.HARD to 10,
                HoldoutDifficulty.EXTREME to 12
            ),
            baseCount = 4, perRoundGrowth = 1, maxCount = 14, intervalTicks = 6, baseDelayTicks = 10
        ),
        MobWaveProfile(
            archetype = MobArchetype.BOOMER,
            introByDifficulty = mapOf(
                HoldoutDifficulty.NORMAL to 13,
                HoldoutDifficulty.HARD to 15,
                HoldoutDifficulty.EXTREME to 18
            ),
            baseCount = 3, perRoundGrowth = 1, maxCount = 8, intervalTicks = 14, baseDelayTicks = 12
        ),
        MobWaveProfile(
            archetype = MobArchetype.BREACHER,
            introByDifficulty = mapOf(
                HoldoutDifficulty.EASY to 15,
                HoldoutDifficulty.NORMAL to 18,
                HoldoutDifficulty.HARD to 21,
                HoldoutDifficulty.EXTREME to 25
            ),
            baseCount = 2, perRoundGrowth = 1, maxCount = 7, intervalTicks = 15, baseDelayTicks = 18
        ),
        MobWaveProfile(
            archetype = MobArchetype.SHIFTER,
            introByDifficulty = mapOf(
                HoldoutDifficulty.NORMAL to 22,
                HoldoutDifficulty.HARD to 26,
                HoldoutDifficulty.EXTREME to 30
            ),
            baseCount = 3, perRoundGrowth = 1, maxCount = 10, intervalTicks = 12, baseDelayTicks = 12
        ),
        MobWaveProfile(
            archetype = MobArchetype.BRUTE,
            introByDifficulty = mapOf(
                HoldoutDifficulty.NORMAL to 26,
                HoldoutDifficulty.HARD to 30,
                HoldoutDifficulty.EXTREME to 35
            ),
            baseCount = 2, perRoundGrowth = 1, maxCount = 6, intervalTicks = 18, baseDelayTicks = 15
        ),
        MobWaveProfile(
            archetype = MobArchetype.CARRIER,
            introByDifficulty = mapOf(
                HoldoutDifficulty.HARD to 34,
                HoldoutDifficulty.EXTREME to 40
            ),
            baseCount = 2, perRoundGrowth = 1, maxCount = 4, intervalTicks = 26, baseDelayTicks = 18
        ),
        MobWaveProfile(
            archetype = MobArchetype.SCORCHER,
            introByDifficulty = mapOf(
                HoldoutDifficulty.HARD to 37,
                HoldoutDifficulty.EXTREME to 44
            ),
            baseCount = 3, perRoundGrowth = 1, maxCount = 10, intervalTicks = 14, baseDelayTicks = 18
        ),
        MobWaveProfile(
            archetype = MobArchetype.BOMBARDIER,
            introByDifficulty = mapOf(
                HoldoutDifficulty.EXTREME to 47
            ),
            baseCount = 2, perRoundGrowth = 1, maxCount = 6, intervalTicks = 22, baseDelayTicks = 15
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
            bossCritDamageMult = 0.95
        )
        HoldoutDifficulty.HARD -> DifficultyModifiers(
            healthMult = 1.65,
            damageMult = 1.55,
            speedMult = 1.15,
            bonusArmor = 3.0,
            knockbackResist = 0.45,
            bossCritDamageMult = 0.95
        )
        HoldoutDifficulty.EXTREME -> DifficultyModifiers(
            healthMult = 1.85,
            damageMult = 1.85,
            speedMult = 1.28,
            bonusArmor = 4.0,
            knockbackResist = 0.55,
            bossCritDamageMult = 0.95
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
            return if (encoreIndex > 0) 1.12.pow(encoreIndex) else 1.0
        }

        val introRound = introRoundFor(archetype, difficulty) ?: return 1.0
        if (round < introRound) return 1.0

        // Give Breachers a grace window on debut so iron-gear teams aren't bricked immediately
        val effectiveRound = if (archetype == MobArchetype.BREACHER && difficulty == HoldoutDifficulty.EXTREME) {
            (round - 3).coerceAtLeast(introRound)
        } else {
            round
        }

        val stepInterval = when {
            maxRound <= 20 -> 5
            maxRound <= 30 -> 6
            maxRound <= 40 -> 7
            else -> 8
        }
        val steps = ((effectiveRound - introRound) / stepInterval).coerceAtLeast(0)
        val base = if (archetype == MobArchetype.BREACHER) 1.15 else 1.22
        return base.pow(steps)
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
                delayBeforeTicks = profile.baseDelayTicks + (idx * 2)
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