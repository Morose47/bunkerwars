package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import com.jeroenvdg.minigame_utilities.Textial
import java.util.UUID
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.attribute.Attribute
import org.bukkit.entity.Creeper
import org.bukkit.entity.Enderman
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

enum class MobArchetype(
        val displayName: String,
        val entityType: EntityType,
        val baseHp: Double,
        val baseSpeed: Double, // blocks per tick (e.g., 0.22 = ~4.4 blocks/sec)
        val leakCost: Int,
        val baseBounty: Int,
        val aggroRadius: Double = 5.5,
        val knockbackResistance: Double = 0.0,
        val armorClassResistance: Int = 0, // 0 = none; 1 = ~20% DR, 2 = ~40% DR (D&D high AC feel)
        val regenAmplifier: Int = -1, // >= 0 applies Regeneration effect to simulate recovery/healing
        val breaksCannons: Boolean = false,
        val isChargedCreeper: Boolean = false,
        val hoverHeight: Double = 0.0, // > 0.0 for flying units hovering above track Y
        val rangedCollateralIntervalTicks: Int = 0, // > 0 if mob fires ranged attacks at players/cannons
        val dodgesExplosions: Boolean = false, // true for mid/late-game TNT blinkers
        val explosionImmune: Boolean = false, // true for mobs that must be fought in PvP/melee/bow
        val splitInto: MobArchetype? = null,
        val splitCount: Int = 0,
        val isFinalBoss: Boolean = false,
        val introDescription: String? = null
) {
    GRUNT(
            displayName = "Grunt",
            entityType = EntityType.HUSK,
            baseHp = 36.0,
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
            aggroRadius = 15.0,
            introDescription = "Fast, fragile swarms that rush players from afar in tight packs."
    ),
    SPRINTER(
            displayName = "Sprinter",
            entityType = EntityType.STRAY,
            baseHp = 28.0,
            baseSpeed = 0.285,
            leakCost = 2,
            baseBounty = 8,
            introDescription = "High-speed runners that slip past slow cannon volleys."
    ) {
        override fun applyGearAndAppearance(entity: LivingEntity) {
            val helmet =
                    ItemStack(Material.CHAINMAIL_HELMET).apply {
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
            baseHp = 170.0,
            baseSpeed = 0.1125,
            leakCost = 5,
            baseBounty = 25,
            knockbackResistance = 0.85,
            introDescription =
                    "Heavily armored tanks that shrug off knockback and hit hard up close."
    ),
    BOOMER(
            displayName = "Boomer",
            entityType = EntityType.CREEPER,
            baseHp = 58.0,
            baseSpeed = 0.1875,
            leakCost = 3,
            baseBounty = 18,
            aggroRadius = 20.0,
            knockbackResistance = 0.25,
            breaksCannons = true,
            isChargedCreeper = true,
            introDescription =
                    "Charged creepers that rush your cannons and detonate without wrecking terrain!"
    ) {
        override fun applyGearAndAppearance(entity: LivingEntity) {
            if (entity is Creeper) {
                entity.isPowered = true
                entity.maxFuseTicks = 28
            }
        }
    },
    SCORCHER(
            displayName = "Scorcher",
            entityType = EntityType.BLAZE,
            baseHp = 115.0,
            baseSpeed = 0.165,
            leakCost = 4,
            baseBounty = 22,
            hoverHeight = 3.5,
            rangedCollateralIntervalTicks = 55, // fires every 2.75s
            introDescription =
                    "Hovering blazes that rain fireballs onto nearby players and platforms!"
    ) {
        override fun performRangedAttack(entity: LivingEntity, target: Player) {
            val eyeLoc = entity.eyeLocation
            val direction = target.eyeLocation.toVector().subtract(eyeLoc.toVector()).normalize()
            val smallFireball =
                    entity.launchProjectile(SmallFireball::class.java, direction.multiply(1.25))
            smallFireball.setIsIncendiary(false)
        }
    },
    BOMBARDIER(
            displayName = "Bombardier",
            entityType = EntityType.GHAST,
            baseHp = 145.0,
            baseSpeed = 0.105,
            leakCost = 8,
            baseBounty = 45,
            knockbackResistance = 0.75,
            breaksCannons = true,
            hoverHeight = 6.0,
            rangedCollateralIntervalTicks = 80, // fires every 4s
            introDescription =
                    "High-altitude ghasts that bombard player targets without griefing terrain!"
    ) {
        override fun performRangedAttack(entity: LivingEntity, target: Player) {
            val eyeLoc = entity.eyeLocation
            val direction = target.eyeLocation.toVector().subtract(eyeLoc.toVector()).normalize()
            val fireball = entity.launchProjectile(Fireball::class.java, direction.multiply(1.05))
            fireball.yield = 1.8f
            fireball.setIsIncendiary(false)
        }
    },
    BREACHER(
            displayName = "Breacher",
            entityType = EntityType.WITHER_SKELETON,
            baseHp = 12.0,
            baseSpeed = 0.195,
            leakCost = 6,
            baseBounty = 30,
            knockbackResistance = 0.5,
            explosionImmune = true,
            introDescription =
                    "Blast-warded dreadknights completely immune to TNT—engage them directly in combat!"
    ) {
        override fun applyGearAndAppearance(entity: LivingEntity) {
            val sword =
                    ItemStack(Material.IRON_SWORD).apply {
                        itemMeta = itemMeta?.apply { isUnbreakable = true }
                    }
            val chestplate =
                    ItemStack(Material.IRON_CHESTPLATE).apply {
                        itemMeta = itemMeta?.apply { isUnbreakable = true }
                    }
            entity.equipment?.let { eq ->
                eq.setItemInMainHand(sword)
                eq.itemInMainHandDropChance = 0f
                eq.setChestplate(chestplate)
                eq.chestplateDropChance = 0f
            }
        }

        override fun onExplosionHit(
                tdMob: TDMob,
                route: List<Location>,
                bypassImmunity: Boolean
        ): Boolean {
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
            baseHp = 46.0,
            baseSpeed = 0.2175,
            leakCost = 5,
            baseBounty = 28,
            dodgesExplosions = true,
            introDescription = "Phase-shifting stalkers that blink away from incoming TNT blasts!"
    ) {
        override fun onExplosionHit(
                tdMob: TDMob,
                route: List<Location>,
                bypassImmunity: Boolean
        ): Boolean {
            if (bypassImmunity) return false
            return onExplosionDodge(tdMob, route)
        }

        override fun onExplosionDodge(tdMob: TDMob, route: List<Location>): Boolean {
            if (!dodgesExplosions || tdMob.dodgeCooldownTicks > 0 || route.size < 2) return false
            tdMob.dodgeCooldownTicks = 60 // 3.0s cooldown

            val entity = tdMob.entity
            val world = entity.world
            val oldLoc = entity.location.clone()

            val wpIdx = tdMob.pathState.waypointIndex.coerceIn(1, route.lastIndex)
            val a = route[wpIdx - 1]
            val b = route[wpIdx]

            val abx = b.x - a.x
            val abz = b.z - a.z
            val segLen = kotlin.math.sqrt(abx * abx + abz * abz)
            if (segLen < 1e-4) return false

            val dirX = abx / segLen
            val dirZ = abz / segLen
            val perpX = -dirZ
            val perpZ = dirX

            val currentT =
                    (((oldLoc.x - a.x) * abx + (oldLoc.z - a.z) * abz) / (segLen * segLen))
                            .coerceIn(0.0, 1.0)
            val currentDistAlong = currentT * segLen
            val currentLateral =
                    (oldLoc.x - (a.x + abx * currentT)) * perpX +
                            (oldLoc.z - (a.z + abz * currentT)) * perpZ

            val maxBlink = 5.0
            val maxLaneHalfWidth = 2.5
            val radius = kotlin.math.sqrt(Random.nextDouble()) * maxBlink
            val angle = Random.nextDouble(0.0, 2.0 * kotlin.math.PI)

            var alongDelta = cos(angle) * radius
            val lateralDelta = sin(angle) * radius

            if (alongDelta < 0.0 && Random.nextDouble() < 0.65) {
                alongDelta = -alongDelta
            }

            val newDistAlong =
                    (currentDistAlong + alongDelta).coerceIn(0.0, (segLen - 0.5).coerceAtLeast(0.0))
            val newLateral =
                    (currentLateral + lateralDelta).coerceIn(-maxLaneHalfWidth, maxLaneHalfWidth)
            val newT = (newDistAlong / segLen).coerceIn(0.0, 1.0)

            val targetX = a.x + abx * newT + perpX * newLateral
            val targetZ = a.z + abz * newT + perpZ * newLateral
            val targetY = a.y + (b.y - a.y) * newT

            val candidate = Location(world, targetX, targetY, targetZ, oldLoc.yaw, oldLoc.pitch)

            world.spawnParticle(
                    Particle.PORTAL,
                    oldLoc.clone().add(0.0, 1.0, 0.0),
                    25,
                    0.4,
                    0.8,
                    0.4,
                    0.1
            )
            world.playSound(oldLoc, Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 1.1f)

            tdMob.allowControlledTeleport = true
            try {
                entity.teleport(candidate)
            } finally {
                tdMob.allowControlledTeleport = false
            }

            world.spawnParticle(
                    Particle.PORTAL,
                    candidate.clone().add(0.0, 1.0, 0.0),
                    25,
                    0.4,
                    0.8,
                    0.4,
                    0.1
            )
            if (entity is Enderman) {
                entity.isScreaming = false
            }
            return true
        }
    },
    CARRIER(
            displayName = "Carrier",
            entityType = EntityType.CAVE_SPIDER,
            baseHp = 110.0,
            baseSpeed = 0.0975,
            leakCost = 12,
            baseBounty = 50,
            knockbackResistance = 1.0,
            splitInto = SPRINTER,
            splitCount = 4,
            introDescription = "Giant brood spider that releases 4 Sprinters when destroyed."
    ) {
        override fun applyGearAndAppearance(entity: LivingEntity) {
            applyScaleAttribute(entity, 2.0)
        }
    },
    BOSS_WITCH(
            displayName = "&a&lCoven Matron",
            entityType = EntityType.WITCH,
            baseHp = 360.0,
            baseSpeed = 0.125,
            leakCost = 999,
            baseBounty = 500,
            aggroRadius = 16.0,
            knockbackResistance = 0.85,
            armorClassResistance = 1,
            regenAmplifier = 0,
            rangedCollateralIntervalTicks = 55,
            isFinalBoss = true,
            introDescription =
                    "Hex-weaving witch boss that unleashes 20 Swarmers once when cornered in melee!"
    ) {
        override fun performRangedAttack(entity: LivingEntity, target: Player) {
            val eyeLoc = entity.eyeLocation
            val direction = target.eyeLocation.toVector().subtract(eyeLoc.toVector()).normalize()
            val fireball =
                    entity.launchProjectile(SmallFireball::class.java, direction.multiply(1.2))
            fireball.setIsIncendiary(false)

            if (target.location.distanceSquared(entity.location) <= 14.0 * 14.0) {
                target.addPotionEffect(
                        PotionEffect(PotionEffectType.POISON, 90, 1, false, true, true)
                )
                target.addPotionEffect(
                        PotionEffect(PotionEffectType.SLOWNESS, 60, 1, false, true, true)
                )
            }
            entity.world.spawnParticle(Particle.WITCH, eyeLoc, 14, 0.35, 0.35, 0.35, 0.05)
        }

        override fun onMeleeRetaliation(
                tdMob: TDMob,
                attacker: Player,
                damageMultiplier: Double,
                route: List<Location>,
                spawnChild: (MobArchetype, Location, Int) -> TDMob?
        ): Boolean {
            val boss = tdMob.entity
            val loc = boss.location.clone().add(0.0, 0.4, 0.0)
            val nearestIdx = Pathfinding.findNearestWaypointIndex(loc, route)

            val push =
                    attacker.location
                            .toVector()
                            .subtract(boss.location.toVector())
                            .setY(0.46)
                            .normalize()
                            .multiply(1.1)
            attacker.velocity = push
            attacker.damage((6.5 * damageMultiplier).coerceAtLeast(3.5), boss)
            attacker.addPotionEffect(
                    PotionEffect(PotionEffectType.POISON, 100, 1, false, true, true)
            )
            attacker.addPotionEffect(
                    PotionEffect(PotionEffectType.WITHER, 50, 0, false, true, true)
            )

            if (!tdMob.hasSummonedSwarmBurst) {
                tdMob.hasSummonedSwarmBurst = true
                repeat(20) {
                    val offset =
                            loc.clone()
                                    .add(
                                            Random.nextDouble(-2.5, 2.5),
                                            0.1,
                                            Random.nextDouble(-2.5, 2.5)
                                    )
                    val child = spawnChild(SWARMER, offset, nearestIdx)
                    child?.isSummoned = true
                }
                boss.world.playSound(loc, Sound.ENTITY_WITCH_CELEBRATE, 1.4f, 0.7f)
            } else {
                boss.world.playSound(loc, Sound.ENTITY_WITCH_HURT, 1.1f, 0.9f)
            }

            boss.world.spawnParticle(Particle.WITCH, loc, 28, 0.8, 0.6, 0.8, 0.1)
            return true
        }
    },
    BOSS_EVOKER(
            displayName = "&e&lGrand Warlock",
            entityType = EntityType.EVOKER,
            baseHp = 640.0,
            baseSpeed = 0.135,
            leakCost = 999,
            baseBounty = 1000,
            aggroRadius = 18.0,
            knockbackResistance = 0.85,
            armorClassResistance = 1,
            regenAmplifier = 1,
            rangedCollateralIntervalTicks = 34,
            splitInto = SWARMER,
            splitCount = 10,
            isFinalBoss = true,
            introDescription =
                    "Master arcana warlock with aggressive ground fangs, infecting vex swarms, and bolts!"
    ) {
        override fun performRangedAttack(entity: LivingEntity, target: Player) {
            val world = entity.world
            val eyeLoc = entity.eyeLocation
            val toTarget = target.location.toVector().subtract(entity.location.toVector()).setY(0.0)
            val distSq = entity.location.distanceSquared(target.location)

            // Ranged bolt + frequent ground-fang volley so players cannot stand still
            val dir = target.eyeLocation.toVector().subtract(eyeLoc.toVector()).normalize()
            val bolt = entity.launchProjectile(SmallFireball::class.java, dir.multiply(1.35))
            bolt.setIsIncendiary(false)

            if (distSq <= 16.0 * 16.0 && toTarget.lengthSquared() > 1e-4) {
                val step = toTarget.normalize()
                val baseGround = target.location.clone()
                for (i in -2..3) {
                    val fangLoc = baseGround.clone().add(step.x * i * 1.1, 0.0, step.z * i * 1.1)
                    world.spawnEntity(fangLoc, EntityType.EVOKER_FANGS)?.let { fang ->
                        if (fang is EvokerFangs) fang.owner = entity
                    }
                }
                if (distSq <= 5.5 * 5.5) {
                    val knock = step.multiply(1.15).setY(0.45)
                    target.velocity = knock
                    target.damage(5.0, entity)
                    target.addPotionEffect(
                            PotionEffect(PotionEffectType.SLOWNESS, 50, 1, false, true, true)
                    )
                }
                world.playSound(entity.location, Sound.ENTITY_EVOKER_CAST_SPELL, 1.3f, 0.9f)
            }
        }

        override fun onMeleeRetaliation(
                tdMob: TDMob,
                attacker: Player,
                damageMultiplier: Double,
                route: List<Location>,
                spawnChild: (MobArchetype, Location, Int) -> TDMob?
        ): Boolean {
            val boss = tdMob.entity
            val world = boss.world
            val loc = boss.location.clone().add(0.0, 0.6, 0.0)

            val push =
                    attacker.location
                            .toVector()
                            .subtract(boss.location.toVector())
                            .setY(0.52)
                            .normalize()
                            .multiply(1.25)
            attacker.velocity = push
            attacker.damage((7.5 * damageMultiplier).coerceAtLeast(4.0), boss)
            attacker.addPotionEffect(
                    PotionEffect(PotionEffectType.WITHER, 80, 1, false, true, true)
            )
            attacker.addPotionEffect(
                    PotionEffect(PotionEffectType.SLOWNESS, 60, 1, false, true, true)
            )

            // Spawn ground fangs around the melee attacker
            for (i in 0 until 6) {
                val angle = (i / 6.0) * Math.PI * 2.0
                val fangLoc = attacker.location.clone().add(cos(angle) * 1.4, 0.0, sin(angle) * 1.4)
                (world.spawnEntity(fangLoc, EntityType.EVOKER_FANGS) as? EvokerFangs)?.owner = boss
            }

            // Swarming vexes that rush and infect the attacker instead of drifting passively
            val vexCount = if (!tdMob.hasSummonedSwarmBurst) 6 else 3
            tdMob.hasSummonedSwarmBurst = true
            repeat(vexCount) {
                val spawnLoc =
                        loc.clone()
                                .add(
                                        Random.nextDouble(-1.8, 1.8),
                                        0.3,
                                        Random.nextDouble(-1.8, 1.8)
                                )
                val vex = world.spawnEntity(spawnLoc, EntityType.VEX) as? Vex ?: return@repeat
                vex.isCharging = true
                vex.target = attacker
                vex.addPotionEffect(PotionEffect(PotionEffectType.SPEED, 200, 1, false, false, false))
                vex.addPotionEffect(
                        PotionEffect(PotionEffectType.STRENGTH, 200, 1, false, false, false)
                )
                attacker.addPotionEffect(
                        PotionEffect(PotionEffectType.POISON, 90, 1, false, true, true)
                )
            }

            world.playSound(loc, Sound.ENTITY_EVOKER_PREPARE_SUMMON, 1.4f, 0.85f)
            world.spawnParticle(Particle.SOUL_FIRE_FLAME, loc, 26, 0.8, 0.6, 0.8, 0.08)
            return true
        }
    },
    BOSS_VINDICATOR(
            displayName = "&c&lDread Executioner",
            entityType = EntityType.VINDICATOR,
            baseHp = 1040.0,
            baseSpeed = 0.135,
            leakCost = 999,
            baseBounty = 1750,
            aggroRadius = 16.0,
            knockbackResistance = 0.95,
            armorClassResistance = 2,
            regenAmplifier = 1,
            rangedCollateralIntervalTicks = 48,
            isFinalBoss = true,
            introDescription =
                    "Heavy executioner boss with high AC, steady regeneration, and fierce strikes!"
    ) {
        override fun applyGearAndAppearance(entity: LivingEntity) {
            val axe =
                    ItemStack(Material.NETHERITE_AXE).apply {
                        itemMeta = itemMeta?.apply { isUnbreakable = true }
                    }
            entity.equipment?.let { eq ->
                eq.setItemInMainHand(axe)
                eq.itemInMainHandDropChance = 0f
            }
        }

        override fun performRangedAttack(entity: LivingEntity, target: Player) {
            val eyeLoc = entity.eyeLocation
            val direction = target.eyeLocation.toVector().subtract(eyeLoc.toVector()).normalize()
            entity.world.playSound(eyeLoc, Sound.ENTITY_VINDICATOR_CELEBRATE, 1.3f, 0.85f)
            val fireball = entity.launchProjectile(Fireball::class.java, direction.multiply(1.35))
            fireball.yield = 1.6f
            fireball.setIsIncendiary(false)
        }

        override fun onMeleeRetaliation(
                tdMob: TDMob,
                attacker: Player,
                damageMultiplier: Double,
                route: List<Location>,
                spawnChild: (MobArchetype, Location, Int) -> TDMob?
        ): Boolean {
            val boss = tdMob.entity
            val push =
                    attacker.location
                            .toVector()
                            .subtract(boss.location.toVector())
                            .setY(0.55)
                            .normalize()
                            .multiply(1.35)
            attacker.velocity = push
            attacker.damage((9.5 * damageMultiplier).coerceAtLeast(5.0), boss)
            attacker.addPotionEffect(
                    PotionEffect(PotionEffectType.WITHER, 90, 1, false, true, true)
            )
            boss.world.playSound(boss.location, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1.4f, 0.75f)
            boss.world.spawnParticle(Particle.SWEEP_ATTACK, boss.location.add(0.0, 1.0, 0.0), 6, 0.7, 0.4, 0.7, 0.0)
            return true
        }
    },
    BOSS_PHANTOM(
            displayName = "&4&lAstral Dreadwing",
            entityType = EntityType.PHANTOM,
            baseHp = 1024.0,
            baseSpeed = 0.145,
            leakCost = 999,
            baseBounty = 3000,
            aggroRadius = 24.0,
            knockbackResistance = 0.9,
            armorClassResistance = 2,
            regenAmplifier = 1,
            hoverHeight = 4.5,
            rangedCollateralIntervalTicks = 36,
            isFinalBoss = true,
            introDescription =
                    "Colossal dreadwing with high AC and regeneration that looms overhead and rains bolts!"
    ) {
        override fun applyGearAndAppearance(entity: LivingEntity) {
            if (entity is Phantom) {
                entity.size = 6
            }
            applyScaleAttribute(entity, 4.5)
        }

        override fun performRangedAttack(entity: LivingEntity, target: Player) {
            val eyeLoc = entity.eyeLocation
            val direction = target.eyeLocation.toVector().subtract(eyeLoc.toVector()).normalize()
            entity.world.playSound(eyeLoc, Sound.ENTITY_PHANTOM_SWOOP, 1.5f, 0.8f)
            val fireball =
                    entity.launchProjectile(SmallFireball::class.java, direction.multiply(1.45))
            fireball.setIsIncendiary(false)
            if (target.location.distanceSquared(entity.location) <= 18.0 * 18.0) {
                target.addPotionEffect(
                        PotionEffect(PotionEffectType.WITHER, 70, 1, false, true, true)
                )
            }
        }

        override fun onMeleeRetaliation(
                tdMob: TDMob,
                attacker: Player,
                damageMultiplier: Double,
                route: List<Location>,
                spawnChild: (MobArchetype, Location, Int) -> TDMob?
        ): Boolean {
            val boss = tdMob.entity
            val push =
                    attacker.location
                            .toVector()
                            .subtract(boss.location.toVector())
                            .setY(0.55)
                            .normalize()
                            .multiply(1.3)
            attacker.velocity = push
            attacker.damage((10.0 * damageMultiplier).coerceAtLeast(5.5), boss)
            attacker.addPotionEffect(
                    PotionEffect(PotionEffectType.BLINDNESS, 50, 0, false, true, true)
            )
            attacker.addPotionEffect(
                    PotionEffect(PotionEffectType.WITHER, 100, 1, false, true, true)
            )
            return true
        }
    };

    companion object {
        private fun applyScaleAttribute(entity: LivingEntity, scale: Double) {
            val attr =
                    runCatching { Attribute.valueOf("GENERIC_SCALE") }
                            .recoverCatching { Attribute.valueOf("SCALE") }
                            .getOrNull()
            attr?.let { entity.getAttribute(it)?.baseValue = scale }
        }

        fun bossesForRound(difficulty: HoldoutDifficulty, round: Int): List<MobArchetype> {
            if (round <= 0) return emptyList()
            val bosses = mutableListOf<MobArchetype>()

            val witchAppears =
                    when (difficulty) {
                        HoldoutDifficulty.EASY, HoldoutDifficulty.NORMAL, HoldoutDifficulty.HARD -> round == 20
                        HoldoutDifficulty.EXTREME -> round in listOf(20, 35, 45)
                    }
            if (witchAppears) bosses += BOSS_WITCH

            val evokerAppears =
                    when (difficulty) {
                        HoldoutDifficulty.EASY -> false
                        HoldoutDifficulty.NORMAL, HoldoutDifficulty.HARD -> round == 30
                        HoldoutDifficulty.EXTREME -> round in listOf(30, 42)
                    }
            if (evokerAppears) bosses += BOSS_EVOKER

            val vindicatorAppears =
                    when (difficulty) {
                        HoldoutDifficulty.HARD -> round == 40
                        HoldoutDifficulty.EXTREME -> round in listOf(40, 48)
                        else -> false
                    }
            if (vindicatorAppears) bosses += BOSS_VINDICATOR

            if (round == 50 && difficulty == HoldoutDifficulty.EXTREME) {
                bosses += BOSS_PHANTOM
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

        val maxHpAttr = entity.getAttribute(Attribute.MAX_HEALTH)
        val clampedHp = baseHp.coerceAtMost(1024.0)
        maxHpAttr?.baseValue = clampedHp
        entity.health = clampedHp.coerceAtMost(maxHpAttr?.value ?: clampedHp)

        entity.getAttribute(Attribute.KNOCKBACK_RESISTANCE)?.baseValue = knockbackResistance
        val attackMult = if (isFinalBoss) 2.75 else 2.0
        entity.getAttribute(Attribute.ATTACK_DAMAGE)?.let { attr -> attr.baseValue *= attackMult }
        entity.getAttribute(Attribute.FOLLOW_RANGE)?.let { attr ->
            attr.baseValue = attr.baseValue.coerceAtLeast(aggroRadius + 4.0)
        }

        if (armorClassResistance > 0) {
            entity.addPotionEffect(
                    PotionEffect(
                            PotionEffectType.RESISTANCE,
                            PotionEffect.INFINITE_DURATION,
                            (armorClassResistance - 1).coerceAtLeast(0),
                            false,
                            false,
                            false
                    )
            )
        }
        if (regenAmplifier >= 0) {
            entity.addPotionEffect(
                    PotionEffect(
                            PotionEffectType.REGENERATION,
                            PotionEffect.INFINITE_DURATION,
                            regenAmplifier,
                            false,
                            false,
                            false
                    )
            )
        }

        if (hoverHeight > 0.0) {
            entity.setGravity(false)
        }
        applyGearAndAppearance(entity)
    }

    open fun applyGearAndAppearance(entity: LivingEntity) = Unit

    open fun performRangedAttack(entity: LivingEntity, target: Player) = Unit

    open fun onMeleeRetaliation(
            tdMob: TDMob,
            attacker: Player,
            damageMultiplier: Double,
            route: List<Location>,
            spawnChild: (MobArchetype, Location, Int) -> TDMob?
    ): Boolean = false

    /**
     * Handles explosion resistance/reactions (e.g., Breacher blast immunity or Shifter blink).
     * Returns true if the explosion damage should be cancelled.
     */
    open fun onExplosionHit(
            tdMob: TDMob,
            route: List<Location>,
            bypassImmunity: Boolean = false
    ): Boolean = if (!bypassImmunity) onExplosionDodge(tdMob, route) else false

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
            val offsetLoc =
                    deathLocation
                            .clone()
                            .add(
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
    var allowControlledTeleport: Boolean = false
    var hasSummonedSwarmBurst: Boolean = false
    var isSummoned: Boolean = false
    var bossBlastShieldCharges: Int = if (archetype.isFinalBoss) 3 else 0
    var bossShieldBreakWindowTicks: Int = 0
    var lastShieldHintMs: Long = 0L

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