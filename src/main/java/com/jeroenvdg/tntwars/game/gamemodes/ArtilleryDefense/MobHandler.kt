package com.jeroenvdg.tntwars.game.gamemodes.ArtilleryDefense

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getOwner
import com.jeroenvdg.tntwars.player.PlayerManager
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.World
import org.bukkit.attribute.Attribute
import org.bukkit.entity.Creeper
import org.bukkit.entity.Fireball
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Mob
import org.bukkit.entity.Player
import org.bukkit.entity.Projectile
import org.bukkit.entity.SmallFireball
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.event.entity.EntityTargetLivingEntityEvent
import org.bukkit.inventory.ItemStack

class TDMob(
    val entity: LivingEntity,
    val archetype: MobArchetype,
    startWaypointIndex: Int = 1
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

class MobHandler(
    private val gamemode: ArtilleryDefense,
    private val gearManager: PlayerGearManager,
    private val routeProvider: () -> List<Location>,
    private val worldProvider: () -> World?,
    private val difficultyProvider: () -> HoldoutDifficulty
) : Listener {
    companion object {
        private const val AGGRO_RADIUS = 5.5
    }

    val activeMobs = ConcurrentHashMap<UUID, TDMob>()
    val activeMobCount: Int
        get() = activeMobs.size

    fun register() {
        Bukkit.getPluginManager().registerEvents(this, TNTWars.instance)
    }

    fun unregister() {
        HandlerList.unregisterAll(this)
        clearAll()
    }

    fun clearAll() {
        activeMobs.values.forEach { if (it.entity.isValid) it.entity.remove() }
        activeMobs.clear()
    }

    fun spawnMob(
        archetype: MobArchetype,
        customLocation: Location? = null,
        startWaypointIndex: Int = 1
    ): TDMob? {
        val world = worldProvider() ?: return null
        val route = routeProvider()
        if (route.isEmpty()) return null

        val spawnLoc = if (customLocation != null) {
            customLocation.clone().apply { this.world = world }
        } else {
            route.first().clone().apply {
                this.world = world
                this.y += archetype.hoverHeight
            }
        }

        spawnLoc.y += 1.0
        val spawned = world.spawnEntity(spawnLoc, archetype.entityType) as? LivingEntity ?: return null
        spawned.customName(Textial.msg.format("&c${archetype.displayName}"))
        spawned.isCustomNameVisible = true
        spawned.removeWhenFarAway = false
        spawned.isPersistent = true

        spawned.getAttribute(Attribute.MAX_HEALTH)?.baseValue = archetype.baseHp
        spawned.health = archetype.baseHp
        spawned.getAttribute(Attribute.KNOCKBACK_RESISTANCE)?.baseValue = archetype.knockbackResistance

        if (archetype.hoverHeight > 0.0) {
            spawned.setGravity(false)
        }

        if (archetype.isChargedCreeper && spawned is Creeper) {
            spawned.isPowered = true
            spawned.maxFuseTicks = 35
        }

        if (archetype == MobArchetype.SPRINTER) {
            val helmet = ItemStack(Material.CHAINMAIL_HELMET).apply {
                itemMeta = itemMeta?.apply { isUnbreakable = true }
            }
            spawned.equipment?.let { eq ->
                eq.helmet = helmet
                eq.helmetDropChance = 0f
            }
        }

        val clampedIndex = startWaypointIndex.coerceIn(0, route.lastIndex)
        val tdMob = TDMob(spawned, archetype, clampedIndex)
        activeMobs[spawned.uniqueId] = tdMob
        return tdMob
    }

    fun tickGame() {
        val route = routeProvider()
        if (route.size < 2) return

        val difficulty = difficultyProvider()
        val iterator = activeMobs.values.iterator()

        while (iterator.hasNext()) {
            val tdMob = iterator.next()
            val entity = tdMob.entity

            if (!entity.isValid || entity.isDead) {
                iterator.remove()
                continue
            }

            if (tdMob.dodgeCooldownTicks > 0) tdMob.dodgeCooldownTicks--

            handleNearbyPlayerAggro(tdMob)
            handleRangedCollateral(tdMob)

            val result = Pathfinding.step(
                entity = entity,
                archetype = tdMob.archetype,
                difficulty = difficulty,
                state = tdMob.pathState,
                waypointProvider = { route }
            )

            if (result == PathStepResult.REACHED_EXIT) {
                iterator.remove()
                entity.remove()
                gamemode.handleMobLeak(tdMob)
                if (gamemode.lives <= 0) break
            }
        }
    }

    private fun handleNearbyPlayerAggro(tdMob: TDMob) {
        val mob = tdMob.entity as? Mob ?: return
        val nearestPlayer = onlineBluePlayers()
            .filter { !it.isDead && it.world == mob.world }
            .minByOrNull { it.location.distanceSquared(mob.location) }

        if (nearestPlayer != null && nearestPlayer.location.distanceSquared(mob.location) <= AGGRO_RADIUS * AGGRO_RADIUS) {
            if (mob.target != nearestPlayer) {
                mob.target = nearestPlayer
            }
        } else {
            if (mob.target != null) {
                mob.target = null
            }
            mob.pathfinder.stopPathfinding()
        }
    }

    private fun handleRangedCollateral(tdMob: TDMob) {
        val interval = tdMob.archetype.rangedCollateralIntervalTicks
        if (interval <= 0) return

        if (--tdMob.rangedAttackCooldownTicks > 0) return
        tdMob.rangedAttackCooldownTicks = interval

        val entity = tdMob.entity
        val targetPlayer = onlineBluePlayers()
            .filter { !it.isDead && it.world == entity.world && it.location.distanceSquared(entity.location) <= 28.0 * 28.0 }
            .minByOrNull { it.location.distanceSquared(entity.location) }
            ?: return

        val eyeLoc = entity.eyeLocation
        val direction = targetPlayer.eyeLocation.toVector().subtract(eyeLoc.toVector()).normalize()

        if (tdMob.archetype == MobArchetype.BOMBARDIER) {
            val fireball = entity.launchProjectile(Fireball::class.java, direction.multiply(0.9))
            fireball.yield = 1.5f
            fireball.setIsIncendiary(false)
        } else {
            val smallFireball = entity.launchProjectile(SmallFireball::class.java, direction.multiply(1.1))
            smallFireball.setIsIncendiary(true)
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onMobDamaged(event: EntityDamageEvent) {
        if (!gamemode.isActive) return
        val tdMob = activeMobs[event.entity.uniqueId] ?: return

        if (event is EntityDamageByEntityEvent) {
            val damager = event.damager
            val isMobDamager = activeMobs.containsKey(damager.uniqueId) ||
                (damager is Projectile &&
                    (damager.shooter as? LivingEntity)?.uniqueId?.let { activeMobs.containsKey(it) } == true)

            if (isMobDamager) {
                event.isCancelled = true
                return
            }
        }

        val isExplosion = event.cause == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION ||
            event.cause == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION

        if (isExplosion && tdMob.archetype.dodgesExplosions && tdMob.dodgeCooldownTicks <= 0) {
            event.isCancelled = true
            tdMob.dodgeCooldownTicks = 90
            blinkShifter(tdMob)
            return
        }

        val isMelee = event is EntityDamageByEntityEvent && event.damager is Player
        tdMob.recordDamage(event.finalDamage, isMelee)
    }

    @EventHandler(priority = EventPriority.NORMAL)
    fun onMobDeath(event: EntityDeathEvent) {
        if (!gamemode.isActive) return
        val tdMob = activeMobs.remove(event.entity.uniqueId) ?: return
        event.drops.clear()
        event.droppedExp = 0

        val killer = event.entity.killer
        if (killer != null && tdMob.qualifiesForMeleeReward()) {
            gearManager.onMeleeKill(killer, qualifiedForReward = true)
        }

        val childType = tdMob.archetype.splitInto
        if (childType != null && tdMob.archetype.splitCount > 0) {
            val route = routeProvider()
            val deathLoc = event.entity.location
            val nearestIdx = Pathfinding.findNearestWaypointIndex(deathLoc, route)

            repeat(tdMob.archetype.splitCount) {
                val offsetLoc = deathLoc.clone().add(
                    Random.nextDouble(-0.75, 0.75),
                    0.1,
                    Random.nextDouble(-0.75, 0.75)
                )
                spawnMob(childType, customLocation = offsetLoc, startWaypointIndex = nearestIdx)
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onExplosion(event: EntityExplodeEvent) {
        if (!gamemode.isActive || event.location.world != worldProvider()) return

        val source = event.entity
        val isMobExplosion = activeMobs.containsKey(source.uniqueId) ||
            (source is Fireball && (source.shooter as? LivingEntity)?.uniqueId?.let { activeMobs.containsKey(it) } == true)

        if (isMobExplosion) {
            event.blockList().removeIf { block -> block.getOwner() == null }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onMobTarget(event: EntityTargetLivingEntityEvent) {
        if (!gamemode.isActive || !activeMobs.containsKey(event.entity.uniqueId)) return
        val target = event.target ?: return

        if (target !is Player) {
            event.isCancelled = true
        }
    }

    private fun blinkShifter(tdMob: TDMob) {
        val entity = tdMob.entity
        val route = routeProvider()
        val targetWp = route.getOrNull(tdMob.pathState.waypointIndex) ?: return

        val oldLoc = entity.location.clone()
        val toNext = targetWp.toVector().subtract(oldLoc.toVector())
        if (toNext.lengthSquared() < 0.01) return

        val blinkOffset = toNext.normalize().multiply(2.5)
        val newLoc = oldLoc.clone().add(blinkOffset)
        newLoc.y = oldLoc.y

        entity.world.spawnParticle(Particle.PORTAL, oldLoc.add(0.0, 1.0, 0.0), 25, 0.4, 0.8, 0.4, 0.1)
        entity.world.playSound(oldLoc, Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 1.1f)
        entity.teleport(newLoc)
        entity.world.spawnParticle(Particle.PORTAL, newLoc.clone().add(0.0, 1.0, 0.0), 25, 0.4, 0.8, 0.4, 0.1)
    }

    private fun onlineBluePlayers(): List<Player> =
        PlayerManager.instance.findUsersInTeam(Team.Blue)
            .mapNotNull { it.bukkitPlayer }
}