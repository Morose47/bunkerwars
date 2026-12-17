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

    // Gear round milestones
    const val UNLOCK_ROUND_CROSSBOW = 10
    const val UNLOCK_ROUND_IRON_GEAR = 10
    const val UNLOCK_ROUND_DIAMOND_GEAR = 15
    const val UNLOCK_ROUND_NETHERITE_GEAR = 20

    // Max tiers — Effects & Regeneration
    const val MAX_SPEED_TIER = 2
    const val MAX_RESISTANCE_TIER = 3
    const val MAX_STRENGTH_TIER = 10
    const val MAX_REGENERATION_TIER = 3

    // Max tiers — TNT & Ordnance
    const val MAX_TNT_DAMAGE_TIER = 3
    const val MAX_HOMING_MISSILE_TIER = 4 // 20%, 40%, 60%, 80% accuracy

    // Max tiers — Enchantments
    const val MAX_SHARPNESS_TIER = 10
    const val MAX_POWER_TIER = 10
    const val MAX_PROTECTION_TIER = 4
    const val MAX_SWEEPING_EDGE_TIER = 5
    const val MAX_PIERCING_TIER = 10
    const val MAX_QUICK_CHARGE_TIER = 3

    // Max tiers — Round 40+ Attributes
    const val MAX_MAX_HEALTH_TIER = 5     // e.g. +2 HP (1 heart) per tier -> up to +10 HP (5 hearts)
    const val MAX_MOVE_SPEED_TIER = 4     // e.g. +5% move speed per tier -> up to +20%
    const val MAX_ATTACK_DAMAGE_TIER = 5  // e.g. +6% or +1.0 dmg per tier
    const val MAX_TOUGHNESS_TIER = 4    // e.g. +2.0 armor toughness per tier -> up to +10.0
    const val MAX_ATTACK_SPEED_TIER = 5

    // Base gear prices
    const val BOW_UNLOCK = 90
    const val AXE_UNLOCK = 100
    const val SHIELD_UNLOCK = 110
    const val CROSSBOW_UNLOCK = 300
    const val CONCUSSION_TNT = 440
    const val INFINITY_BOW = 520

    const val UNLOCK_ROUND_SPLASH_POTIONS = 60

    /**
     * Uncapped-lobby-safe multiplier:
     * - 1 player  -> 1.00x (solo baseline, never inflated)
     * - 2 players -> ~1.12x
     * - 4 players -> ~1.30x
     * - 8 players -> ~1.52x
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
            WeaponTier.STONE -> 80
            WeaponTier.IRON -> 170
            WeaponTier.DIAMOND -> 300
            WeaponTier.NETHERITE -> 500
        },
        playerCount
    )

    fun armorCost(tier: ArmorTier, playerCount: Int = 1): Int = scaleCost(
        when (tier) {
            ArmorTier.LEATHER -> 0
            ArmorTier.COPPER -> 90
            ArmorTier.IRON -> 380
            ArmorTier.DIAMOND -> 660
            ArmorTier.NETHERITE -> 1100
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

    // --- Potion Effect & Regeneration Prices (nextTier = 1..maxTier) ---

    fun speedCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(120 + (nextTier - 1).coerceAtLeast(0) * 100, playerCount)

    fun resistanceCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(200 + (nextTier - 1).coerceAtLeast(0) * 200, playerCount)

    fun strengthCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(200 + (nextTier - 1).coerceAtLeast(0) * 220, playerCount)

    fun regenerationCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(220 + (nextTier - 1).coerceAtLeast(0) * 200, playerCount) // 220g, 420g, 620g

    // --- TNT & Ordnance Prices & Scaling ---

    fun tntDamageCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(240 + (nextTier - 1).coerceAtLeast(0) * 160, playerCount)

    fun homingMissileCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(320 + (nextTier - 1).coerceAtLeast(0) * 220, playerCount)

    fun homingMissileAccuracy(tier: Int): Double =
        (tier.coerceIn(0, MAX_HOMING_MISSILE_TIER) * 0.20)

    fun concussionTntCost(playerCount: Int = 1): Int =
        scaleCost(CONCUSSION_TNT, playerCount)

    // --- Enchantment Prices (nextTier = 1..maxTier) ---

    fun sharpnessCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(300 + (nextTier - 1).coerceAtLeast(0) * 180, playerCount)

    fun powerCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(300 + (nextTier - 1).coerceAtLeast(0) * 180, playerCount)

    fun protectionCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(320 + (nextTier - 1).coerceAtLeast(0) * 200, playerCount)

    fun sweepingEdgeCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(400 + (nextTier - 1).coerceAtLeast(0) * 180, playerCount)

    fun piercingCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(280 + (nextTier - 1).coerceAtLeast(0) * 160, playerCount)

    fun quickChargeCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(450 + (nextTier - 1).coerceAtLeast(0) * 300, playerCount)

    fun infinityBowCost(playerCount: Int = 1): Int =
        scaleCost(INFINITY_BOW, playerCount)

    // --- Round 40+ Attribute Upgrade Prices & Stat Values (nextTier = 1..maxTier) ---

    fun maxHealthCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(650 + (nextTier - 1).coerceAtLeast(0) * 350, playerCount)

    fun maxHealthBonusHp(tier: Int): Double =
        tier.coerceIn(0, MAX_MAX_HEALTH_TIER) * 2.0 // +2 HP (1 heart) per tier

    fun moveSpeedCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(550 + (nextTier - 1).coerceAtLeast(0) * 300, playerCount)

    fun moveSpeedBonusMultiplier(tier: Int): Double =
        tier.coerceIn(0, MAX_MOVE_SPEED_TIER) * 0.05 // +5% speed per tier

    fun attackDamageCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(700 + (nextTier - 1).coerceAtLeast(0) * 350, playerCount)

    fun attackDamageBonusMultiplier(tier: Int): Double =
        tier.coerceIn(0, MAX_ATTACK_DAMAGE_TIER) * 0.06 // +6% melee damage per tier

    fun toughnessCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(600 + (nextTier - 1).coerceAtLeast(0) * 320, playerCount)

    fun attackSpeedCost(nextTier: Int, playerCount: Int = 1): Int =
        scaleCost(400 + (nextTier - 1).coerceAtLeast(0) * 200, playerCount)

    fun attackSpeedBonusMultiplier(tier: Int): Double =
        tier.coerceIn(0, MAX_ATTACK_SPEED_TIER) * 0.08 // +8% attack speed per tier

    fun toughnessBonusValue(tier: Int): Double =
        tier.coerceIn(0, MAX_TOUGHNESS_TIER) * 2.0 // +2.0 toughness per tier

    fun splashSlownessCost(playerCount: Int = 1): Int =
        scaleCost(350, playerCount)

    fun splashWitherCost(playerCount: Int = 1): Int =
        scaleCost(400, playerCount)

    fun splashWeaknessCost(playerCount: Int = 1): Int =
        scaleCost(300, playerCount)
}