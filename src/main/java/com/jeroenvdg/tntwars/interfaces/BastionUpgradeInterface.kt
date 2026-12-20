package com.jeroenvdg.tntwars.interfaces

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.gui.guibuilders.ChestMenu
import com.jeroenvdg.minigame_utilities.gui.slots.addButton
import com.jeroenvdg.minigame_utilities.gui.slots.addItem
import com.jeroenvdg.minigame_utilities.makeItem
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.Bastion
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.HoldoutDifficulty
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.PlayerGearManager
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.RoundPhase
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.SharedUpgradeState
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.UpgradeCategory as PriceCategory
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.UpgradeManager
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.UpgradePrices
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag

class BastionUpgradeInterface : IPlayerGUI {

    companion object : GUISingleton<BastionUpgradeInterface>("BastionUpgradeInterface")

    internal enum class UpgradeCategory(
        val title: String,
        val icon: Material,
        val unlockRound: Int,
        val summary: String,
        val priceCategory: PriceCategory?
    ) {
        GEAR(
            title = "Gear",
            icon = Material.IRON_SWORD,
            unlockRound = 1,
            summary = "Weapons, armor, bow, crossbow, shield, and Bastion Golems",
            priceCategory = null
        ),
        EFFECTS(
            title = "Effects",
            icon = Material.BLAZE_POWDER,
            unlockRound = UpgradePrices.UNLOCK_ROUND_EFFECTS,
            summary = "Shared Speed, Strength, Resistance & Regen",
            priceCategory = PriceCategory.EFFECTS
        ),
        TNT(
            title = "TNT & Ordnance",
            icon = Material.TNT,
            unlockRound = UpgradePrices.UNLOCK_ROUND_TNT,
            summary = "Blast damage, dispenser TNT count, homing & concussion",
            priceCategory = PriceCategory.TNT
        ),
        ENCHANTMENTS(
            title = "Enchantments",
            icon = Material.ENCHANTED_BOOK,
            unlockRound = UpgradePrices.UNLOCK_ROUND_ENCHANTS,
            summary = "Melee, bow, crossbow & armor enchants",
            priceCategory = PriceCategory.ENCHANTS
        ),
        ATTRIBUTES(
            title = "Attributes",
            icon = Material.NETHER_STAR,
            unlockRound = UpgradePrices.UNLOCK_ROUND_ATTRIBUTES,
            summary = "Health, speed, damage, attack speed & toughness",
            priceCategory = PriceCategory.ATTRIBUTES
        ),
        POTIONS(
            title = "Splash Potions",
            icon = Material.SPLASH_POTION,
            unlockRound = UpgradePrices.UNLOCK_ROUND_SPLASH_POTIONS,
            summary = "Repeatable wither, poison, slowness, weakness, levitation & glowing",
            priceCategory = PriceCategory.SPLASH_POTIONS
        );

        fun isSupportedByDifficulty(difficulty: HoldoutDifficulty): Boolean {
            return when (priceCategory) {
                null -> true
                PriceCategory.EFFECTS -> UpgradePrices.maxEffectTier(difficulty) > 0
                PriceCategory.TNT -> UpgradePrices.maxTntTier(difficulty) > 0
                PriceCategory.ENCHANTS -> UpgradePrices.maxEnchantTier(difficulty) > 0
                PriceCategory.ATTRIBUTES -> UpgradePrices.maxAttributeTier(difficulty) > 0
                PriceCategory.SPLASH_POTIONS -> UpgradePrices.isCategoryUnlocked(
                    PriceCategory.SPLASH_POTIONS,
                    difficulty.maxWaves,
                    difficulty
                )
                PriceCategory.IRON_GOLEM -> UpgradePrices.isCategoryUnlocked(
                    PriceCategory.IRON_GOLEM,
                    difficulty.maxWaves,
                    difficulty
                )
            }
        }

        fun isUnlockedForRound(difficulty: HoldoutDifficulty, round: Int): Boolean {
            val mapped = priceCategory ?: return true
            if (!isSupportedByDifficulty(difficulty)) return false
            return UpgradePrices.isCategoryUnlocked(mapped, round, difficulty)
        }
    }

    internal data class UpgradeTierEntry(
        val name: String,
        val description: List<String>,
        val icon: Material,
        val tierNumber: Int,
        val cost: Int,
        val maxed: Boolean,
        val roundAvailable: Boolean,
        val requiredRound: Int = 1,
        val repeatable: Boolean = false,
        val heldCount: Int? = null,
        val onPurchase: (UpgradeManager) -> Boolean
    )

    override val name get() = guiName

    override fun create() {}

    private fun computeEffectiveRound(gamemode: Bastion): Int {
        val rm = gamemode.roundManager ?: return 1
        val base = rm.currentRound.coerceAtLeast(1)
        return if (rm.phase == RoundPhase.INTERMISSION) rm.currentRound + 1 else base
    }

    private fun currentDifficulty(gamemode: Bastion): HoldoutDifficulty =
        gamemode.difficulty

    override fun open(player: Player) {
        val gamemode = Bastion.instance
        val upgradeManager = gamemode?.upgradeManager
        if (gamemode == null || !gamemode.isActive || upgradeManager == null) {
            Soundial.play(player, Soundial.Fail)
            player.sendMessage(Textial.msg.parse("&cBastion is not currently active!"))
            return
        }

        val state = upgradeManager.state
        val difficulty = currentDifficulty(gamemode)
        val currentRound = gamemode.roundManager?.currentRound ?: 0
        val inPrep = gamemode.roundManager?.phase == RoundPhase.INTERMISSION
        val effectiveRound = computeEffectiveRound(gamemode)

        val visibleCategories = UpgradeCategory.entries.filter { category ->
            category.isSupportedByDifficulty(difficulty)
        }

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
                        if (inPrep) {
                            line("&7Prep for Round: &f${currentRound + 1}")
                        } else {
                            line("&7Current Round: &f${currentRound.coerceAtLeast(1)}")
                        }
                        line("&7Difficulty: &f${difficulty.name}")
                        line("&7Shared across Blue Team. Gapples,")
                        line("&7arrows & potions are per player.")
                    }
                }
            )

            val categorySlots = listOf(10, 11, 12, 14, 15, 16)
            visibleCategories.forEachIndexed { idx, category ->
                val slot = categorySlots.getOrElse(idx) { 10 + idx }
                val entries = entriesForDifficulty(category, player, state, effectiveRound, upgradeManager)
                val maxedCount = entries.count { it.maxed }
                val unlocked = category.isUnlockedForRound(difficulty, effectiveRound)

                addButton(slot) {
                    displayItem = makeItem(if (unlocked) category.icon else Material.BARRIER) {
                        named(if (unlocked) "&e&l${category.title}" else "&8&l${category.title} &7(Locked)")
                        setLore {
                            line("&7${category.summary}")
                            if (!unlocked) {
                                line("&cUnlocks at Round &f${category.unlockRound}&c.")
                            } else if (category == UpgradeCategory.POTIONS) {
                                line("&7Repeatable coin sink (&eRound ${category.unlockRound}+&7)")
                            } else {
                                line("&7Maxed / Available: &f$maxedCount / ${entries.size}")
                            }
                            line("")
                            line(if (unlocked) "&eClick to view upgrades!" else "&7Click to preview upgrades.")
                        }
                        flag(ItemFlag.HIDE_ATTRIBUTES)
                    }
                    playSound = true
                    onClick {
                        openCategoryDetail(player, category)
                    }
                }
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

    private fun entriesForDifficulty(
        category: UpgradeCategory,
        player: Player,
        state: SharedUpgradeState,
        effectiveRound: Int,
        upgradeManager: UpgradeManager
    ): List<UpgradeTierEntry> =
        UpgradeEntries.forCategory(category, player, state, effectiveRound, upgradeManager)

    private fun openCategoryDetail(player: Player, category: UpgradeCategory) {
        val gamemode = Bastion.instance ?: return
        val upgradeManager = gamemode.upgradeManager ?: return
        val state = upgradeManager.state
        val effectiveRound = computeEffectiveRound(gamemode)
        val difficulty = currentDifficulty(gamemode)
        val entries = entriesForDifficulty(category, player, state, effectiveRound, upgradeManager)
        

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
                val displayMat = if (entry.maxed && !entry.repeatable) maxedMaterial else entry.icon
                val stackAmount = when {
                    entry.heldCount != null && entry.heldCount > 0 -> entry.heldCount.coerceIn(1, 64)
                    !entry.maxed -> entry.tierNumber.coerceIn(1, 64)
                    else -> 1
                }
                val nameColor = when {
                    entry.maxed && !entry.repeatable -> "&a"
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
                            if (entry.heldCount != null) {
                                line("&7In Inventory: &f${entry.heldCount}/${PlayerGearManager.MAX_SPLASH_POTION_CAP}")
                            }
                            line("")
                            when {
                                entry.maxed && entry.repeatable -> line("&c&lINVENTORY FULL")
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
                        if (!category.isSupportedByDifficulty(difficulty) || !category.isUnlockedForRound(difficulty, effectiveRound)) {
                            Soundial.play(player, Soundial.Fail)
                            player.sendMessage(Textial.msg.parse("&cThis category is locked for ${difficulty.name} or this round!"))
                            return@onClick
                        }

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
}