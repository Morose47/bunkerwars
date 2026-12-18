package com.jeroenvdg.tntwars.interfaces

import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.ArmorTier
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.Bastion
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.PlayerGearManager
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.SharedUpgradeState
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.SplashPotionKind
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.UpgradeManager
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.UpgradePrices
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.WeaponTier
import com.jeroenvdg.tntwars.player.PlayerManager
import org.bukkit.Material
import org.bukkit.entity.Player

internal object UpgradeEntries {

    fun forCategory(
        category: BastionUpgradeInterface.UpgradeCategory,
        player: Player,
        state: SharedUpgradeState,
        effectiveRound: Int,
        upgradeManager: UpgradeManager
    ): List<BastionUpgradeInterface.UpgradeTierEntry> {
        val gearManager = Bastion.instance?.gearManager
        val playerCount = PlayerManager.instance.findUsersInTeam(Team.Blue)
            .mapNotNull { it.bukkitPlayer }
            .size
            .coerceAtLeast(1)
        val roundAvailable = effectiveRound >= category.unlockRound

        return when (category) {
            BastionUpgradeInterface.UpgradeCategory.GEAR ->
                gearEntries(player, state, gearManager, upgradeManager, effectiveRound, playerCount)

            BastionUpgradeInterface.UpgradeCategory.EFFECTS ->
                effectsEntries(player, state, roundAvailable, category.unlockRound, playerCount)

            BastionUpgradeInterface.UpgradeCategory.TNT ->
                tntEntries(player, state, roundAvailable, category.unlockRound, playerCount)

            BastionUpgradeInterface.UpgradeCategory.ENCHANTMENTS ->
                enchantmentEntries(player, state, roundAvailable, category.unlockRound, playerCount)

            BastionUpgradeInterface.UpgradeCategory.ATTRIBUTES ->
                attributeEntries(player, state, roundAvailable, category.unlockRound, playerCount)

            BastionUpgradeInterface.UpgradeCategory.POTIONS ->
                potionEntries(player, gearManager, roundAvailable, category.unlockRound, playerCount)
        }
    }

    private fun gearEntries(
        player: Player,
        state: SharedUpgradeState,
        gearManager: PlayerGearManager?,
        upgradeManager: UpgradeManager,
        effectiveRound: Int,
        playerCount: Int
    ): List<BastionUpgradeInterface.UpgradeTierEntry> {
        val nextWeapon = gearManager?.getNextWeaponTier()
        val nextArmor = gearManager?.getNextArmorTier()
        val weaponCost = upgradeManager.getNextWeaponCost() ?: 0
        val armorCost = upgradeManager.getNextArmorCost() ?: 0
        val weaponReqRound = nextWeapon?.let { UpgradePrices.requiredRoundForWeapon(it) } ?: 1
        val armorReqRound = nextArmor?.let { UpgradePrices.requiredRoundForArmor(it) } ?: 1

        val nextGolemBatch = state.golemBatch + 1
        val golemActive = state.golemBatch > 0 &&
            (Bastion.instance?.mobHandler?.hasActiveGolemBatch(state.golemBatch) == true)
        val golemHp = UpgradePrices.ironGolemHealth(nextGolemBatch).toInt()
        val golemDmg = UpgradePrices.ironGolemDamage(nextGolemBatch).toInt()
        val golemStatusLine = if (golemActive) {
            "&cBatch ${state.golemBatch} active (wait until defeated)."
        } else {
            "&aReady to deploy at player positions."
        }

        return listOf(
            BastionUpgradeInterface.UpgradeTierEntry(
                name = nextWeapon?.let {
                    "Upgrade Weapon (${it.name.lowercase().replaceFirstChar { c -> c.uppercase() }})"
                } ?: "Weapon Maxed",
                description = listOf("&7Upgrades team sword & axe tier for all players."),
                icon = nextWeapon?.sword ?: Material.NETHERITE_SWORD,
                tierNumber = nextWeapon?.ordinal ?: WeaponTier.entries.size,
                cost = weaponCost,
                maxed = nextWeapon == null,
                roundAvailable = effectiveRound >= weaponReqRound,
                requiredRound = weaponReqRound,
                onPurchase = { it.buyWeaponUpgrade(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = nextArmor?.let {
                    "Upgrade Armor (${it.name.lowercase().replaceFirstChar { c -> c.uppercase() }})"
                } ?: "Armor Maxed",
                description = listOf("&7Upgrades team armor tier for all players."),
                icon = nextArmor?.chestplate ?: Material.NETHERITE_CHESTPLATE,
                tierNumber = nextArmor?.ordinal ?: ArmorTier.entries.size,
                cost = armorCost,
                maxed = nextArmor == null,
                roundAvailable = effectiveRound >= armorReqRound,
                requiredRound = armorReqRound,
                onPurchase = { it.buyArmorUpgrade(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = "Bow & Arrows",
                description = listOf("&7Unlocks bow for team; arrows stay personal."),
                icon = Material.BOW,
                tierNumber = 1,
                cost = UpgradePrices.scaleCost(UpgradePrices.BOW_UNLOCK, playerCount),
                maxed = gearManager?.hasBow() == true,
                roundAvailable = true,
                onPurchase = { it.buyBowUnlock(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = "Crossbow",
                description = listOf(
                    "&7Unlocks a crossbow for the team.",
                    "&7Unlocks at Round ${UpgradePrices.UNLOCK_ROUND_CROSSBOW}."
                ),
                icon = Material.CROSSBOW,
                tierNumber = 1,
                cost = UpgradePrices.scaleCost(UpgradePrices.CROSSBOW_UNLOCK, playerCount),
                maxed = gearManager?.hasCrossbow() == true,
                roundAvailable = effectiveRound >= UpgradePrices.UNLOCK_ROUND_CROSSBOW,
                requiredRound = UpgradePrices.UNLOCK_ROUND_CROSSBOW,
                onPurchase = { it.buyCrossbowUnlock(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = "Battle Axe",
                description = listOf("&7Unlocks a team axe scaling with weapon tier."),
                icon = gearManager?.weaponTier?.axe ?: Material.IRON_AXE,
                tierNumber = 1,
                cost = UpgradePrices.scaleCost(UpgradePrices.AXE_UNLOCK, playerCount),
                maxed = gearManager?.hasAxe() == true,
                roundAvailable = true,
                onPurchase = { it.buyAxeUnlock(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = "Shield",
                description = listOf("&7Unlocks an off-hand shield for the team."),
                icon = Material.SHIELD,
                tierNumber = 1,
                cost = UpgradePrices.scaleCost(UpgradePrices.SHIELD_UNLOCK, playerCount),
                maxed = gearManager?.hasShield() == true,
                roundAvailable = true,
                onPurchase = { it.buyShieldUnlock(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = "Iron Golem Batch $nextGolemBatch",
                description = listOf(
                    "&7Spawns defender golems (${golemHp} HP, ${golemDmg} DMG).",
                    golemStatusLine
                ),
                icon = Material.IRON_BLOCK,
                tierNumber = nextGolemBatch,
                cost = UpgradePrices.ironGolemCost(nextGolemBatch, playerCount),
                maxed = false,
                roundAvailable = effectiveRound >= UpgradePrices.UNLOCK_ROUND_IRON_GOLEM,
                requiredRound = UpgradePrices.UNLOCK_ROUND_IRON_GOLEM,
                onPurchase = { it.buyIronGolemBatch(player) }
            )
        )
    }

    private fun effectsEntries(
        player: Player,
        state: SharedUpgradeState,
        roundAvailable: Boolean,
        unlockRound: Int,
        playerCount: Int
    ): List<BastionUpgradeInterface.UpgradeTierEntry> {
        val nextSpeed = (state.speedTier + 1).coerceAtMost(UpgradePrices.MAX_SPEED_TIER)
        val nextStrength = (state.strengthTier + 1).coerceAtMost(UpgradePrices.MAX_STRENGTH_TIER)
        val nextResistance = (state.resistanceTier + 1).coerceAtMost(UpgradePrices.MAX_RESISTANCE_TIER)
        val nextRegen = (state.regenerationTier + 1).coerceAtMost(UpgradePrices.MAX_REGENERATION_TIER)

        return listOf(
            BastionUpgradeInterface.UpgradeTierEntry(
                name = if (state.speedTier >= UpgradePrices.MAX_SPEED_TIER) "Speed Maxed" else "Speed Tier $nextSpeed",
                description = listOf("&7Shared permanent Speed $nextSpeed buff (Max ${UpgradePrices.MAX_SPEED_TIER})."),
                icon = Material.SUGAR,
                tierNumber = nextSpeed,
                cost = UpgradePrices.speedCost(nextSpeed, playerCount),
                maxed = state.speedTier >= UpgradePrices.MAX_SPEED_TIER,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                onPurchase = { it.buySpeedUpgrade(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = if (state.strengthTier >= UpgradePrices.MAX_STRENGTH_TIER) "Strength Maxed" else "Strength Tier $nextStrength",
                description = listOf("&7Shared permanent Strength $nextStrength buff (Max ${UpgradePrices.MAX_STRENGTH_TIER})."),
                icon = Material.BLAZE_POWDER,
                tierNumber = nextStrength,
                cost = UpgradePrices.strengthCost(nextStrength, playerCount),
                maxed = state.strengthTier >= UpgradePrices.MAX_STRENGTH_TIER,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                onPurchase = { it.buyStrengthUpgrade(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = if (state.resistanceTier >= UpgradePrices.MAX_RESISTANCE_TIER) "Resistance Maxed" else "Resistance Tier $nextResistance",
                description = listOf("&7Shared permanent Resistance $nextResistance buff (Max ${UpgradePrices.MAX_RESISTANCE_TIER})."),
                icon = Material.SHIELD,
                tierNumber = nextResistance,
                cost = UpgradePrices.resistanceCost(nextResistance, playerCount),
                maxed = state.resistanceTier >= UpgradePrices.MAX_RESISTANCE_TIER,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                onPurchase = { it.buyResistanceUpgrade(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = if (state.regenerationTier >= UpgradePrices.MAX_REGENERATION_TIER) "Regeneration Maxed" else "Regeneration Tier $nextRegen",
                description = listOf("&7Shared permanent Regeneration $nextRegen buff (Max ${UpgradePrices.MAX_REGENERATION_TIER})."),
                icon = Material.GLISTERING_MELON_SLICE,
                tierNumber = nextRegen,
                cost = UpgradePrices.regenerationCost(nextRegen, playerCount),
                maxed = state.regenerationTier >= UpgradePrices.MAX_REGENERATION_TIER,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                onPurchase = { it.buyRegenerationUpgrade(player) }
            )
        )
    }

    private fun tntEntries(
        player: Player,
        state: SharedUpgradeState,
        roundAvailable: Boolean,
        unlockRound: Int,
        playerCount: Int
    ): List<BastionUpgradeInterface.UpgradeTierEntry> {
        val nextTntDamage = (state.tntDamageTier + 1).coerceAtMost(UpgradePrices.MAX_TNT_DAMAGE_TIER)
        val nextTntCount = (state.tntCountTier + 1).coerceAtMost(UpgradePrices.MAX_DISPENSER_TNT_TIER)
        val nextHoming = (state.homingMissileTier + 1).coerceAtMost(UpgradePrices.MAX_HOMING_MISSILE_TIER)
        val homingAccuracyPct = (UpgradePrices.homingMissileAccuracy(nextHoming) * 100).toInt()

        return listOf(
            BastionUpgradeInterface.UpgradeTierEntry(
                name = if (state.tntDamageTier >= UpgradePrices.MAX_TNT_DAMAGE_TIER) "High-Yield TNT Maxed" else "High-Yield TNT Tier $nextTntDamage",
                description = listOf("&7+${nextTntDamage * 25}% total TNT blast damage to mobs (Max ${UpgradePrices.MAX_TNT_DAMAGE_TIER})."),
                icon = Material.TNT,
                tierNumber = nextTntDamage,
                cost = UpgradePrices.tntDamageCost(nextTntDamage, playerCount),
                maxed = state.tntDamageTier >= UpgradePrices.MAX_TNT_DAMAGE_TIER,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                onPurchase = { it.buyTntDamageUpgrade(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = if (state.tntCountTier >= UpgradePrices.MAX_DISPENSER_TNT_TIER) "Dispenser TNT Count Maxed" else "Dispenser TNT Count Tier $nextTntDamage",
                description = listOf("&7+96 TNT inside dispensers (Max ${UpgradePrices.MAX_DISPENSER_TNT_TIER})."),
                icon = Material.DISPENSER,
                tierNumber = nextTntCount,
                cost = UpgradePrices.dispenserTntCost(nextTntDamage, playerCount),
                maxed = state.tntCountTier >= UpgradePrices.MAX_DISPENSER_TNT_TIER,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                onPurchase = { it.buyTntCountUpgrade(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = if (state.homingMissileTier >= UpgradePrices.MAX_HOMING_MISSILE_TIER) "Homing Missile Maxed" else "Homing Missile Tier $nextHoming",
                description = listOf(
                    "&7Primed TNT magnetizes toward nearby mobs",
                    "&7with &e${homingAccuracyPct}% &7accuracy (Max 80%)."
                ),
                icon = Material.FIREWORK_ROCKET,
                tierNumber = nextHoming,
                cost = UpgradePrices.homingMissileCost(nextHoming, playerCount),
                maxed = state.homingMissileTier >= UpgradePrices.MAX_HOMING_MISSILE_TIER,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                onPurchase = { it.buyHomingMissileUpgrade(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = "Concussion Charges",
                description = listOf(
                    "&7TNT damages explosion-immune mobs",
                    "&7and prevents Shifters from blinking."
                ),
                icon = Material.ENDER_PEARL,
                tierNumber = 1,
                cost = UpgradePrices.concussionTntCost(playerCount),
                maxed = state.concussionTnt,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                onPurchase = { it.buyConcussionTnt(player) }
            )
        )
    }

    private fun enchantmentEntries(
        player: Player,
        state: SharedUpgradeState,
        roundAvailable: Boolean,
        unlockRound: Int,
        playerCount: Int
    ): List<BastionUpgradeInterface.UpgradeTierEntry> {
        val nextSharpness = (state.sharpnessTier + 1).coerceAtMost(UpgradePrices.MAX_SHARPNESS_TIER)
        val nextSweeping = (state.sweepingEdgeTier + 1).coerceAtMost(UpgradePrices.MAX_SWEEPING_EDGE_TIER)
        val nextPower = (state.powerTier + 1).coerceAtMost(UpgradePrices.MAX_POWER_TIER)
        val nextPiercing = (state.piercingTier + 1).coerceAtMost(UpgradePrices.MAX_PIERCING_TIER)
        val nextQuickCharge = (state.quickChargeTier + 1).coerceAtMost(UpgradePrices.MAX_QUICK_CHARGE_TIER)
        val nextProtection = (state.protectionTier + 1).coerceAtMost(UpgradePrices.MAX_PROTECTION_TIER)

        return listOf(
            BastionUpgradeInterface.UpgradeTierEntry(
                name = if (state.sharpnessTier >= UpgradePrices.MAX_SHARPNESS_TIER) "Sharpness Maxed" else "Sharpness $nextSharpness",
                description = listOf("&7Enchants team swords & axes with Sharpness $nextSharpness (Max ${UpgradePrices.MAX_SHARPNESS_TIER})."),
                icon = Material.ENCHANTED_BOOK,
                tierNumber = nextSharpness,
                cost = UpgradePrices.sharpnessCost(nextSharpness, playerCount),
                maxed = state.sharpnessTier >= UpgradePrices.MAX_SHARPNESS_TIER,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                onPurchase = { it.buySharpnessUpgrade(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = if (state.sweepingEdgeTier >= UpgradePrices.MAX_SWEEPING_EDGE_TIER) "Sweeping Edge Maxed" else "Sweeping Edge $nextSweeping",
                description = listOf("&7Enchants team swords with Sweeping Edge $nextSweeping (Max ${UpgradePrices.MAX_SWEEPING_EDGE_TIER})."),
                icon = Material.IRON_SWORD,
                tierNumber = nextSweeping,
                cost = UpgradePrices.sweepingEdgeCost(nextSweeping, playerCount),
                maxed = state.sweepingEdgeTier >= UpgradePrices.MAX_SWEEPING_EDGE_TIER,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                onPurchase = { it.buySweepingEdgeUpgrade(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = if (state.powerTier >= UpgradePrices.MAX_POWER_TIER) "Power Maxed" else "Power $nextPower",
                description = listOf("&7Enchants team bows with Power $nextPower (Max ${UpgradePrices.MAX_POWER_TIER})."),
                icon = Material.BOW,
                tierNumber = nextPower,
                cost = UpgradePrices.powerCost(nextPower, playerCount),
                maxed = state.powerTier >= UpgradePrices.MAX_POWER_TIER,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                onPurchase = { it.buyPowerUpgrade(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = if (state.piercingTier >= UpgradePrices.MAX_PIERCING_TIER) "Piercing Maxed" else "Piercing $nextPiercing",
                description = listOf("&7Enchants team crossbows with Piercing $nextPiercing (Max ${UpgradePrices.MAX_PIERCING_TIER})."),
                icon = Material.CROSSBOW,
                tierNumber = nextPiercing,
                cost = UpgradePrices.piercingCost(nextPiercing, playerCount),
                maxed = state.piercingTier >= UpgradePrices.MAX_PIERCING_TIER,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                onPurchase = { it.buyPiercingUpgrade(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = if (state.quickChargeTier >= UpgradePrices.MAX_QUICK_CHARGE_TIER) "Quick Charge Maxed" else "Quick Charge $nextQuickCharge",
                description = listOf("&7Enchants team crossbows with Quick Charge $nextQuickCharge (Max ${UpgradePrices.MAX_QUICK_CHARGE_TIER})."),
                icon = Material.CROSSBOW,
                tierNumber = nextQuickCharge,
                cost = UpgradePrices.quickChargeCost(nextQuickCharge, playerCount),
                maxed = state.quickChargeTier >= UpgradePrices.MAX_QUICK_CHARGE_TIER,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                onPurchase = { it.buyQuickChargeUpgrade(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = if (state.protectionTier >= UpgradePrices.MAX_PROTECTION_TIER) "Protection Maxed" else "Protection $nextProtection",
                description = listOf("&7Enchants team armor with Protection $nextProtection (Max ${UpgradePrices.MAX_PROTECTION_TIER})."),
                icon = Material.DIAMOND_CHESTPLATE,
                tierNumber = nextProtection,
                cost = UpgradePrices.protectionCost(nextProtection, playerCount),
                maxed = state.protectionTier >= UpgradePrices.MAX_PROTECTION_TIER,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                onPurchase = { it.buyProtectionUpgrade(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = "Infinity Bow",
                description = listOf("&7Adds Infinity to team bows."),
                icon = Material.SPECTRAL_ARROW,
                tierNumber = 1,
                cost = UpgradePrices.infinityBowCost(playerCount),
                maxed = state.infinityBow,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                onPurchase = { it.buyInfinityBow(player) }
            )
        )
    }

    private fun attributeEntries(
        player: Player,
        state: SharedUpgradeState,
        roundAvailable: Boolean,
        unlockRound: Int,
        playerCount: Int
    ): List<BastionUpgradeInterface.UpgradeTierEntry> {
        val nextHp = (state.maxHealthTier + 1).coerceAtMost(UpgradePrices.MAX_MAX_HEALTH_TIER)
        val nextSpeed = (state.moveSpeedTier + 1).coerceAtMost(UpgradePrices.MAX_MOVE_SPEED_TIER)
        val nextDmg = (state.attackDamageTier + 1).coerceAtMost(UpgradePrices.MAX_ATTACK_DAMAGE_TIER)
        val nextAtkSpeed = (state.attackSpeedTier + 1).coerceAtMost(UpgradePrices.MAX_ATTACK_SPEED_TIER)
        val nextTough = (state.toughnessTier + 1).coerceAtMost(UpgradePrices.MAX_TOUGHNESS_TIER)

        return listOf(
            BastionUpgradeInterface.UpgradeTierEntry(
                name = if (state.maxHealthTier >= UpgradePrices.MAX_MAX_HEALTH_TIER) "Max Health Maxed" else "Max Health Tier $nextHp",
                description = listOf("&7+${UpgradePrices.maxHealthBonusHp(nextHp).toInt()} bonus max HP (Max ${UpgradePrices.MAX_MAX_HEALTH_TIER})."),
                icon = Material.APPLE,
                tierNumber = nextHp,
                cost = UpgradePrices.maxHealthCost(nextHp, playerCount),
                maxed = state.maxHealthTier >= UpgradePrices.MAX_MAX_HEALTH_TIER,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                onPurchase = { it.buyMaxHealthUpgrade(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = if (state.moveSpeedTier >= UpgradePrices.MAX_MOVE_SPEED_TIER) "Move Speed Maxed" else "Move Speed Tier $nextSpeed",
                description = listOf("&7+${(UpgradePrices.moveSpeedBonusMultiplier(nextSpeed) * 100).toInt()}% base movement speed (Max ${UpgradePrices.MAX_MOVE_SPEED_TIER})."),
                icon = Material.FEATHER,
                tierNumber = nextSpeed,
                cost = UpgradePrices.moveSpeedCost(nextSpeed, playerCount),
                maxed = state.moveSpeedTier >= UpgradePrices.MAX_MOVE_SPEED_TIER,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                onPurchase = { it.buyMoveSpeedUpgrade(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = if (state.attackDamageTier >= UpgradePrices.MAX_ATTACK_DAMAGE_TIER) "Attack Damage Maxed" else "Attack Damage Tier $nextDmg",
                description = listOf("&7+${(UpgradePrices.attackDamageBonusMultiplier(nextDmg) * 100).toInt()}% melee/attribute damage (Max ${UpgradePrices.MAX_ATTACK_DAMAGE_TIER})."),
                icon = Material.DIAMOND_SWORD,
                tierNumber = nextDmg,
                cost = UpgradePrices.attackDamageCost(nextDmg, playerCount),
                maxed = state.attackDamageTier >= UpgradePrices.MAX_ATTACK_DAMAGE_TIER,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                onPurchase = { it.buyAttackDamageUpgrade(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = if (state.attackSpeedTier >= UpgradePrices.MAX_ATTACK_SPEED_TIER) "Attack Speed Maxed" else "Attack Speed Tier $nextAtkSpeed",
                description = listOf("&7+${(UpgradePrices.attackSpeedBonusMultiplier(nextAtkSpeed) * 100).toInt()}% attack speed (Max ${UpgradePrices.MAX_ATTACK_SPEED_TIER})."),
                icon = Material.GOLDEN_SWORD,
                tierNumber = nextAtkSpeed,
                cost = UpgradePrices.attackSpeedCost(nextAtkSpeed, playerCount),
                maxed = state.attackSpeedTier >= UpgradePrices.MAX_ATTACK_SPEED_TIER,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                onPurchase = { it.buyAttackSpeedUpgrade(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = if (state.toughnessTier >= UpgradePrices.MAX_TOUGHNESS_TIER) "Armor Toughness Maxed" else "Toughness Tier $nextTough",
                description = listOf("&7+${UpgradePrices.toughnessBonusValue(nextTough).toInt()} armor toughness (Max ${UpgradePrices.MAX_TOUGHNESS_TIER})."),
                icon = Material.NETHERITE_CHESTPLATE,
                tierNumber = nextTough,
                cost = UpgradePrices.toughnessCost(nextTough, playerCount),
                maxed = state.toughnessTier >= UpgradePrices.MAX_TOUGHNESS_TIER,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                onPurchase = { it.buyToughnessUpgrade(player) }
            )
        )
    }

    private fun potionEntries(
        player: Player,
        gearManager: PlayerGearManager?,
        roundAvailable: Boolean,
        unlockRound: Int,
        playerCount: Int
    ): List<BastionUpgradeInterface.UpgradeTierEntry> {
        val batch = PlayerGearManager.SPLASH_POTION_BATCH_SIZE
        val maxCap = PlayerGearManager.MAX_SPLASH_POTION_CAP

        val slowCount = gearManager?.countSplashPotion(player, SplashPotionKind.SLOWNESS) ?: 0
        val witherCount = gearManager?.countSplashPotion(player, SplashPotionKind.WITHER) ?: 0
        val weakCount = gearManager?.countSplashPotion(player, SplashPotionKind.WEAKNESS) ?: 0
        val poisonCount = gearManager?.countSplashPotion(player, SplashPotionKind.POISON) ?: 0
        val glowingCount = gearManager?.countSplashPotion(player, SplashPotionKind.GLOWING) ?: 0
        val levitationCount = gearManager?.countSplashPotion(player, SplashPotionKind.LEVITATION) ?: 0

        return listOf(
            BastionUpgradeInterface.UpgradeTierEntry(
                name = "Splash Frostbite (x$batch)",
                description = listOf("&7Slowness IV (20s) splash potions to stall late-game rushes."),
                icon = Material.SPLASH_POTION,
                tierNumber = 1,
                cost = UpgradePrices.splashSlownessCost(playerCount),
                maxed = slowCount >= maxCap,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                repeatable = true,
                heldCount = slowCount,
                onPurchase = { it.buySplashSlowness(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = "Splash Decay (x$batch)",
                description = listOf("&7Wither IV (16s) splash potions for heavy DoT vs. all mobs."),
                icon = Material.SPLASH_POTION,
                tierNumber = 1,
                cost = UpgradePrices.splashWitherCost(playerCount),
                maxed = witherCount >= maxCap,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                repeatable = true,
                heldCount = witherCount,
                onPurchase = { it.buySplashWither(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = "Splash Fatigue (x$batch)",
                description = listOf("&7Weakness III (24s) splash potions to cut mob melee damage."),
                icon = Material.SPLASH_POTION,
                tierNumber = 1,
                cost = UpgradePrices.splashWeaknessCost(playerCount),
                maxed = weakCount >= maxCap,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                repeatable = true,
                heldCount = weakCount,
                onPurchase = { it.buySplashWeakness(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = "Splash Venom (x$batch)",
                description = listOf("&7Poison III (18s) splash potions for non-undead targets."),
                icon = Material.SPLASH_POTION,
                tierNumber = 1,
                cost = UpgradePrices.splashPoisonCost(playerCount),
                maxed = poisonCount >= maxCap,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                repeatable = true,
                heldCount = poisonCount,
                onPurchase = { it.buySplashPoison(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = "Splash Tracking (x$batch)",
                description = listOf("&7Glowing (30s) splash potions to reveal bosses & stragglers."),
                icon = Material.SPLASH_POTION,
                tierNumber = 1,
                cost = UpgradePrices.splashGlowingCost(playerCount),
                maxed = glowingCount >= maxCap,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                repeatable = true,
                heldCount = glowingCount,
                onPurchase = { it.buySplashGlowing(player) }
            ),
            BastionUpgradeInterface.UpgradeTierEntry(
                name = "Splash Disruption (x$batch)",
                description = listOf("&7Levitation I (4s) splash potions to lift & cluster waves."),
                icon = Material.SPLASH_POTION,
                tierNumber = 1,
                cost = UpgradePrices.splashLevitationCost(playerCount),
                maxed = levitationCount >= maxCap,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                repeatable = true,
                heldCount = levitationCount,
                onPurchase = { it.buySplashLevitation(player) }
            )
        )
    }
}