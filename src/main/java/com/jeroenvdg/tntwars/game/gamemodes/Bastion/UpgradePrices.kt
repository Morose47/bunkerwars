package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import kotlin.math.pow
import kotlin.math.roundToInt

object UpgradePrices {
    const val STARTING_GOLD = 50

    // Category unlock rounds
    const val UNLOCK_ROUND_EFFECTS = 10
    const val UNLOCK_ROUND_TNT = 20
    const val UNLOCK_ROUND_ENCHANTS = 30
    const val UNLOCK_ROUND_ATTRIBUTES = 40
    const val UNLOCK_ROUND_IRON_GOLEM = 20
    const val UNLOCK_ROUND_SPLASH_POTIONS = 60

    // Gear round milestones
    const val UNLOCK_ROUND_CROSSBOW = 10
    const val UNLOCK_ROUND_IRON_GEAR = 10
    const val UNLOCK_ROUND_DIAMOND_GEAR = 15
    const val UNLOCK_ROUND_NETHERITE_GEAR = 20

    // Max tiers — Effects & Regeneration
    const val MAX_SPEED_TIER = 2
    const val MAX_RESISTANCE_TIER = 3
    const val MAX_STRENGTH_TIER = 6
    const val MAX_REGENERATION_TIER = 3

    // Max tiers — TNT & Ordnance
    const val MAX_TNT_DAMAGE_TIER = 3
    const val MAX_HOMING_MISSILE_TIER = 4 // 20%, 40%, 60%, 80% accuracy
    const val MAX_DISPENSER_TNT_TIER = 3 // +96 TNT per tier: 288 -> 384 -> 480 -> 576

    // Max tiers — Enchantments
    const val MAX_SHARPNESS_TIER = 6
    const val MAX_POWER_TIER = 6
    const val MAX_PROTECTION_TIER = 4
    const val MAX_SWEEPING_EDGE_TIER = 4
    const val MAX_PIERCING_TIER = 5
    const val MAX_QUICK_CHARGE_TIER = 3

    // Max tiers — Round 40+ Attributes
    const val MAX_MAX_HEALTH_TIER = 5     // +2 HP (1 heart) per tier -> up to +10 HP (5 hearts)
    const val MAX_MOVE_SPEED_TIER = 4     // +5% move speed per tier -> up to +20%
    const val MAX_ATTACK_DAMAGE_TIER = 5  // +6% melee damage per tier -> up to +30%
    const val MAX_TOUGHNESS_TIER = 4    // +2.0 armor toughness per tier -> up to +8.0
    const val MAX_ATTACK_SPEED_TIER = 5   // +8% attack speed per tier -> up to +40%

    // Base gear & utility prices
    const val BOW_UNLOCK = 250
    const val AXE_UNLOCK = 280
    const val SHIELD_UNLOCK = 320
    const val CROSSBOW_UNLOCK = 790
    const val CONCUSSION_TNT = 1100
    const val INFINITY_BOW = 1260
    const val IRON_GOLEM_BASE_COST = 1420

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

    // --- Gear & Round Requirements ---

    fun weaponCost(tier: WeaponTier, playerCount: Int = 1): Int = scaleCost(
        when (tier) {
            WeaponTier.WOOD -> 0
            WeaponTier.STONE -> 190
            WeaponTier.IRON -> 440
            WeaponTier.DIAMOND -> 820
            WeaponTier.NETHERITE -> 1420
        },
        playerCount
    )

    fun armorCost(tier: ArmorTier, playerCount: Int = 1): Int = scaleCost(
        when (tier) {
            ArmorTier.LEATHER -> 0
            ArmorTier.COPPER -> 250
            ArmorTier.IRON -> 950
            ArmorTier.DIAMOND -> 1730
            ArmorTier.NETHERITE -> 2840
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
        return scaleCost(IRON_GOLEM_BASE_COST + step * 790, playerCount)
    }

    fun ironGolemHealth(batch: Int): Double =
        120.0 * (1.0 + (batch.coerceAtLeast(1) - 1) * 0.25)

    fun ironGolemDamage(batch: Int): Double =
        14.0 * (1.0 + (batch.coerceAtLeast(1) - 1) * 0.20)

    // --- Potion Effect & Regeneration Prices (nextTier = 1..maxTier) ---

    fun speedCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(320 + (nextTier - 1).coerceAtLeast(0) * 250, playerCount)

    fun resistanceCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(500 + (nextTier - 1).coerceAtLeast(0) * 440, playerCount)

    fun strengthCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(500 + (nextTier - 1).coerceAtLeast(0) * 320, playerCount)

    fun regenerationCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(500 + (nextTier - 1).coerceAtLeast(0) * 380, playerCount)

    // --- TNT & Ordnance Prices & Scaling ---

    fun tntDamageCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(570 + (nextTier - 1).coerceAtLeast(0) * 350, playerCount)

    fun dispenserTntCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(750 + (nextTier - 1).coerceAtLeast(0) * 550, playerCount)

    fun dispenserTntAmount(tier: Int): Int =
        288 + tier.coerceIn(0, MAX_DISPENSER_TNT_TIER) * 96

    fun homingMissileCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(690 + (nextTier - 1).coerceAtLeast(0) * 440, playerCount)

    fun homingMissileAccuracy(tier: Int): Double =
        (tier.coerceIn(0, MAX_HOMING_MISSILE_TIER) * 0.20)

    fun concussionTntCost(playerCount: Int = 1): Int =
        scaleCost(CONCUSSION_TNT, playerCount)

    // --- Enchantment Prices (nextTier = 1..maxTier) ---

    fun sharpnessCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(630 + (nextTier - 1).coerceAtLeast(0) * 280, playerCount)

    fun powerCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(630 + (nextTier - 1).coerceAtLeast(0) * 280, playerCount)

    fun protectionCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(760 + (nextTier - 1).coerceAtLeast(0) * 440, playerCount)

    fun sweepingEdgeCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(690 + (nextTier - 1).coerceAtLeast(0) * 320, playerCount)

    fun piercingCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(570 + (nextTier - 1).coerceAtLeast(0) * 250, playerCount)

    fun quickChargeCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(790 + (nextTier - 1).coerceAtLeast(0) * 470, playerCount)

    fun infinityBowCost(playerCount: Int = 1): Int =
        scaleCost(INFINITY_BOW, playerCount)

    // --- Round 40+ Attribute Upgrade Prices & Stat Values (nextTier = 1..maxTier) ---

    fun maxHealthCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(1100 + (nextTier - 1).coerceAtLeast(0) * 470, playerCount)

    fun maxHealthBonusHp(tier: Int): Double =
        tier.coerceIn(0, MAX_MAX_HEALTH_TIER) * 2.0 // +2 HP (1 heart) per tier

    fun moveSpeedCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(950 + (nextTier - 1).coerceAtLeast(0) * 380, playerCount)

    fun moveSpeedBonusMultiplier(tier: Int): Double =
        tier.coerceIn(0, MAX_MOVE_SPEED_TIER) * 0.05 // +5% speed per tier

    fun attackDamageCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(1200 + (nextTier - 1).coerceAtLeast(0) * 470, playerCount)

    fun attackDamageBonusMultiplier(tier: Int): Double =
        tier.coerceIn(0, MAX_ATTACK_DAMAGE_TIER) * 0.06 // +6% melee damage per tier

    fun toughnessCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(1010 + (nextTier - 1).coerceAtLeast(0) * 440, playerCount)

    fun toughnessBonusValue(tier: Int): Double =
        tier.coerceIn(0, MAX_TOUGHNESS_TIER) * 2.0 // +2.0 toughness per tier

    fun attackSpeedCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(880 + (nextTier - 1).coerceAtLeast(0) * 350, playerCount)

    fun attackSpeedBonusMultiplier(tier: Int): Double =
        tier.coerceIn(0, MAX_ATTACK_SPEED_TIER) * 0.08 // +8% attack speed per tier

    // --- Round 60+ Repeatable Splash Potions (3 bottles per purchase) ---

    fun splashSlownessCost(playerCount: Int = 1): Int =
        scaleCost(720, playerCount)

    fun splashWitherCost(playerCount: Int = 1): Int =
        scaleCost(860, playerCount)

    fun splashWeaknessCost(playerCount: Int = 1): Int =
        scaleCost(680, playerCount)

    fun splashPoisonCost(playerCount: Int = 1): Int =
        scaleCost(640, playerCount)

    fun splashGlowingCost(playerCount: Int = 1): Int =
        scaleCost(460, playerCount)

    fun splashLevitationCost(playerCount: Int = 1): Int =
        scaleCost(820, playerCount)

    fun splashPotionCost(kind: SplashPotionKind, playerCount: Int = 1): Int = when (kind) {
        SplashPotionKind.SLOWNESS -> splashSlownessCost(playerCount)
        SplashPotionKind.WITHER -> splashWitherCost(playerCount)
        SplashPotionKind.WEAKNESS -> splashWeaknessCost(playerCount)
        SplashPotionKind.POISON -> splashPoisonCost(playerCount)
        SplashPotionKind.GLOWING -> splashGlowingCost(playerCount)
        SplashPotionKind.LEVITATION -> splashLevitationCost(playerCount)
    }
}