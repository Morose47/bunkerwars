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

    // Category unlock rounds (20 / 30 / 40 / 50 schedule)
    const val UNLOCK_ROUND_EFFECTS = 6
    const val UNLOCK_ROUND_TNT = 12
    const val UNLOCK_ROUND_ENCHANTS = 18
    const val UNLOCK_ROUND_ATTRIBUTES = 25
    const val UNLOCK_ROUND_IRON_GOLEM = 14
    const val UNLOCK_ROUND_SPLASH_POTIONS = 30

    // Gear round milestones
    const val UNLOCK_ROUND_CROSSBOW = 6
    const val UNLOCK_ROUND_IRON_GEAR = 6
    const val UNLOCK_ROUND_DIAMOND_GEAR = 10
    const val UNLOCK_ROUND_NETHERITE_GEAR = 15

    // Max tiers — Effects & Regeneration
    const val MAX_SPEED_TIER = 2
    const val MAX_RESISTANCE_TIER = 3
    const val MAX_STRENGTH_TIER = 6
    const val MAX_REGENERATION_TIER = 3

    // Max tiers — TNT & Ordnance
    const val MAX_TNT_DAMAGE_TIER = 3
    const val MAX_HOMING_MISSILE_TIER = 4 // 20%, 40%, 60%, 80% accuracy
    const val MAX_DISPENSER_TNT_TIER = 3 // +96 TNT per tier: 288 -> 384 -> 480 -> 576
    const val MAX_CONCUSSION_TNT_TIER = 4 // Tiers 1-2: Normal+, Tiers 3-4: Hard+

    // Max tiers — Enchantments
    const val MAX_SHARPNESS_TIER = 6
    const val MAX_POWER_TIER = 6
    const val MAX_PROTECTION_TIER = 4
    const val MAX_SWEEPING_EDGE_TIER = 4
    const val MAX_PIERCING_TIER = 5
    const val MAX_QUICK_CHARGE_TIER = 3

    // Max tiers — Endgame Attributes
    const val MAX_MAX_HEALTH_TIER = 5     // +2 HP (1 heart) per tier -> up to +10 HP (5 hearts)
    const val MAX_MOVE_SPEED_TIER = 4     // +5% move speed per tier -> up to +20%
    const val MAX_ATTACK_DAMAGE_TIER = 5  // +6% melee damage per tier -> up to +30%
    const val MAX_TOUGHNESS_TIER = 4    // +2.0 armor toughness per tier -> up to +8.0
    const val MAX_ATTACK_SPEED_TIER = 5   // +8% attack speed per tier -> up to +40%

    // Base gear & utility prices (tuned so solo caps land ~1-2 rounds before final boss)
    const val BOW_UNLOCK = 115
    const val AXE_UNLOCK = 135
    const val SHIELD_UNLOCK = 150
    const val CROSSBOW_UNLOCK = 360
    const val CONCUSSION_TNT = 460 // Kept for backwards-compatible tier-1 reference
    const val INFINITY_BOW = 560
    const val IRON_GOLEM_BASE_COST = 720

    /**
     * Uncapped-lobby-safe multiplier:
     * - 1 player  -> 1.00x (solo baseline, never inflated)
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

    // --- Difficulty Gates & Boss-Ready Ceilings ---

    fun maxArmorTier(difficulty: HoldoutDifficulty): ArmorTier = when (difficulty) {
        HoldoutDifficulty.EASY -> ArmorTier.IRON
        HoldoutDifficulty.NORMAL -> ArmorTier.DIAMOND
        HoldoutDifficulty.HARD, HoldoutDifficulty.EXTREME -> ArmorTier.NETHERITE
    }

    fun maxWeaponTier(difficulty: HoldoutDifficulty): WeaponTier = when (difficulty) {
        HoldoutDifficulty.EASY, HoldoutDifficulty.NORMAL -> WeaponTier.DIAMOND
        HoldoutDifficulty.HARD, HoldoutDifficulty.EXTREME -> WeaponTier.NETHERITE
    }

    fun isArmorAllowed(tier: ArmorTier, difficulty: HoldoutDifficulty): Boolean =
        tier.ordinal <= maxArmorTier(difficulty).ordinal

    fun isWeaponAllowed(tier: WeaponTier, difficulty: HoldoutDifficulty): Boolean =
        tier.ordinal <= maxWeaponTier(difficulty).ordinal

    fun isCategoryUnlocked(
        category: UpgradeCategory,
        round: Int,
        difficulty: HoldoutDifficulty
    ): Boolean {
        val requiredRound = when (category) {
            UpgradeCategory.EFFECTS -> UNLOCK_ROUND_EFFECTS
            UpgradeCategory.TNT -> UNLOCK_ROUND_TNT
            UpgradeCategory.ENCHANTS -> UNLOCK_ROUND_ENCHANTS
            UpgradeCategory.ATTRIBUTES -> UNLOCK_ROUND_ATTRIBUTES
            UpgradeCategory.IRON_GOLEM -> UNLOCK_ROUND_IRON_GOLEM
            UpgradeCategory.SPLASH_POTIONS -> UNLOCK_ROUND_SPLASH_POTIONS
        }
        if (round < requiredRound) return false

        return when (category) {
            UpgradeCategory.EFFECTS, UpgradeCategory.TNT ->
                difficulty != HoldoutDifficulty.EASY
            UpgradeCategory.ATTRIBUTES, UpgradeCategory.SPLASH_POTIONS ->
                difficulty == HoldoutDifficulty.HARD || difficulty == HoldoutDifficulty.EXTREME
            UpgradeCategory.ENCHANTS ->
                difficulty != HoldoutDifficulty.EASY
            UpgradeCategory.IRON_GOLEM -> true
        }
    }

    fun maxEffectTier(difficulty: HoldoutDifficulty): Int = when (difficulty) {
        HoldoutDifficulty.EASY -> 0
        HoldoutDifficulty.NORMAL -> 2
        HoldoutDifficulty.HARD -> 3
        HoldoutDifficulty.EXTREME -> MAX_STRENGTH_TIER
    }

    fun maxTntTier(difficulty: HoldoutDifficulty): Int = when (difficulty) {
        HoldoutDifficulty.EASY -> 0
        HoldoutDifficulty.NORMAL -> 2
        HoldoutDifficulty.HARD, HoldoutDifficulty.EXTREME -> MAX_TNT_DAMAGE_TIER
    }

    fun maxConcussionTntTier(difficulty: HoldoutDifficulty): Int = when (difficulty) {
        HoldoutDifficulty.EASY -> 0
        HoldoutDifficulty.NORMAL -> 2
        HoldoutDifficulty.HARD, HoldoutDifficulty.EXTREME -> MAX_CONCUSSION_TNT_TIER
    }

    fun maxEnchantTier(difficulty: HoldoutDifficulty): Int = when (difficulty) {
        HoldoutDifficulty.EASY -> 0
        HoldoutDifficulty.NORMAL -> 2
        HoldoutDifficulty.HARD -> 4
        HoldoutDifficulty.EXTREME -> MAX_SHARPNESS_TIER
    }

    fun maxAttributeTier(difficulty: HoldoutDifficulty): Int = when (difficulty) {
        HoldoutDifficulty.EASY, HoldoutDifficulty.NORMAL -> 0
        HoldoutDifficulty.HARD -> 2
        HoldoutDifficulty.EXTREME -> MAX_MAX_HEALTH_TIER
    }

    // --- Gear & Round Requirements ---

    fun weaponCost(tier: WeaponTier, playerCount: Int = 1): Int = scaleCost(
        when (tier) {
            WeaponTier.WOOD -> 0
            WeaponTier.STONE -> 90
            WeaponTier.IRON -> 235
            WeaponTier.DIAMOND -> 510
            WeaponTier.NETHERITE -> 860
        },
        playerCount
    )

    fun armorCost(tier: ArmorTier, playerCount: Int = 1): Int = scaleCost(
        when (tier) {
            ArmorTier.LEATHER -> 0
            ArmorTier.COPPER -> 115
            ArmorTier.IRON -> 560
            ArmorTier.DIAMOND -> 980
            ArmorTier.NETHERITE -> 1520
        },
        playerCount
    )

    fun requiredRoundForWeapon(tier: WeaponTier): Int = when (tier) {
        WeaponTier.WOOD, WeaponTier.STONE -> 1
        WeaponTier.IRON -> UNLOCK_ROUND_IRON_GEAR
        WeaponTier.DIAMOND -> UNLOCK_ROUND_DIAMOND_GEAR
        WeaponTier.NETHERITE -> UNLOCK_ROUND_NETHERITE_GEAR
    }

    fun requiredRoundForArmor(tier: ArmorTier): Int = when (tier) {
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

    fun ironGolemHealth(batch: Int): Double =
        150.0 * (1.0 + (batch.coerceAtLeast(1) - 1) * 0.30)

    fun ironGolemDamage(batch: Int): Double =
        17.0 * (1.0 + (batch.coerceAtLeast(1) - 1) * 0.25)

    // --- Potion Effect & Regeneration Prices (nextTier = 1..maxTier) ---

    fun speedCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(135 + (nextTier - 1).coerceAtLeast(0) * 105, playerCount)

    fun resistanceCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(210 + (nextTier - 1).coerceAtLeast(0) * 165, playerCount)

    fun strengthCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(195 + (nextTier - 1).coerceAtLeast(0) * 140, playerCount)

    fun regenerationCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(200 + (nextTier - 1).coerceAtLeast(0) * 155, playerCount)

    // --- TNT & Ordnance Prices & Scaling ---

    fun tntDamageCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(245 + (nextTier - 1).coerceAtLeast(0) * 160, playerCount)

    fun dispenserTntCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(300 + (nextTier - 1).coerceAtLeast(0) * 220, playerCount)

    fun dispenserTntAmount(tier: Int): Int =
        288 + tier.coerceIn(0, MAX_DISPENSER_TNT_TIER) * 96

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

    fun infinityBowCost(playerCount: Int = 1): Int =
        scaleCost(INFINITY_BOW, playerCount)

    // --- Endgame Attribute Upgrade Prices & Stat Values (nextTier = 1..maxTier) ---

    fun maxHealthCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(490 + (nextTier - 1).coerceAtLeast(0) * 225, playerCount)

    fun maxHealthBonusHp(tier: Int): Double =
        tier.coerceIn(0, MAX_MAX_HEALTH_TIER) * 2.0 // +2 HP (1 heart) per tier

    fun moveSpeedCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(430 + (nextTier - 1).coerceAtLeast(0) * 185, playerCount)

    fun moveSpeedBonusMultiplier(tier: Int): Double =
        tier.coerceIn(0, MAX_MOVE_SPEED_TIER) * 0.05 // +5% speed per tier

    fun attackDamageCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(530 + (nextTier - 1).coerceAtLeast(0) * 235, playerCount)

    fun attackDamageBonusMultiplier(tier: Int): Double =
        tier.coerceIn(0, MAX_ATTACK_DAMAGE_TIER) * 0.06 // +6% melee damage per tier

    fun toughnessCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(450 + (nextTier - 1).coerceAtLeast(0) * 200, playerCount)

    fun toughnessBonusValue(tier: Int): Double =
        tier.coerceIn(0, MAX_TOUGHNESS_TIER) * 2.0 // +2.0 toughness per tier

    fun attackSpeedCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(395 + (nextTier - 1).coerceAtLeast(0) * 175, playerCount)

    fun attackSpeedBonusMultiplier(tier: Int): Double =
        tier.coerceIn(0, MAX_ATTACK_SPEED_TIER) * 0.08 // +8% attack speed per tier

    // --- Repeatable Splash Potions (3 bottles per purchase) ---

    fun splashSlownessCost(playerCount: Int = 1): Int =
        scaleCost(320, playerCount)

    fun splashWitherCost(playerCount: Int = 1): Int =
        scaleCost(390, playerCount)

    fun splashWeaknessCost(playerCount: Int = 1): Int =
        scaleCost(300, playerCount)

    fun splashPoisonCost(playerCount: Int = 1): Int =
        scaleCost(285, playerCount)

    fun splashGlowingCost(playerCount: Int = 1): Int =
        scaleCost(210, playerCount)

    fun splashLevitationCost(playerCount: Int = 1): Int =
        scaleCost(365, playerCount)

    fun splashPotionCost(kind: SplashPotionKind, playerCount: Int = 1): Int = when (kind) {
        SplashPotionKind.SLOWNESS -> splashSlownessCost(playerCount)
        SplashPotionKind.WITHER -> splashWitherCost(playerCount)
        SplashPotionKind.WEAKNESS -> splashWeaknessCost(playerCount)
        SplashPotionKind.POISON -> splashPoisonCost(playerCount)
        SplashPotionKind.GLOWING -> splashGlowingCost(playerCount)
        SplashPotionKind.LEVITATION -> splashLevitationCost(playerCount)
    }
}