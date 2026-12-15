package com.jeroenvdg.tntwars.interfaces

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.gui.guibuilders.ChestMenu
import com.jeroenvdg.minigame_utilities.gui.slots.addButton
import com.jeroenvdg.minigame_utilities.gui.slots.addItem
import com.jeroenvdg.minigame_utilities.makeItem
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.ArmorTier
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.Bastion
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.SharedUpgradeState
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.UpgradeManager
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.UpgradePrices
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.WeaponTier
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag

class BastionUpgradeInterface : IPlayerGUI {

    companion object : GUISingleton<BastionUpgradeInterface>("BastionUpgradeInterface")

    private enum class UpgradeCategory(
        val title: String,
        val icon: Material,
        val unlockRound: Int,
        val summary: String
    ) {
        GEAR(
            title = "Gear",
            icon = Material.IRON_SWORD,
            unlockRound = 1,
            summary = "Weapons, armor, bow, crossbow & shield"
        ),
        EFFECTS(
            title = "Effects",
            icon = Material.BLAZE_POWDER,
            unlockRound = UpgradePrices.UNLOCK_ROUND_EFFECTS,
            summary = "Shared Speed, Strength & Resistance"
        ),
        TNT(
            title = "TNT & Ordnance",
            icon = Material.TNT,
            unlockRound = UpgradePrices.UNLOCK_ROUND_TNT,
            summary = "Blast damage, homing & concussion"
        ),
        ENCHANTMENTS(
            title = "Enchantments",
            icon = Material.ENCHANTED_BOOK,
            unlockRound = UpgradePrices.UNLOCK_ROUND_ENCHANTS,
            summary = "Melee, bow, crossbow & armor enchants"
        )
    }

    private data class UpgradeTierEntry(
        val name: String,
        val description: List<String>,
        val icon: Material,
        val tierNumber: Int,
        val cost: Int,
        val maxed: Boolean,
        val roundAvailable: Boolean,
        val requiredRound: Int = 1,
        val onPurchase: (UpgradeManager) -> Boolean
    )

    override val name get() = guiName

    override fun create() {}

    override fun open(player: Player) {
        val gamemode = Bastion.instance
        val upgradeManager = gamemode?.upgradeManager
        if (gamemode == null || !gamemode.isActive || upgradeManager == null) {
            Soundial.play(player, Soundial.Fail)
            player.sendMessage(Textial.msg.parse("&cBastion is not currently active!"))
            return
        }

        val state = upgradeManager.state
        val currentRound = gamemode.roundManager?.currentRound ?: 1

        val menu = ChestMenu("Quartermaster Upgrades", 3) {
            val pane = makeItem(Material.GRAY_STAINED_GLASS_PANE) { named(" ") }
            for (i in 0 until 27) {
                addItem(i, pane)
            }

            addItem(
                4,
                makeItem(Material.GOLD_INGOT) {
                    named("&6&lTeam Gold: &e${state.gold}g")
                    setLore {
                        line("&7Current Round: &f$currentRound")
                        line("&7Shared across Blue Team. Gapples &")
                        line("&7arrows are tracked per player.")
                    }
                }
            )

            var slot = 10
            for (category in UpgradeCategory.entries) {
                val entries = getEntriesForCategory(category, player, state, currentRound, upgradeManager)
                val maxedCount = entries.count { it.maxed }
                val isLockedByRound = currentRound < category.unlockRound

                addButton(slot) {
                    displayItem = makeItem(if (isLockedByRound) Material.BARRIER else category.icon) {
                        named(
                            if (isLockedByRound) "&c&l${category.title} &7(Round ${category.unlockRound}+)"
                            else "&e&l${category.title}"
                        )
                        setLore {
                            line("&7${category.summary}")
                            line("&7Maxed / Unlocked: &f$maxedCount / ${entries.size}")
                            line("")
                            if (isLockedByRound) {
                                line("&cUnlocks at Round &6${category.unlockRound}&c!")
                            } else {
                                line("&eClick to view upgrades!")
                            }
                        }
                        flag(ItemFlag.HIDE_ATTRIBUTES)
                    }
                    playSound = true
                    onClick {
                        openCategoryDetail(player, category)
                    }
                }
                slot += 2
            }

            addButton(22) {
                displayItem = makeItem(Material.BARRIER) { named("&cClose") }
                playSound = false
                onClick { player.closeInventory() }
            }
        }

        menu.open(player)
        Soundial.play(player, Soundial.UIOpen)
    }

    private fun openCategoryDetail(player: Player, category: UpgradeCategory) {
        val gamemode = Bastion.instance ?: return
        val upgradeManager = gamemode.upgradeManager ?: return
        val state = upgradeManager.state
        val currentRound = gamemode.roundManager?.currentRound ?: 1
        val entries = getEntriesForCategory(category, player, state, currentRound, upgradeManager)

        val rows = 4
        val menu = ChestMenu("${category.title} Upgrades", rows) {
            val pane = makeItem(Material.GRAY_STAINED_GLASS_PANE) { named(" ") }
            for (i in (rows * 9 - 9) until (rows * 9)) {
                addItem(i, pane)
            }

            val maxedMaterial = Material.BARRIER

            for ((index, entry) in entries.withIndex()) {
                if (index >= 27) break

                val canAfford = state.gold >= entry.cost
                val displayMat = if (entry.maxed) maxedMaterial else entry.icon
                val stackAmount = if (!entry.maxed) entry.tierNumber.coerceIn(1, 64) else 1
                val nameColor = when {
                    entry.maxed -> "&a"
                    !entry.roundAvailable -> "&8"
                    canAfford -> "&e"
                    else -> "&c"
                }

                addButton(index) {
                    playSound = false
                    displayItem = makeItem(displayMat) {
                        maxStackSize(64)
                        amount(stackAmount)
                        named("$nameColor${entry.name}")
                        setLore {
                            for (descLine in entry.description) {
                                line(descLine)
                            }
                            line("")
                            when {
                                entry.maxed -> line("&a&lMAXED / UNLOCKED")
                                !entry.roundAvailable -> line("&c&lLOCKED &7(Round ${entry.requiredRound}+)")
                                else -> {
                                    line("&6Cost: &e${entry.cost}g")
                                    line(if (canAfford) "&eClick to purchase!" else "&cNot enough gold")
                                }
                            }
                        }
                        flag(ItemFlag.HIDE_ATTRIBUTES)
                    }
                    onClick {
                        if (entry.maxed) {
                            Soundial.play(player, Soundial.Fail)
                            return@onClick
                        }
                        if (!entry.roundAvailable) {
                            Soundial.play(player, Soundial.Fail)
                            player.sendMessage(Textial.msg.parse("&cUnlocks at Round ${entry.requiredRound}!"))
                            return@onClick
                        }
                        if (entry.onPurchase(upgradeManager)) {
                            Soundial.play(player, Soundial.Success)
                            openCategoryDetail(player, category)
                        } else {
                            Soundial.play(player, Soundial.Fail)
                        }
                    }
                }
            }

            addButton(rows * 9 - 5) {
                displayItem = makeItem(Material.ARROW) { named("&9Back to Categories") }
                playSound = false
                onClick { open(player) }
            }
        }

        menu.open(player)
        Soundial.play(player, Soundial.UIOpen)
    }

    private fun getEntriesForCategory(
        category: UpgradeCategory,
        player: Player,
        state: SharedUpgradeState,
        currentRound: Int,
        upgradeManager: UpgradeManager
    ): List<UpgradeTierEntry> {
        val gearManager = Bastion.instance?.gearManager
        val roundAvailable = currentRound >= category.unlockRound

        return when (category) {
            UpgradeCategory.GEAR -> {
                val nextWeapon = gearManager?.getNextWeaponTier()
                val nextArmor = gearManager?.getNextArmorTier()
                val weaponCost = upgradeManager.getNextWeaponCost()
                val armorCost = upgradeManager.getNextArmorCost()
                val weaponReqRound = nextWeapon?.let { UpgradePrices.requiredRoundForWeapon(it) } ?: 1
                val armorReqRound = nextArmor?.let { UpgradePrices.requiredRoundForArmor(it) } ?: 1

                listOf(
                    UpgradeTierEntry(
                        name = nextWeapon?.let {
                            "Upgrade Weapon (${it.name.lowercase().replaceFirstChar { c -> c.uppercase() }})"
                        } ?: "Weapon Maxed",
                        description = listOf("&7Upgrades team sword & axe tier for all players."),
                        icon = nextWeapon?.sword ?: Material.NETHERITE_SWORD,
                        tierNumber = nextWeapon?.ordinal ?: WeaponTier.entries.size,
                        cost = weaponCost ?: 0,
                        maxed = nextWeapon == null,
                        roundAvailable = currentRound >= weaponReqRound,
                        requiredRound = weaponReqRound,
                        onPurchase = { it.buyWeaponUpgrade(player) }
                    ),
                    UpgradeTierEntry(
                        name = nextArmor?.let {
                            "Upgrade Armor (${it.name.lowercase().replaceFirstChar { c -> c.uppercase() }})"
                        } ?: "Armor Maxed",
                        description = listOf("&7Upgrades team armor tier for all players."),
                        icon = nextArmor?.chestplate ?: Material.NETHERITE_CHESTPLATE,
                        tierNumber = nextArmor?.ordinal ?: ArmorTier.entries.size,
                        cost = armorCost ?: 0,
                        maxed = nextArmor == null,
                        roundAvailable = currentRound >= armorReqRound,
                        requiredRound = armorReqRound,
                        onPurchase = { it.buyArmorUpgrade(player) }
                    ),
                    UpgradeTierEntry(
                        name = "Bow & Arrows",
                        description = listOf("&7Unlocks bow for team; arrows stay personal."),
                        icon = Material.BOW,
                        tierNumber = 1,
                        cost = UpgradePrices.BOW_UNLOCK,
                        maxed = gearManager?.hasBow() == true,
                        roundAvailable = true,
                        onPurchase = { it.buyBowUnlock(player) }
                    ),
                    UpgradeTierEntry(
                        name = "Crossbow",
                        description = listOf(
                            "&7Unlocks a crossbow for the team.",
                            "&7Unlocks at Round ${UpgradePrices.UNLOCK_ROUND_CROSSBOW}."
                        ),
                        icon = Material.CROSSBOW,
                        tierNumber = 1,
                        cost = UpgradePrices.CROSSBOW_UNLOCK,
                        maxed = gearManager?.hasCrossbow() == true,
                        roundAvailable = currentRound >= UpgradePrices.UNLOCK_ROUND_CROSSBOW,
                        requiredRound = UpgradePrices.UNLOCK_ROUND_CROSSBOW,
                        onPurchase = { it.buyCrossbowUnlock(player) }
                    ),
                    UpgradeTierEntry(
                        name = "Battle Axe",
                        description = listOf("&7Unlocks a team axe scaling with weapon tier."),
                        icon = gearManager?.weaponTier?.axe ?: Material.IRON_AXE,
                        tierNumber = 1,
                        cost = UpgradePrices.AXE_UNLOCK,
                        maxed = gearManager?.hasAxe() == true,
                        roundAvailable = true,
                        onPurchase = { it.buyAxeUnlock(player) }
                    ),
                    UpgradeTierEntry(
                        name = "Shield",
                        description = listOf("&7Unlocks an off-hand shield for the team."),
                        icon = Material.SHIELD,
                        tierNumber = 1,
                        cost = UpgradePrices.SHIELD_UNLOCK,
                        maxed = gearManager?.hasShield() == true,
                        roundAvailable = true,
                        onPurchase = { it.buyShieldUnlock(player) }
                    )
                )
            }

            UpgradeCategory.EFFECTS -> {
                val nextSpeed = (state.speedTier + 1).coerceAtMost(UpgradePrices.MAX_SPEED_TIER)
                val nextStrength = (state.strengthTier + 1).coerceAtMost(UpgradePrices.MAX_STRENGTH_TIER)
                val nextResistance = (state.resistanceTier + 1).coerceAtMost(UpgradePrices.MAX_RESISTANCE_TIER)

                listOf(
                    UpgradeTierEntry(
                        name = if (state.speedTier >= UpgradePrices.MAX_SPEED_TIER) "Speed Maxed" else "Speed Tier $nextSpeed",
                        description = listOf("&7Shared permanent Speed $nextSpeed buff (Max ${UpgradePrices.MAX_SPEED_TIER})."),
                        icon = Material.SUGAR,
                        tierNumber = nextSpeed,
                        cost = UpgradePrices.speedCost(nextSpeed),
                        maxed = state.speedTier >= UpgradePrices.MAX_SPEED_TIER,
                        roundAvailable = roundAvailable,
                        requiredRound = category.unlockRound,
                        onPurchase = { it.buySpeedUpgrade(player) }
                    ),
                    UpgradeTierEntry(
                        name = if (state.strengthTier >= UpgradePrices.MAX_STRENGTH_TIER) "Strength Maxed" else "Strength Tier $nextStrength",
                        description = listOf("&7Shared permanent Strength $nextStrength buff (Max ${UpgradePrices.MAX_STRENGTH_TIER})."),
                        icon = Material.BLAZE_POWDER,
                        tierNumber = nextStrength,
                        cost = UpgradePrices.strengthCost(nextStrength),
                        maxed = state.strengthTier >= UpgradePrices.MAX_STRENGTH_TIER,
                        roundAvailable = roundAvailable,
                        requiredRound = category.unlockRound,
                        onPurchase = { it.buyStrengthUpgrade(player) }
                    ),
                    UpgradeTierEntry(
                        name = if (state.resistanceTier >= UpgradePrices.MAX_RESISTANCE_TIER) "Resistance Maxed" else "Resistance Tier $nextResistance",
                        description = listOf("&7Shared permanent Resistance $nextResistance buff (Max ${UpgradePrices.MAX_RESISTANCE_TIER})."),
                        icon = Material.SHIELD,
                        tierNumber = nextResistance,
                        cost = UpgradePrices.resistanceCost(nextResistance),
                        maxed = state.resistanceTier >= UpgradePrices.MAX_RESISTANCE_TIER,
                        roundAvailable = roundAvailable,
                        requiredRound = category.unlockRound,
                        onPurchase = { it.buyResistanceUpgrade(player) }
                    )
                )
            }

            UpgradeCategory.TNT -> {
                val nextTntDamage = (state.tntDamageTier + 1).coerceAtMost(UpgradePrices.MAX_TNT_DAMAGE_TIER)
                val nextHoming = (state.homingMissileTier + 1).coerceAtMost(UpgradePrices.MAX_HOMING_MISSILE_TIER)
                val homingAccuracyPct = (UpgradePrices.homingMissileAccuracy(nextHoming) * 100).toInt()

                listOf(
                    UpgradeTierEntry(
                        name = if (state.tntDamageTier >= UpgradePrices.MAX_TNT_DAMAGE_TIER) "High-Yield TNT Maxed" else "High-Yield TNT Tier $nextTntDamage",
                        description = listOf("&7+${nextTntDamage * 25}% total TNT blast damage to mobs (Max ${UpgradePrices.MAX_TNT_DAMAGE_TIER})."),
                        icon = Material.TNT,
                        tierNumber = nextTntDamage,
                        cost = UpgradePrices.tntDamageCost(nextTntDamage),
                        maxed = state.tntDamageTier >= UpgradePrices.MAX_TNT_DAMAGE_TIER,
                        roundAvailable = roundAvailable,
                        requiredRound = category.unlockRound,
                        onPurchase = { it.buyTntDamageUpgrade(player) }
                    ),
                    UpgradeTierEntry(
                        name = if (state.homingMissileTier >= UpgradePrices.MAX_HOMING_MISSILE_TIER) "Homing Missile Maxed" else "Homing Missile Tier $nextHoming",
                        description = listOf(
                            "&7Primed TNT magnetizes toward nearby mobs",
                            "&7with &e${homingAccuracyPct}% &7accuracy (Max 80%)."
                        ),
                        icon = Material.FIREWORK_ROCKET,
                        tierNumber = nextHoming,
                        cost = UpgradePrices.homingMissileCost(nextHoming),
                        maxed = state.homingMissileTier >= UpgradePrices.MAX_HOMING_MISSILE_TIER,
                        roundAvailable = roundAvailable,
                        requiredRound = category.unlockRound,
                        onPurchase = { it.buyHomingMissileUpgrade(player) }
                    ),
                    UpgradeTierEntry(
                        name = "Concussion Charges",
                        description = listOf(
                            "&7TNT damages explosion-immune mobs",
                            "&7and prevents Shifters from blinking."
                        ),
                        icon = Material.ENDER_PEARL,
                        tierNumber = 1,
                        cost = UpgradePrices.CONCUSSION_TNT,
                        maxed = state.concussionTnt,
                        roundAvailable = roundAvailable,
                        requiredRound = category.unlockRound,
                        onPurchase = { it.buyConcussionTnt(player) }
                    )
                )
            }

            UpgradeCategory.ENCHANTMENTS -> {
                val nextSharpness = (state.sharpnessTier + 1).coerceAtMost(UpgradePrices.MAX_SHARPNESS_TIER)
                val nextSweeping = (state.sweepingEdgeTier + 1).coerceAtMost(UpgradePrices.MAX_SWEEPING_EDGE_TIER)
                val nextPower = (state.powerTier + 1).coerceAtMost(UpgradePrices.MAX_POWER_TIER)
                val nextPiercing = (state.piercingTier + 1).coerceAtMost(UpgradePrices.MAX_PIERCING_TIER)
                val nextQuickCharge = (state.quickChargeTier + 1).coerceAtMost(UpgradePrices.MAX_QUICK_CHARGE_TIER)
                val nextProtection = (state.protectionTier + 1).coerceAtMost(UpgradePrices.MAX_PROTECTION_TIER)

                listOf(
                    UpgradeTierEntry(
                        name = if (state.sharpnessTier >= UpgradePrices.MAX_SHARPNESS_TIER) "Sharpness Maxed" else "Sharpness $nextSharpness",
                        description = listOf("&7Enchants team swords & axes with Sharpness $nextSharpness (Max ${UpgradePrices.MAX_SHARPNESS_TIER})."),
                        icon = Material.ENCHANTED_BOOK,
                        tierNumber = nextSharpness,
                        cost = UpgradePrices.sharpnessCost(nextSharpness),
                        maxed = state.sharpnessTier >= UpgradePrices.MAX_SHARPNESS_TIER,
                        roundAvailable = roundAvailable,
                        requiredRound = category.unlockRound,
                        onPurchase = { it.buySharpnessUpgrade(player) }
                    ),
                    UpgradeTierEntry(
                        name = if (state.sweepingEdgeTier >= UpgradePrices.MAX_SWEEPING_EDGE_TIER) "Sweeping Edge Maxed" else "Sweeping Edge $nextSweeping",
                        description = listOf("&7Enchants team swords with Sweeping Edge $nextSweeping (Max ${UpgradePrices.MAX_SWEEPING_EDGE_TIER})."),
                        icon = Material.IRON_SWORD,
                        tierNumber = nextSweeping,
                        cost = UpgradePrices.sweepingEdgeCost(nextSweeping),
                        maxed = state.sweepingEdgeTier >= UpgradePrices.MAX_SWEEPING_EDGE_TIER,
                        roundAvailable = roundAvailable,
                        requiredRound = category.unlockRound,
                        onPurchase = { it.buySweepingEdgeUpgrade(player) }
                    ),
                    UpgradeTierEntry(
                        name = if (state.powerTier >= UpgradePrices.MAX_POWER_TIER) "Power Maxed" else "Power $nextPower",
                        description = listOf("&7Enchants team bows with Power $nextPower (Max ${UpgradePrices.MAX_POWER_TIER})."),
                        icon = Material.BOW,
                        tierNumber = nextPower,
                        cost = UpgradePrices.powerCost(nextPower),
                        maxed = state.powerTier >= UpgradePrices.MAX_POWER_TIER,
                        roundAvailable = roundAvailable,
                        requiredRound = category.unlockRound,
                        onPurchase = { it.buyPowerUpgrade(player) }
                    ),
                    UpgradeTierEntry(
                        name = if (state.piercingTier >= UpgradePrices.MAX_PIERCING_TIER) "Piercing Maxed" else "Piercing $nextPiercing",
                        description = listOf("&7Enchants team crossbows with Piercing $nextPiercing (Max ${UpgradePrices.MAX_PIERCING_TIER})."),
                        icon = Material.CROSSBOW,
                        tierNumber = nextPiercing,
                        cost = UpgradePrices.piercingCost(nextPiercing),
                        maxed = state.piercingTier >= UpgradePrices.MAX_PIERCING_TIER,
                        roundAvailable = roundAvailable,
                        requiredRound = category.unlockRound,
                        onPurchase = { it.buyPiercingUpgrade(player) }
                    ),
                    UpgradeTierEntry(
                        name = if (state.quickChargeTier >= UpgradePrices.MAX_QUICK_CHARGE_TIER) "Quick Charge Maxed" else "Quick Charge $nextQuickCharge",
                        description = listOf("&7Enchants team crossbows with Quick Charge $nextQuickCharge (Max ${UpgradePrices.MAX_QUICK_CHARGE_TIER})."),
                        icon = Material.CROSSBOW,
                        tierNumber = nextQuickCharge,
                        cost = UpgradePrices.quickChargeCost(nextQuickCharge),
                        maxed = state.quickChargeTier >= UpgradePrices.MAX_QUICK_CHARGE_TIER,
                        roundAvailable = roundAvailable,
                        requiredRound = category.unlockRound,
                        onPurchase = { it.buyQuickChargeUpgrade(player) }
                    ),
                    UpgradeTierEntry(
                        name = if (state.protectionTier >= UpgradePrices.MAX_PROTECTION_TIER) "Protection Maxed" else "Protection $nextProtection",
                        description = listOf("&7Enchants team armor with Protection $nextProtection (Max ${UpgradePrices.MAX_PROTECTION_TIER})."),
                        icon = Material.DIAMOND_CHESTPLATE,
                        tierNumber = nextProtection,
                        cost = UpgradePrices.protectionCost(nextProtection),
                        maxed = state.protectionTier >= UpgradePrices.MAX_PROTECTION_TIER,
                        roundAvailable = roundAvailable,
                        requiredRound = category.unlockRound,
                        onPurchase = { it.buyProtectionUpgrade(player) }
                    ),
                    UpgradeTierEntry(
                        name = "Infinity Bow",
                        description = listOf("&7Adds Infinity to team bows."),
                        icon = Material.SPECTRAL_ARROW,
                        tierNumber = 1,
                        cost = UpgradePrices.INFINITY_BOW,
                        maxed = state.infinityBow,
                        roundAvailable = roundAvailable,
                        requiredRound = category.unlockRound,
                        onPurchase = { it.buyInfinityBow(player) }
                    )
                )
            }
        }
    }
}