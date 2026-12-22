package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import com.jeroenvdg.minigame_utilities.Textial
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.attribute.Attribute
import org.bukkit.entity.EntityType
import org.bukkit.entity.EvokerFangs
import org.bukkit.entity.Fireball
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Phantom
import org.bukkit.entity.Player
import org.bukkit.entity.SmallFireball
import org.bukkit.entity.Vex
import org.bukkit.inventory.ItemStack
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType

enum class BossArchetype(
    val archetype: MobArchetype,
    val displayName: String,
    val entityType: EntityType,
    val baseHp: Double,
    val baseSpeed: Double,
    val baseBounty: Int,
    val aggroRadius: Double,
    val knockbackResistance: Double,
    val armorClassResistance: Int,
    val regenAmplifier: Int,
    val hoverHeight: Double = 0.0,
    val smallFireballIntervalTicks: Int = 40,
    val introDescription: String
) {
    COVEN_MATRON(
        archetype = MobArchetype.BOSS_WITCH,
        displayName = "&a&lCoven Matron",
        entityType = EntityType.WITCH,
        baseHp = 360.0,
        baseSpeed = 0.125,
        baseBounty = 500,
        aggroRadius = 16.0,
        knockbackResistance = 0.85,
        armorClassResistance = 1,
        regenAmplifier = 0,
        smallFireballIntervalTicks = 50,
        introDescription = "Hex-weaving witch boss that unleashes escalating Swarmer packs every 25% HP lost."
    ),
    GRAND_WARLOCK(
        archetype = MobArchetype.BOSS_EVOKER,
        displayName = "&e&lGrand Warlock",
        entityType = EntityType.EVOKER,
        baseHp = 640.0,
        baseSpeed = 0.135,
        baseBounty = 1000,
        aggroRadius = 18.0,
        knockbackResistance = 0.85,
        armorClassResistance = 1,
        regenAmplifier = 1,
        smallFireballIntervalTicks = 12, // constant small fireballs (~0.6s)
        introDescription = "Master arcana warlock with constant firebolts, retreating AoE orbs, Poison III, and vex swarms."
    ),
    DREAD_EXECUTIONER(
        archetype = MobArchetype.BOSS_VINDICATOR,
        displayName = "&c&lDread Executioner",
        entityType = EntityType.VINDICATOR,
        baseHp = 1040.0,
        baseSpeed = 0.135,
        baseBounty = 1750,
        aggroRadius = 16.0,
        knockbackResistance = 0.95,
        armorClassResistance = 2,
        regenAmplifier = 1,
        smallFireballIntervalTicks = 48,
        introDescription = "Heavy executioner boss with high AC, steady regeneration, and fierce strikes."
    ),
    ASTRAL_DREADWING(
        archetype = MobArchetype.BOSS_PHANTOM,
        displayName = "&4&lAstral Dreadwing",
        entityType = EntityType.PHANTOM,
        baseHp = 1024.0,
        baseSpeed = 0.145,
        baseBounty = 3000,
        aggroRadius = 24.0,
        knockbackResistance = 0.9,
        armorClassResistance = 2,
        regenAmplifier = 1,
        hoverHeight = 4.5,
        smallFireballIntervalTicks = 36,
        introDescription = "Colossal dreadwing that rains bolts and executes telegraphed dive slams."
    );

    fun configureBaseStats(entity: LivingEntity) {
        entity.customName(Textial.msg.format(displayName))
        entity.isCustomNameVisible = true
        entity.removeWhenFarAway = false
        entity.isPersistent = true
        entity.fireTicks = 0
        runCatching { entity.isVisualFire = false }

        val maxHpAttr = entity.getAttribute(Attribute.MAX_HEALTH)
        val clampedHp = baseHp.coerceAtMost(1024.0)
        maxHpAttr?.baseValue = clampedHp
        entity.health = clampedHp.coerceAtMost(maxHpAttr?.value ?: clampedHp)

        entity.getAttribute(Attribute.KNOCKBACK_RESISTANCE)?.baseValue = knockbackResistance
        entity.getAttribute(Attribute.ATTACK_DAMAGE)?.let { it.baseValue *= 2.75 }
        entity.getAttribute(Attribute.FOLLOW_RANGE)?.let {
            it.baseValue = it.baseValue.coerceAtLeast(aggroRadius + 4.0)
        }

        if (armorClassResistance > 0) {
            entity.addPotionEffect(
                PotionEffect(
                    PotionEffectType.RESISTANCE,
                    PotionEffect.INFINITE_DURATION,
                    (armorClassResistance - 1).coerceAtLeast(0),
                    false, false, false
                )
            )
        }
        if (regenAmplifier >= 0) {
            entity.addPotionEffect(
                PotionEffect(
                    PotionEffectType.REGENERATION,
                    PotionEffect.INFINITE_DURATION,
                    regenAmplifier,
                    false, false, false
                )
            )
        }
        if (hoverHeight > 0.0) {
            entity.setGravity(false)
        }

        when (this) {
            DREAD_EXECUTIONER -> {
                val axe = ItemStack(Material.NETHERITE_AXE).apply {
                    itemMeta = itemMeta?.apply { isUnbreakable = true }
                }
                entity.equipment?.apply {
                    setItemInMainHand(axe)
                    itemInMainHandDropChance = 0f
                }
            }
            ASTRAL_DREADWING -> {
                if (entity is Phantom) entity.size = 6
                val scaleAttr = runCatching { Attribute.valueOf("GENERIC_SCALE") }
                    .recoverCatching { Attribute.valueOf("SCALE") }
                    .getOrNull()
                scaleAttr?.let { entity.getAttribute(it)?.baseValue = 4.5 }
            }
            else -> Unit
        }
    }

    fun launchSmallFireball(entity: LivingEntity, target: Player, speed: Double = 1.35) {
        val eye = entity.eyeLocation
        val dir = target.eyeLocation.toVector().subtract(eye.toVector()).normalize()
        val bolt = entity.launchProjectile(SmallFireball::class.java, dir.multiply(speed))
        bolt.setIsIncendiary(false)
    }

    fun launchBigAoEFireball(entity: LivingEntity, target: Player) {
        val eye = entity.eyeLocation
        val dir = target.eyeLocation.toVector().subtract(eye.toVector()).normalize()
        val orb = entity.launchProjectile(Fireball::class.java, dir.multiply(0.95))
        orb.yield = 4.5f
        orb.setIsIncendiary(false)
        orb.customName(Textial.msg.format("&6&lCataclysmic Orb"))
        entity.world.playSound(eye, Sound.ENTITY_ENDER_DRAGON_SHOOT, 1.8f, 0.65f)
        entity.world.spawnParticle(Particle.SOUL_FIRE_FLAME, eye, 36, 0.9, 0.9, 0.9, 0.12)
    }

    fun spawnFangsRing(world: org.bukkit.World, owner: LivingEntity, center: Location, count: Int = 6) {
        for (i in 0 until count) {
            val angle = (i / count.toDouble()) * Math.PI * 2.0
            val loc = center.clone().add(cos(angle) * 1.4, 0.0, sin(angle) * 1.4)
            (world.spawnEntity(loc, EntityType.EVOKER_FANGS) as? EvokerFangs)?.owner = owner
        }
    }

    companion object {
        fun fromArchetype(archetype: MobArchetype): BossArchetype? = when (archetype) {
            MobArchetype.BOSS_WITCH -> COVEN_MATRON
            MobArchetype.BOSS_EVOKER -> GRAND_WARLOCK
            MobArchetype.BOSS_VINDICATOR -> DREAD_EXECUTIONER
            MobArchetype.BOSS_PHANTOM -> ASTRAL_DREADWING
            else -> null
        }

        fun bossesForRound(difficulty: HoldoutDifficulty, round: Int): List<BossArchetype> {
            if (round <= 0) return emptyList()
            val list = mutableListOf<BossArchetype>()
            val matron = when (difficulty) {
                HoldoutDifficulty.EASY, HoldoutDifficulty.NORMAL, HoldoutDifficulty.HARD -> round == 20
                HoldoutDifficulty.EXTREME -> round in listOf(20, 35, 45)
            }
            if (matron) list += COVEN_MATRON

            val warlock = when (difficulty) {
                HoldoutDifficulty.EASY -> false
                HoldoutDifficulty.NORMAL, HoldoutDifficulty.HARD -> round == 30
                HoldoutDifficulty.EXTREME -> round in listOf(30, 42)
            }
            if (warlock) list += GRAND_WARLOCK

            val executioner = when (difficulty) {
                HoldoutDifficulty.HARD -> round == 40
                HoldoutDifficulty.EXTREME -> round in listOf(40, 48)
                else -> false
            }
            if (executioner) list += DREAD_EXECUTIONER

            if (round == 50 && difficulty == HoldoutDifficulty.EXTREME) {
                list += ASTRAL_DREADWING
            }
            return list
        }
    }
}