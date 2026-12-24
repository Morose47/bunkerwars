package com.jeroenvdg.tntwars.interfaces

import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.ArmorTier
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.Bastion
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.HoldoutDifficulty
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.PlayerGearManager
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.SharedUpgradeState
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.SplashPotionKind
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.UpgradeCategory
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.UpgradeId
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.UpgradeManager
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.UpgradePrices
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.WeaponTier
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.WeaponType
import com.jeroenvdg.tntwars.player.PlayerManager
import org.bukkit.Material
import org.bukkit.entity.Player

private typealias TierEntry = BastionUpgradeInterface.UpgradeTierEntry
private typealias UiCategory = BastionUpgradeInterface.UpgradeCategory

internal object UpgradeEntries {

    fun forCategory(
        category: UiCategory,
        player: Player,
        state: SharedUpgradeState,
        effectiveRound: Int,
        upgradeManager: UpgradeManager
    ): List<TierEntry> {
        val bastion = Bastion.instance
        val gearManager = bastion?.gearManager
        val difficulty = bastion?.difficulty ?: HoldoutDifficulty.NORMAL
        val bluePlayers = getDefenders()
        val playerCount = bluePlayers.size.coerceAtLeast(1)
        val roundAvailable = UpgradePrices.isCategoryUnlocked(category.domainCategory, effectiveRound, difficulty)

        return when (category) {
            UiCategory.GEAR -> gearEntries(player, bluePlayers, state, gearManager, upgradeManager, difficulty, effectiveRound, playerCount)
            UiCategory.EFFECTS -> effectsEntries(player, state, difficulty, effectiveRound, roundAvailable, category.unlockRound, playerCount)
            UiCategory.TNT -> tntEntries(player, state, upgradeManager, difficulty, effectiveRound, roundAvailable, category.unlockRound, playerCount)
            UiCategory.ENCHANTMENTS -> enchantmentEntries(player, state, difficulty, effectiveRound, roundAvailable, category.unlockRound, playerCount)
            UiCategory.ATTRIBUTES -> attributeEntries(player, state, difficulty, effectiveRound, roundAvailable, category.unlockRound, playerCount)
            UiCategory.POTIONS -> potionEntries(player, gearManager, difficulty, effectiveRound, roundAvailable, category.unlockRound, playerCount)
        }
    }

    private val UiCategory.domainCategory: UpgradeCategory
        get() = when (this) {
            UiCategory.GEAR -> UpgradeCategory.IRON_GOLEM
            UiCategory.EFFECTS -> UpgradeCategory.EFFECTS
            UiCategory.TNT -> UpgradeCategory.TNT
            UiCategory.ENCHANTMENTS -> UpgradeCategory.ENCHANTS
            UiCategory.ATTRIBUTES -> UpgradeCategory.ATTRIBUTES
            UiCategory.POTIONS -> UpgradeCategory.SPLASH_POTIONS
        }

    private fun getDefenders(): List<Player> =
        PlayerManager.instance.findUsersInTeam(Team.Blue).mapNotNull { it.bukkitPlayer }

    private fun tierEntry(
        id: UpgradeId,
        label: String,
        icon: Material,
        currentTier: Int,
        globalMax: Int,
        difficultyCap: Int?,
        cost: (Int) -> Int,
        description: (Int) -> List<String>,
        roundAvailable: Boolean,
        unlockRound: Int,
        player: Player
    ): TierEntry {
        val effectiveMax = (difficultyCap ?: globalMax).coerceAtMost(globalMax)
        val maxed = currentTier >= effectiveMax
        val next = (currentTier + 1).coerceAtMost(effectiveMax)
        val capNote = if (effectiveMax < globalMax) "&8(Cap: $effectiveMax on current difficulty)" else null
        return TierEntry(
            name = if (maxed) "$label Maxed" else "$label Tier $next",
            description = description(next) + listOfNotNull(capNote),
            icon = icon,
            tierNumber = next,
            cost = cost(next),
            maxed = maxed,
            roundAvailable = roundAvailable,
            requiredRound = unlockRound,
            onPurchase = { it.buyUpgrade(player, id) }
        )
    }

    private fun gearEntries(
        player: Player,
        bluePlayers: List<Player>,
        state: SharedUpgradeState,
        gearManager: PlayerGearManager?,
        upgradeManager: UpgradeManager,
        difficulty: HoldoutDifficulty,
        effectiveRound: Int,
        playerCount: Int
    ): List<TierEntry> {
        val nextWeapon = gearManager?.getNextWeaponTier()
        val nextArmor = gearManager?.getNextArmorTier()
        val weaponAllowed = nextWeapon?.let { UpgradePrices.isWeaponAllowed(it, difficulty, effectiveRound) } ?: true
        val armorAllowed = nextArmor?.let { UpgradePrices.isArmorAllowed(it, difficulty, effectiveRound) } ?: true
        val weaponReqRound = nextWeapon?.let(UpgradePrices::requiredRoundForWeapon) ?: 1
        val armorReqRound = nextArmor?.let(UpgradePrices::requiredRoundForArmor) ?: 1

        val nextWeaponCost = upgradeManager.getNextWeaponCost()
        val nextArmorCost = upgradeManager.getNextArmorCost()

        val nextGolemBatch = state.golemBatch + 1
        val golemActive = state.golemBatch > 0 &&
            (Bastion.instance?.mobHandler?.hasActiveGolemBatch(state.golemBatch) == true)
        val golemHp = UpgradePrices.ironGolemHealth(nextGolemBatch).toInt()
        val golemDmg = UpgradePrices.ironGolemDamage(nextGolemBatch).toInt()
        val freeplay = UpgradePrices.isFreeplayRound(effectiveRound, difficulty)

        fun unlockEntry(
            name: String,
            desc: String,
            icon: Material,
            baseCost: Int,
            owned: Boolean,
            unlockRound: Int = 1,
            grant: (PlayerGearManager, List<Player>) -> Unit
        ) = TierEntry(
            name = name,
            description = listOf(desc),
            icon = icon,
            tierNumber = 1,
            cost = UpgradePrices.scaleCost(baseCost, playerCount),
            maxed = owned,
            roundAvailable = freeplay || effectiveRound >= unlockRound,
            requiredRound = if (unlockRound > 1 && !freeplay) unlockRound else 0,
            onPurchase = { mgr ->
                mgr.buyUnlock(
                    player = player,
                    name = name,
                    baseCost = baseCost,
                    unlockRound = unlockRound,
                    alreadyOwned = { owned },
                    grant = { players ->
                        val targets = if (players.isNotEmpty()) players else bluePlayers
                        gearManager?.let { grant(it, targets) }
                    }
                )
            }
        )

        return listOf(
            TierEntry(
                name = nextWeapon?.let { "Upgrade Weapon (${it.name.lowercase().replaceFirstChar(Char::uppercase)})" } ?: "Weapon Maxed",
                description = listOf("&7Upgrades team sword & axe tier for all players."),
                icon = nextWeapon?.sword ?: Material.NETHERITE_SWORD,
                tierNumber = nextWeapon?.let { it.ordinal + 1 } ?: WeaponTier.entries.size,
                cost = nextWeaponCost ?: 0,
                maxed = nextWeapon == null || !weaponAllowed || nextWeaponCost == null,
                roundAvailable = (freeplay || effectiveRound >= weaponReqRound) && weaponAllowed,
                requiredRound = if (freeplay) 0 else weaponReqRound,
                onPurchase = { it.buyWeaponUpgrade(player) }
            ),
            TierEntry(
                name = nextArmor?.let { "Upgrade Armor (${it.name.lowercase().replaceFirstChar(Char::uppercase)})" } ?: "Armor Maxed",
                description = listOf("&7Upgrades team armor tier for all players."),
                icon = nextArmor?.chestplate ?: Material.NETHERITE_CHESTPLATE,
                tierNumber = nextArmor?.let { it.ordinal + 1 } ?: ArmorTier.entries.size,
                cost = nextArmorCost ?: 0,
                maxed = nextArmor == null || !armorAllowed || nextArmorCost == null,
                roundAvailable = (freeplay || effectiveRound >= armorReqRound) && armorAllowed,
                requiredRound = if (freeplay) 0 else armorReqRound,
                onPurchase = { it.buyArmorUpgrade(player) }
            ),
            unlockEntry("Bow & Arrows", "&7Unlocks bow for team; arrows stay personal.", Material.BOW, UpgradePrices.BOW_UNLOCK, gearManager?.hasBow() == true) { gm, p -> gm.unlockBowForAll(p) },
            unlockEntry("Crossbow", "&7Unlocks a crossbow for the team.", Material.CROSSBOW, UpgradePrices.CROSSBOW_UNLOCK, gearManager?.hasCrossbow() == true, UpgradePrices.UNLOCK_ROUND_CROSSBOW) { gm, p -> gm.unlockCrossbowForAll(p) },
            unlockEntry("Battle Axe", "&7Unlocks a team axe scaling with weapon tier.", gearManager?.weaponTier?.axe ?: Material.IRON_AXE, UpgradePrices.AXE_UNLOCK, gearManager?.hasAxe() == true) { gm, p -> gm.unlockWeapon(WeaponType.AXE, p) },
            unlockEntry("Shield", "&7Unlocks an off-hand shield for the team.", Material.SHIELD, UpgradePrices.SHIELD_UNLOCK, gearManager?.hasShield() == true) { gm, p -> gm.unlockWeapon(WeaponType.SHIELD, p) },
            TierEntry(
                name = "Iron Golem Batch $nextGolemBatch",
                description = listOf(
                    "&7Spawns defender golems (${golemHp} HP, ${golemDmg} DMG).",
                    "&7Right-click with Golden Apples to heal & regen.",
                    if (golemActive) "&cBatch ${state.golemBatch} active (wait until defeated)." else "&aReady to deploy at player positions."
                ),
                icon = Material.IRON_BLOCK,
                tierNumber = nextGolemBatch,
                cost = UpgradePrices.ironGolemCost(nextGolemBatch, playerCount),
                maxed = false,
                roundAvailable = freeplay || effectiveRound >= UpgradePrices.UNLOCK_ROUND_IRON_GOLEM,
                requiredRound = if (freeplay) 0 else UpgradePrices.UNLOCK_ROUND_IRON_GOLEM,
                onPurchase = { it.buyIronGolemBatch(player) }
            )
        )
    }

    private fun effectsEntries(
        player: Player,
        state: SharedUpgradeState,
        difficulty: HoldoutDifficulty,
        effectiveRound: Int,
        roundAvailable: Boolean,
        unlockRound: Int,
        playerCount: Int
    ): List<TierEntry> {
        val effectCap = UpgradePrices.maxEffectTier(difficulty, effectiveRound)
        val strengthCap = UpgradePrices.maxStrengthTier(difficulty, effectiveRound)
        val strengthGlobalMax = UpgradePrices.MAX_STRENGTH_TIER + UpgradePrices.FREEPLAY_STRENGTH_BONUS_TIERS
        return listOf(
            tierEntry(UpgradeId.SPEED, "Speed", Material.SUGAR, state.tier(UpgradeId.SPEED), UpgradePrices.MAX_SPEED_TIER, effectCap, { UpgradePrices.speedCost(it, playerCount) }, { listOf("&7Shared permanent Speed $it buff.") }, roundAvailable, unlockRound, player),
            tierEntry(UpgradeId.STRENGTH, "Strength", Material.BLAZE_POWDER, state.tier(UpgradeId.STRENGTH), strengthGlobalMax, strengthCap, { UpgradePrices.strengthCost(it, playerCount, effectiveRound, difficulty) }, { listOf("&7Shared permanent Strength $it buff.") }, roundAvailable, unlockRound, player),
            tierEntry(UpgradeId.RESISTANCE, "Resistance", Material.SHIELD, state.tier(UpgradeId.RESISTANCE), UpgradePrices.MAX_RESISTANCE_TIER, effectCap, { UpgradePrices.resistanceCost(it, playerCount) }, { listOf("&7Shared permanent Resistance $it buff.") }, roundAvailable, unlockRound, player),
            tierEntry(UpgradeId.REGENERATION, "Regeneration", Material.GLISTERING_MELON_SLICE, state.tier(UpgradeId.REGENERATION), UpgradePrices.MAX_REGENERATION_TIER, effectCap, { UpgradePrices.regenerationCost(it, playerCount) }, { listOf("&7Shared permanent Regeneration $it buff.") }, roundAvailable, unlockRound, player)
        )
    }

    private fun tntEntries(
        player: Player,
        state: SharedUpgradeState,
        upgradeManager: UpgradeManager,
        difficulty: HoldoutDifficulty,
        effectiveRound: Int,
        roundAvailable: Boolean,
        unlockRound: Int,
        playerCount: Int
    ): List<TierEntry> {
        val tntCap = UpgradePrices.maxTntTier(difficulty, effectiveRound)
        val tntGlobalMax = UpgradePrices.MAX_TNT_DAMAGE_TIER + UpgradePrices.FREEPLAY_TNT_BONUS_TIERS
        val dispenserCap = UpgradePrices.maxDispenserTntTier(difficulty, effectiveRound)
        val dispenserGlobalMax = UpgradePrices.MAX_DISPENSER_TNT_TIER + UpgradePrices.FREEPLAY_TNT_COUNT_BONUS_TIERS

        val concussionCap = UpgradePrices.maxConcussionTntTier(difficulty, effectiveRound)
        val concussionCurrent = state.concussionTntTier
        val concussionMaxed = concussionCurrent >= concussionCap
        val concussionNext = (concussionCurrent + 1).coerceAtMost(concussionCap.coerceAtLeast(1))
        val concussionShredPct = (UpgradePrices.concussionResistanceShred(concussionNext) * 100).toInt()
        val concussionCapNote = if (concussionCap < UpgradePrices.MAX_CONCUSSION_TNT_TIER) {
            "&8(Cap: $concussionCap on current difficulty)"
        } else {
            null
        }

        val reloadInterval = UpgradePrices.dispenserReloadInterval(effectiveRound, difficulty)
        val freeplay = UpgradePrices.isFreeplayRound(effectiveRound, difficulty)
        val lastReloadRound = state.lastDispenserReloadRound
        val nextAvailableRound = if (freeplay || lastReloadRound == null) {
            effectiveRound
        } else {
            lastReloadRound + reloadInterval
        }
        val reloadAvailable = freeplay || lastReloadRound == null || effectiveRound >= nextAvailableRound
        val reloadNumber = state.dispenserReloadPurchases + 1
        val cadenceNote = when {
            freeplay -> "&aNo cooldown in Freeplay (1.5x shared sink)."
            reloadAvailable -> "&aAvailable now (re-buys every &e$reloadInterval &around after purchase)."
            else -> "&eCooldown: available on Round &6$nextAvailableRound&e."
        }

        return listOf(
            tierEntry(UpgradeId.TNT_DAMAGE, "High-Yield TNT", Material.TNT, state.tier(UpgradeId.TNT_DAMAGE), tntGlobalMax, tntCap, { UpgradePrices.tntDamageCost(it, playerCount, effectiveRound, difficulty) }, { listOf("&7+${it * 25}% total TNT blast damage to mobs.") }, roundAvailable, unlockRound, player),
            tierEntry(UpgradeId.TNT_COUNT, "Dispenser TNT Count", Material.DISPENSER, state.tier(UpgradeId.TNT_COUNT), dispenserGlobalMax, dispenserCap, { UpgradePrices.dispenserTntCost(it, playerCount) }, { listOf("&7+96 TNT inside dispensers.") }, roundAvailable, unlockRound, player),
            tierEntry(UpgradeId.HOMING_MISSILE, "Homing Missile", Material.FIREWORK_ROCKET, state.tier(UpgradeId.HOMING_MISSILE), UpgradePrices.MAX_HOMING_MISSILE_TIER, UpgradePrices.MAX_HOMING_MISSILE_TIER, { UpgradePrices.homingMissileCost(it, playerCount) }, { listOf("&7Primed TNT magnetizes with &e${(UpgradePrices.homingMissileAccuracy(it) * 100).toInt()}% &7accuracy.") }, roundAvailable, unlockRound, player),
            TierEntry(
                name = if (concussionMaxed) "Concussion Charges Maxed" else "Concussion Charges Tier $concussionNext",
                description = listOf(
                    "&7Shreds &e${concussionShredPct}% &7of mobs' 5-round blast armor.",
                    "&7Breacher immunity & Shifter blinks stay intact."
                ) + listOfNotNull(concussionCapNote),
                icon = Material.ENDER_PEARL,
                tierNumber = concussionNext,
                cost = UpgradePrices.concussionTntCost(concussionNext, playerCount),
                maxed = concussionMaxed || concussionCap <= 0,
                roundAvailable = roundAvailable && concussionCap > 0,
                requiredRound = unlockRound,
                onPurchase = { it.buyConcussionTnt(player) }
            ),
            TierEntry(
                name = "Dispenser Reload #$reloadNumber",
                description = listOf(
                    "&7Tops up TNT in dispensers within &e10 &7blocks of each player",
                    cadenceNote
                ),
                icon = Material.HOPPER,
                tierNumber = reloadNumber,
                cost = upgradeManager.getDispenserReloadCost(),
                maxed = false,
                roundAvailable = roundAvailable && reloadAvailable,
                requiredRound = if (reloadAvailable) 0 else nextAvailableRound,
                repeatable = true,
                heldCount = state.dispenserReloadPurchases,
                onPurchase = { it.buyDispenserReload(player) }
            )
        )
    }

    private fun enchantmentEntries(
        player: Player,
        state: SharedUpgradeState,
        difficulty: HoldoutDifficulty,
        effectiveRound: Int,
        roundAvailable: Boolean,
        unlockRound: Int,
        playerCount: Int
    ): List<TierEntry> {
        val cap = UpgradePrices.maxEnchantTier(difficulty, effectiveRound)
        return listOf(
            tierEntry(UpgradeId.SHARPNESS, "Sharpness", Material.ENCHANTED_BOOK, state.tier(UpgradeId.SHARPNESS), UpgradePrices.MAX_SHARPNESS_TIER, cap, { UpgradePrices.sharpnessCost(it, playerCount) }, { listOf("&7Enchants team swords & axes with Sharpness $it.") }, roundAvailable, unlockRound, player),
            tierEntry(UpgradeId.SWEEPING_EDGE, "Sweeping Edge", Material.IRON_SWORD, state.tier(UpgradeId.SWEEPING_EDGE), UpgradePrices.MAX_SWEEPING_EDGE_TIER, cap, { UpgradePrices.sweepingEdgeCost(it, playerCount) }, { listOf("&7Enchants team swords with Sweeping Edge $it.") }, roundAvailable, unlockRound, player),
            tierEntry(UpgradeId.POWER, "Power", Material.BOW, state.tier(UpgradeId.POWER), UpgradePrices.MAX_POWER_TIER, cap, { UpgradePrices.powerCost(it, playerCount) }, { listOf("&7Enchants team bows with Power $it.") }, roundAvailable, unlockRound, player),
            tierEntry(UpgradeId.PIERCING, "Piercing", Material.CROSSBOW, state.tier(UpgradeId.PIERCING), UpgradePrices.MAX_PIERCING_TIER, cap, { UpgradePrices.piercingCost(it, playerCount) }, { listOf("&7Enchants team crossbows with Piercing $it.") }, roundAvailable, unlockRound, player),
            tierEntry(UpgradeId.QUICK_CHARGE, "Quick Charge", Material.CROSSBOW, state.tier(UpgradeId.QUICK_CHARGE), UpgradePrices.MAX_QUICK_CHARGE_TIER, cap, { UpgradePrices.quickChargeCost(it, playerCount) }, { listOf("&7Enchants team crossbows with Quick Charge $it.") }, roundAvailable, unlockRound, player),
            tierEntry(UpgradeId.PROTECTION, "Protection", Material.DIAMOND_CHESTPLATE, state.tier(UpgradeId.PROTECTION), UpgradePrices.MAX_PROTECTION_TIER, cap, { UpgradePrices.protectionCost(it, playerCount) }, { listOf("&7Enchants team armor with Protection $it.") }, roundAvailable, unlockRound, player),
            TierEntry(
                name = "Infinity Bow",
                description = listOf("&7Adds Infinity to team bows."),
                icon = Material.SPECTRAL_ARROW,
                tierNumber = 1,
                cost = UpgradePrices.infinityBowCost(playerCount),
                maxed = state.infinityBow,
                roundAvailable = roundAvailable,
                requiredRound = unlockRound,
                onPurchase = { it.buyInfinityBow(player) }
            )
        )
    }

    private fun attributeEntries(
        player: Player,
        state: SharedUpgradeState,
        difficulty: HoldoutDifficulty,
        effectiveRound: Int,
        roundAvailable: Boolean,
        unlockRound: Int,
        playerCount: Int
    ): List<TierEntry> {
        val attrCap = UpgradePrices.maxAttributeTier(difficulty, effectiveRound)
        val healthGlobalMax = UpgradePrices.MAX_MAX_HEALTH_TIER + UpgradePrices.FREEPLAY_ATTRIBUTE_BONUS_TIERS
        val damageGlobalMax = UpgradePrices.MAX_ATTACK_DAMAGE_TIER + UpgradePrices.FREEPLAY_ATTRIBUTE_BONUS_TIERS
        val allowed = UpgradePrices.isCategoryUnlocked(UpgradeCategory.ATTRIBUTES, effectiveRound, difficulty)
        return listOf(
            tierEntry(UpgradeId.MAX_HEALTH, "Max Health", Material.APPLE, state.tier(UpgradeId.MAX_HEALTH), healthGlobalMax, attrCap, { UpgradePrices.maxHealthCost(it, playerCount, effectiveRound, difficulty) }, { listOf("&7+${UpgradePrices.maxHealthBonusHp(it, healthGlobalMax).toInt()} bonus max HP.") }, roundAvailable && allowed, unlockRound, player),
            tierEntry(UpgradeId.MOVE_SPEED, "Move Speed", Material.FEATHER, state.tier(UpgradeId.MOVE_SPEED), UpgradePrices.MAX_MOVE_SPEED_TIER, attrCap, { UpgradePrices.moveSpeedCost(it, playerCount) }, { listOf("&7+${(UpgradePrices.moveSpeedBonusMultiplier(it) * 100).toInt()}% base movement speed.") }, roundAvailable && allowed, unlockRound, player),
            tierEntry(UpgradeId.ATTACK_DAMAGE, "Attack Damage", Material.DIAMOND_SWORD, state.tier(UpgradeId.ATTACK_DAMAGE), damageGlobalMax, attrCap, { UpgradePrices.attackDamageCost(it, playerCount, effectiveRound, difficulty) }, { listOf("&7+${(UpgradePrices.attackDamageBonusMultiplier(it, damageGlobalMax) * 100).toInt()}% melee/attribute damage.") }, roundAvailable && allowed, unlockRound, player),
            tierEntry(UpgradeId.ATTACK_SPEED, "Attack Speed", Material.GOLDEN_SWORD, state.tier(UpgradeId.ATTACK_SPEED), UpgradePrices.MAX_ATTACK_SPEED_TIER, attrCap, { UpgradePrices.attackSpeedCost(it, playerCount) }, { listOf("&7+${(UpgradePrices.attackSpeedBonusMultiplier(it) * 100).toInt()}% attack speed.") }, roundAvailable && allowed, unlockRound, player),
            tierEntry(UpgradeId.TOUGHNESS, "Toughness", Material.NETHERITE_CHESTPLATE, state.tier(UpgradeId.TOUGHNESS), UpgradePrices.MAX_TOUGHNESS_TIER, attrCap, { UpgradePrices.toughnessCost(it, playerCount) }, { listOf("&7+${UpgradePrices.toughnessBonusValue(it).toInt()} armor toughness.") }, roundAvailable && allowed, unlockRound, player)
        )
    }

    private fun potionEntries(
        player: Player,
        gearManager: PlayerGearManager?,
        difficulty: HoldoutDifficulty,
        effectiveRound: Int,
        roundAvailable: Boolean,
        unlockRound: Int,
        playerCount: Int
    ): List<TierEntry> {
        val batch = PlayerGearManager.SPLASH_POTION_BATCH_SIZE
        val maxCap = PlayerGearManager.MAX_SPLASH_POTION_CAP
        val allowed = UpgradePrices.isCategoryUnlocked(UpgradeCategory.SPLASH_POTIONS, effectiveRound, difficulty)

        val specs = listOf(
            Triple(SplashPotionKind.SLOWNESS, "Splash Frostbite", "&7Slowness IV (20s) splash potions to stall late-game rushes."),
            Triple(SplashPotionKind.WITHER, "Splash Decay", "&7Wither IV (16s) splash potions for heavy DoT vs. all mobs."),
            Triple(SplashPotionKind.WEAKNESS, "Splash Fatigue", "&7Weakness III (24s) splash potions to cut mob melee damage."),
            Triple(SplashPotionKind.POISON, "Splash Venom", "&7Poison III (18s) splash potions for non-undead targets."),
            Triple(SplashPotionKind.GLOWING, "Splash Tracking", "&7Glowing (30s) splash potions to reveal bosses & stragglers."),
            Triple(SplashPotionKind.LEVITATION, "Splash Disruption", "&7Levitation I (4s) splash potions to lift & cluster waves.")
        )

        return specs.map { (kind, title, desc) ->
            val held = gearManager?.countSplashPotion(player, kind) ?: 0
            TierEntry(
                name = "$title (x$batch)",
                description = listOf(desc),
                icon = Material.SPLASH_POTION,
                tierNumber = 1,
                cost = UpgradePrices.splashPotionCost(kind, playerCount),
                maxed = held >= maxCap,
                roundAvailable = roundAvailable && allowed,
                requiredRound = unlockRound,
                repeatable = true,
                heldCount = held,
                onPurchase = { it.buySplashPotion(player, kind) }
            )
        }
    }
}