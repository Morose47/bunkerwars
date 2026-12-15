package com.jeroenvdg.tntwars.interfaces

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.gui.guibuilders.ChestMenu
import com.jeroenvdg.minigame_utilities.gui.slots.addButton
import com.jeroenvdg.minigame_utilities.gui.slots.addItem
import com.jeroenvdg.minigame_utilities.makeItem
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.Bastion
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.SharedUpgradeState
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.UpgradeManager
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag

class ADUpgradeInterface : IPlayerGUI {

    companion object : GUISingleton<ADUpgradeInterface>("ADUpgradeInterface")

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
            summary = "Upgrade team sword, armor, and bow"
        ),
        EFFECTS(
            title = "Effects",
            icon = Material.BLAZE_POWDER,
            unlockRound = UpgradeManager.UNLOCK_ROUND_EFFECTS,
            summary = "Shared Speed, Strength & Resistance"
        ),
        TNT(
            title = "TNT & Ordnance",
            icon = Material.TNT,
            unlockRound = UpgradeManager.UNLOCK_ROUND_TNT,
            summary = "Boost blast damage & break immunity"
        ),
        ENCHANTMENTS(
            title = "Enchantments",
            icon = Material.ENCHANTED_BOOK,
            unlockRound = UpgradeManager.UNLOCK_ROUND_ENCHANTS,
            summary = "Enchant team sword, bow, and armor"
        )
    }

    private data class UpgradeTierEntry(
        val name: String,
        val description: List<String>,
        val icon: Material,
        val tierNumber: Int,
        val cost: Int,
        val unlocked: Boolean,
        val roundAvailable: Boolean,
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
                val entries = getEntriesForCategory(category, player, state, currentRound)
                val unlockedCount = entries.count { it.unlocked }
                val isLockedByRound = currentRound < category.unlockRound

                addButton(slot) {
                    displayItem = makeItem(if (isLockedByRound) Material.BARRIER else category.icon) {
                        named(
                            if (isLockedByRound) "&c&l${category.title} &7(Round ${category.unlockRound}+)"
                            else "&e&l${category.title}"
                        )
                        setLore {
                            line("&7${category.summary}")
                            line("&7Progress: &f$unlockedCount / ${entries.size}")
                            line("")
                            if (isLockedByRound) {
                                line("&cUnlocks at Round &6${category.unlockRound}&c!")
                            } else {
                                line("&eClick to view tiers!")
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
        val entries = getEntriesForCategory(category, player, state, currentRound)

        val rows = 4
        val menu = ChestMenu("${category.title} Upgrades", rows) {
            val pane = makeItem(Material.GRAY_STAINED_GLASS_PANE) { named(" ") }
            for (i in (rows * 9 - 9) until (rows * 9)) {
                addItem(i, pane)
            }

            val lockedMaterial = Material.GLASS_BOTTLE

            for ((index, entry) in entries.withIndex()) {
                if (index >= 27) break

                val canAfford = state.gold >= entry.cost
                val displayMat = if (entry.unlocked) entry.icon else lockedMaterial
                val stackAmount = if (entry.unlocked) entry.tierNumber.coerceIn(1, 64) else 1
                val nameColor = when {
                    entry.unlocked -> "&a"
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
                                entry.unlocked -> line("&a&lUNLOCKED")
                                !entry.roundAvailable -> line("&c&lLOCKED &7(Round ${category.unlockRound}+)")
                                else -> {
                                    line("&6Cost: &e${entry.cost}g")
                                    line(if (canAfford) "&eClick to purchase!" else "&cNot enough gold")
                                }
                            }
                        }
                        flag(ItemFlag.HIDE_ATTRIBUTES)
                    }
                    onClick {
                        if (entry.unlocked) {
                            Soundial.play(player, Soundial.Fail)
                            return@onClick
                        }
                        if (!entry.roundAvailable) {
                            Soundial.play(player, Soundial.Fail)
                            player.sendMessage(Textial.msg.parse("&cUnlocks at Round ${category.unlockRound}!"))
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
        currentRound: Int
    ): List<UpgradeTierEntry> {
        val gearManager = Bastion.instance?.gearManager
        val roundAvailable = currentRound >= category.unlockRound

        return when (category) {
            UpgradeCategory.GEAR -> {
                val weaponCost = gearManager?.getNextWeaponCost(player)
                val armorCost = gearManager?.getNextArmorCost(player)
                val hasBow = gearManager?.hasBow(player) == true

                listOf(
                    UpgradeTierEntry(
                        name = "Next Weapon Tier",
                        description = listOf("&7Upgrades melee sword tier for all players."),
                        icon = Material.IRON_SWORD,
                        tierNumber = 1,
                        cost = weaponCost ?: 0,
                        unlocked = weaponCost == null,
                        roundAvailable = true,
                        onPurchase = { it.buyWeaponUpgrade(player) }
                    ),
                    UpgradeTierEntry(
                        name = "Next Armor Tier",
                        description = listOf("&7Upgrades armor tier for all players."),
                        icon = Material.IRON_CHESTPLATE,
                        tierNumber = 1,
                        cost = armorCost ?: 0,
                        unlocked = armorCost == null,
                        roundAvailable = true,
                        onPurchase = { it.buyArmorUpgrade(player) }
                    ),
                    UpgradeTierEntry(
                        name = "Bow & Arrows",
                        description = listOf("&7Unlocks bow for team; arrows stay personal."),
                        icon = Material.BOW,
                        tierNumber = 1,
                        cost = 45,
                        unlocked = hasBow,
                        roundAvailable = true,
                        onPurchase = { it.buyBowUnlock(player) }
                    )
                )
            }

            UpgradeCategory.EFFECTS -> listOf(
                UpgradeTierEntry(
                    name = "Speed I",
                    description = listOf("&7Shared permanent Speed I buff."),
                    icon = Material.SUGAR,
                    tierNumber = 1,
                    cost = 60,
                    unlocked = state.speedTier >= 1,
                    roundAvailable = roundAvailable,
                    onPurchase = { it.buySpeedUpgrade(player) }
                ),
                UpgradeTierEntry(
                    name = "Speed II",
                    description = listOf("&7Shared permanent Speed II buff."),
                    icon = Material.SUGAR,
                    tierNumber = 2,
                    cost = 110,
                    unlocked = state.speedTier >= 2,
                    roundAvailable = roundAvailable,
                    onPurchase = { it.buySpeedUpgrade(player) }
                ),
                UpgradeTierEntry(
                    name = "Strength I",
                    description = listOf("&7Shared permanent Strength I buff."),
                    icon = Material.BLAZE_POWDER,
                    tierNumber = 1,
                    cost = 80,
                    unlocked = state.strengthTier >= 1,
                    roundAvailable = roundAvailable,
                    onPurchase = { it.buyStrengthUpgrade(player) }
                ),
                UpgradeTierEntry(
                    name = "Strength II",
                    description = listOf("&7Shared permanent Strength II buff."),
                    icon = Material.BLAZE_POWDER,
                    tierNumber = 2,
                    cost = 150,
                    unlocked = state.strengthTier >= 2,
                    roundAvailable = roundAvailable,
                    onPurchase = { it.buyStrengthUpgrade(player) }
                ),
                UpgradeTierEntry(
                    name = "Resistance I",
                    description = listOf("&7Shared permanent Resistance I buff."),
                    icon = Material.SHIELD,
                    tierNumber = 1,
                    cost = 100,
                    unlocked = state.resistanceTier >= 1,
                    roundAvailable = roundAvailable,
                    onPurchase = { it.buyResistanceUpgrade(player) }
                )
            )

            UpgradeCategory.TNT -> (1..3).map { tier ->
                UpgradeTierEntry(
                    name = "High-Yield TNT Tier $tier",
                    description = listOf("&7+${tier * 25}% total TNT blast damage to mobs."),
                    icon = Material.TNT,
                    tierNumber = tier,
                    cost = 120 + (tier - 1) * 80,
                    unlocked = state.tntDamageTier >= tier,
                    roundAvailable = roundAvailable,
                    onPurchase = { it.buyTntDamageUpgrade(player) }
                )
            } + UpgradeTierEntry(
                name = "Concussion Charges",
                description = listOf(
                    "&7TNT damages explosion-immune mobs",
                    "&7and prevents Shifters from blinking."
                ),
                icon = Material.ENDER_PEARL,
                tierNumber = 1,
                cost = 220,
                unlocked = state.concussionTnt,
                roundAvailable = roundAvailable,
                onPurchase = { it.buyConcussionTnt(player) }
            )

            UpgradeCategory.ENCHANTMENTS -> (1..3).map { tier ->
                UpgradeTierEntry(
                    name = "Sharpness $tier",
                    description = listOf("&7Enchants team melee swords with Sharpness $tier."),
                    icon = Material.ENCHANTED_BOOK,
                    tierNumber = tier,
                    cost = 150 + (tier - 1) * 90,
                    unlocked = state.sharpnessTier >= tier,
                    roundAvailable = roundAvailable,
                    onPurchase = { it.buySharpnessUpgrade(player) }
                )
            } + (1..3).map { tier ->
                UpgradeTierEntry(
                    name = "Power $tier",
                    description = listOf("&7Enchants team bows with Power $tier."),
                    icon = Material.BOW,
                    tierNumber = tier,
                    cost = 150 + (tier - 1) * 90,
                    unlocked = state.powerTier >= tier,
                    roundAvailable = roundAvailable,
                    onPurchase = { it.buyPowerUpgrade(player) }
                )
            } + (1..3).map { tier ->
                UpgradeTierEntry(
                    name = "Protection $tier",
                    description = listOf("&7Enchants team armor with Protection $tier."),
                    icon = Material.DIAMOND_CHESTPLATE,
                    tierNumber = tier,
                    cost = 160 + (tier - 1) * 100,
                    unlocked = state.protectionTier >= tier,
                    roundAvailable = roundAvailable,
                    onPurchase = { it.buyProtectionUpgrade(player) }
                )
            } + UpgradeTierEntry(
                name = "Infinity Bow",
                description = listOf("&7Adds Infinity to team bows."),
                icon = Material.SPECTRAL_ARROW,
                tierNumber = 1,
                cost = 260,
                unlocked = state.infinityBow,
                roundAvailable = roundAvailable,
                onPurchase = { it.buyInfinityBow(player) }
            )
        }
    }
}