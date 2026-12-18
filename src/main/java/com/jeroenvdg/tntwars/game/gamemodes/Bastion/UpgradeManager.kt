package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.player.PlayerManager
import java.util.UUID
import org.bukkit.Material
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.Player
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType

data class SharedUpgradeState(
        var gold: Int = UpgradePrices.STARTING_GOLD,
        var speedTier: Int = 0, // 0..2 (Round 10+)
        var strengthTier: Int = 0, // 0..6 (Round 10+)
        var resistanceTier: Int = 0, // 0..3 (Round 10+)
        var regenerationTier: Int = 0, // 0..3 (Round 10+)
        var tntDamageTier: Int = 0, // 0..3 (+25% TNT damage per tier, Round 20+)
        var tntCountTier: Int = 0, // 0..3 (+96 TNT per tier, Round 20+)
        var concussionTnt: Boolean = false, // Bypass explosion immunity / Shifter blink (Round 20+)
        var homingMissileTier: Int = 0, // 0..4 (20% -> 80% accuracy, Round 20+)
        var golemBatch: Int = 0, // Highest deployed Iron Golem batch (Round 20+)
        var sharpnessTier: Int = 0, // 0..6 (Round 30+)
        var powerTier: Int = 0, // 0..6 (Round 30+)
        var protectionTier: Int = 0, // 0..4 (Round 30+)
        var sweepingEdgeTier: Int = 0, // 0..4 (Round 30+)
        var piercingTier: Int = 0, // 0..5 (Round 30+)
        var quickChargeTier: Int = 0, // 0..3 (Round 30+)
        var infinityBow: Boolean = false, // Round 30+
        var maxHealthTier: Int = 0, // 0..5 (Round 40+)
        var moveSpeedTier: Int = 0, // 0..4 (Round 40+)
        var attackDamageTier: Int = 0, // 0..5 (Round 40+)
        var attackSpeedTier: Int = 0, // 0..5 (Round 40+)
        var toughnessTier: Int = 0 // 0..4 (Round 40+)
)

class UpgradeManager(private val gamemode: Bastion, private val gearManager: PlayerGearManager) {
        val state = SharedUpgradeState()

        fun reset() {
                state.gold = UpgradePrices.STARTING_GOLD
                state.speedTier = 0
                state.strengthTier = 0
                state.resistanceTier = 0
                state.regenerationTier = 0
                state.tntDamageTier = 0
                state.tntCountTier = 0
                state.concussionTnt = false
                state.homingMissileTier = 0
                state.golemBatch = 0
                state.sharpnessTier = 0
                state.powerTier = 0
                state.protectionTier = 0
                state.sweepingEdgeTier = 0
                state.piercingTier = 0
                state.quickChargeTier = 0
                state.infinityBow = false
                state.maxHealthTier = 0
                state.moveSpeedTier = 0
                state.attackDamageTier = 0
                state.attackSpeedTier = 0
                state.toughnessTier = 0
                syncAttributeLevelsToGear(players = null)
                applyTntStrength()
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

        // --- Gear Upgrades (Shared) ---
        fun getNextWeaponCost(): Int? =
                gearManager.getNextWeaponTier()?.let {
                        UpgradePrices.weaponCost(it, activePlayerCount())
                }

        fun getNextWeaponUnlockRound(): Int =
                gearManager.getNextWeaponTier()?.let { UpgradePrices.requiredRoundForWeapon(it) }
                        ?: 1

        fun getNextArmorCost(): Int? =
                gearManager.getNextArmorTier()?.let {
                        UpgradePrices.armorCost(it, activePlayerCount())
                }

        fun getNextArmorUnlockRound(): Int =
                gearManager.getNextArmorTier()?.let { UpgradePrices.requiredRoundForArmor(it) } ?: 1

        fun buyWeaponUpgrade(player: Player): Boolean {
                val nextTier =
                        gearManager.getNextWeaponTier()
                                ?: run {
                                        player.sendMessage(
                                                Textial.msg.parse(
                                                        "&aWeapon is already at maximum tier!"
                                                )
                                        )
                                        return false
                                }
                if (!checkRoundUnlocked(player, UpgradePrices.requiredRoundForWeapon(nextTier)))
                        return false
                if (!spendGold(player, UpgradePrices.weaponCost(nextTier, activePlayerCount())))
                        return false

                gearManager.upgradeWeapon()
                applyUpgradesToAllPlayers()
                broadcastMessage(
                        "&e${player.name} &7upgraded team weapons to &f${gearManager.weaponTier.name}&7!"
                )
                return true
        }

        fun buyArmorUpgrade(player: Player): Boolean {
                val nextTier =
                        gearManager.getNextArmorTier()
                                ?: run {
                                        player.sendMessage(
                                                Textial.msg.parse(
                                                        "&aArmor is already at maximum tier!"
                                                )
                                        )
                                        return false
                                }
                if (!checkRoundUnlocked(player, UpgradePrices.requiredRoundForArmor(nextTier)))
                        return false
                if (!spendGold(player, UpgradePrices.armorCost(nextTier, activePlayerCount())))
                        return false

                gearManager.upgradeArmor()
                applyUpgradesToAllPlayers()
                broadcastMessage(
                        "&e${player.name} &7upgraded team armor to &f${gearManager.armorTier.name}&7!"
                )
                return true
        }

        fun buyCrossbowUnlock(player: Player): Boolean {
                if (!checkRoundUnlocked(player, UpgradePrices.UNLOCK_ROUND_CROSSBOW)) return false
                if (gearManager.hasCrossbow()) {
                        player.sendMessage(Textial.msg.parse("&aCrossbows are already unlocked!"))
                        return false
                }
                if (!spendGold(
                                player,
                                UpgradePrices.scaleCost(
                                        UpgradePrices.CROSSBOW_UNLOCK,
                                        activePlayerCount()
                                )
                        )
                )
                        return false

                gearManager.unlockCrossbowForAll(onlineBluePlayers())
                applyUpgradesToAllPlayers()
                broadcastMessage("&e${player.name} &7unlocked &fCrossbows &7for the team!")
                return true
        }

        fun buyBowUnlock(player: Player): Boolean {
                if (gearManager.hasBow()) {
                        player.sendMessage(Textial.msg.parse("&aBow is already unlocked!"))
                        return false
                }
                if (!spendGold(
                                player,
                                UpgradePrices.scaleCost(
                                        UpgradePrices.BOW_UNLOCK,
                                        activePlayerCount()
                                )
                        )
                )
                        return false

                gearManager.unlockBowForAll(onlineBluePlayers())
                applyUpgradesToAllPlayers()
                broadcastMessage("&e${player.name} &7unlocked &fBows &7for the team!")
                return true
        }

        fun buyAxeUnlock(player: Player): Boolean {
                if (gearManager.hasAxe()) {
                        player.sendMessage(Textial.msg.parse("&aAxes are already unlocked!"))
                        return false
                }
                if (!spendGold(
                                player,
                                UpgradePrices.scaleCost(
                                        UpgradePrices.AXE_UNLOCK,
                                        activePlayerCount()
                                )
                        )
                )
                        return false

                gearManager.unlockWeapon(WeaponType.AXE, onlineBluePlayers())
                applyUpgradesToAllPlayers()
                broadcastMessage("&e${player.name} &7unlocked &fAxes &7for the team!")
                return true
        }

        fun buyShieldUnlock(player: Player): Boolean {
                if (gearManager.hasShield()) {
                        player.sendMessage(Textial.msg.parse("&aShields are already unlocked!"))
                        return false
                }
                if (!spendGold(
                                player,
                                UpgradePrices.scaleCost(
                                        UpgradePrices.SHIELD_UNLOCK,
                                        activePlayerCount()
                                )
                        )
                )
                        return false

                gearManager.unlockWeapon(WeaponType.SHIELD, onlineBluePlayers())
                applyUpgradesToAllPlayers()
                broadcastMessage("&e${player.name} &7unlocked &fShields &7for the team!")
                return true
        }

        // --- Round 10+ Effects (Shared) ---
        fun buySpeedUpgrade(player: Player): Boolean =
                buyTiered(
                        player = player,
                        unlockRound = UpgradePrices.UNLOCK_ROUND_EFFECTS,
                        currentTier = state.speedTier,
                        maxTier = UpgradePrices.MAX_SPEED_TIER,
                        costSelector = {
                                UpgradePrices.speedCost(state.speedTier + 1, activePlayerCount())
                        }
                ) {
                        state.speedTier++
                        applyUpgradesToAllPlayers()
                        broadcastMessage(
                                "&e${player.name} &7upgraded team &bSwiftness &7to Tier &f${state.speedTier}&7!"
                        )
                }

        fun buyStrengthUpgrade(player: Player): Boolean =
                buyTiered(
                        player = player,
                        unlockRound = UpgradePrices.UNLOCK_ROUND_EFFECTS,
                        currentTier = state.strengthTier,
                        maxTier = UpgradePrices.MAX_STRENGTH_TIER,
                        costSelector = {
                                UpgradePrices.strengthCost(
                                        state.strengthTier + 1,
                                        activePlayerCount()
                                )
                        }
                ) {
                        state.strengthTier++
                        applyUpgradesToAllPlayers()
                        broadcastMessage(
                                "&e${player.name} &7upgraded team &cStrength &7to Tier &f${state.strengthTier}&7!"
                        )
                }

        fun buyResistanceUpgrade(player: Player): Boolean =
                buyTiered(
                        player = player,
                        unlockRound = UpgradePrices.UNLOCK_ROUND_EFFECTS,
                        currentTier = state.resistanceTier,
                        maxTier = UpgradePrices.MAX_RESISTANCE_TIER,
                        costSelector = {
                                UpgradePrices.resistanceCost(
                                        state.resistanceTier + 1,
                                        activePlayerCount()
                                )
                        }
                ) {
                        state.resistanceTier++
                        applyUpgradesToAllPlayers()
                        broadcastMessage(
                                "&e${player.name} &7upgraded team &9Resistance &7to Tier &f${state.resistanceTier}&7!"
                        )
                }

        fun buyRegenerationUpgrade(player: Player): Boolean =
                buyTiered(
                        player = player,
                        unlockRound = UpgradePrices.UNLOCK_ROUND_EFFECTS,
                        currentTier = state.regenerationTier,
                        maxTier = UpgradePrices.MAX_REGENERATION_TIER,
                        costSelector = {
                                UpgradePrices.regenerationCost(
                                        state.regenerationTier + 1,
                                        activePlayerCount()
                                )
                        }
                ) {
                        state.regenerationTier++
                        applyUpgradesToAllPlayers()
                        broadcastMessage(
                                "&e${player.name} &7upgraded team &dRegeneration &7to Tier &f${state.regenerationTier}&7!"
                        )
                }

        // --- Round 20+ TNT & Ordnance (Shared) ---
        fun buyTntDamageUpgrade(player: Player): Boolean =
                buyTiered(
                        player = player,
                        unlockRound = UpgradePrices.UNLOCK_ROUND_TNT,
                        currentTier = state.tntDamageTier,
                        maxTier = UpgradePrices.MAX_TNT_DAMAGE_TIER,
                        costSelector = {
                                UpgradePrices.tntDamageCost(
                                        state.tntDamageTier + 1,
                                        activePlayerCount()
                                )
                        }
                ) {
                        state.tntDamageTier++
                        applyTntStrength()
                        broadcastMessage(
                                "&e${player.name} &7upgraded team &cTNT Damage &7to Tier &f${state.tntDamageTier}&7!"
                        )
                }

        fun buyTntCountUpgrade(player: Player): Boolean =
                buyTiered(
                        player = player,
                        unlockRound = UpgradePrices.UNLOCK_ROUND_TNT,
                        currentTier = state.tntCountTier,
                        maxTier = UpgradePrices.MAX_TNT_DAMAGE_TIER,
                        costSelector = {
                                UpgradePrices.tntDamageCost(
                                        state.tntCountTier + 1,
                                        activePlayerCount()
                                )
                        }
                ) {
                        state.tntCountTier++
                        applyTntCount()
                        broadcastMessage(
                                "&e${player.name} &7upgraded team &cTNT Count &7to Tier &f${state.tntCountTier}&7!"
                        )
                }
        fun buyConcussionTnt(player: Player): Boolean {
                if (!checkRoundUnlocked(player, UpgradePrices.UNLOCK_ROUND_TNT)) return false
                if (state.concussionTnt) {
                        player.sendMessage(
                                Textial.msg.parse("&aConcussion Charges already unlocked!")
                        )
                        return false
                }
                if (!spendGold(player, UpgradePrices.concussionTntCost(activePlayerCount())))
                        return false
                state.concussionTnt = true
                broadcastMessage("&e${player.name} &7unlocked &5Concussion Charges &7for the team!")
                return true
        }

        fun buyHomingMissileUpgrade(player: Player): Boolean =
                buyTiered(
                        player = player,
                        unlockRound = UpgradePrices.UNLOCK_ROUND_TNT,
                        currentTier = state.homingMissileTier,
                        maxTier = UpgradePrices.MAX_HOMING_MISSILE_TIER,
                        costSelector = {
                                UpgradePrices.homingMissileCost(
                                        state.homingMissileTier + 1,
                                        activePlayerCount()
                                )
                        }
                ) {
                        state.homingMissileTier++
                        val accuracyPct = (getHomingMissileAccuracy() * 100).toInt()
                        broadcastMessage(
                                "&e${player.name} &7upgraded &6Homing Missile &7to Tier &f${state.homingMissileTier} &7(&e${accuracyPct}% &7accuracy)!"
                        )
                }

        fun buyIronGolemBatch(player: Player): Boolean {
                if (!checkRoundUnlocked(player, UpgradePrices.UNLOCK_ROUND_IRON_GOLEM)) return false
                val mobHandler = gamemode.mobHandler
                if (state.golemBatch > 0 && mobHandler.hasActiveGolemBatch(state.golemBatch)) {
                        player.sendMessage(
                                Textial.msg.parse(
                                        "&cBatch &f${state.golemBatch} &cIron Golems are still active! Wait for them to fall first."
                                )
                        )
                        return false
                }

                val nextBatch = state.golemBatch + 1
                val cost = UpgradePrices.ironGolemCost(nextBatch, activePlayerCount())
                if (!spendGold(player, cost)) return false

                val spawnedCount =
                        mobHandler.spawnGolemBatchAtPlayers(onlineBluePlayers(), nextBatch)
                if (spawnedCount <= 0) {
                        state.gold += cost
                        player.sendMessage(
                                Textial.msg.parse(
                                        "&cNo eligible Blue Team players in the match world to deploy golems at!"
                                )
                        )
                        return false
                }

                state.golemBatch = nextBatch
                broadcastMessage(
                        "&e${player.name} &7deployed &b&lIron Golems &7(Batch &f$nextBatch&7, &f$spawnedCount &7spawned)!"
                )
                return true
        }

        // --- Round 30+ Enchantments (Shared) ---
        fun buySharpnessUpgrade(player: Player): Boolean =
                buyTiered(
                        player = player,
                        unlockRound = UpgradePrices.UNLOCK_ROUND_ENCHANTS,
                        currentTier = state.sharpnessTier,
                        maxTier = UpgradePrices.MAX_SHARPNESS_TIER,
                        costSelector = {
                                UpgradePrices.sharpnessCost(
                                        state.sharpnessTier + 1,
                                        activePlayerCount()
                                )
                        }
                ) {
                        state.sharpnessTier++
                        gearManager.setSharpnessLevel(state.sharpnessTier, onlineBluePlayers())
                        applyUpgradesToAllPlayers()
                        broadcastMessage(
                                "&e${player.name} &7upgraded team &dSharpness &7to Tier &f${state.sharpnessTier}&7!"
                        )
                }

        fun buyPowerUpgrade(player: Player): Boolean =
                buyTiered(
                        player = player,
                        unlockRound = UpgradePrices.UNLOCK_ROUND_ENCHANTS,
                        currentTier = state.powerTier,
                        maxTier = UpgradePrices.MAX_POWER_TIER,
                        costSelector = {
                                UpgradePrices.powerCost(state.powerTier + 1, activePlayerCount())
                        }
                ) {
                        state.powerTier++
                        gearManager.setPowerLevel(state.powerTier, onlineBluePlayers())
                        applyUpgradesToAllPlayers()
                        broadcastMessage(
                                "&e${player.name} &7upgraded team &dPower &7to Tier &f${state.powerTier}&7!"
                        )
                }

        fun buyProtectionUpgrade(player: Player): Boolean =
                buyTiered(
                        player = player,
                        unlockRound = UpgradePrices.UNLOCK_ROUND_ENCHANTS,
                        currentTier = state.protectionTier,
                        maxTier = UpgradePrices.MAX_PROTECTION_TIER,
                        costSelector = {
                                UpgradePrices.protectionCost(
                                        state.protectionTier + 1,
                                        activePlayerCount()
                                )
                        }
                ) {
                        state.protectionTier++
                        gearManager.setProtectionLevel(state.protectionTier, onlineBluePlayers())
                        applyUpgradesToAllPlayers()
                        broadcastMessage(
                                "&e${player.name} &7upgraded team &dProtection &7to Tier &f${state.protectionTier}&7!"
                        )
                }

        fun buySweepingEdgeUpgrade(player: Player): Boolean =
                buyTiered(
                        player = player,
                        unlockRound = UpgradePrices.UNLOCK_ROUND_ENCHANTS,
                        currentTier = state.sweepingEdgeTier,
                        maxTier = UpgradePrices.MAX_SWEEPING_EDGE_TIER,
                        costSelector = {
                                UpgradePrices.sweepingEdgeCost(
                                        state.sweepingEdgeTier + 1,
                                        activePlayerCount()
                                )
                        }
                ) {
                        state.sweepingEdgeTier++
                        gearManager.setSweepingEdgeLevel(
                                state.sweepingEdgeTier,
                                onlineBluePlayers()
                        )
                        applyUpgradesToAllPlayers()
                        broadcastMessage(
                                "&e${player.name} &7upgraded team &dSweeping Edge &7to Tier &f${state.sweepingEdgeTier}&7!"
                        )
                }

        fun buyPiercingUpgrade(player: Player): Boolean =
                buyTiered(
                        player = player,
                        unlockRound = UpgradePrices.UNLOCK_ROUND_ENCHANTS,
                        currentTier = state.piercingTier,
                        maxTier = UpgradePrices.MAX_PIERCING_TIER,
                        costSelector = {
                                UpgradePrices.piercingCost(
                                        state.piercingTier + 1,
                                        activePlayerCount()
                                )
                        }
                ) {
                        state.piercingTier++
                        gearManager.setPiercingLevel(state.piercingTier, onlineBluePlayers())
                        applyUpgradesToAllPlayers()
                        broadcastMessage(
                                "&e${player.name} &7upgraded team &dPiercing &7to Tier &f${state.piercingTier}&7!"
                        )
                }

        fun buyQuickChargeUpgrade(player: Player): Boolean =
                buyTiered(
                        player = player,
                        unlockRound = UpgradePrices.UNLOCK_ROUND_ENCHANTS,
                        currentTier = state.quickChargeTier,
                        maxTier = UpgradePrices.MAX_QUICK_CHARGE_TIER,
                        costSelector = {
                                UpgradePrices.quickChargeCost(
                                        state.quickChargeTier + 1,
                                        activePlayerCount()
                                )
                        }
                ) {
                        state.quickChargeTier++
                        gearManager.setQuickChargeLevel(state.quickChargeTier, onlineBluePlayers())
                        applyUpgradesToAllPlayers()
                        broadcastMessage(
                                "&e${player.name} &7upgraded team &dQuick Charge &7to Tier &f${state.quickChargeTier}&7!"
                        )
                }

        fun buyInfinityBow(player: Player): Boolean {
                if (!checkRoundUnlocked(player, UpgradePrices.UNLOCK_ROUND_ENCHANTS)) return false
                if (state.infinityBow) {
                        player.sendMessage(Textial.msg.parse("&aInfinity Bow already unlocked!"))
                        return false
                }
                if (!spendGold(player, UpgradePrices.infinityBowCost(activePlayerCount())))
                        return false
                state.infinityBow = true
                applyUpgradesToAllPlayers()
                broadcastMessage("&e${player.name} &7unlocked &dInfinity Bow &7for the team!")
                return true
        }

        // --- Round 40+ Attribute Upgrades (Shared) ---
        fun buyMaxHealthUpgrade(player: Player): Boolean =
                buyTiered(
                        player = player,
                        unlockRound = UpgradePrices.UNLOCK_ROUND_ATTRIBUTES,
                        currentTier = state.maxHealthTier,
                        maxTier = UpgradePrices.MAX_MAX_HEALTH_TIER,
                        costSelector = {
                                UpgradePrices.maxHealthCost(
                                        state.maxHealthTier + 1,
                                        activePlayerCount()
                                )
                        }
                ) {
                        state.maxHealthTier++
                        gearManager.setMaxHealthLevel(state.maxHealthTier, onlineBluePlayers())
                        broadcastMessage(
                                "&e${player.name} &7upgraded team &cMax Health &7to Tier &f${state.maxHealthTier}&7!"
                        )
                }

        fun buyMoveSpeedUpgrade(player: Player): Boolean =
                buyTiered(
                        player = player,
                        unlockRound = UpgradePrices.UNLOCK_ROUND_ATTRIBUTES,
                        currentTier = state.moveSpeedTier,
                        maxTier = UpgradePrices.MAX_MOVE_SPEED_TIER,
                        costSelector = {
                                UpgradePrices.moveSpeedCost(
                                        state.moveSpeedTier + 1,
                                        activePlayerCount()
                                )
                        }
                ) {
                        state.moveSpeedTier++
                        gearManager.setMoveSpeedLevel(state.moveSpeedTier, onlineBluePlayers())
                        broadcastMessage(
                                "&e${player.name} &7upgraded team &bMove Speed &7to Tier &f${state.moveSpeedTier}&7!"
                        )
                }

        fun buyAttackDamageUpgrade(player: Player): Boolean =
                buyTiered(
                        player = player,
                        unlockRound = UpgradePrices.UNLOCK_ROUND_ATTRIBUTES,
                        currentTier = state.attackDamageTier,
                        maxTier = UpgradePrices.MAX_ATTACK_DAMAGE_TIER,
                        costSelector = {
                                UpgradePrices.attackDamageCost(
                                        state.attackDamageTier + 1,
                                        activePlayerCount()
                                )
                        }
                ) {
                        state.attackDamageTier++
                        gearManager.setAttackDamageLevel(
                                state.attackDamageTier,
                                onlineBluePlayers()
                        )
                        broadcastMessage(
                                "&e${player.name} &7upgraded team &6Attack Damage &7to Tier &f${state.attackDamageTier}&7!"
                        )
                }

        fun buyAttackSpeedUpgrade(player: Player): Boolean =
                buyTiered(
                        player = player,
                        unlockRound = UpgradePrices.UNLOCK_ROUND_ATTRIBUTES,
                        currentTier = state.attackSpeedTier,
                        maxTier = UpgradePrices.MAX_ATTACK_SPEED_TIER,
                        costSelector = {
                                UpgradePrices.attackSpeedCost(
                                        state.attackSpeedTier + 1,
                                        activePlayerCount()
                                )
                        }
                ) {
                        state.attackSpeedTier++
                        gearManager.setAttackSpeedLevel(state.attackSpeedTier, onlineBluePlayers())
                        broadcastMessage(
                                "&e${player.name} &7upgraded team &fAttack Speed &7to Tier &f${state.attackSpeedTier}&7!"
                        )
                }

        fun buyToughnessUpgrade(player: Player): Boolean =
                buyTiered(
                        player = player,
                        unlockRound = UpgradePrices.UNLOCK_ROUND_ATTRIBUTES,
                        currentTier = state.toughnessTier,
                        maxTier = UpgradePrices.MAX_TOUGHNESS_TIER,
                        costSelector = {
                                UpgradePrices.toughnessCost(
                                        state.toughnessTier + 1,
                                        activePlayerCount()
                                )
                        }
                ) {
                        state.toughnessTier++
                        gearManager.setToughnessLevel(state.toughnessTier, onlineBluePlayers())
                        broadcastMessage(
                                "&e${player.name} &7upgraded team &9Armor Toughness &7to Tier &f${state.toughnessTier}&7!"
                        )
                }

        // --- Round 60+ Repeatable Splash Potions (Gold Sink) ---
        fun buySplashSlowness(
                player: Player,
                amount: Int = PlayerGearManager.SPLASH_POTION_BATCH_SIZE
        ): Boolean =
                buyRepeatableSplashPotion(
                        player = player,
                        kind = SplashPotionKind.SLOWNESS,
                        cost = UpgradePrices.splashSlownessCost(activePlayerCount()),
                        amount = amount
                )

        fun buySplashWither(
                player: Player,
                amount: Int = PlayerGearManager.SPLASH_POTION_BATCH_SIZE
        ): Boolean =
                buyRepeatableSplashPotion(
                        player = player,
                        kind = SplashPotionKind.WITHER,
                        cost = UpgradePrices.splashWitherCost(activePlayerCount()),
                        amount = amount
                )

        fun buySplashWeakness(
                player: Player,
                amount: Int = PlayerGearManager.SPLASH_POTION_BATCH_SIZE
        ): Boolean =
                buyRepeatableSplashPotion(
                        player = player,
                        kind = SplashPotionKind.WEAKNESS,
                        cost = UpgradePrices.splashWeaknessCost(activePlayerCount()),
                        amount = amount
                )

        fun buySplashPoison(
                player: Player,
                amount: Int = PlayerGearManager.SPLASH_POTION_BATCH_SIZE
        ): Boolean =
                buyRepeatableSplashPotion(
                        player = player,
                        kind = SplashPotionKind.POISON,
                        cost = UpgradePrices.splashPoisonCost(activePlayerCount()),
                        amount = amount
                )

        fun buySplashGlowing(
                player: Player,
                amount: Int = PlayerGearManager.SPLASH_POTION_BATCH_SIZE
        ): Boolean =
                buyRepeatableSplashPotion(
                        player = player,
                        kind = SplashPotionKind.GLOWING,
                        cost = UpgradePrices.splashGlowingCost(activePlayerCount()),
                        amount = amount
                )

        fun buySplashLevitation(
                player: Player,
                amount: Int = PlayerGearManager.SPLASH_POTION_BATCH_SIZE
        ): Boolean =
                buyRepeatableSplashPotion(
                        player = player,
                        kind = SplashPotionKind.LEVITATION,
                        cost = UpgradePrices.splashLevitationCost(activePlayerCount()),
                        amount = amount
                )

        private fun buyRepeatableSplashPotion(
                player: Player,
                kind: SplashPotionKind,
                cost: Int,
                amount: Int
        ): Boolean {
                if (!checkRoundUnlocked(player, UpgradePrices.UNLOCK_ROUND_SPLASH_POTIONS))
                        return false
                val currentCount = gearManager.countSplashPotion(player, kind)
                if (currentCount >= PlayerGearManager.MAX_SPLASH_POTION_CAP) {
                        player.sendMessage(
                                Textial.msg.parse(
                                        "&cYou already hold the max stack of ${kind.displayName}&c!"
                                )
                        )
                        return false
                }
                if (!spendGold(player, cost)) return false

                val granted = gearManager.purchaseSplashPotion(player, kind, amount)
                if (!granted) {
                        // Refund if inventory cap prevented delivery
                        state.gold += cost
                        return false
                }

                val added = (PlayerGearManager.MAX_SPLASH_POTION_CAP - currentCount).coerceAtMost(amount)
                player.sendMessage(
                        Textial.msg.parse("&aPurchased &f${added}x ${kind.displayName}&a!")
                )
                return true
        }

        fun applyUpgradesToPlayer(player: Player) {
                syncAttributeLevelsToGear(players = listOf(player))
                gearManager.applyAttributes(player)

                if (state.speedTier > 0) {
                        player.addPotionEffect(
                                PotionEffect(
                                        PotionEffectType.SPEED,
                                        Int.MAX_VALUE,
                                        state.speedTier - 1,
                                        true,
                                        false
                                )
                        )
                }
                if (state.strengthTier > 0) {
                        player.addPotionEffect(
                                PotionEffect(
                                        PotionEffectType.STRENGTH,
                                        Int.MAX_VALUE,
                                        state.strengthTier - 1,
                                        true,
                                        false
                                )
                        )
                }
                if (state.resistanceTier > 0) {
                        player.addPotionEffect(
                                PotionEffect(
                                        PotionEffectType.RESISTANCE,
                                        Int.MAX_VALUE,
                                        state.resistanceTier - 1,
                                        true,
                                        false
                                )
                        )
                }
                if (state.regenerationTier > 0) {
                        player.addPotionEffect(
                                PotionEffect(
                                        PotionEffectType.REGENERATION,
                                        Int.MAX_VALUE,
                                        state.regenerationTier - 1,
                                        true,
                                        false
                                )
                        )
                }

                player.inventory.contents.filterNotNull().forEach { item ->
                        val typeName = item.type.name
                        if (state.sharpnessTier > 0 &&
                                        (typeName.endsWith("_SWORD") || typeName.endsWith("_AXE"))
                        ) {
                                item.addUnsafeEnchantment(
                                        Enchantment.SHARPNESS,
                                        state.sharpnessTier
                                )
                        }
                        if (state.sweepingEdgeTier > 0 && typeName.endsWith("_SWORD")) {
                                item.addUnsafeEnchantment(
                                        Enchantment.SWEEPING_EDGE,
                                        state.sweepingEdgeTier
                                )
                        }
                        if (item.type == Material.BOW) {
                                if (state.powerTier > 0)
                                        item.addUnsafeEnchantment(
                                                Enchantment.POWER,
                                                state.powerTier
                                        )
                                if (state.infinityBow)
                                        item.addUnsafeEnchantment(Enchantment.INFINITY, 1)
                        }
                        if (item.type == Material.CROSSBOW) {
                                if (state.piercingTier > 0)
                                        item.addUnsafeEnchantment(
                                                Enchantment.PIERCING,
                                                state.piercingTier
                                        )
                                if (state.quickChargeTier > 0)
                                        item.addUnsafeEnchantment(
                                                Enchantment.QUICK_CHARGE,
                                                state.quickChargeTier
                                        )
                        }
                        if (state.protectionTier > 0 &&
                                        (typeName.endsWith("_HELMET") ||
                                                typeName.endsWith("_CHESTPLATE") ||
                                                typeName.endsWith("_LEGGINGS") ||
                                                typeName.endsWith("_BOOTS"))
                        ) {
                                item.addUnsafeEnchantment(
                                        Enchantment.PROTECTION,
                                        state.protectionTier
                                )
                        }
                }
        }

        fun applyUpgradesToAllPlayers() {
                syncAttributeLevelsToGear(players = null)
                onlineBluePlayers().forEach(::applyUpgradesToPlayer)
        }

        fun applyTntStrength() {
                GameManager.instance.activeMap.tntStrength =
                        (4.0 * getTntDamageMultiplier()).toFloat()
        }

        fun applyTntCount() {
                GameManager.instance.activeMap.tntCount =
                        UpgradePrices.dispenserTntAmount(state.tntCountTier)
        }

        fun getTntDamageMultiplier(): Double = 1.0 + (state.tntDamageTier * 0.25)

        fun hasConcussionTnt(): Boolean = state.concussionTnt

        fun getTntDamageMultiplier(playerId: UUID): Double = getTntDamageMultiplier()

        fun hasConcussionTnt(playerId: UUID): Boolean = hasConcussionTnt()

        fun getHomingMissileAccuracy(): Double =
                UpgradePrices.homingMissileAccuracy(state.homingMissileTier)

        private fun syncAttributeLevelsToGear(players: Iterable<Player>?) {
                gearManager.setMaxHealthLevel(state.maxHealthTier, players)
                gearManager.setMoveSpeedLevel(state.moveSpeedTier, players)
                gearManager.setAttackDamageLevel(state.attackDamageTier, players)
                gearManager.setAttackSpeedLevel(state.attackSpeedTier, players)
                gearManager.setToughnessLevel(state.toughnessTier, players)
        }

        private fun activePlayerCount(): Int = onlineBluePlayers().size.coerceAtLeast(1)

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
                val rm = gamemode.roundManager
                val currentRound = rm?.currentRound ?: 1
                val inPrepPhase = rm?.phase == RoundPhase.INTERMISSION
                val effectiveRound = if (inPrepPhase) currentRound + 1 else currentRound

                if (effectiveRound < unlockRound) {
                        player.sendMessage(
                                Textial.msg.parse("&cThis upgrade unlocks at Round $unlockRound!")
                        )
                        return false
                }
                return true
        }

        private fun spendGold(player: Player, cost: Int): Boolean {
                if (state.gold < cost) {
                        player.sendMessage(
                                Textial.msg.parse("&cNot enough shared gold! Need &e${cost}g&c.")
                        )
                        return false
                }
                state.gold -= cost
                return true
        }

        private fun onlineBluePlayers(): List<Player> =
                PlayerManager.instance.findUsersInTeam(Team.Blue).mapNotNull { it.bukkitPlayer }

        private fun broadcastMessage(message: String) {
                onlineBluePlayers().forEach { it.sendMessage(Textial.msg.parse(message)) }
        }
}
