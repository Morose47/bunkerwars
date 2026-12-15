package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.makeItem
import com.jeroenvdg.minigame_utilities.toColor
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.listeners.GenericItemListener
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.LeatherArmorMeta
import org.bukkit.persistence.PersistentDataType

enum class WeaponType {
    SWORD,
    AXE,
    BOW,
    CROSSBOW,
    SHIELD
}

enum class WeaponTier(
    val sword: Material,
    val axe: Material
) {
    WOOD(Material.WOODEN_SWORD, Material.WOODEN_AXE),
    STONE(Material.STONE_SWORD, Material.STONE_AXE),
    IRON(Material.IRON_SWORD, Material.IRON_AXE),
    DIAMOND(Material.DIAMOND_SWORD, Material.DIAMOND_AXE),
    NETHERITE(Material.NETHERITE_SWORD, Material.NETHERITE_AXE);

    fun materialFor(type: WeaponType): Material = when (type) {
        WeaponType.SWORD -> sword
        WeaponType.AXE -> axe
        WeaponType.BOW -> Material.BOW
        WeaponType.CROSSBOW -> Material.CROSSBOW
        WeaponType.SHIELD -> Material.SHIELD
    }
}

enum class ArmorTier(
    val helmet: Material,
    val chestplate: Material,
    val leggings: Material,
    val boots: Material
) {
    LEATHER(
        helmet = Material.LEATHER_HELMET,
        chestplate = Material.LEATHER_CHESTPLATE,
        leggings = Material.LEATHER_LEGGINGS,
        boots = Material.LEATHER_BOOTS
    ),
    COPPER(
        helmet = Material.COPPER_HELMET,
        chestplate = Material.COPPER_CHESTPLATE,
        leggings = Material.COPPER_LEGGINGS,
        boots = Material.COPPER_BOOTS
    ),
    IRON(
        helmet = Material.IRON_HELMET,
        chestplate = Material.IRON_CHESTPLATE,
        leggings = Material.IRON_LEGGINGS,
        boots = Material.IRON_BOOTS
    ),
    DIAMOND(
        helmet = Material.DIAMOND_HELMET,
        chestplate = Material.DIAMOND_CHESTPLATE,
        leggings = Material.DIAMOND_LEGGINGS,
        boots = Material.DIAMOND_BOOTS
    ),
    NETHERITE(
        helmet = Material.NETHERITE_HELMET,
        chestplate = Material.NETHERITE_CHESTPLATE,
        leggings = Material.NETHERITE_LEGGINGS,
        boots = Material.NETHERITE_BOOTS
    )
}

class PlayerGearManager(
    initialWeaponTier: WeaponTier = WeaponTier.WOOD,
    initialArmorTier: ArmorTier = ArmorTier.LEATHER,
    initialUnlockedWeapons: Set<WeaponType> = setOf(WeaponType.SWORD)
) {
    var weaponTier: WeaponTier = initialWeaponTier
        private set

    var armorTier: ArmorTier = initialArmorTier
        private set

    var sharpnessLevel: Int = 0
        private set

    var sweepingEdgeLevel: Int = 0
        private set

    var powerLevel: Int = 0
        private set

    var piercingLevel: Int = 0
        private set

    var quickChargeLevel: Int = 0
        private set

    var protectionLevel: Int = 0
        private set

    private val unlockedWeapons: MutableSet<WeaponType> = initialUnlockedWeapons.toMutableSet()

    private val gearTagKey = NamespacedKey(TNTWars.instance, "ad_managed_gear")
    private val armorTagKey = NamespacedKey(TNTWars.instance, "ad_managed_armor")
    private val weaponTypeKey = NamespacedKey(TNTWars.instance, "ad_weapon_type")

    companion object {
        const val WAVE_START_APPLE_MIN = 2
        const val WAVE_START_ARROW_MIN = 16
        const val MELEE_KILL_ARROW_REWARD = 8
        const val MAX_APPLE_CAP = 16
        const val MAX_ARROW_CAP = 64
    }

    // =========================================================================
    // 🔧 UPGRADE MANAGER HOOKS
    // =========================================================================

    fun getNextWeaponTier(): WeaponTier? =
        WeaponTier.entries.getOrNull(weaponTier.ordinal + 1)

    fun getNextArmorTier(): ArmorTier? =
        ArmorTier.entries.getOrNull(armorTier.ordinal + 1)

    fun upgradeWeapon() {
        val next = getNextWeaponTier() ?: return
        val bluePlayers = PlayerManager.instance.findUsersInTeam(Team.Blue).mapNotNull { it.bukkitPlayer }
        setWeaponTier(next, bluePlayers)
    }

    fun upgradeArmor() {
        val next = getNextArmorTier() ?: return
        val bluePlayers = PlayerManager.instance.findUsersInTeam(Team.Blue).mapNotNull { it.bukkitPlayer }
        setArmorTier(next, bluePlayers)
    }

    fun setWeaponTier(tier: WeaponTier, players: Iterable<Player>? = null) {
        weaponTier = tier
        players?.forEach(::refreshWeapons)
    }

    fun setArmorTier(tier: ArmorTier, players: Iterable<Player>? = null) {
        armorTier = tier
        players?.forEach(::refreshArmor)
    }

    fun unlockWeapon(type: WeaponType, players: Iterable<Player>? = null) {
        if (unlockedWeapons.add(type)) {
            players?.forEach(::refreshWeapons)
        }
    }

    fun lockWeapon(type: WeaponType, players: Iterable<Player>? = null) {
        if (unlockedWeapons.remove(type)) {
            players?.forEach(::refreshWeapons)
        }
    }

    fun hasWeapon(type: WeaponType): Boolean = type in unlockedWeapons

    fun hasBow(): Boolean = hasWeapon(WeaponType.BOW)

    fun hasCrossbow(): Boolean = hasWeapon(WeaponType.CROSSBOW)

    fun hasRangedWeapon(): Boolean = hasWeapon(WeaponType.BOW) || hasWeapon(WeaponType.CROSSBOW)

    fun hasAxe(): Boolean = hasWeapon(WeaponType.AXE)

    fun hasShield(): Boolean = hasWeapon(WeaponType.SHIELD)

    fun unlockBowForAll(players: Iterable<Player>) {
        if (unlockedWeapons.add(WeaponType.BOW)) {
            players.forEach { p ->
                refreshWeapons(p)
                topUpToMinimum(p, Material.ARROW, WAVE_START_ARROW_MIN)
            }
        }
    }

    fun unlockCrossbowForAll(players: Iterable<Player>) {
        if (unlockedWeapons.add(WeaponType.CROSSBOW)) {
            players.forEach { p ->
                refreshWeapons(p)
                topUpToMinimum(p, Material.ARROW, WAVE_START_ARROW_MIN)
            }
        }
    }

    fun setSharpnessLevel(level: Int, players: Iterable<Player>? = null) {
        sharpnessLevel = level.coerceAtLeast(0)
        players?.forEach(::refreshWeapons)
    }

    fun setSweepingEdgeLevel(level: Int, players: Iterable<Player>? = null) {
        sweepingEdgeLevel = level.coerceAtLeast(0)
        players?.forEach(::refreshWeapons)
    }

    fun setPowerLevel(level: Int, players: Iterable<Player>? = null) {
        powerLevel = level.coerceAtLeast(0)
        players?.forEach(::refreshWeapons)
    }

    fun setPiercingLevel(level: Int, players: Iterable<Player>? = null) {
        piercingLevel = level.coerceAtLeast(0)
        players?.forEach(::refreshWeapons)
    }

    fun setQuickChargeLevel(level: Int, players: Iterable<Player>? = null) {
        quickChargeLevel = level.coerceAtLeast(0)
        players?.forEach(::refreshWeapons)
    }

    fun setProtectionLevel(level: Int, players: Iterable<Player>? = null) {
        protectionLevel = level.coerceAtLeast(0)
        players?.forEach(::refreshArmor)
    }

    fun resetToDefaults() {
        weaponTier = WeaponTier.WOOD
        armorTier = ArmorTier.LEATHER
        sharpnessLevel = 0
        sweepingEdgeLevel = 0
        powerLevel = 0
        piercingLevel = 0
        quickChargeLevel = 0
        protectionLevel = 0
        unlockedWeapons.clear()
        unlockedWeapons.add(WeaponType.SWORD)
    }

    // =========================================================================
    // 🔄 PLAYER SYNC & WAVE TOP-UPS
    // =========================================================================

    fun refreshPlayer(player: Player) {
        refreshWeapons(player)
        refreshArmor(player)
        topUpWaveConsumables(player)
    }

    fun topUpWaveConsumables(player: Player) {
        topUpToMinimum(player, Material.GOLDEN_APPLE, WAVE_START_APPLE_MIN)
        if (hasRangedWeapon()) {
            topUpToMinimum(player, Material.ARROW, WAVE_START_ARROW_MIN)
        }
    }

    // =========================================================================
    // ⚔️ WEAPONS, SHIELD & CONSUMABLES
    // =========================================================================

    fun refreshWeapons(player: Player) {
        player.inventory.contents
            .filterNotNull()
            .filter { isManagedWeapon(it) }
            .forEach { player.inventory.removeItem(it) }

        if (isManagedWeapon(player.inventory.itemInOffHand)) {
            player.inventory.setItemInOffHand(null)
        }

        for (type in unlockedWeapons) {
            val item = buildWeapon(type, weaponTier)
            if (type == WeaponType.SHIELD) {
                equipShield(player, item)
            } else {
                player.inventory.addItem(item)
            }
        }
    }

    private fun equipShield(player: Player, shield: ItemStack) {
        val currentOffHand = player.inventory.itemInOffHand
        if (!currentOffHand.type.isAir) {
            player.inventory.addItem(currentOffHand)
        }
        player.inventory.setItemInOffHand(shield)
    }

    private fun buildWeapon(type: WeaponType, tier: WeaponTier): ItemStack {
        val material = tier.materialFor(type)

        return makeItem(material) {
            withPersistentData(GenericItemListener.droppableKey, PersistentDataType.BOOLEAN, false)
            withPersistentData(gearTagKey, PersistentDataType.BYTE, 1.toByte())
            withPersistentData(weaponTypeKey, PersistentDataType.STRING, type.name)
            unbreakable()

            when (type) {
                WeaponType.SWORD -> {
                    if (sharpnessLevel > 0) {
                        enchant(Enchantment.SHARPNESS, sharpnessLevel)
                    }
                    if (sweepingEdgeLevel > 0) {
                        enchant(Enchantment.SWEEPING_EDGE, sweepingEdgeLevel)
                    }
                }
                WeaponType.AXE -> {
                    if (sharpnessLevel > 0) {
                        enchant(Enchantment.SHARPNESS, sharpnessLevel)
                    }
                }
                WeaponType.BOW -> {
                    enchant(Enchantment.PUNCH, 1)
                    if (powerLevel > 0) {
                        enchant(Enchantment.POWER, powerLevel)
                    }
                }
                WeaponType.CROSSBOW -> {
                    if (piercingLevel > 0) {
                        enchant(Enchantment.PIERCING, piercingLevel)
                    }
                    if (quickChargeLevel > 0) {
                        enchant(Enchantment.QUICK_CHARGE, quickChargeLevel)
                    }
                }
                WeaponType.SHIELD -> Unit
            }
        }
    }

    fun onMeleeKill(player: Player, qualifiedForReward: Boolean) {
        if (!qualifiedForReward) return

        val gaveApple = giveCappedItem(player, Material.GOLDEN_APPLE, amount = 1, maxCap = MAX_APPLE_CAP)
        val gaveArrows = if (hasRangedWeapon()) {
            giveCappedItem(player, Material.ARROW, amount = MELEE_KILL_ARROW_REWARD, maxCap = MAX_ARROW_CAP)
        } else {
            false
        }

        if (gaveApple || gaveArrows) {
            val rewardText = listOfNotNull(
                if (gaveApple) "&e+1 Golden Apple" else null,
                if (gaveArrows) "&f+${MELEE_KILL_ARROW_REWARD} Arrows" else null
            ).joinToString(" &7and ")
            player.sendMessage(Textial.info.format("&aMelee Kill Reward: $rewardText"))
        }
    }

    private fun topUpToMinimum(player: Player, material: Material, minAmount: Int) {
        val current = countItem(player, material)
        if (current < minAmount) {
            giveRewardItem(player, material, minAmount - current)
        }
    }

    private fun giveCappedItem(player: Player, material: Material, amount: Int, maxCap: Int): Boolean {
        val current = countItem(player, material)
        if (current >= maxCap) return false

        val toAdd = (maxCap - current).coerceAtMost(amount)
        giveRewardItem(player, material, toAdd)
        return true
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

    private fun countItem(player: Player, material: Material): Int {
        val mainCount = player.inventory.all(material).values.sumOf { it.amount }
        val offHandCount = if (player.inventory.itemInOffHand.type == material) {
            player.inventory.itemInOffHand.amount
        } else {
            0
        }
        return mainCount + offHandCount
    }

    // =========================================================================
    // 🛡️ ARMOR
    // =========================================================================

    fun refreshArmor(player: Player) {
        val user = PlayerManager.instance.get(player) ?: return
        player.inventory.setHelmet(createArmorItem(armorTier.helmet, user))
        player.inventory.setChestplate(createArmorItem(armorTier.chestplate, user))
        player.inventory.setLeggings(createArmorItem(armorTier.leggings, user))
        player.inventory.setBoots(createArmorItem(armorTier.boots, user))
    }

    private fun createArmorItem(material: Material, user: TNTWarsPlayer): ItemStack {
        return makeItem(material) {
            withPersistentData(GenericItemListener.movableKey, PersistentDataType.BOOLEAN, false)
            withPersistentData(GenericItemListener.droppableKey, PersistentDataType.BOOLEAN, false)
            withPersistentData(armorTagKey, PersistentDataType.BYTE, 1.toByte())
            unbreakable()

            if (protectionLevel > 0) {
                enchant(Enchantment.PROTECTION, protectionLevel)
            }

            (this.meta as? LeatherArmorMeta)?.setColor(user.team.primaryColor.color.toColor())
        }
    }

    private fun isManagedWeapon(item: ItemStack?): Boolean {
        if (item == null || item.type.isAir) return false
        return item.itemMeta?.persistentDataContainer?.has(gearTagKey, PersistentDataType.BYTE) == true
    }
}