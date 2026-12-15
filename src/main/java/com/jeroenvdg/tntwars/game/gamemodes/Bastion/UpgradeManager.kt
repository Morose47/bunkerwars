package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.player.PlayerManager
import java.util.UUID
import org.bukkit.Material
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.Player
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType

data class SharedUpgradeState(
    var gold: Int = 50,
    var speedTier: Int = 0,            // 0..2 (Round 10+)
    var strengthTier: Int = 0,         // 0..2 (Round 10+)
    var resistanceTier: Int = 0,       // 0..1 (Round 10+)
    var tntDamageTier: Int = 0,        // 0..3 (+25% TNT damage per tier, Round 20+)
    var concussionTnt: Boolean = false,  // Bypass explosion immunity / Shifter blink (Round 20+)
    var sharpnessTier: Int = 0,        // 0..3 (Round 30+)
    var powerTier: Int = 0,            // 0..3 (Round 30+)
    var protectionTier: Int = 0,       // 0..3 (Round 30+)
    var infinityBow: Boolean = false   // Round 30+
)

class UpgradeManager(
    private val gamemode: Bastion,
    private val gearManager: PlayerGearManager
) {
    companion object {
        const val UNLOCK_ROUND_EFFECTS = 10
        const val UNLOCK_ROUND_TNT = 20
        const val UNLOCK_ROUND_ENCHANTS = 30
    }

    val state = SharedUpgradeState()

    fun reset() {
        state.gold = 50
        state.speedTier = 0
        state.strengthTier = 0
        state.resistanceTier = 0
        state.tntDamageTier = 0
        state.concussionTnt = false
        state.sharpnessTier = 0
        state.powerTier = 0
        state.protectionTier = 0
        state.infinityBow = false
    }

    fun addGold(amount: Int, reason: String? = null) {
        if (amount <= 0) return
        state.gold += amount
        if (reason != null) {
            broadcastMessage("&6+${amount}g &7($reason)")
        }
    }

    fun broadcastGold(amount: Int, reason: String) {
        addGold(amount, reason)
    }

    // --- Round 1+ Gear (Shared) ---
    fun buyWeaponUpgrade(player: Player): Boolean {
        val cost = gearManager.getNextWeaponCost(player) ?: run {
            player.sendMessage(Textial.msg.parse("&aWeapon is already at maximum tier!"))
            return false
        }
        if (!spendGold(player, cost)) return false
        gearManager.upgradeWeapon(player)
        applyUpgradesToAllPlayers()
        broadcastMessage("&e${player.name} &7upgraded team weapons to &f${gearManager.weaponTier.name}&7!")
        return true
    }

    fun buyArmorUpgrade(player: Player): Boolean {
        val cost = gearManager.getNextArmorCost(player) ?: run {
            player.sendMessage(Textial.msg.parse("&aArmor is already at maximum tier!"))
            return false
        }
        if (!spendGold(player, cost)) return false
        gearManager.upgradeArmor(player)
        applyUpgradesToAllPlayers()
        broadcastMessage("&e${player.name} &7upgraded team armor to &f${gearManager.armorTier.name}&7!")
        return true
    }

    fun buyBowUnlock(player: Player): Boolean {
        if (gearManager.hasBow(player)) {
            player.sendMessage(Textial.msg.parse("&aBow is already unlocked!"))
            return false
        }
        if (!spendGold(player, 45)) return false
        gearManager.unlockBowForAll(onlineBluePlayers())
        applyUpgradesToAllPlayers()
        broadcastMessage("&e${player.name} &7unlocked &fBows &7for the team!")
        return true
    }

    // --- Round 10+ Effects (Shared) ---
    fun buySpeedUpgrade(player: Player): Boolean =
        buyTiered(player, UNLOCK_ROUND_EFFECTS, state.speedTier, 2, { 60 + state.speedTier * 50 }) {
            state.speedTier++
            applyUpgradesToAllPlayers()
            broadcastMessage("&e${player.name} &7upgraded team &bSwiftness &7to Tier &f${state.speedTier}&7!")
        }

    fun buyStrengthUpgrade(player: Player): Boolean =
        buyTiered(player, UNLOCK_ROUND_EFFECTS, state.strengthTier, 2, { 80 + state.strengthTier * 70 }) {
            state.strengthTier++
            applyUpgradesToAllPlayers()
            broadcastMessage("&e${player.name} &7upgraded team &cStrength &7to Tier &f${state.strengthTier}&7!")
        }

    fun buyResistanceUpgrade(player: Player): Boolean =
        buyTiered(player, UNLOCK_ROUND_EFFECTS, state.resistanceTier, 1, { 100 }) {
            state.resistanceTier++
            applyUpgradesToAllPlayers()
            broadcastMessage("&e${player.name} &7upgraded team &9Resistance &7to Tier &f${state.resistanceTier}&7!")
        }

    // --- Round 20+ TNT & Ordnance (Shared) ---
    fun buyTntDamageUpgrade(player: Player): Boolean =
        buyTiered(player, UNLOCK_ROUND_TNT, state.tntDamageTier, 3, { 120 + state.tntDamageTier * 80 }) {
            state.tntDamageTier++
            broadcastMessage("&e${player.name} &7upgraded team &cTNT Damage &7to Tier &f${state.tntDamageTier}&7!")
        }

    fun buyConcussionTnt(player: Player): Boolean {
        if (!checkRoundUnlocked(player, UNLOCK_ROUND_TNT)) return false
        if (state.concussionTnt) {
            player.sendMessage(Textial.msg.parse("&aConcussion Charges already unlocked!"))
            return false
        }
        if (!spendGold(player, 220)) return false
        state.concussionTnt = true
        broadcastMessage("&e${player.name} &7unlocked &5Concussion Charges &7for the team!")
        return true
    }

    // --- Round 30+ Enchantments (Shared) ---
    fun buySharpnessUpgrade(player: Player): Boolean =
        buyTiered(player, UNLOCK_ROUND_ENCHANTS, state.sharpnessTier, 3, { 150 + state.sharpnessTier * 90 }) {
            state.sharpnessTier++
            gearManager.setSharpnessLevel(state.sharpnessTier, onlineBluePlayers())
            applyUpgradesToAllPlayers()
            broadcastMessage("&e${player.name} &7upgraded team &dSharpness &7to Tier &f${state.sharpnessTier}&7!")
        }

    fun buyPowerUpgrade(player: Player): Boolean =
        buyTiered(player, UNLOCK_ROUND_ENCHANTS, state.powerTier, 3, { 150 + state.powerTier * 90 }) {
            state.powerTier++
            gearManager.setPowerLevel(state.powerTier, onlineBluePlayers())
            applyUpgradesToAllPlayers()
            broadcastMessage("&e${player.name} &7upgraded team &dPower &7to Tier &f${state.powerTier}&7!")
        }

    fun buyProtectionUpgrade(player: Player): Boolean =
        buyTiered(player, UNLOCK_ROUND_ENCHANTS, state.protectionTier, 3, { 160 + state.protectionTier * 100 }) {
            state.protectionTier++
            gearManager.setProtectionLevel(state.protectionTier, onlineBluePlayers())
            applyUpgradesToAllPlayers()
            broadcastMessage("&e${player.name} &7upgraded team &dProtection &7to Tier &f${state.protectionTier}&7!")
        }

    fun buyInfinityBow(player: Player): Boolean {
        if (!checkRoundUnlocked(player, UNLOCK_ROUND_ENCHANTS)) return false
        if (state.infinityBow) {
            player.sendMessage(Textial.msg.parse("&aInfinity Bow already unlocked!"))
            return false
        }
        if (!spendGold(player, 260)) return false
        state.infinityBow = true
        applyUpgradesToAllPlayers()
        broadcastMessage("&e${player.name} &7unlocked &dInfinity Bow &7for the team!")
        return true
    }

    fun applyUpgradesToPlayer(player: Player) {
        if (state.speedTier > 0) {
            player.addPotionEffect(PotionEffect(PotionEffectType.SPEED, Int.MAX_VALUE, state.speedTier - 1, true, false))
        }
        if (state.strengthTier > 0) {
            player.addPotionEffect(PotionEffect(PotionEffectType.STRENGTH, Int.MAX_VALUE, state.strengthTier - 1, true, false))
        }
        if (state.resistanceTier > 0) {
            player.addPotionEffect(PotionEffect(PotionEffectType.RESISTANCE, Int.MAX_VALUE, state.resistanceTier - 1, true, false))
        }

        player.inventory.contents.filterNotNull().forEach { item ->
            val typeName = item.type.name
            if (state.sharpnessTier > 0 && typeName.endsWith("_SWORD")) {
                item.addUnsafeEnchantment(Enchantment.SHARPNESS, state.sharpnessTier)
            }
            if (item.type == Material.BOW) {
                if (state.powerTier > 0) item.addUnsafeEnchantment(Enchantment.POWER, state.powerTier)
                if (state.infinityBow) item.addUnsafeEnchantment(Enchantment.INFINITY, 1)
            }
            if (state.protectionTier > 0 && (typeName.endsWith("_HELMET") || typeName.endsWith("_CHESTPLATE") ||
                    typeName.endsWith("_LEGGINGS") || typeName.endsWith("_BOOTS"))) {
                item.addUnsafeEnchantment(Enchantment.PROTECTION, state.protectionTier)
            }
        }
    }

    fun applyUpgradesToAllPlayers() {
        onlineBluePlayers().forEach(::applyUpgradesToPlayer)
    }

    fun getTntDamageMultiplier(): Double =
        1.0 + (state.tntDamageTier * 0.25)

    fun hasConcussionTnt(): Boolean =
        state.concussionTnt

    fun getTntDamageMultiplier(playerId: UUID): Double =
        getTntDamageMultiplier()

    fun hasConcussionTnt(playerId: UUID): Boolean =
        hasConcussionTnt()

    private fun buyTiered(
        player: Player,
        unlockRound: Int,
        currentTier: Int,
        maxTier: Int,
        costSelector: () -> Int,
        onSuccess: () -> Unit
    ): Boolean {
        if (!checkRoundUnlocked(player, unlockRound)) return false
        if (currentTier >= maxTier) {
            player.sendMessage(Textial.msg.parse("&aAlready at max tier ($maxTier)!"))
            return false
        }
        val cost = costSelector()
        if (!spendGold(player, cost)) return false
        onSuccess()
        return true
    }

    private fun checkRoundUnlocked(player: Player, unlockRound: Int): Boolean {
        val currentRound = gamemode.roundManager?.currentRound ?: 1
        if (currentRound < unlockRound) {
            player.sendMessage(Textial.msg.parse("&cThis upgrade unlocks at Round $unlockRound!"))
            return false
        }
        return true
    }

    private fun spendGold(player: Player, cost: Int): Boolean {
        if (state.gold < cost) {
            player.sendMessage(Textial.msg.parse("&cNot enough shared gold! Need &e${cost}g&c."))
            return false
        }
        state.gold -= cost
        return true
    }

    private fun onlineBluePlayers(): List<Player> =
        PlayerManager.instance.findUsersInTeam(Team.Blue)
            .mapNotNull { it.bukkitPlayer }

    private fun broadcastMessage(message: String) {
        onlineBluePlayers().forEach { it.sendMessage(Textial.msg.parse(message)) }
    }
}