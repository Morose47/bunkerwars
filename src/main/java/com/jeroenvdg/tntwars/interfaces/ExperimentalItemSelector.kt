package com.jeroenvdg.tntwars.interfaces

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.gui.guibuilders.ChestMenu
import com.jeroenvdg.minigame_utilities.gui.player
import com.jeroenvdg.minigame_utilities.gui.slots.addButton
import com.jeroenvdg.minigame_utilities.gui.slots.addItem
import com.jeroenvdg.minigame_utilities.makeItem
import com.jeroenvdg.minigame_utilities.setDisplayName
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.listeners.GenericItemListener
import com.jeroenvdg.tntwars.player.PlayerManager
import org.bukkit.Material
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.inventory.ItemStack
import kotlin.math.ceil
import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.datacomponent.item.SulfurCubeContent
import com.jeroenvdg.tntwars.game.GameManager

class ExperimentalItemSelector : IPlayerGUI {

    companion object : GUISingleton<ExperimentalItemSelector>("ExperimentalItemSelector")

    override val name = guiName

    override fun open(player: Player) {
        val config = TNTWars.instance.config.experimentalItemSelectorConfig
        val playerTeam = PlayerManager.instance.get(player)
        val gameMode = GameManager.instance.activeGamemode

        // Filter out dispensers and items not allowed by the team
        val allowedItems = config.items.filter { material ->
            if (material == Material.DISPENSER) return@filter false
            return@filter gameMode?.canAccessItem(playerTeam?.team, material) ?: true
        }

        val allowMinecartDispenser = gameMode?.canAccessItem(playerTeam?.team, Material.RED_CONCRETE) ?: true
        val allowSulfurDispenser = gameMode?.canAccessItem(playerTeam?.team, Material.SULFUR) ?: true

        // Count total items including always-allowed sand + conditional dispensers
        val totalItems = allowedItems.size + 1 + (if (allowMinecartDispenser) 1 else 0) + (if (allowSulfurDispenser) 1 else 0)
        
        // Calculate exact rows needed for items, plus 1 row for the bottom navigation bar
        val itemRows = ceil(totalItems / 9.0).toInt().coerceAtLeast(1)
        val totalRows = itemRows + 1

        val menu = ChestMenu("Experimental Items", totalRows) {
            var currentSlot = 0

            // 1. Add config-defined items dynamically
            for (material in allowedItems) {
                val index = currentSlot++
                addButton(index) {
                    displayItem = when (material) {
                        Material.WOODEN_SPEAR -> {
                            makeItem(material) {
                                named("&cTNT Spear")
                                enchant(Enchantment.KNOCKBACK, 5)
                                setLore {
                                    line("Can be used for spear")
                                    line(" cannons in the game")
                                }
                                unbreakable()
                            }
                        }
                        Material.MACE -> {
                            makeItem(material) {
                                namedDefault("&x&C&6&3&6&3&6T&x&C&C&4&C&4&CN&x&D&3&6&3&6&3T &x&D&F&8&F&8&FB&x&E&6&A&6&A&6o&x&E&C&B&C&B&Cn&x&F&2&D&2&D&2k&x&F&9&E&9&E&9e&x&F&F&F&F&F&Fr")
                                enchant(Enchantment.WIND_BURST, 3)
                                setLore {
                                    line("Bonk the explosives")
                                }
                                unbreakable()
                            }
                        }
                        else -> ItemStack(material)
                    }
                    allowHotBarSwitch = true

                    onClick { event ->
                        val p = event.player
                        if (event.clickedInventory == p.inventory) return@onClick

                        val item = ItemStack(material, material.maxStackSize)

                        if (material == Material.MACE) {
                            item.editMeta { it.addEnchant(Enchantment.WIND_BURST, 3, true) }
                            item.setDisplayName(Textial.deserialize("&x&C&6&3&6&3&6T&x&C&C&4&C&4&CN&x&D&3&6&3&6&3T &x&D&F&8&F&8&FB&x&E&6&A&6&A&6o&x&E&C&B&C&B&Cn&x&F&2&D&2&D&2k&x&F&9&E&9&E&9e&x&F&F&F&F&F&Fr"))
                        } else if (material == Material.WOODEN_SPEAR) {
                            item.editMeta { 
                                it.addEnchant(Enchantment.KNOCKBACK, 1, true) 
                                it.setUnbreakable(true)
                            }
                            item.setDisplayName(Textial.deserialize("&cTNT Spear &7(Sneak+Right-Click to adjust knockback)"))
                        } else if (material == Material.TNT_MINECART || material == Material.FURNACE_MINECART) {
                            item.editMeta { it.setMaxStackSize(16) }
                            item.amount = 16
                        }
                        
                        if (event.click == ClickType.NUMBER_KEY) {
                            if (p.inventory.getItem(event.hotbarButton)?.itemMeta?.persistentDataContainer?.has(GenericItemListener.movableKey) == true) {
                                return@onClick
                            }
                            p.inventory.setItem(event.hotbarButton, item)
                        } else {
                            p.inventory.addItem(item)
                        }
                    }
                }
            }

            // 2. Sand Dispenser (Yellow Concrete) - Always allowed
            val sandSlot = currentSlot++
            addButton(sandSlot) {
                displayItem = makeItem(Material.YELLOW_CONCRETE) {
                    named("&eSand Dispenser")
                }
                allowHotBarSwitch = true

                onClick { event ->
                    val p = event.player
                    if (event.clickedInventory == p.inventory) return@onClick

                    val item = ItemStack(Material.YELLOW_CONCRETE, Material.YELLOW_CONCRETE.maxStackSize)
                    item.setDisplayName(Textial.deserialize("&eSand Dispenser"))

                    if (event.click == ClickType.NUMBER_KEY) {
                        if (p.inventory.getItem(event.hotbarButton)?.itemMeta?.persistentDataContainer?.has(GenericItemListener.movableKey) == true) {
                            return@onClick
                        }
                        p.inventory.setItem(event.hotbarButton, item)
                    } else {
                        p.inventory.addItem(item)
                    }
                }
            }

            // 3. TNT Minecart Dispenser (Red Concrete) - Conditional
            if (allowMinecartDispenser) {
                val minecartSlot = currentSlot++
                addButton(minecartSlot) {
                    displayItem = makeItem(Material.RED_CONCRETE) {
                        named("&cTNT Minecart Dispenser")
                    }
                    allowHotBarSwitch = true

                    onClick { event ->
                        val p = event.player
                        if (event.clickedInventory == p.inventory) return@onClick

                        val item = ItemStack(Material.RED_CONCRETE, Material.RED_CONCRETE.maxStackSize)
                        item.setDisplayName(Textial.deserialize("&cTNT Minecart Dispenser"))

                        if (event.click == ClickType.NUMBER_KEY) {
                            if (p.inventory.getItem(event.hotbarButton)?.itemMeta?.persistentDataContainer?.has(GenericItemListener.movableKey) == true) {
                                return@onClick
                            }
                            p.inventory.setItem(event.hotbarButton, item)
                        } else {
                            p.inventory.addItem(item)
                        }
                    }
                }
            }

            // 4. Sulfur Cube Dispenser (Sulfur) - Conditional
            if (allowSulfurDispenser) {
                val sulfurSlot = currentSlot++
                addButton(sulfurSlot) {
                    displayItem = makeItem(Material.SULFUR) {
                        named("&eSulfur Cube Dispenser")
                    }
                    allowHotBarSwitch = true

                    onClick { event ->
                        val p = event.player
                        if (event.clickedInventory == p.inventory) return@onClick

                        val item = ItemStack(Material.SULFUR, Material.SULFUR.maxStackSize)
                        item.setDisplayName(Textial.deserialize("&eSulfur Cube Dispenser"))

                        if (event.click == ClickType.NUMBER_KEY) {
                            if (p.inventory.getItem(event.hotbarButton)?.itemMeta?.persistentDataContainer?.has(GenericItemListener.movableKey) == true) {
                                return@onClick
                            }
                            p.inventory.setItem(event.hotbarButton, item)
                        } else {
                            p.inventory.addItem(item)
                        }
                    }
                }
            }

            // Bottom navigation row anchored precisely to the last row
            val navStartIndex = itemRows * 9
            val fillerItem = makeItem(Material.GRAY_STAINED_GLASS_PANE) { named(" ") }
            for (i in navStartIndex until (navStartIndex + 9)) { addItem(i, fillerItem) }

            addButton(navStartIndex + 0) {
                displayItem = makeItem(Material.CHEST) {
                    named("&e&lNormal Items")
                    setLore { defaultLine("&6Click to go back.") }
                }
                clickSound = Soundial.Bass
                onClick { event -> ItemSelector.open(event.player) }
            }

            addButton(navStartIndex + 2) {
                displayItem = makeItem(Material.LAVA_BUCKET) {
                    named("&e&lClear Inventory")
                    setLore { defaultLine("&6Click to clear your inventory.") }
                }
                clickSound = Soundial.Bass
                onClick { event ->
                    val user = PlayerManager.instance.get(event.player) ?: return@onClick
                    user.resetInventory()
                }
            }

            addButton(navStartIndex + 6) {
                displayItem = makeItem(Material.EMERALD) {
                    named("&e&lShop")
                    setLore { defaultLine("&6Click to go the shop.") }
                }
                playSound = false
                onClick { event -> ShopInterface.open(event.player) }
            }
        }

        menu.open(player)
        Soundial.play(player, Soundial.UIOpen)
    }

    override fun create() {}
}