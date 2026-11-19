package com.jeroenvdg.tntwars.interfaces

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.gui.guibuilders.ChestMenu
import com.jeroenvdg.minigame_utilities.gui.slots.addButton
import com.jeroenvdg.minigame_utilities.gui.slots.addItem
import com.jeroenvdg.minigame_utilities.makeItem
import com.jeroenvdg.tntwars.managers.achievements.AchievementsManager
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.services.achievements.TNTWarsAchievementType
import org.bukkit.Material
import org.bukkit.entity.Player

class AchievementsInterface : IPlayerGUI {

    companion object : GUISingleton<AchievementsInterface>("AchievementsInterface") {
        private val icons: Map<TNTWarsAchievementType, Material> = mapOf(
            TNTWarsAchievementType.KILLS to Material.DIAMOND_SWORD,
            TNTWarsAchievementType.WINS to Material.TOTEM_OF_UNDYING,
            TNTWarsAchievementType.KILLSTREAK to Material.BLAZE_POWDER,
            TNTWarsAchievementType.CORE_DAMAGE to Material.DIAMOND_PICKAXE,
            TNTWarsAchievementType.FLAGS_CAPTURED to Material.WHITE_BANNER,
            TNTWarsAchievementType.TEAM_BALANCER to Material.FEATHER,
            TNTWarsAchievementType.FLAWLESS to Material.DIAMOND // Health potion equivalent
        )
    }

    override val name get() = guiName

    override fun create() { }

    override fun open(player: Player) {
        val user = PlayerManager.instance.get(player) ?: return
        
        // 3 rows: Row 1 = Category selection, Row 2 = Back button container / bottom bar
        val menu = ChestMenu("Achievements", 3) {
            val pane = makeItem(Material.GRAY_STAINED_GLASS_PANE) { named(" ") }
            for (i in 0 until 27) { addItem(i, pane) }

            // Category mappings for the main overview page (Slots 10 to 14)
            val categories = listOf(
                TNTWarsAchievementType.KILLS to "Kills",
                TNTWarsAchievementType.WINS to "Wins",
                TNTWarsAchievementType.KILLSTREAK to "Killstreak",
                TNTWarsAchievementType.CORE_DAMAGE to "Core Breaker",
                TNTWarsAchievementType.FLAGS_CAPTURED to "Flag Runner",
                TNTWarsAchievementType.TEAM_BALANCER to "Team Balancer",
                TNTWarsAchievementType.FLAWLESS to "Flawless"
            )

            var slot = 10
            for ((type, title) in categories) {
                val material = icons[type] ?: Material.BOOK
                val typeAchievements = AchievementsManager.instance.enabledAchievements.filter { it.type == type }
                val completedCount = typeAchievements.count { user.achievements[it.index] != null }
                
                addButton(slot) {
                    displayItem = makeItem(material) {
                        named("&e&l$title Achievements")
                        setLore {
                            line("&7Progress: &f$completedCount / ${typeAchievements.size}")
                            line("")
                            line("&eClick to view tiers!")
                        }
                    }
                    playSound = true
                    onClick {
                        openCategoryDetail(player, type, title)
                    }
                }
                slot++
            }

            // Bottom row back button
            addButton(22) {
                displayItem = makeItem(Material.BOOK) { named("&9Go Back") }
                playSound = false
                onClick { ProfileInterface.open(player) }
            }
        }

        menu.open(player)
        Soundial.play(player, Soundial.UIOpen)
    }

    private fun openCategoryDetail(player: Player, type: TNTWarsAchievementType, categoryName: String) {
        val user = PlayerManager.instance.get(player) ?: return
        val achievements = AchievementsManager.instance.enabledAchievements
            .filter { it.type == type }
            .sortedBy { it.requiredValue } // Assuming score represents tier ordering/requirement value

        // Calculate rows needed (max 20 achievements per category, fits nicely in a 3-row or 4-row GUI)
        val rows = 4
        val menu = ChestMenu("$categoryName Achievements", rows) {
            val pane = makeItem(Material.GRAY_STAINED_GLASS_PANE) { named(" ") }
            for (i in rows * 9 - 9 until rows * 9) { addItem(i, pane) }

            val defaultMaterial = icons[type] ?: Material.PAPER
            val emptyMaterial = Material.GLASS_BOTTLE

            for ((index, achievement) in achievements.withIndex()) {
                val hasAchievement = user.achievements[achievement.index] != null
                
                // Tier representation: index + 1 (e.g., Tier 1 = quantity 1, Tier 20 = quantity 20)
                // If they don't have it, quantity is 1 with an empty glass bottle.
                val material = if (hasAchievement) defaultMaterial else emptyMaterial
                val tierNumber = (index + 1).coerceAtMost(64) // Clamp to max stack size 64 safely

                val item = makeItem(material) {
                    maxStackSize(64)
                    if (hasAchievement) {
                        amount(tierNumber)
                    }
                    named("&${if (hasAchievement) 'a' else 'c'}${achievement.title}")
                    setLore {
                        for (line in achievement.description.split("\n")) {
                            line(line)
                        }
                        line("")
                        if (hasAchievement) {
                            line("&a&lUNLOCKED")
                        } else {
                            line("&c&lLOCKED")
                        }
                    }
                }
                
                // Place items sequentially across slots (0 to 19/26)
                if (index < 27) {
                    addItem(index, item)
                }
            }

            // Back to Categories button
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