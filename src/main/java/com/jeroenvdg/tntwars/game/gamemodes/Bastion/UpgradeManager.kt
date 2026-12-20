package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Team
import java.util.UUID
import org.bukkit.Material
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType

enum class UpgradeId {
    SPEED, STRENGTH, RESISTANCE, REGENERATION,
    TNT_DAMAGE, TNT_COUNT, HOMING_MISSILE,
    SHARPNESS, POWER, PROTECTION, SWEEPING_EDGE, PIERCING, QUICK_CHARGE,
    MAX_HEALTH, MOVE_SPEED, ATTACK_DAMAGE, ATTACK_SPEED, TOUGHNESS
}

private data class TierSpec(
    val id: UpgradeId,
    val label: String,
    val category: UpgradeCategory,
    val unlockRound: Int,
    val maxTier: Int,
    val difficultyCap: (HoldoutDifficulty) -> Int,
    val cost: (nextTier: Int, players: Int) -> Int,
    val onApplied: (UpgradeManager, Player?) -> Unit
)

class SharedUpgradeState(var gold: Int = UpgradePrices.STARTING_GOLD) {
    private val tiers = mutableMapOf<UpgradeId, Int>()
    var golemBatch: Int = 0
    var concussionTntTier: Int = 0
    var infinityBow: Boolean = false

    fun tier(id: UpgradeId): Int = tiers[id] ?: 0
    fun setTier(id: UpgradeId, value: Int) { tiers[id] = value }
    fun reset() {
        gold = UpgradePrices.STARTING_GOLD
        tiers.clear()
        golemBatch = 0
        concussionTntTier = 0
        infinityBow = false
    }
}

class UpgradeManager(private val gamemode: Bastion, private val gearManager: PlayerGearManager) {
    val state = SharedUpgradeState()

    private val difficulty: HoldoutDifficulty
        get() = gamemode.difficulty

    private val currentRound: Int
        get() {
            val rm = gamemode.roundManager ?: return 1
            return rm.currentRound + if (rm.phase == RoundPhase.INTERMISSION) 1 else 0
        }

    private val tierSpecs: Map<UpgradeId, TierSpec> = listOf(
        TierSpec(UpgradeId.SPEED, "&bSwiftness", UpgradeCategory.EFFECTS, UpgradePrices.UNLOCK_ROUND_EFFECTS, UpgradePrices.MAX_SPEED_TIER, { UpgradePrices.maxEffectTier(it).coerceAtMost(UpgradePrices.MAX_SPEED_TIER) }, UpgradePrices::speedCost) { manager, player -> manager.applyEffects(player) },
        TierSpec(UpgradeId.STRENGTH, "&cStrength", UpgradeCategory.EFFECTS, UpgradePrices.UNLOCK_ROUND_EFFECTS, UpgradePrices.MAX_STRENGTH_TIER, UpgradePrices::maxEffectTier, UpgradePrices::strengthCost) { manager, player -> manager.applyEffects(player) },
        TierSpec(UpgradeId.RESISTANCE, "&9Resistance", UpgradeCategory.EFFECTS, UpgradePrices.UNLOCK_ROUND_EFFECTS, UpgradePrices.MAX_RESISTANCE_TIER, { UpgradePrices.maxEffectTier(it).coerceAtMost(UpgradePrices.MAX_RESISTANCE_TIER) }, UpgradePrices::resistanceCost) { manager, player -> manager.applyEffects(player) },
        TierSpec(UpgradeId.REGENERATION, "&dRegeneration", UpgradeCategory.EFFECTS, UpgradePrices.UNLOCK_ROUND_EFFECTS, UpgradePrices.MAX_REGENERATION_TIER, { UpgradePrices.maxEffectTier(it).coerceAtMost(UpgradePrices.MAX_REGENERATION_TIER) }, UpgradePrices::regenerationCost) { manager, player -> manager.applyEffects(player) },

        TierSpec(UpgradeId.TNT_DAMAGE, "&cTNT Damage", UpgradeCategory.TNT, UpgradePrices.UNLOCK_ROUND_TNT, UpgradePrices.MAX_TNT_DAMAGE_TIER, UpgradePrices::maxTntTier, UpgradePrices::tntDamageCost) { manager, _ -> manager.applyTntStrength() },
        TierSpec(UpgradeId.TNT_COUNT, "&cTNT Count", UpgradeCategory.TNT, UpgradePrices.UNLOCK_ROUND_TNT, UpgradePrices.MAX_DISPENSER_TNT_TIER, UpgradePrices::maxTntTier, UpgradePrices::dispenserTntCost) { manager, _ -> manager.applyTntCount() },
        TierSpec(UpgradeId.HOMING_MISSILE, "&6Homing Missile", UpgradeCategory.TNT, UpgradePrices.UNLOCK_ROUND_TNT, UpgradePrices.MAX_HOMING_MISSILE_TIER, { UpgradePrices.MAX_HOMING_MISSILE_TIER }, UpgradePrices::homingMissileCost) { _, _ -> },

        TierSpec(UpgradeId.SHARPNESS, "&dSharpness", UpgradeCategory.ENCHANTS, UpgradePrices.UNLOCK_ROUND_ENCHANTS, UpgradePrices.MAX_SHARPNESS_TIER, UpgradePrices::maxEnchantTier, UpgradePrices::sharpnessCost) { manager, player -> manager.syncGearEnchants(player?.let(::listOf)) },
        TierSpec(UpgradeId.POWER, "&dPower", UpgradeCategory.ENCHANTS, UpgradePrices.UNLOCK_ROUND_ENCHANTS, UpgradePrices.MAX_POWER_TIER, UpgradePrices::maxEnchantTier, UpgradePrices::powerCost) { manager, player -> manager.syncGearEnchants(player?.let(::listOf)) },
        TierSpec(UpgradeId.PROTECTION, "&dProtection", UpgradeCategory.ENCHANTS, UpgradePrices.UNLOCK_ROUND_ENCHANTS, UpgradePrices.MAX_PROTECTION_TIER, { UpgradePrices.maxEnchantTier(it).coerceAtMost(UpgradePrices.MAX_PROTECTION_TIER) }, UpgradePrices::protectionCost) { manager, player -> manager.syncGearEnchants(player?.let(::listOf)) },
        TierSpec(UpgradeId.SWEEPING_EDGE, "&dSweeping Edge", UpgradeCategory.ENCHANTS, UpgradePrices.UNLOCK_ROUND_ENCHANTS, UpgradePrices.MAX_SWEEPING_EDGE_TIER, UpgradePrices::maxEnchantTier, UpgradePrices::sweepingEdgeCost) { manager, player -> manager.syncGearEnchants(player?.let(::listOf)) },
        TierSpec(UpgradeId.PIERCING, "&dPiercing", UpgradeCategory.ENCHANTS, UpgradePrices.UNLOCK_ROUND_ENCHANTS, UpgradePrices.MAX_PIERCING_TIER, { UpgradePrices.maxEnchantTier(it).coerceAtMost(UpgradePrices.MAX_PIERCING_TIER) }, UpgradePrices::piercingCost) { manager, player -> manager.syncGearEnchants(player?.let(::listOf)) },
        TierSpec(UpgradeId.QUICK_CHARGE, "&dQuick Charge", UpgradeCategory.ENCHANTS, UpgradePrices.UNLOCK_ROUND_ENCHANTS, UpgradePrices.MAX_QUICK_CHARGE_TIER, { UpgradePrices.maxEnchantTier(it).coerceAtMost(UpgradePrices.MAX_QUICK_CHARGE_TIER) }, UpgradePrices::quickChargeCost) { manager, player -> manager.syncGearEnchants(player?.let(::listOf)) },

        TierSpec(UpgradeId.MAX_HEALTH, "&cMax Health", UpgradeCategory.ATTRIBUTES, UpgradePrices.UNLOCK_ROUND_ATTRIBUTES, UpgradePrices.MAX_MAX_HEALTH_TIER, UpgradePrices::maxAttributeTier, UpgradePrices::maxHealthCost) { manager, player -> manager.syncAttributes(player?.let(::listOf)) },
        TierSpec(UpgradeId.MOVE_SPEED, "&bMove Speed", UpgradeCategory.ATTRIBUTES, UpgradePrices.UNLOCK_ROUND_ATTRIBUTES, UpgradePrices.MAX_MOVE_SPEED_TIER, UpgradePrices::maxAttributeTier, UpgradePrices::moveSpeedCost) { manager, player -> manager.syncAttributes(player?.let(::listOf)) },
        TierSpec(UpgradeId.ATTACK_DAMAGE, "&6Attack Damage", UpgradeCategory.ATTRIBUTES, UpgradePrices.UNLOCK_ROUND_ATTRIBUTES, UpgradePrices.MAX_ATTACK_DAMAGE_TIER, UpgradePrices::maxAttributeTier, UpgradePrices::attackDamageCost) { manager, player -> manager.syncAttributes(player?.let(::listOf)) },
        TierSpec(UpgradeId.ATTACK_SPEED, "&fAttack Speed", UpgradeCategory.ATTRIBUTES, UpgradePrices.UNLOCK_ROUND_ATTRIBUTES, UpgradePrices.MAX_ATTACK_SPEED_TIER, UpgradePrices::maxAttributeTier, UpgradePrices::attackSpeedCost) { manager, player -> manager.syncAttributes(player?.let(::listOf)) },
        TierSpec(UpgradeId.TOUGHNESS, "&9Armor Toughness", UpgradeCategory.ATTRIBUTES, UpgradePrices.UNLOCK_ROUND_ATTRIBUTES, UpgradePrices.MAX_TOUGHNESS_TIER, UpgradePrices::maxAttributeTier, UpgradePrices::toughnessCost) { manager, player -> manager.syncAttributes(player?.let(::listOf)) }
    ).associateBy { it.id }

    fun reset() {
        state.reset()
        syncAttributes(null)
        applyTntStrength()
        applyTntCount()
    }

    fun addGold(amount: Int, reason: String? = null) {
        if (amount <= 0) return
        state.gold += amount
        reason?.let { broadcast("&6+${amount}g &7($it)") }
    }

    fun broadcastGold(amount: Int, reason: String) = addGold(amount, reason)

    // --- Gear ---
    fun getNextWeaponCost(): Int? = gearManager.getNextWeaponTier()?.let { UpgradePrices.weaponCost(it, players()) }
    fun getNextWeaponUnlockRound(): Int = gearManager.getNextWeaponTier()?.let(UpgradePrices::requiredRoundForWeapon) ?: 1
    fun getNextArmorCost(): Int? = gearManager.getNextArmorTier()?.let { UpgradePrices.armorCost(it, players()) }
    fun getNextArmorUnlockRound(): Int = gearManager.getNextArmorTier()?.let(UpgradePrices::requiredRoundForArmor) ?: 1

    fun buyWeaponUpgrade(player: Player): Boolean {
        val next = gearManager.getNextWeaponTier() ?: return msg(player, "&aWeapon is already at maximum tier!")
        if (!UpgradePrices.isWeaponAllowed(next, difficulty)) return msg(player, "&cWeapon tier locked on $difficulty!")
        if (!checkRound(player, UpgradePrices.requiredRoundForWeapon(next))) return false
        if (!spend(player, UpgradePrices.weaponCost(next, players()))) return false
        gearManager.upgradeWeapon()
        applyUpgradesToAllPlayers()
        broadcast("&e${player.name} &7upgraded team weapons to &f${gearManager.weaponTier.name}&7!")
        return true
    }

    fun buyArmorUpgrade(player: Player): Boolean {
        val next = gearManager.getNextArmorTier() ?: return msg(player, "&aArmor is already at maximum tier!")
        if (!UpgradePrices.isArmorAllowed(next, difficulty)) return msg(player, "&cArmor tier locked on $difficulty!")
        if (!checkRound(player, UpgradePrices.requiredRoundForArmor(next))) return false
        if (!spend(player, UpgradePrices.armorCost(next, players()))) return false
        gearManager.upgradeArmor()
        applyUpgradesToAllPlayers()
        broadcast("&e${player.name} &7upgraded team armor to &f${gearManager.armorTier.name}&7!")
        return true
    }

    fun buyUnlock(
        player: Player,
        name: String,
        baseCost: Int,
        unlockRound: Int = 1,
        alreadyOwned: () -> Boolean,
        grant: (List<Player>) -> Unit
    ): Boolean {
        if (!checkRound(player, unlockRound)) return false
        if (alreadyOwned()) return msg(player, "&a$name are already unlocked!")
        if (!spend(player, UpgradePrices.scaleCost(baseCost, players()))) return false
        grant(onlineBluePlayers())
        applyUpgradesToAllPlayers()
        broadcast("&e${player.name} &7unlocked &f$name &7for the team!")
        return true
    }

    // --- Tiered Upgrades ---
    fun buyUpgrade(player: Player, id: UpgradeId): Boolean {
        val spec = tierSpecs.getValue(id)
        if (!UpgradePrices.isCategoryUnlocked(spec.category, currentRound, difficulty)) {
            return msg(player, "&c${spec.label} &cis unavailable here (unlocks Round ${spec.unlockRound}).")
        }
        val current = state.tier(id)
        val cap = spec.difficultyCap(difficulty)
        if (current >= cap) return msg(player, "&aAlready at max tier ($cap) for $difficulty!")

        val cost = spec.cost(current + 1, players())
        if (!spend(player, cost)) return false

        val next = current + 1
        state.setTier(id, next)
        spec.onApplied(this, null)
        broadcast("&e${player.name} &7upgraded team ${spec.label} &7to Tier &f$next&7!")
        return true
    }

    fun buyConcussionTnt(player: Player): Boolean {
        if (!checkRound(player, UpgradePrices.UNLOCK_ROUND_TNT)) return false
        if (!UpgradePrices.isCategoryUnlocked(UpgradeCategory.TNT, currentRound, difficulty)) {
            return msg(player, "&cConcussion Charges &cis unavailable on $difficulty.")
        }
        val cap = UpgradePrices.maxConcussionTntTier(difficulty)
        val current = state.concussionTntTier
        if (current >= cap) {
            return msg(player, "&aConcussion Charges are already at max tier ($cap) for $difficulty!")
        }
        val next = current + 1
        val cost = UpgradePrices.concussionTntCost(next, players())
        if (!spend(player, cost)) return false

        state.concussionTntTier = next
        broadcast("&e${player.name} &7upgraded team &cConcussion Charges &7to Tier &f$next&7!")
        return true
    }

    fun buyInfinityBow(player: Player): Boolean = buyUnlock(
        player, "Infinity Bow", UpgradePrices.INFINITY_BOW, UpgradePrices.UNLOCK_ROUND_ENCHANTS,
        alreadyOwned = { state.infinityBow },
        grant = { state.infinityBow = true }
    )

    fun buyIronGolemBatch(player: Player): Boolean {
        if (!checkRound(player, UpgradePrices.UNLOCK_ROUND_IRON_GOLEM)) return false
        val mobHandler = gamemode.mobHandler
        if (state.golemBatch > 0 && mobHandler.hasActiveGolemBatch(state.golemBatch)) {
            return msg(player, "&cBatch &f${state.golemBatch} &cIron Golems are still active!")
        }
        val nextBatch = state.golemBatch + 1
        val cost = UpgradePrices.ironGolemCost(nextBatch, players())
        if (!spend(player, cost)) return false

        val spawned = mobHandler.spawnGolemBatchAtPlayers(onlineBluePlayers(), nextBatch)
        if (spawned <= 0) {
            state.gold += cost
            return msg(player, "&cNo eligible Blue Team players in the match world!")
        }
        state.golemBatch = nextBatch
        broadcast("&e${player.name} &7deployed &b&lIron Golems &7(Batch &f$nextBatch&7, &f$spawned &7spawned)!")
        return true
    }

    // --- Repeatable Splash Potions ---
    fun buySplashPotion(
        player: Player,
        kind: SplashPotionKind,
        amount: Int = PlayerGearManager.SPLASH_POTION_BATCH_SIZE
    ): Boolean {
        if (!UpgradePrices.isCategoryUnlocked(UpgradeCategory.SPLASH_POTIONS, currentRound, difficulty)) {
            return msg(player, "&cSplash potions unlock at Round ${UpgradePrices.UNLOCK_ROUND_SPLASH_POTIONS} on higher tiers.")
        }
        val current = gearManager.countSplashPotion(player, kind)
        if (current >= PlayerGearManager.MAX_SPLASH_POTION_CAP) {
            return msg(player, "&cYou already hold the max stack of ${kind.displayName}&c!")
        }
        val cost = UpgradePrices.splashPotionCost(kind, players())
        if (!spend(player, cost)) return false
        if (!gearManager.purchaseSplashPotion(player, kind, amount)) {
            state.gold += cost
            return false
        }
        val added = (PlayerGearManager.MAX_SPLASH_POTION_CAP - current).coerceAtMost(amount)
        return msg(player, "&aPurchased &f${added}x ${kind.displayName}&a!").let { true }
    }

    // --- Application ---
    fun applyUpgradesToPlayer(player: Player) {
        applyEffects(player)
        syncAttributes(listOf(player))
        gearManager.applyAttributes(player)
        player.inventory.contents.filterNotNull().forEach(::enchantItem)
    }

    fun applyUpgradesToAllPlayers() {
        syncAttributes(null)
        onlineBluePlayers().forEach(::applyUpgradesToPlayer)
    }

    private fun applyEffects(target: Player?) {
        val effects = listOf(
            PotionEffectType.SPEED to state.tier(UpgradeId.SPEED),
            PotionEffectType.STRENGTH to state.tier(UpgradeId.STRENGTH),
            PotionEffectType.RESISTANCE to state.tier(UpgradeId.RESISTANCE),
            PotionEffectType.REGENERATION to state.tier(UpgradeId.REGENERATION)
        )
        val recipients = target?.let(::listOf) ?: onlineBluePlayers()
        for (p in recipients) {
            for ((type, tier) in effects) {
                if (tier > 0) p.addPotionEffect(PotionEffect(type, Int.MAX_VALUE, tier - 1, true, false))
            }
        }
    }

    private fun syncGearEnchants(players: Iterable<Player>?) {
        val targets = players?.toList() ?: onlineBluePlayers()
        gearManager.setSharpnessLevel(state.tier(UpgradeId.SHARPNESS), targets)
        gearManager.setPowerLevel(state.tier(UpgradeId.POWER), targets)
        gearManager.setProtectionLevel(state.tier(UpgradeId.PROTECTION), targets)
        gearManager.setSweepingEdgeLevel(state.tier(UpgradeId.SWEEPING_EDGE), targets)
        gearManager.setPiercingLevel(state.tier(UpgradeId.PIERCING), targets)
        gearManager.setQuickChargeLevel(state.tier(UpgradeId.QUICK_CHARGE), targets)
        targets.forEach { p -> p.inventory.contents.filterNotNull().forEach(::enchantItem) }
    }

    private fun enchantItem(item: ItemStack) {
        val name = item.type.name
        val sharp = state.tier(UpgradeId.SHARPNESS)
        val sweep = state.tier(UpgradeId.SWEEPING_EDGE)
        val prot = state.tier(UpgradeId.PROTECTION)
        val power = state.tier(UpgradeId.POWER)
        val pierce = state.tier(UpgradeId.PIERCING)
        val qc = state.tier(UpgradeId.QUICK_CHARGE)

        if (sharp > 0 && (name.endsWith("_SWORD") || name.endsWith("_AXE"))) item.addUnsafeEnchantment(Enchantment.SHARPNESS, sharp)
        if (sweep > 0 && name.endsWith("_SWORD")) item.addUnsafeEnchantment(Enchantment.SWEEPING_EDGE, sweep)
        if (prot > 0 && (name.endsWith("_HELMET") || name.endsWith("_CHESTPLATE") || name.endsWith("_LEGGINGS") || name.endsWith("_BOOTS"))) {
            item.addUnsafeEnchantment(Enchantment.PROTECTION, prot)
        }
        if (item.type == Material.BOW) {
            if (power > 0) item.addUnsafeEnchantment(Enchantment.POWER, power)
            if (state.infinityBow) item.addUnsafeEnchantment(Enchantment.INFINITY, 1)
        }
        if (item.type == Material.CROSSBOW) {
            if (pierce > 0) item.addUnsafeEnchantment(Enchantment.PIERCING, pierce)
            if (qc > 0) item.addUnsafeEnchantment(Enchantment.QUICK_CHARGE, qc)
        }
    }

    private fun syncAttributes(players: Iterable<Player>?) {
        gearManager.setMaxHealthLevel(state.tier(UpgradeId.MAX_HEALTH), players)
        gearManager.setMoveSpeedLevel(state.tier(UpgradeId.MOVE_SPEED), players)
        gearManager.setAttackDamageLevel(state.tier(UpgradeId.ATTACK_DAMAGE), players)
        gearManager.setAttackSpeedLevel(state.tier(UpgradeId.ATTACK_SPEED), players)
        gearManager.setToughnessLevel(state.tier(UpgradeId.TOUGHNESS), players)
    }

    fun applyTntStrength() {
        GameManager.instance.activeMap.tntStrength = (4.0 * getTntDamageMultiplier()).toFloat()
    }

    fun applyTntCount() {
        GameManager.instance.activeMap.tntCount = UpgradePrices.dispenserTntAmount(state.tier(UpgradeId.TNT_COUNT))
    }

    fun getTntDamageMultiplier(): Double = 1.0 + (state.tier(UpgradeId.TNT_DAMAGE) * 0.25)
    fun getConcussionTntTier(): Int = state.concussionTntTier
    fun hasConcussionTnt(): Boolean = state.concussionTntTier > 0
    fun getTntDamageMultiplier(playerId: UUID): Double = getTntDamageMultiplier()
    fun getConcussionTntTier(playerId: UUID): Int = getConcussionTntTier()
    fun hasConcussionTnt(playerId: UUID): Boolean = hasConcussionTnt()
    fun getHomingMissileAccuracy(): Double = UpgradePrices.homingMissileAccuracy(state.tier(UpgradeId.HOMING_MISSILE))

    private fun players(): Int = onlineBluePlayers().size.coerceAtLeast(1)
    private fun onlineBluePlayers(): List<Player> =
        Team.Blue.usersInTeam().mapNotNull { it.bukkitPlayer }

    private fun checkRound(player: Player, round: Int): Boolean =
        if (currentRound < round) { msg(player, "&cThis upgrade unlocks at Round $round!"); false } else true

    private fun spend(player: Player, cost: Int): Boolean =
        if (state.gold < cost) { msg(player, "&cNot enough shared gold! Need &e${cost}g&c."); false }
        else { state.gold -= cost; true }

    private fun msg(player: Player, text: String): Boolean {
        player.sendMessage(Textial.msg.parse(text))
        return false
    }

    private fun broadcast(text: String) {
        val parsed = Textial.msg.parse(text)
        onlineBluePlayers().forEach { it.sendMessage(parsed) }
    }
}