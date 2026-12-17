package com.jeroenvdg.tntwars.game.gamemodes.Bastion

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
import org.bukkit.entity.WitherSkull
import org.bukkit.inventory.ItemStack

enum class MobArchetype(
    val displayName: String,
    val entityType: EntityType,
    val baseHp: Double,
    val baseSpeed: Double,       // blocks per tick (e.g., 0.22 = ~4.4 blocks/sec)
    val leakCost: Int,
    val baseBounty: Int,
    val aggroRadius: Double = 5.5,
    val knockbackResistance: Double = 0.0,
    val breaksCannons: Boolean = false,
    val isChargedCreeper: Boolean = false,
    val hoverHeight: Double = 0.0,           // > 0.0 for flying units hovering above track Y
    val rangedCollateralIntervalTicks: Int = 0, // > 0 if mob fires ranged attacks at players/cannons
    val dodgesExplosions: Boolean = false,   // true for mid/late-game TNT blinkers
    val explosionImmune: Boolean = false,    // true for mobs that must be fought in PvP/melee/bow
    val splitInto: MobArchetype? = null,
    val splitCount: Int = 0,
    val isFinalBoss: Boolean = false,
    val introDescription: String? = null
) {
    GRUNT(
        displayName = "Grunt",
        entityType = EntityType.HUSK,
        baseHp = 40.0,
        baseSpeed = 0.165,
        leakCost = 1,
        baseBounty = 5
    ),
    SWARMER(
        displayName = "Swarmer",
        entityType = EntityType.SILVERFISH,
        baseHp = 16.0,
        baseSpeed = 0.225,
        leakCost = 1,
        baseBounty = 3,
        aggroRadius = 20.0,
        introDescription = "Fast, fragile swarms that rush players from afar in tight packs."
    ),
    SPRINTER(
        displayName = "Sprinter",
        entityType = EntityType.STRAY,
        baseHp = 32.0,
        baseSpeed = 0.285,
        leakCost = 2,
        baseBounty = 8,
        introDescription = "High-speed runners that slip past slow cannon volleys."
    ) {
        override fun applyGearAndAppearance(entity: LivingEntity) {
            val helmet = ItemStack(Material.CHAINMAIL_HELMET).apply {
                itemMeta = itemMeta?.apply { isUnbreakable = true }
            }
            entity.equipment?.let { eq ->
                eq.setHelmet(helmet)
                eq.helmetDropChance = 0f
            }
        }
    },
    BRUTE(
        displayName = "Brute",
        entityType = EntityType.RAVAGER,
        baseHp = 240.0,
        baseSpeed = 0.1125,
        leakCost = 5,
        baseBounty = 25,
        knockbackResistance = 0.85,
        introDescription = "Heavily armored tanks that shrug off knockback and hit hard up close."
    ),
    BOOMER(
        displayName = "Boomer",
        entityType = EntityType.CREEPER,
        baseHp = 90.0,
        baseSpeed = 0.1875,
        leakCost = 3,
        baseBounty = 15,
        breaksCannons = true,
        isChargedCreeper = true,
        aggroRadius = 20.0,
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
        baseHp = 100.0,
        baseSpeed = 0.165,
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
        baseHp = 220.0,
        baseSpeed = 0.105,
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
    BREACHER(
        displayName = "Breacher",
        entityType = EntityType.WITHER_SKELETON,
        baseHp = 15.0,
        baseSpeed = 0.195,
        leakCost = 6,
        baseBounty = 30,
        knockbackResistance = 0.5,
        explosionImmune = true,
        introDescription = "Blast-warded dreadknights completely immune to TNT—engage them directly in combat!"
    ) {
        override fun applyGearAndAppearance(entity: LivingEntity) {
            val sword = ItemStack(Material.IRON_SWORD).apply {
                itemMeta = itemMeta?.apply { isUnbreakable = true }
            }
            val chestplate = ItemStack(Material.IRON_CHESTPLATE).apply {
                itemMeta = itemMeta?.apply { isUnbreakable = true }
            }
            entity.equipment?.let { eq ->
                eq.setItemInMainHand(sword)
                eq.itemInMainHandDropChance = 0f
                eq.setChestplate(chestplate)
                eq.chestplateDropChance = 0f
            }
        }

        override fun onExplosionHit(tdMob: TDMob, route: List<Location>, bypassImmunity: Boolean): Boolean {
            if (bypassImmunity) return false
            val loc = tdMob.entity.location.clone().add(0.0, 1.1, 0.0)
            tdMob.entity.world.spawnParticle(Particle.ENCHANTED_HIT, loc, 12, 0.35, 0.5, 0.35, 0.05)
            tdMob.entity.world.playSound(loc, Sound.ITEM_SHIELD_BLOCK, 0.8f, 1.2f)
            return true
        }
    },
    SHIFTER(
        displayName = "Shifter",
        entityType = EntityType.ENDERMAN,
        baseHp = 170.0,
        baseSpeed = 0.2175,
        leakCost = 5,
        baseBounty = 28,
        dodgesExplosions = true,
        introDescription = "Phase-shifting stalkers that blink away from incoming TNT blasts!"
    ) {
        override fun onExplosionHit(tdMob: TDMob, route: List<Location>, bypassImmunity: Boolean): Boolean {
            if (bypassImmunity) return false
            return onExplosionDodge(tdMob, route)
        }

        override fun onExplosionDodge(tdMob: TDMob, route: List<Location>): Boolean {
            if (!dodgesExplosions || tdMob.dodgeCooldownTicks > 0 || route.isEmpty()) return false
            tdMob.dodgeCooldownTicks = 90 // 4.5s cooldown

            val entity = tdMob.entity
            val wpIdx = tdMob.pathState.waypointIndex.coerceIn(0, route.lastIndex)
            val targetWp = route[wpIdx]
            val prevWp = if (wpIdx > 0) route[wpIdx - 1] else targetWp

            val oldLoc = entity.location.clone()
            val segVec = targetWp.toVector().subtract(prevWp.toVector()).setY(0.0)
            val laneDir = if (segVec.lengthSquared() > 1e-4) {
                segVec.normalize()
            } else {
                targetWp.toVector().subtract(oldLoc.toVector()).setY(0.0).let {
                    if (it.lengthSquared() > 1e-4) it.normalize() else return true
                }
            }

            // Blink forward or backward along the current lane segment
            val directionSign = if (Random.nextBoolean()) 1.0 else -1.0
            val blinkDistance = Random.nextDouble(2.0, 4.5) * directionSign
            val candidate = oldLoc.clone().add(laneDir.clone().multiply(blinkDistance))
            candidate.y = targetWp.y

            // Keep within 10 blocks of the current track waypoint/segment
            val maxTrackRadiusSq = 10.0 * 10.0
            val anchor = targetWp.toVector().setY(candidate.y)
            val offsetFromTrack = candidate.toVector().subtract(anchor)
            if (offsetFromTrack.lengthSquared() > maxTrackRadiusSq) {
                candidate.x = anchor.x + offsetFromTrack.normalize().x * 10.0
                candidate.z = anchor.z + offsetFromTrack.normalize().z * 10.0
            }

            entity.world.spawnParticle(Particle.PORTAL, oldLoc.add(0.0, 1.0, 0.0), 25, 0.4, 0.8, 0.4, 0.1)
            entity.world.playSound(oldLoc, Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 1.1f)
            entity.teleport(candidate)
            entity.world.spawnParticle(Particle.PORTAL, candidate.clone().add(0.0, 1.0, 0.0), 25, 0.4, 0.8, 0.4, 0.1)

            if (entity is Enderman) {
                entity.isScreaming = false
            }
            return true
        }
    },
    CARRIER(
        displayName = "Carrier",
        entityType = EntityType.IRON_GOLEM,
        baseHp = 500.0,
        baseSpeed = 0.0975,
        leakCost = 12,
        baseBounty = 50,
        knockbackResistance = 1.0,
        splitInto = SPRINTER,
        splitCount = 4,
        introDescription = "Massive juggernaut that releases 4 Sprinters when destroyed."
    ),
    BOSS_WITCH(
        displayName = "&a&lCoven Matron",
        entityType = EntityType.WITCH,
        baseHp = 1100.0,
        baseSpeed = 0.125,
        leakCost = 999,
        baseBounty = 500,
        aggroRadius = 16.0,
        knockbackResistance = 0.85,
        rangedCollateralIntervalTicks = 65,
        isFinalBoss = true,
        introDescription = "Hex-weaving witch boss that hurls volatile bolts down the lane!"
    ) {
        override fun performRangedAttack(entity: LivingEntity, target: Player) {
            val eyeLoc = entity.eyeLocation
            val direction = target.eyeLocation.toVector().subtract(eyeLoc.toVector()).normalize()
            val fireball = entity.launchProjectile(SmallFireball::class.java, direction.multiply(1.15))
            fireball.setIsIncendiary(false)
        }
    },
    BOSS_EVOKER(
        displayName = "&e&lGrand Warlock",
        entityType = EntityType.EVOKER,
        baseHp = 2200.0,
        baseSpeed = 0.13,
        leakCost = 999,
        baseBounty = 1000,
        aggroRadius = 18.0,
        knockbackResistance = 0.85,
        rangedCollateralIntervalTicks = 50,
        splitInto = SWARMER,
        splitCount = 6,
        isFinalBoss = true,
        introDescription = "Master arcana warlock that hurls magic bolts and unleashes a swarm on death!"
    ) {
        override fun performRangedAttack(entity: LivingEntity, target: Player) {
            val eyeLoc = entity.eyeLocation
            val direction = target.eyeLocation.toVector().subtract(eyeLoc.toVector()).normalize()
            val fireball = entity.launchProjectile(SmallFireball::class.java, direction.multiply(1.25))
            fireball.setIsIncendiary(false)
        }
    },
    BOSS_WARDEN(
        displayName = "&c&lDread Warden",
        entityType = EntityType.WARDEN,
        baseHp = 3800.0,
        baseSpeed = 0.12,
        leakCost = 999,
        baseBounty = 1750,
        aggroRadius = 14.0,
        knockbackResistance = 1.0,
        rangedCollateralIntervalTicks = 75,
        isFinalBoss = true,
        introDescription = "Unstoppable subterranean colossus with crushing melee and sonic blasts!"
    ) {
        override fun performRangedAttack(entity: LivingEntity, target: Player) {
            val eyeLoc = entity.eyeLocation
            val direction = target.eyeLocation.toVector().subtract(eyeLoc.toVector()).normalize()
            entity.world.playSound(eyeLoc, Sound.ENTITY_WARDEN_SONIC_BOOM, 1.5f, 1.0f)
            entity.world.spawnParticle(Particle.SONIC_BOOM, eyeLoc.clone().add(direction.clone().multiply(2.0)), 1)
            val fireball = entity.launchProjectile(Fireball::class.java, direction.multiply(1.35))
            fireball.yield = 1.2f
            fireball.setIsIncendiary(false)
        }
    },
    BOSS_WITHER(
        displayName = "&4&lCataclysm Wither",
        entityType = EntityType.WITHER,
        baseHp = 5500.0,
        baseSpeed = 0.125,
        leakCost = 999,
        baseBounty = 3000,
        aggroRadius = 24.0,
        knockbackResistance = 1.0,
        breaksCannons = true,
        hoverHeight = 4.0,
        rangedCollateralIntervalTicks = 45,
        isFinalBoss = true,
        introDescription = "Apocalyptic three-headed terror that rains explosive skulls onto your defenses!"
    ) {
        override fun performRangedAttack(entity: LivingEntity, target: Player) {
            val eyeLoc = entity.eyeLocation
            val direction = target.eyeLocation.toVector().subtract(eyeLoc.toVector()).normalize()
            val skull = entity.launchProjectile(WitherSkull::class.java, direction.multiply(1.15))
            skull.isCharged = true
            skull.yield = 1.8f
        }
    };

    companion object {
        fun bossesForRound(difficulty: HoldoutDifficulty, round: Int): List<MobArchetype> {
            if (round <= 0) return emptyList()
            val bosses = mutableListOf<MobArchetype>()

            // Easy boss: round 40 on Easy; rounds 40, 60, 80 on higher tiers
            val easyAppears = when (difficulty) {
                HoldoutDifficulty.EASY -> round == 40
                else -> round in listOf(40, 60, 80)
            }
            if (easyAppears) bosses += BOSS_WITCH

            // Normal boss: round 60 on Normal; rounds 60 and 80 on Hard/Extreme
            val normalAppears = when (difficulty) {
                HoldoutDifficulty.EASY -> false
                HoldoutDifficulty.NORMAL -> round == 60
                HoldoutDifficulty.HARD, HoldoutDifficulty.EXTREME -> round in listOf(60, 80)
            }
            if (normalAppears) bosses += BOSS_EVOKER

            // Hard boss: round 80 on Hard and Extreme
            if (round == 80 && (difficulty == HoldoutDifficulty.HARD || difficulty == HoldoutDifficulty.EXTREME)) {
                bosses += BOSS_WARDEN
            }

            // Extreme boss: round 80 on Extreme
            if (round == 80 && difficulty == HoldoutDifficulty.EXTREME) {
                bosses += BOSS_WITHER
            }

            return bosses
        }
    }

    open fun configureBaseStats(entity: LivingEntity) {
        val formattedName = if (isFinalBoss) displayName else "&c$displayName"
        entity.customName(Textial.msg.format(formattedName))
        entity.isCustomNameVisible = true
        entity.removeWhenFarAway = false
        entity.isPersistent = true

        entity.getAttribute(Attribute.MAX_HEALTH)?.baseValue = baseHp
        entity.health = baseHp
        entity.getAttribute(Attribute.KNOCKBACK_RESISTANCE)?.baseValue = knockbackResistance
        entity.getAttribute(Attribute.ATTACK_DAMAGE)?.let { attr ->
            attr.baseValue *= 2.0
        }
        entity.getAttribute(Attribute.FOLLOW_RANGE)?.let { attr ->
            attr.baseValue = attr.baseValue.coerceAtLeast(aggroRadius + 4.0)
        }

        if (hoverHeight > 0.0) {
            entity.setGravity(false)
        }
        applyGearAndAppearance(entity)
    }

    open fun applyGearAndAppearance(entity: LivingEntity) = Unit

    open fun performRangedAttack(entity: LivingEntity, target: Player) = Unit

    /**
     * Handles explosion resistance/reactions (e.g., Breacher blast immunity or Shifter blink).
     * Returns true if the explosion damage should be cancelled.
     */
    open fun onExplosionHit(tdMob: TDMob, route: List<Location>, bypassImmunity: Boolean = false): Boolean =
        if (!bypassImmunity) onExplosionDodge(tdMob, route) else false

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
        val maxHp = entity.getAttribute(Attribute.MAX_HEALTH)?.value ?: archetype.baseHp
        return meleeDamageDealt >= (maxHp * 0.35).coerceAtMost(10.0)
    }
}