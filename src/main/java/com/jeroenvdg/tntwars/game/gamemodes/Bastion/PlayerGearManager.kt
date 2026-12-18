package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.makeItem
import com.jeroenvdg.minigame_utilities.toColor
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.listeners.GenericItemListener
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import org.bukkit.Color
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.attribute.Attribute
import org.bukkit.attribute.AttributeModifier
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.LeatherArmorMeta
import org.bukkit.inventory.meta.PotionMeta
import org.bukkit.persistence.PersistentDataType
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType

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

enum class SplashPotionKind(
    val displayName: String,
    val color: Color,
    val effectType: PotionEffectType,
    val durationTicks: Int,
    val amplifier: Int
) {
    SLOWNESS(
        displayName = "&bSplash Potion of Frostbite",
        color = Color.fromRGB(90, 175, 225),
        effectType = PotionEffectType.SLOWNESS,
        durationTicks = 20 * 20, // 20s
        amplifier = 3 // Slowness IV (~60% slow — actually stalls late-game rushes)
    ),
    WITHER(
        displayName = "&8Splash Potion of Decay",
        color = Color.fromRGB(53, 42, 39),
        effectType = PotionEffectType.WITHER,
        durationTicks = 20 * 16, // 16s
        amplifier = 3 // Wither IV (heavy sustained DoT that melts high-HP mobs)
    ),
    WEAKNESS(
        displayName = "&7Splash Potion of Fatigue",
        color = Color.fromRGB(95, 100, 95),
        effectType = PotionEffectType.WEAKNESS,
        durationTicks = 20 * 24, // 24s
        amplifier = 2 // Weakness III (-12 melee dmg — huge survival boost vs bosses)
    ),
    POISON(
        displayName = "&2Splash Potion of Venom",
        color = Color.fromRGB(78, 147, 49),
        effectType = PotionEffectType.POISON,
        durationTicks = 20 * 18, // 18s
        amplifier = 2 // Poison III (great chunking DoT on living mobs)
    ),
    GLOWING(
        displayName = "&eSplash Potion of Tracking",
        color = Color.fromRGB(235, 200, 65),
        effectType = PotionEffectType.GLOWING,
        durationTicks = 20 * 30, // 30s (highlights fast/flying mobs & bosses through terrain)
        amplifier = 0
    ),
    LEVITATION(
        displayName = "&dSplash Potion of Disruption",
        color = Color.fromRGB(200, 170, 230),
        effectType = PotionEffectType.LEVITATION,
        durationTicks = 20 * 4, // 4s (hard-stalls ground waves & clusters them for TNT)
        amplifier = 0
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

    // Round 40+ Attribute tiers
    var maxHealthLevel: Int = 0
        private set

    var moveSpeedLevel: Int = 0
        private set

    var attackDamageLevel: Int = 0
        private set

    var attackSpeedLevel: Int = 0
        private set

    var toughnessLevel: Int = 0
        private set

    private val unlockedWeapons: MutableSet<WeaponType> = initialUnlockedWeapons.toMutableSet()

    private val gearTagKey = NamespacedKey(TNTWars.instance, "ad_managed_gear")
    private val armorTagKey = NamespacedKey(TNTWars.instance, "ad_managed_armor")
    private val potionTagKey = NamespacedKey(TNTWars.instance, "bastion_splash_potion")
    private val weaponTypeKey = NamespacedKey(TNTWars.instance, "ad_weapon_type")

    // Attribute modifier keys
    private val maxHealthModKey = NamespacedKey(TNTWars.instance, "bastion_attr_max_health")
    private val moveSpeedModKey = NamespacedKey(TNTWars.instance, "bastion_attr_move_speed")
    private val attackDamageModKey = NamespacedKey(TNTWars.instance, "bastion_attr_attack_damage")
    private val toughnessModKey = NamespacedKey(TNTWars.instance, "bastion_attr_toughness")
    private val attackSpeedModKey = NamespacedKey(TNTWars.instance, "bastion_atr_attack_speed")

    companion object {
        const val WAVE_START_APPLE_MIN = 2
        const val WAVE_START_ARROW_MIN = 16
        const val MELEE_KILL_ARROW_REWARD = 8
        const val MAX_APPLE_CAP = 16
        const val MAX_ARROW_CAP = 64
        const val SPLASH_POTION_BATCH_SIZE = 3
        const val MAX_SPLASH_POTION_CAP = 16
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

    // --- Round 40+ Attribute Setters ---

    fun setMaxHealthLevel(level: Int, players: Iterable<Player>? = null) {
        maxHealthLevel = level.coerceIn(0, UpgradePrices.MAX_MAX_HEALTH_TIER)
        players?.forEach(::applyAttributes)
    }

    fun setMoveSpeedLevel(level: Int, players: Iterable<Player>? = null) {
        moveSpeedLevel = level.coerceIn(0, UpgradePrices.MAX_MOVE_SPEED_TIER)
        players?.forEach(::applyAttributes)
    }

    fun setAttackDamageLevel(level: Int, players: Iterable<Player>? = null) {
        attackDamageLevel = level.coerceIn(0, UpgradePrices.MAX_ATTACK_DAMAGE_TIER)
        players?.forEach(::applyAttributes)
    }

    fun setAttackSpeedLevel(level: Int, players: Iterable<Player>? = null) {
        attackSpeedLevel = level.coerceIn(0, UpgradePrices.MAX_ATTACK_SPEED_TIER)
        players?.forEach(::applyAttributes)
    }

    fun setToughnessLevel(level: Int, players: Iterable<Player>? = null) {
        toughnessLevel = level.coerceIn(0, UpgradePrices.MAX_TOUGHNESS_TIER)
        players?.forEach(::applyAttributes)
    }

    fun resetToDefaults(players: Iterable<Player>? = null) {
        weaponTier = WeaponTier.WOOD
        armorTier = ArmorTier.LEATHER
        sharpnessLevel = 0
        sweepingEdgeLevel = 0
        powerLevel = 0
        piercingLevel = 0
        quickChargeLevel = 0
        protectionLevel = 0
        maxHealthLevel = 0
        moveSpeedLevel = 0
        attackDamageLevel = 0
        attackSpeedLevel = 0
        toughnessLevel = 0
        unlockedWeapons.clear()
        unlockedWeapons.add(WeaponType.SWORD)

        players?.forEach { p ->
            clearAttributes(p)
            removeManagedPotions(p)
        }
    }

    // =========================================================================
    // 🔄 PLAYER SYNC & WAVE TOP-UPS
    // =========================================================================

    fun refreshPlayer(player: Player) {
        applyAttributes(player)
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
    // ❤️ ATTRIBUTES
    // =========================================================================

    fun applyAttributes(player: Player) {
        val healthBonus = UpgradePrices.maxHealthBonusHp(maxHealthLevel)
        val speedBonus = UpgradePrices.moveSpeedBonusMultiplier(moveSpeedLevel)
        val damageBonus = UpgradePrices.attackDamageBonusMultiplier(attackDamageLevel)
        val toughnessBonus = UpgradePrices.toughnessBonusValue(toughnessLevel)
        val attackSpeedBonus = UpgradePrices.attackSpeedBonusMultiplier(attackSpeedLevel)

        setScalarModifier(
            player = player,
            attribute = Attribute.MAX_HEALTH,
            key = maxHealthModKey,
            amount = healthBonus,
            operation = AttributeModifier.Operation.ADD_NUMBER
        )
        setScalarModifier(
            player = player,
            attribute = Attribute.MOVEMENT_SPEED,
            key = moveSpeedModKey,
            amount = speedBonus,
            operation = AttributeModifier.Operation.ADD_SCALAR
        )
        setScalarModifier(
            player = player,
            attribute = Attribute.ATTACK_DAMAGE,
            key = attackDamageModKey,
            amount = damageBonus,
            operation = AttributeModifier.Operation.ADD_SCALAR
        )
        setScalarModifier(
            player = player,
            attribute = Attribute.ATTACK_SPEED,
            key = attackSpeedModKey,
            amount = attackSpeedBonus,
            operation = AttributeModifier.Operation.ADD_SCALAR
        )
        setScalarModifier(
            player = player,
            attribute = Attribute.ARMOR_TOUGHNESS,
            key = toughnessModKey,
            amount = toughnessBonus,
            operation = AttributeModifier.Operation.ADD_NUMBER
        )

        val maxHp = player.getAttribute(Attribute.MAX_HEALTH)?.value
        if (maxHp != null && player.health > maxHp) {
            player.health = maxHp
        }
    }

    fun clearAttributes(player: Player) {
        removeModifier(player, Attribute.MAX_HEALTH, maxHealthModKey)
        removeModifier(player, Attribute.MOVEMENT_SPEED, moveSpeedModKey)
        removeModifier(player, Attribute.ATTACK_DAMAGE, attackDamageModKey)
        removeModifier(player, Attribute.ARMOR_TOUGHNESS, toughnessModKey)
        removeModifier(player, Attribute.ATTACK_SPEED, attackSpeedModKey)

        val maxHp = player.getAttribute(Attribute.MAX_HEALTH)?.value
        if (maxHp != null && player.health > maxHp) {
            player.health = maxHp
        }
    }

    private fun setScalarModifier(
        player: Player,
        attribute: Attribute,
        key: NamespacedKey,
        amount: Double,
        operation: AttributeModifier.Operation
    ) {
        val instance = player.getAttribute(attribute) ?: return
        instance.getModifier(key)?.let { instance.removeModifier(it) }
        if (amount != 0.0) {
            instance.addModifier(AttributeModifier(key, amount, operation))
        }
    }

    private fun removeModifier(player: Player, attribute: Attribute, key: NamespacedKey) {
        val instance = player.getAttribute(attribute) ?: return
        instance.getModifier(key)?.let { instance.removeModifier(it) }
    }

    // =========================================================================
    // 🧪 REPEATABLE SPLASH POTIONS (ROUND 60+)
    // =========================================================================

    fun purchaseSplashPotion(
        player: Player,
        kind: SplashPotionKind,
        amount: Int = SPLASH_POTION_BATCH_SIZE,
        maxCap: Int = MAX_SPLASH_POTION_CAP
    ): Boolean {
        if (amount <= 0) return false
        val current = countSplashPotion(player, kind)
        if (current >= maxCap) return false

        val toGive = (maxCap - current).coerceAtMost(amount)
        if (toGive <= 0) return false

        val item = buildSplashPotion(kind, toGive)
        giveRewardItem(player, item)
        return true
    }

    fun buildSplashPotion(kind: SplashPotionKind, amount: Int = 1): ItemStack {
        return makeItem(Material.SPLASH_POTION, amount = amount.coerceAtLeast(1)) {
            named(kind.displayName)
            withPersistentData(potionTagKey, PersistentDataType.STRING, kind.name)
            withPersistentData(GenericItemListener.droppableKey, PersistentDataType.BOOLEAN, false)

            val meta = this.meta as? PotionMeta
            if (meta != null) {
                meta.color = kind.color
                meta.addCustomEffect(
                    PotionEffect(
                        kind.effectType,
                        kind.durationTicks,
                        kind.amplifier,
                        false,
                        true,
                        true
                    ),
                    true
                )
            }
        }
    }

    fun countSplashPotion(player: Player, kind: SplashPotionKind): Int {
        val mainCount = player.inventory.contents
            .filterNotNull()
            .filter { matchesSplashPotion(it, kind) }
            .sumOf { it.amount }
        val offHandCount = if (matchesSplashPotion(player.inventory.itemInOffHand, kind)) {
            player.inventory.itemInOffHand.amount
        } else {
            0
        }
        return mainCount + offHandCount
    }

    fun removeManagedPotions(player: Player) {
        player.inventory.contents
            .filterNotNull()
            .filter { isManagedSplashPotion(it) }
            .forEach { player.inventory.removeItem(it) }

        if (isManagedSplashPotion(player.inventory.itemInOffHand)) {
            player.inventory.setItemInOffHand(null)
        }
    }

    private fun isManagedSplashPotion(item: ItemStack?): Boolean {
        if (item == null || item.type.isAir) return false
        return item.itemMeta?.persistentDataContainer?.has(potionTagKey, PersistentDataType.STRING) == true
    }

    private fun matchesSplashPotion(item: ItemStack?, kind: SplashPotionKind): Boolean {
        if (item == null || item.type.isAir) return false
        val tag = item.itemMeta?.persistentDataContainer?.get(potionTagKey, PersistentDataType.STRING)
        return tag == kind.name
    }

    private fun giveRewardItem(player: Player, stack: ItemStack) {
        val offHand = player.inventory.itemInOffHand
        if (offHand.isSimilar(stack)) {
            val space = (offHand.maxStackSize - offHand.amount).coerceAtLeast(0)
            val addToOff = minOf(stack.amount, space)
            if (addToOff > 0) {
                offHand.amount += addToOff
                player.inventory.setItemInOffHand(offHand)
            }
            val remainder = stack.amount - addToOff
            if (remainder > 0) {
                val remStack = stack.clone().apply { amount = remainder }
                player.inventory.addItem(remStack)
            }
        } else {
            player.inventory.addItem(stack)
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
        giveRewardItem(player, ItemStack(material, amount))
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