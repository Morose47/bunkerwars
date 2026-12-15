package com.jeroenvdg.tntwars.game.gamemodes.Bastion

object UpgradePrices {
    const val STARTING_GOLD = 50

    // Category unlock rounds
    const val UNLOCK_ROUND_EFFECTS = 10
    const val UNLOCK_ROUND_TNT = 20
    const val UNLOCK_ROUND_ENCHANTS = 30

    // Gear round milestones
    const val UNLOCK_ROUND_CROSSBOW = 10
    const val UNLOCK_ROUND_IRON_GEAR = 10
    const val UNLOCK_ROUND_DIAMOND_GEAR = 15
    const val UNLOCK_ROUND_NETHERITE_GEAR = 20

    // Max tiers
    const val MAX_SPEED_TIER = 2
    const val MAX_RESISTANCE_TIER = 3
    const val MAX_STRENGTH_TIER = 5

    const val MAX_TNT_DAMAGE_TIER = 3
    const val MAX_HOMING_MISSILE_TIER = 4 // 20%, 40%, 60%, 80% accuracy

    const val MAX_SHARPNESS_TIER = 10
    const val MAX_POWER_TIER = 10
    const val MAX_PROTECTION_TIER = 10
    const val MAX_SWEEPING_EDGE_TIER = 5
    const val MAX_PIERCING_TIER = 10
    const val MAX_QUICK_CHARGE_TIER = 3

    // Gear prices (2x original)
    const val BOW_UNLOCK = 90
    const val AXE_UNLOCK = 100
    const val SHIELD_UNLOCK = 110
    const val CROSSBOW_UNLOCK = 300

    fun weaponCost(tier: WeaponTier): Int = when (tier) {
        WeaponTier.WOOD -> 0
        WeaponTier.STONE -> 80
        WeaponTier.IRON -> 170
        WeaponTier.DIAMOND -> 300
        WeaponTier.NETHERITE -> 500
    }

    fun armorCost(tier: ArmorTier): Int = when (tier) {
        ArmorTier.LEATHER -> 0
        ArmorTier.COPPER -> 90
        ArmorTier.IRON -> 380
        ArmorTier.DIAMOND -> 660
        ArmorTier.NETHERITE -> 1100
    }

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

    // Potion effect prices (nextTier = 1..maxTier)
    fun speedCost(nextTier: Int): Int = 120 + (nextTier - 1) * 100        // 120g, 220g (cap 2)
    fun resistanceCost(nextTier: Int): Int = 200 + (nextTier - 1) * 160   // 200g, 360g, 520g (cap 3)
    fun strengthCost(nextTier: Int): Int = 160 + (nextTier - 1) * 140     // 160g .. 720g (cap 5)

    // TNT & Ordnance prices & scaling
    fun tntDamageCost(nextTier: Int): Int = 240 + (nextTier - 1) * 160    // 240g, 400g, 560g (cap 3)
    fun homingMissileCost(nextTier: Int): Int = 320 + (nextTier - 1) * 220 // 320g, 540g, 760g, 980g (cap 4)
    fun homingMissileAccuracy(tier: Int): Double = (tier.coerceIn(0, MAX_HOMING_MISSILE_TIER) * 0.20)
    const val CONCUSSION_TNT = 440

    // Enchantment prices
    fun sharpnessCost(nextTier: Int): Int = 300 + (nextTier - 1) * 180    // 300g .. 1920g (cap 10)
    fun powerCost(nextTier: Int): Int = 300 + (nextTier - 1) * 180        // 300g .. 1920g (cap 10)
    fun protectionCost(nextTier: Int): Int = 320 + (nextTier - 1) * 200   // 320g .. 2120g (cap 10)
    fun sweepingEdgeCost(nextTier: Int): Int = 400 + (nextTier - 1) * 180 // 400g .. 1120g (cap 5)
    fun piercingCost(nextTier: Int): Int = 280 + (nextTier - 1) * 160     // 280g .. 1720g (cap 10)
    fun quickChargeCost(nextTier: Int): Int = 450 + (nextTier - 1) * 300  // 450g, 750g, 1050g (cap 3)
    const val INFINITY_BOW = 520
}