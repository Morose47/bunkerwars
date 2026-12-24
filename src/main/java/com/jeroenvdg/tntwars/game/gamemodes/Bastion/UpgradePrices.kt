package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import kotlin.math.pow
import kotlin.math.roundToInt

enum class UpgradeCategory {
    EFFECTS,
    TNT,
    ENCHANTS,
    ATTRIBUTES,
    IRON_GOLEM,
    SPLASH_POTIONS
}

object UpgradePrices {
    const val STARTING_GOLD = 60

    // Category unlock rounds (campaign progression schedule)
    const val UNLOCK_ROUND_EFFECTS = 6
    const val UNLOCK_ROUND_TNT = 12
    const val UNLOCK_ROUND_SPLASH_POTIONS = 15
    const val UNLOCK_ROUND_ENCHANTS = 18
    const val UNLOCK_ROUND_ATTRIBUTES = 25
    const val UNLOCK_ROUND_IRON_GOLEM = 14

    // Gear round milestones
    const val UNLOCK_ROUND_CROSSBOW = 6
    const val UNLOCK_ROUND_IRON_GEAR = 6
    const val UNLOCK_ROUND_DIAMOND_GEAR = 10
    const val UNLOCK_ROUND_NETHERITE_GEAR = 15

    // Max tiers — Effects & Regeneration (campaign baselines)
    const val MAX_SPEED_TIER = 2
    const val MAX_RESISTANCE_TIER = 3
    const val MAX_STRENGTH_TIER = 6
    const val MAX_REGENERATION_TIER = 3

    // Max tiers — TNT & Ordnance (campaign baselines)
    const val MAX_TNT_DAMAGE_TIER = 3
    const val MAX_HOMING_MISSILE_TIER = 4 // 20%, 40%, 60%, 80% accuracy
    const val MAX_DISPENSER_TNT_TIER = 3 // +96 TNT per tier: 288 -> 384 -> 480 -> 576 (64 x 9)
    const val MAX_CONCUSSION_TNT_TIER = 4 // Tiers 1-2: Normal+, Tiers 3-4: Hard+

    // Max tiers — Enchantments (campaign baselines)
    const val MAX_SHARPNESS_TIER = 6
    const val MAX_POWER_TIER = 6
    const val MAX_PROTECTION_TIER = 4
    const val MAX_SWEEPING_EDGE_TIER = 4
    const val MAX_PIERCING_TIER = 5
    const val MAX_QUICK_CHARGE_TIER = 3

    // Max tiers — Endgame Attributes (campaign baselines)
    const val MAX_MAX_HEALTH_TIER = 5 // +2 HP (1 heart) per tier -> up to +10 HP (5 hearts)
    const val MAX_MOVE_SPEED_TIER = 4 // +5% move speed per tier -> up to +20%
    const val MAX_ATTACK_DAMAGE_TIER = 5 // +6% melee damage per tier -> up to +30%
    const val MAX_TOUGHNESS_TIER = 4 // +2.0 armor toughness per tier -> up to +8.0
    const val MAX_ATTACK_SPEED_TIER = 5 // +8% attack speed per tier -> up to +40%

    // Freeplay tier expansion caps (rounds 51-250)
    const val FREEPLAY_STRENGTH_BONUS_TIERS = 4
    const val FREEPLAY_ATTRIBUTE_BONUS_TIERS = 10
    const val FREEPLAY_TNT_BONUS_TIERS = 2
    const val FREEPLAY_TNT_COUNT_BONUS_TIERS = 3

    // Shared-pool Dispenser Reload coin sink
    const val DISPENSER_RELOAD_BASE_COST = 480
    const val DISPENSER_RELOAD_INTERVAL_CAMPAIGN = 3
    const val DISPENSER_RELOAD_INTERVAL_FREEPLAY = 1
    const val DISPENSER_RELOAD_GROWTH = 1.5
    const val MAX_CAMPAIGN_RELOAD_COST = 6_000
    const val MAX_FREEPLAY_RELOAD_COST = 15_000

    // Base gear & utility prices (tuned so solo caps land ~1-2 rounds before final boss)
    const val BOW_UNLOCK = 115
    const val AXE_UNLOCK = 135
    const val SHIELD_UNLOCK = 150
    const val CROSSBOW_UNLOCK = 360
    const val CONCUSSION_TNT = 460 // Kept for backwards-compatible tier-1 reference
    const val INFINITY_BOW = 560
    const val IRON_GOLEM_BASE_COST = 360

    /**
     * Uncapped-lobby-safe multiplier:
     * - 1 player -> 1.00x (solo baseline, never inflated)
     * - 2 players -> ~1.14x
     * - 4 players -> ~1.31x
     * - 8 players -> ~1.58x
     * - 20+ players -> clamped at 1.85x so huge lobbies never hit absurd prices
     */
    fun dynamicMultiplier(playerCount: Int): Double {
        val extraPlayers = (playerCount - 1).coerceAtLeast(0)
        if (extraPlayers == 0) return 1.0
        val raw = 1.0 + 0.14 * extraPlayers.toDouble().pow(0.72)
        return raw.coerceIn(1.0, 1.85)
    }

    fun scaleCost(baseCost: Int, playerCount: Int = 1): Int {
        if (baseCost <= 0) return 0
        return (baseCost * dynamicMultiplier(playerCount)).roundToInt().coerceAtLeast(1)
    }

    fun isFreeplayRound(round: Int, difficulty: HoldoutDifficulty): Boolean =
            round > difficulty.maxWaves

    fun freeplayTierMultiplier(round: Int, difficulty: HoldoutDifficulty): Double {
        if (!isFreeplayRound(round, difficulty)) return 1.0
        val steps = (round - difficulty.maxWaves) / 10
        return (1.0 + steps * 0.12).coerceAtMost(2.5)
    }

    // --- Difficulty Gates & Freeplay Unlocks ---

    fun maxArmorTier(difficulty: HoldoutDifficulty, round: Int = 1): ArmorTier {
        if (isFreeplayRound(round, difficulty)) return ArmorTier.NETHERITE
        return when (difficulty) {
            HoldoutDifficulty.EASY -> ArmorTier.IRON
            HoldoutDifficulty.NORMAL -> ArmorTier.DIAMOND
            HoldoutDifficulty.HARD, HoldoutDifficulty.EXTREME -> ArmorTier.NETHERITE
        }
    }

    fun maxWeaponTier(difficulty: HoldoutDifficulty, round: Int = 1): WeaponTier {
        if (isFreeplayRound(round, difficulty)) return WeaponTier.NETHERITE
        return when (difficulty) {
            HoldoutDifficulty.EASY, HoldoutDifficulty.NORMAL -> WeaponTier.DIAMOND
            HoldoutDifficulty.HARD, HoldoutDifficulty.EXTREME -> WeaponTier.NETHERITE
        }
    }

    fun isArmorAllowed(tier: ArmorTier, difficulty: HoldoutDifficulty, round: Int = 1): Boolean =
            isFreeplayRound(round, difficulty) ||
                    tier.ordinal <= maxArmorTier(difficulty, round).ordinal

    fun isWeaponAllowed(tier: WeaponTier, difficulty: HoldoutDifficulty, round: Int = 1): Boolean =
            isFreeplayRound(round, difficulty) ||
                    tier.ordinal <= maxWeaponTier(difficulty, round).ordinal

    fun isCategoryUnlocked(
            category: UpgradeCategory,
            round: Int,
            difficulty: HoldoutDifficulty
    ): Boolean {
        if (isFreeplayRound(round, difficulty)) return true

        val requiredRound =
                when (category) {
                    UpgradeCategory.EFFECTS -> UNLOCK_ROUND_EFFECTS
                    UpgradeCategory.TNT -> UNLOCK_ROUND_TNT
                    UpgradeCategory.SPLASH_POTIONS -> UNLOCK_ROUND_SPLASH_POTIONS
                    UpgradeCategory.ENCHANTS -> UNLOCK_ROUND_ENCHANTS
                    UpgradeCategory.ATTRIBUTES -> UNLOCK_ROUND_ATTRIBUTES
                    UpgradeCategory.IRON_GOLEM -> UNLOCK_ROUND_IRON_GOLEM
                }
        if (round < requiredRound) return false

        return when (category) {
            UpgradeCategory.EFFECTS,
            UpgradeCategory.TNT,
            UpgradeCategory.SPLASH_POTIONS,
            UpgradeCategory.ENCHANTS -> difficulty != HoldoutDifficulty.EASY
            UpgradeCategory.ATTRIBUTES ->
                    difficulty == HoldoutDifficulty.HARD || difficulty == HoldoutDifficulty.EXTREME
            UpgradeCategory.IRON_GOLEM -> true
        }
    }

    fun maxEffectTier(difficulty: HoldoutDifficulty, round: Int = 1): Int {
        if (isFreeplayRound(round, difficulty)) return MAX_STRENGTH_TIER
        return when (difficulty) {
            HoldoutDifficulty.EASY -> 0
            HoldoutDifficulty.NORMAL -> 2
            HoldoutDifficulty.HARD -> 3
            HoldoutDifficulty.EXTREME -> MAX_STRENGTH_TIER
        }
    }

    fun maxStrengthTier(difficulty: HoldoutDifficulty, round: Int = 1): Int {
        val base =
                if (isFreeplayRound(round, difficulty)) {
                    MAX_STRENGTH_TIER
                } else {
                    maxEffectTier(difficulty, round)
                }
        if (!isFreeplayRound(round, difficulty)) return base
        val bonus = ((round - difficulty.maxWaves) / 15).coerceAtMost(FREEPLAY_STRENGTH_BONUS_TIERS)
        return base + bonus
    }

    fun maxTntTier(difficulty: HoldoutDifficulty, round: Int = 1): Int {
        val base =
                if (isFreeplayRound(round, difficulty)) {
                    MAX_TNT_DAMAGE_TIER
                } else {
                    when (difficulty) {
                        HoldoutDifficulty.EASY -> 0
                        HoldoutDifficulty.NORMAL -> 2
                        HoldoutDifficulty.HARD, HoldoutDifficulty.EXTREME -> MAX_TNT_DAMAGE_TIER
                    }
                }
        if (!isFreeplayRound(round, difficulty)) return base
        val bonus = ((round - difficulty.maxWaves) / 20).coerceAtMost(FREEPLAY_TNT_BONUS_TIERS)
        return (base + bonus).coerceAtMost(MAX_TNT_DAMAGE_TIER + FREEPLAY_TNT_BONUS_TIERS)
    }

    fun maxDispenserTntTier(difficulty: HoldoutDifficulty, round: Int = 1): Int {
        if (!isFreeplayRound(round, difficulty)) return MAX_DISPENSER_TNT_TIER
        val bonus =
                ((round - difficulty.maxWaves) / 15).coerceAtMost(FREEPLAY_TNT_COUNT_BONUS_TIERS)
        return MAX_DISPENSER_TNT_TIER + bonus
    }

    fun maxConcussionTntTier(difficulty: HoldoutDifficulty, round: Int = 1): Int {
        if (isFreeplayRound(round, difficulty)) return MAX_CONCUSSION_TNT_TIER
        return when (difficulty) {
            HoldoutDifficulty.EASY -> 0
            HoldoutDifficulty.NORMAL -> 2
            HoldoutDifficulty.HARD, HoldoutDifficulty.EXTREME -> MAX_CONCUSSION_TNT_TIER
        }
    }

    fun maxEnchantTier(difficulty: HoldoutDifficulty, round: Int = 1): Int {
        if (isFreeplayRound(round, difficulty)) return MAX_SHARPNESS_TIER
        return when (difficulty) {
            HoldoutDifficulty.EASY -> 0
            HoldoutDifficulty.NORMAL -> 2
            HoldoutDifficulty.HARD -> 4
            HoldoutDifficulty.EXTREME -> MAX_SHARPNESS_TIER
        }
    }

    fun maxAttributeTier(difficulty: HoldoutDifficulty, round: Int = 1): Int {
        val base =
                if (isFreeplayRound(round, difficulty)) {
                    MAX_MAX_HEALTH_TIER
                } else {
                    when (difficulty) {
                        HoldoutDifficulty.EASY, HoldoutDifficulty.NORMAL -> 0
                        HoldoutDifficulty.HARD -> 2
                        HoldoutDifficulty.EXTREME -> MAX_MAX_HEALTH_TIER
                    }
                }
        if (!isFreeplayRound(round, difficulty)) return base
        val bonus =
                ((round - difficulty.maxWaves) / 12).coerceAtMost(FREEPLAY_ATTRIBUTE_BONUS_TIERS)
        return base + bonus
    }

    // --- Shared-Pool Dispenser Reload Sink ---

    fun dispenserReloadInterval(round: Int, difficulty: HoldoutDifficulty): Int =
            if (isFreeplayRound(round, difficulty)) {
                DISPENSER_RELOAD_INTERVAL_FREEPLAY
            } else {
                DISPENSER_RELOAD_INTERVAL_CAMPAIGN
            }

    fun canBuyDispenserReload(
            round: Int,
            difficulty: HoldoutDifficulty,
            lastPurchaseRound: Int? = null
    ): Boolean {
        if (isFreeplayRound(round, difficulty)) return true
        val interval = DISPENSER_RELOAD_INTERVAL_CAMPAIGN
        val last =
                lastPurchaseRound ?: return true // first purchase allowed once category is unlocked
        return round >= last + interval
    }

    fun dispenserReloadCost(
            purchaseCount: Int,
            playerCount: Int = 1,
            round: Int = 1,
            difficulty: HoldoutDifficulty = HoldoutDifficulty.NORMAL
    ): Int {
        val exp = purchaseCount.coerceAtLeast(0)
        val raw = DISPENSER_RELOAD_BASE_COST * DISPENSER_RELOAD_GROWTH.pow(exp)
        // Shared bank: dampen co-op inflation so squads aren't double-taxed
        val teamFactor = 1.0 + (dynamicMultiplier(playerCount) - 1.0) * 0.35
        val isFreeplay = isFreeplayRound(round, difficulty)
        val cap = if (isFreeplay) MAX_FREEPLAY_RELOAD_COST else MAX_CAMPAIGN_RELOAD_COST
        return (raw * teamFactor).roundToInt().coerceIn(DISPENSER_RELOAD_BASE_COST, cap)
    }

    // --- Gear & Round Requirements ---

    fun weaponCost(tier: WeaponTier, playerCount: Int = 1): Int =
            scaleCost(
                    when (tier) {
                        WeaponTier.WOOD -> 0
                        WeaponTier.STONE -> 90
                        WeaponTier.IRON -> 235
                        WeaponTier.DIAMOND -> 510
                        WeaponTier.NETHERITE -> 860
                    },
                    playerCount
            )

    fun armorCost(tier: ArmorTier, playerCount: Int = 1): Int =
            scaleCost(
                    when (tier) {
                        ArmorTier.LEATHER -> 0
                        ArmorTier.COPPER -> 115
                        ArmorTier.IRON -> 560
                        ArmorTier.DIAMOND -> 980
                        ArmorTier.NETHERITE -> 1520
                    },
                    playerCount
            )

    fun requiredRoundForWeapon(tier: WeaponTier): Int =
            when (tier) {
                WeaponTier.WOOD, WeaponTier.STONE -> 1
                WeaponTier.IRON -> UNLOCK_ROUND_IRON_GEAR
                WeaponTier.DIAMOND -> UNLOCK_ROUND_DIAMOND_GEAR
                WeaponTier.NETHERITE -> UNLOCK_ROUND_NETHERITE_GEAR
            }

    fun requiredRoundForArmor(tier: ArmorTier): Int =
            when (tier) {
                ArmorTier.LEATHER, ArmorTier.COPPER -> 1
                ArmorTier.IRON -> UNLOCK_ROUND_IRON_GEAR
                ArmorTier.DIAMOND -> UNLOCK_ROUND_DIAMOND_GEAR
                ArmorTier.NETHERITE -> UNLOCK_ROUND_NETHERITE_GEAR
            }

    // --- Iron Golem Batch Pricing & Stats ---

    fun ironGolemCost(nextBatch: Int, playerCount: Int = 1): Int {
        val step = (nextBatch - 1).coerceAtLeast(0)
        return scaleCost(IRON_GOLEM_BASE_COST + step * 430, playerCount)
    }

    fun ironGolemHealth(batch: Int): Double = 150.0 * (1.0 + (batch.coerceAtLeast(1) - 1) * 0.30)

    fun ironGolemDamage(batch: Int): Double = 17.0 * (1.0 + (batch.coerceAtLeast(1) - 1) * 0.25)

    // --- Potion Effect & Regeneration Prices (nextTier = 1..maxTier) ---

    fun speedCost(nextTier: Int, playerCount: Int = 1): Int =
            scaleCost(135 + (nextTier - 1).coerceAtLeast(0) * 105, playerCount)

    fun resistanceCost(nextTier: Int, playerCount: Int = 1): Int =
            scaleCost(210 + (nextTier - 1).coerceAtLeast(0) * 165, playerCount)

    fun strengthCost(
            nextTier: Int,
            playerCount: Int = 1,
            round: Int = 1,
            difficulty: HoldoutDifficulty = HoldoutDifficulty.NORMAL
    ): Int {
        val base = 195 + (nextTier - 1).coerceAtLeast(0) * 140
        val scaled = (base * freeplayTierMultiplier(round, difficulty)).roundToInt()
        return scaleCost(scaled, playerCount)
    }

    fun regenerationCost(nextTier: Int, playerCount: Int = 1): Int =
            scaleCost(200 + (nextTier - 1).coerceAtLeast(0) * 155, playerCount)

    // --- TNT & Ordnance Prices & Scaling ---

    fun tntDamageCost(
            nextTier: Int,
            playerCount: Int = 1,
            round: Int = 1,
            difficulty: HoldoutDifficulty = HoldoutDifficulty.NORMAL
    ): Int {
        val base = 245 + (nextTier - 1).coerceAtLeast(0) * 160
        val scaled = (base * freeplayTierMultiplier(round, difficulty)).roundToInt()
        return scaleCost(scaled, playerCount)
    }

    fun dispenserTntCost(nextTier: Int, playerCount: Int = 1): Int =
            scaleCost(300 + (nextTier - 1).coerceAtLeast(0) * 220, playerCount)

    fun dispenserTntAmount(tier: Int, maxTier: Int = MAX_DISPENSER_TNT_TIER): Int =
            288 + tier.coerceIn(0, maxTier.coerceAtLeast(MAX_DISPENSER_TNT_TIER)) * 96

    fun homingMissileCost(nextTier: Int, playerCount: Int = 1): Int =
            scaleCost(275 + (nextTier - 1).coerceAtLeast(0) * 180, playerCount)

    fun homingMissileAccuracy(tier: Int): Double =
            (tier.coerceIn(0, MAX_HOMING_MISSILE_TIER) * 0.20)

    fun concussionTntCost(nextTier: Int, playerCount: Int = 1): Int =
            scaleCost(
                    when (nextTier.coerceAtLeast(1)) {
                        1 -> CONCUSSION_TNT
                        2 -> 740
                        3 -> 1060
                        else -> 1420
                    },
                    playerCount
            )

    fun concussionTntCost(playerCount: Int = 1): Int =
            concussionTntCost(nextTier = 1, playerCount = playerCount)

    fun concussionResistanceShred(tier: Int): Double =
            (tier.coerceIn(0, MAX_CONCUSSION_TNT_TIER) * 0.20)

    // --- Enchantment Prices (nextTier = 1..maxTier) ---

    fun sharpnessCost(nextTier: Int, playerCount: Int = 1): Int =
            scaleCost(280 + (nextTier - 1).coerceAtLeast(0) * 140, playerCount)

    fun powerCost(nextTier: Int, playerCount: Int = 1): Int =
            scaleCost(280 + (nextTier - 1).coerceAtLeast(0) * 140, playerCount)

    fun protectionCost(nextTier: Int, playerCount: Int = 1): Int =
            scaleCost(340 + (nextTier - 1).coerceAtLeast(0) * 195, playerCount)

    fun sweepingEdgeCost(nextTier: Int, playerCount: Int = 1): Int =
            scaleCost(300 + (nextTier - 1).coerceAtLeast(0) * 160, playerCount)

    fun piercingCost(nextTier: Int, playerCount: Int = 1): Int =
            scaleCost(250 + (nextTier - 1).coerceAtLeast(0) * 120, playerCount)

    fun quickChargeCost(nextTier: Int, playerCount: Int = 1): Int =
            scaleCost(350 + (nextTier - 1).coerceAtLeast(0) * 200, playerCount)

    fun infinityBowCost(playerCount: Int = 1): Int = scaleCost(INFINITY_BOW, playerCount)

    // --- Endgame Attribute Upgrade Prices & Stat Values (nextTier = 1..maxTier) ---

    fun maxHealthCost(
            nextTier: Int,
            playerCount: Int = 1,
            round: Int = 1,
            difficulty: HoldoutDifficulty = HoldoutDifficulty.NORMAL
    ): Int {
        val base = 490 + (nextTier - 1).coerceAtLeast(0) * 225
        val scaled = (base * freeplayTierMultiplier(round, difficulty)).roundToInt()
        return scaleCost(scaled, playerCount)
    }

    fun maxHealthBonusHp(tier: Int, maxTier: Int = MAX_MAX_HEALTH_TIER): Double =
            tier.coerceIn(0, maxTier.coerceAtLeast(MAX_MAX_HEALTH_TIER)) *
                    2.0 // +2 HP (1 heart) per tier

    fun moveSpeedCost(nextTier: Int, playerCount: Int = 1): Int =
            scaleCost(430 + (nextTier - 1).coerceAtLeast(0) * 185, playerCount)

    fun moveSpeedBonusMultiplier(tier: Int): Double =
            tier.coerceIn(0, MAX_MOVE_SPEED_TIER) * 0.05 // +5% speed per tier

    fun attackDamageCost(
            nextTier: Int,
            playerCount: Int = 1,
            round: Int = 1,
            difficulty: HoldoutDifficulty = HoldoutDifficulty.NORMAL
    ): Int {
        val base = 530 + (nextTier - 1).coerceAtLeast(0) * 235
        val scaled = (base * freeplayTierMultiplier(round, difficulty)).roundToInt()
        return scaleCost(scaled, playerCount)
    }

    fun attackDamageBonusMultiplier(tier: Int, maxTier: Int = MAX_ATTACK_DAMAGE_TIER): Double =
            tier.coerceIn(0, maxTier.coerceAtLeast(MAX_ATTACK_DAMAGE_TIER)) *
                    0.06 // +6% melee damage per tier

    fun toughnessCost(nextTier: Int, playerCount: Int = 1): Int =
            scaleCost(450 + (nextTier - 1).coerceAtLeast(0) * 200, playerCount)

    fun toughnessBonusValue(tier: Int): Double =
            tier.coerceIn(0, MAX_TOUGHNESS_TIER) * 2.0 // +2.0 toughness per tier

    fun attackSpeedCost(nextTier: Int, playerCount: Int = 1): Int =
            scaleCost(395 + (nextTier - 1).coerceAtLeast(0) * 175, playerCount)

    fun attackSpeedBonusMultiplier(tier: Int): Double =
            tier.coerceIn(0, MAX_ATTACK_SPEED_TIER) * 0.08 // +8% attack speed per tier

    // --- Repeatable Splash Potions (3 bottles per purchase) ---

    fun splashSlownessCost(playerCount: Int = 1): Int = scaleCost(320, playerCount)

    fun splashWitherCost(playerCount: Int = 1): Int = scaleCost(390, playerCount)

    fun splashWeaknessCost(playerCount: Int = 1): Int = scaleCost(300, playerCount)

    fun splashPoisonCost(playerCount: Int = 1): Int = scaleCost(285, playerCount)

    fun splashGlowingCost(playerCount: Int = 1): Int = scaleCost(210, playerCount)

    fun splashLevitationCost(playerCount: Int = 1): Int = scaleCost(365, playerCount)

    fun splashPotionCost(kind: SplashPotionKind, playerCount: Int = 1): Int =
            when (kind) {
                SplashPotionKind.SLOWNESS -> splashSlownessCost(playerCount)
                SplashPotionKind.WITHER -> splashWitherCost(playerCount)
                SplashPotionKind.WEAKNESS -> splashWeaknessCost(playerCount)
                SplashPotionKind.POISON -> splashPoisonCost(playerCount)
                SplashPotionKind.GLOWING -> splashGlowingCost(playerCount)
                SplashPotionKind.LEVITATION -> splashLevitationCost(playerCount)
            }
}
