package com.jeroenvdg.tntwars.game.gamemodes

import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.persistence.PersistentDataType
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.listeners.GenericItemListener
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import com.jeroenvdg.minigame_utilities.makeItem
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.LeatherArmorMeta
import org.bukkit.enchantments.Enchantment
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.minigame_utilities.toColor
import com.jeroenvdg.tntwars.TNTWars
import org.bukkit.attribute.Attribute
import org.bukkit.attribute.AttributeModifier
import org.bukkit.inventory.EquipmentSlotGroup
import org.bukkit.inventory.ItemFlag
import org.bukkit.NamespacedKey

interface PVPGameMode {
    fun giveWeapons(player: Player) {
        // --- 1. WEAPONS (Guarded against duplication if already in inventory) ---
        val sword =
                makeItem(Material.STONE_SWORD) {
                    withPersistentData(
                            GenericItemListener.droppableKey,
                            PersistentDataType.BOOLEAN,
                            false
                    )
                    meta.isUnbreakable = true
                }

        val bow =
                makeItem(Material.BOW) {
                    withPersistentData(
                            GenericItemListener.droppableKey,
                            PersistentDataType.BOOLEAN,
                            false
                    )
                    enchant(Enchantment.PUNCH, 1)
                    meta.isUnbreakable = true
                }

        val spear =
                makeItem(Material.WOODEN_SPEAR) {
                    withPersistentData(
                            GenericItemListener.droppableKey,
                            PersistentDataType.BOOLEAN,
                            false
                    )
                    enchant(Enchantment.KNOCKBACK, 2)
                    meta.isUnbreakable = true
                }

        val rod =
                makeItem(Material.FISHING_ROD) {
                    withPersistentData(
                            GenericItemListener.droppableKey,
                            PersistentDataType.BOOLEAN,
                            false
                    )
                    meta.isUnbreakable = true
                }

        if (!player.inventory.contains(Material.STONE_SWORD)) player.inventory.addItem(sword)
        if (!player.inventory.contains(Material.BOW)) player.inventory.addItem(bow)
        if (!player.inventory.contains(Material.WOODEN_SPEAR)) player.inventory.addItem(spear)
        if (!player.inventory.contains(Material.FISHING_ROD)) player.inventory.addItem(rod)

        // --- 2. CONSUMABLES (Off-hand priority refilling & main inventory cleanup) ---

        
        regenConsumable(player, Material.GOLDEN_APPLE, 4)
        regenConsumable(player, Material.ARROW, 16)
    }

    fun regenConsumable(player: Player, item: Material, amount: Int) {
        player.inventory.remove(item) // Clears main inventory
        if (player.inventory.itemInOffHand.type == item) {
            // Refill directly in off-hand if they were already using it there
            player.inventory.setItemInOffHand(ItemStack(item, amount))
        } else {
            // Otherwise, if offhand is empty or holding something else, give to main inventory (if
            // not already present)
            if (!player.inventory.contains(item)) {
                player.inventory.addItem(ItemStack(item, amount))
            }
        }
    }

    fun giveArmor(player: Player) {
        val user = PlayerManager.instance.get(player) ?: return
        player.inventory.setHelmet(createArmorItem(Material.LEATHER_HELMET, user))
        player.inventory.setChestplate(createArmorItem(Material.LEATHER_CHESTPLATE, user))
        player.inventory.setLeggings(createArmorItem(Material.LEATHER_LEGGINGS, user))
        player.inventory.setBoots(createArmorItem(Material.LEATHER_BOOTS, user))
    }

    fun meleeReward(player: Player) {
    player.sendMessage(
        Textial.info.format("&aYou have been given an extra golden apple and 4 arrows for this melee kill")
    )
    giveRewardItem(player, Material.GOLDEN_APPLE, 1)
    giveRewardItem(player, Material.ARROW, 4)
}

    private fun giveRewardItem(player: Player, material: Material, amount: Int) {
        if (amount <= 0) return

        val offHand = player.inventory.itemInOffHand
        if (offHand.type == material) {
            val spaceInOffHand = (offHand.maxStackSize - offHand.amount).coerceAtLeast(0)
            val toAddOffHand = minOf(amount, spaceInOffHand)
            if (toAddOffHand > 0) {
                offHand.amount += toAddOffHand
                player.inventory.setItemInOffHand(offHand)
            }
            val remainder = amount - toAddOffHand
            if (remainder > 0) {
                player.inventory.addItem(ItemStack(material, remainder))
            }
        } else {
            player.inventory.addItem(ItemStack(material, amount))
        }
    }

    private fun createArmorItem(material: Material, user: TNTWarsPlayer): ItemStack {
        return makeItem(material) {
            withPersistentData(GenericItemListener.movableKey, PersistentDataType.BOOLEAN, false)
            withPersistentData(GenericItemListener.droppableKey, PersistentDataType.BOOLEAN, false)

            val meta = this.meta as LeatherArmorMeta
            meta.isUnbreakable = true
            meta.setColor(user.team.primaryColor.color.toColor())

            val (armorPoints, slotGroup, keyName) = when (material) {
                Material.LEATHER_HELMET -> Triple(2.0, EquipmentSlotGroup.HEAD, "pvp_iron_helmet")
                Material.LEATHER_CHESTPLATE -> Triple(6.0, EquipmentSlotGroup.CHEST, "pvp_iron_chestplate")
                Material.LEATHER_LEGGINGS -> Triple(5.0, EquipmentSlotGroup.LEGS, "pvp_iron_leggings")
                Material.LEATHER_BOOTS -> Triple(2.0, EquipmentSlotGroup.FEET, "pvp_iron_boots")
                else -> Triple(0.0, EquipmentSlotGroup.ARMOR, "pvp_iron_default")
            }

            if (armorPoints > 0.0) {
                meta.addAttributeModifier(
                    Attribute.ARMOR,
                    AttributeModifier(
                        NamespacedKey(TNTWars.instance, keyName),
                        armorPoints,
                        AttributeModifier.Operation.ADD_NUMBER,
                        slotGroup
                    )
                )
                meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES)
            }
        }
    }
}