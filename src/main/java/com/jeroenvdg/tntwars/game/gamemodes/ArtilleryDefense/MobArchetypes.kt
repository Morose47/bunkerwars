package com.jeroenvdg.tntwars.game.gamemodes.ArtilleryDefense

import com.jeroenvdg.minigame_utilities.Textial
import java.util.UUID
import kotlin.random.Random
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.attribute.Attribute
import org.bukkit.entity.Creeper
import org.bukkit.entity.Enderman
import org.bukkit.entity.EntityType
import org.bukkit.entity.Fireball
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.entity.SmallFireball
import org.bukkit.inventory.ItemStack

enum class MobArchetype(
    val displayName: String,
    val entityType: EntityType,
    val baseHp: Double,
    val baseSpeed: Double,       // blocks per tick (e.g., 0.12 = ~2.4 blocks/sec)
    val leakCost: Int,
    val baseBounty: Int,
    val knockbackResistance: Double = 0.0,
    val breaksCannons: Boolean = false,
    val isChargedCreeper: Boolean = false,
    val hoverHeight: Double = 0.0,           // > 0.0 for flying units hovering above track Y
    val rangedCollateralIntervalTicks: Int = 0, // > 0 if mob fires ranged attacks at players/cannons
    val dodgesExplosions: Boolean = false,   // true for mid/late-game TNT blinkers
    val splitInto: MobArchetype? = null,
    val splitCount: Int = 0,
    val introDescription: String? = null
) {
    GRUNT(
        displayName = "Grunt",
        entityType = EntityType.HUSK,
        baseHp = 20.0,
        baseSpeed = 0.11,
        leakCost = 1,
        baseBounty = 5
    ),
    SWARMER(
        displayName = "Swarmer",
        entityType = EntityType.SILVERFISH,
        baseHp = 8.0,
        baseSpeed = 0.15,
        leakCost = 1,
        baseBounty = 3,
        introDescription = "Fast, fragile swarms that rush the track in tight packs."
    ),
    SPRINTER(
        displayName = "Sprinter",
        entityType = EntityType.STRAY,
        baseHp = 16.0,
        baseSpeed = 0.19,
        leakCost = 2,
        baseBounty = 8,
        introDescription = "High-speed runners that slip past slow cannon volleys."
    ) {
        override fun applyGearAndAppearance(entity: LivingEntity) {
            val helmet = ItemStack(Material.CHAINMAIL_HELMET).apply {
                itemMeta = itemMeta?.apply { isUnbreakable = true }
            }
            entity.equipment?.let { eq ->
                eq.helmet = helmet
                eq.helmetDropChance = 0f
            }
        }
    },
    BRUTE(
        displayName = "Brute",
        entityType = EntityType.RAVAGER,
        baseHp = 120.0,
        baseSpeed = 0.075,
        leakCost = 5,
        baseBounty = 25,
        knockbackResistance = 0.85,
        introDescription = "Heavily armored tanks that shrug off knockback and hit hard up close."
    ),
    BOOMER(
        displayName = "Boomer",
        entityType = EntityType.CREEPER,
        baseHp = 45.0,
        baseSpeed = 0.125,
        leakCost = 3,
        baseBounty = 15,
        breaksCannons = true,
        isChargedCreeper = true,
        introDescription = "Charged creepers that rush your cannons and detonate on contact!"
    ) {
        override fun applyGearAndAppearance(entity: LivingEntity) {
            if (entity is Creeper) {
                entity.isPowered = true
                entity.maxFuseTicks = 35
            }
        }
    },
    SCORCHER(
        displayName = "Scorcher",
        entityType = EntityType.BLAZE,
        baseHp = 50.0,
        baseSpeed = 0.11,
        leakCost = 4,
        baseBounty = 18,
        hoverHeight = 3.5,
        rangedCollateralIntervalTicks = 70, // fires every 3.5s
        introDescription = "Hovering blazes that rain fireballs onto nearby players and platforms!"
    ) {
        override fun performRangedAttack(entity: LivingEntity, target: Player) {
            val eyeLoc = entity.eyeLocation
            val direction = target.eyeLocation.toVector().subtract(eyeLoc.toVector()).normalize()
            val smallFireball = entity.launchProjectile(SmallFireball::class.java, direction.multiply(1.1))
            smallFireball.setIsIncendiary(true)
        }
    },
    BOMBARDIER(
        displayName = "Bombardier",
        entityType = EntityType.GHAST,
        baseHp = 110.0,
        baseSpeed = 0.07,
        leakCost = 8,
        baseBounty = 35,
        knockbackResistance = 0.6,
        breaksCannons = true,
        hoverHeight = 6.0,
        rangedCollateralIntervalTicks = 100, // fires every 5s
        introDescription = "High-altitude ghasts that bombard player cannons with explosive fireballs!"
    ) {
        override fun performRangedAttack(entity: LivingEntity, target: Player) {
            val eyeLoc = entity.eyeLocation
            val direction = target.eyeLocation.toVector().subtract(eyeLoc.toVector()).normalize()
            val fireball = entity.launchProjectile(Fireball::class.java, direction.multiply(0.9))
            fireball.yield = 1.5f
            fireball.setIsIncendiary(false)
        }
    },
    SHIFTER(
        displayName = "Shifter",
        entityType = EntityType.ENDERMAN,
        baseHp = 85.0,
        baseSpeed = 0.145,
        leakCost = 5,
        baseBounty = 28,
        dodgesExplosions = true,
        introDescription = "Phase-shifting stalkers that blink away from incoming TNT blasts!"
    ) {
        override fun onExplosionDodge(tdMob: TDMob, route: List<Location>): Boolean {
            if (!dodgesExplosions || tdMob.dodgeCooldownTicks > 0) return false
            tdMob.dodgeCooldownTicks = 90 // 4.5s cooldown

            val entity = tdMob.entity
            val targetWp = route.getOrNull(tdMob.pathState.waypointIndex) ?: return true
            val oldLoc = entity.location.clone()
            val toNext = targetWp.toVector().subtract(oldLoc.toVector())
            val dist = toNext.length()
            if (dist < 0.25) return true

            // Clamp blink within current waypoint segment so it never jumps across lanes or walks backward
            val blinkDist = 2.5.coerceAtMost((dist - 0.5).coerceAtLeast(0.5))
            val newLoc = oldLoc.clone().add(toNext.normalize().multiply(blinkDist))
            newLoc.y = oldLoc.y

            entity.world.spawnParticle(Particle.PORTAL, oldLoc.add(0.0, 1.0, 0.0), 25, 0.4, 0.8, 0.4, 0.1)
            entity.world.playSound(oldLoc, Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 1.1f)
            entity.teleport(newLoc)
            entity.world.spawnParticle(Particle.PORTAL, newLoc.clone().add(0.0, 1.0, 0.0), 25, 0.4, 0.8, 0.4, 0.1)
            if (entity is Enderman) {
                entity.isScreaming = false
            }
            return true
        }
    },
    CARRIER(
        displayName = "Carrier",
        entityType = EntityType.IRON_GOLEM,
        baseHp = 250.0,
        baseSpeed = 0.065,
        leakCost = 12,
        baseBounty = 50,
        knockbackResistance = 1.0,
        splitInto = SPRINTER,
        splitCount = 4,
        introDescription = "Massive juggernaut that releases 4 Sprinters when destroyed."
    );

    open fun configureBaseStats(entity: LivingEntity) {
        entity.customName(Textial.msg.format("&c$displayName"))
        entity.isCustomNameVisible = true
        entity.removeWhenFarAway = false
        entity.isPersistent = true

        entity.getAttribute(Attribute.MAX_HEALTH)?.baseValue = baseHp
        entity.health = baseHp
        entity.getAttribute(Attribute.KNOCKBACK_RESISTANCE)?.baseValue = knockbackResistance

        if (hoverHeight > 0.0) {
            entity.setGravity(false)
        }
        applyGearAndAppearance(entity)
    }

    open fun applyGearAndAppearance(entity: LivingEntity) = Unit

    open fun performRangedAttack(entity: LivingEntity, target: Player) = Unit

    /** Returns true if the explosion damage should be cancelled. */
    open fun onExplosionDodge(tdMob: TDMob, route: List<Location>): Boolean = false

    open fun onDeathSplit(
        deathLocation: Location,
        route: List<Location>,
        spawnChild: (MobArchetype, Location, Int) -> TDMob?
    ) {
        val childType = splitInto ?: return
        if (splitCount <= 0) return

        val nearestIdx = Pathfinding.findNearestWaypointIndex(deathLocation, route)
        repeat(splitCount) {
            val offsetLoc = deathLocation.clone().add(
                Random.nextDouble(-0.75, 0.75),
                0.1,
                Random.nextDouble(-0.75, 0.75)
            )
            spawnChild(childType, offsetLoc, nearestIdx)
        }
    }
}

data class TDMob(
    val id: UUID,
    val entity: LivingEntity,
    val archetype: MobArchetype,
    val startWaypointIndex: Int = 1
) {
    val pathState = PathFollowerState(waypointIndex = startWaypointIndex)
    var meleeDamageDealt: Double = 0.0
    var totalDamageDealt: Double = 0.0
    var dodgeCooldownTicks: Int = 0
    var rangedAttackCooldownTicks: Int = archetype.rangedCollateralIntervalTicks

    fun recordDamage(amount: Double, isMelee: Boolean) {
        totalDamageDealt += amount
        if (isMelee) {
            meleeDamageDealt += amount
        }
    }

    fun qualifiesForMeleeReward(): Boolean {
        val maxHp = entity.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH)?.value ?: archetype.baseHp
        return meleeDamageDealt >= (maxHp * 0.35).coerceAtMost(10.0)
    }
}