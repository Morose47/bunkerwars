package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.RoundSchedule
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getOwner
import com.jeroenvdg.tntwars.player.PlayerManager
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.hypot
import kotlin.math.roundToInt
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.attribute.Attribute
import org.bukkit.block.Block
import org.bukkit.entity.Creeper
import org.bukkit.entity.Entity
import org.bukkit.entity.Fireball
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Mob
import org.bukkit.entity.Player
import org.bukkit.entity.Projectile
import org.bukkit.entity.TNTPrimed
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityChangeBlockEvent
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.event.entity.EntityTargetLivingEntityEvent
import org.bukkit.event.player.PlayerGameModeChangeEvent
import org.bukkit.util.Vector

class MobHandler(
        private val gamemode: Bastion,
        private val gearManager: PlayerGearManager,
        private val routeProvider: () -> List<Location>,
        private val worldProvider: () -> World?,
        private val difficultyProvider: () -> HoldoutDifficulty
) : Listener {
    companion object {
        private const val HOMING_SEARCH_RADIUS = 14.0
        private const val HOMING_SEARCH_RADIUS_SQ = HOMING_SEARCH_RADIUS * HOMING_SEARCH_RADIUS
    }

    val activeMobs = ConcurrentHashMap<UUID, TDMob>()
    val activeMobCount: Int
        get() = activeMobs.size

    private val pendingMobExplosionOwnedBlocks = ConcurrentHashMap<UUID, List<Block>>()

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
        pendingMobExplosionOwnedBlocks.clear()
    }

    fun spawnMob(
            archetype: MobArchetype,
            customLocation: Location? = null,
            startWaypointIndex: Int = 1
    ): TDMob? {
        val world = worldProvider() ?: return null
        val route = routeProvider()
        if (route.isEmpty()) return null

        val spawnLoc =
                if (customLocation != null) {
                    customLocation.clone().apply { this.world = world }
                } else {
                    route.first().clone().apply {
                        this.world = world
                        this.y += archetype.hoverHeight
                    }
                }

        spawnLoc.y += 1.0
        val spawned =
                world.spawnEntity(spawnLoc, archetype.entityType) as? LivingEntity ?: return null
        archetype.configureBaseStats(spawned)

        val currentRound = gamemode.roundManager?.currentRound ?: 1
        val powerMult = RoundSchedule.getPowerMultiplier(archetype, currentRound)
        if (powerMult > 1.0) {
            spawned.getAttribute(Attribute.MAX_HEALTH)?.let { attr ->
                attr.baseValue *= powerMult
                spawned.health = attr.baseValue
            }

            val introRound = RoundSchedule.introRoundByArchetype[archetype] ?: 1
            // Linear damage scaling: +15% per 10 rounds after intro, capped at 2.2x
            val steps = ((currentRound - introRound) / 10).coerceAtLeast(0)
            val dmgMult = (1.0 + steps * 0.15).coerceAtMost(2.2)
            spawned.getAttribute(Attribute.ATTACK_DAMAGE)?.let { attr ->
                attr.baseValue *= dmgMult
            }
        }

        val clampedIndex = startWaypointIndex.coerceIn(0, route.lastIndex)
        val tdMob = TDMob(spawned.uniqueId, spawned, archetype, clampedIndex)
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

            val aggroTarget = findNearbyPlayer(tdMob)
            updateMobTarget(entity, aggroTarget)
            handleRangedCollateral(tdMob)

            val result =
                    if (aggroTarget != null && tdMob.archetype.hoverHeight <= 0.0) {
                        stepTowardPlayer(entity, aggroTarget, tdMob.archetype, difficulty)
                    } else {
                        Pathfinding.step(
                                entity = entity,
                                archetype = tdMob.archetype,
                                difficulty = difficulty,
                                state = tdMob.pathState,
                                waypointProvider = { route }
                        )
                    }

            if (result == PathStepResult.REACHED_EXIT) {
                iterator.remove()
                entity.remove()
                gamemode.handleMobLeak(tdMob)
                if (gamemode.lives <= 0) break
            }
        }

        applyHomingPullToPrimedTnt()
    }

    private fun applyHomingPullToPrimedTnt() {
        val world = worldProvider() ?: return
        val accuracy = gamemode.upgradeManager.getHomingMissileAccuracy()
        if (accuracy <= 0.0 || activeMobs.isEmpty()) return

        val aliveMobEntities =
                activeMobs.values.map { it.entity }.filter {
                    it.isValid && !it.isDead && it.world == world
                }
        if (aliveMobEntities.isEmpty()) return

        val steerFactor = accuracy * 0.35

        for (tnt in world.getEntitiesByClass(TNTPrimed::class.java)) {
            if (!tnt.isValid || tnt.isDead) continue

            val tntLoc = tnt.location
            val target =
                    aliveMobEntities.minByOrNull { it.location.distanceSquared(tntLoc) }?.takeIf {
                        it.location.distanceSquared(tntLoc) <= HOMING_SEARCH_RADIUS_SQ
                    }
                            ?: continue

            val currentVel = tnt.velocity
            val speed = currentVel.length()
            if (speed < 0.05) continue

            val desiredDir =
                    target.location
                            .clone()
                            .add(0.0, 0.8, 0.0)
                            .subtract(tntLoc)
                            .toVector()
                            .normalize()

            val newDir =
                    currentVel
                            .clone()
                            .normalize()
                            .multiply(1.0 - steerFactor)
                            .add(desiredDir.multiply(steerFactor))
                            .normalize()

            tnt.velocity = newDir.multiply(speed)
        }
    }

    private fun findNearbyPlayer(tdMob: TDMob): Player? {
        val entity = tdMob.entity
        val maxRadiusSq = tdMob.archetype.aggroRadius * tdMob.archetype.aggroRadius
        return onlineBluePlayers()
                .filter { !it.isDead && it.world == entity.world }
                .minByOrNull { it.location.distanceSquared(entity.location) }
                ?.takeIf { it.location.distanceSquared(entity.location) <= maxRadiusSq }
    }

    private fun updateMobTarget(entity: LivingEntity, target: Player?) {
        val mob = entity as? Mob ?: return
        if (target != null) {
            if (mob.target != target) {
                mob.target = target
            }
        } else {
            if (mob.target != null) {
                mob.target = null
            }
            mob.pathfinder.stopPathfinding()
        }
    }

    private fun stepTowardPlayer(
            entity: LivingEntity,
            target: Player,
            archetype: MobArchetype,
            difficulty: HoldoutDifficulty
    ): PathStepResult {
        val current = entity.location
        val targetLoc = target.location
        val horizDist = hypot(targetLoc.x - current.x, targetLoc.z - current.z)

        if (horizDist > 1.15) {
            val stepSpeed = (archetype.baseSpeed * difficulty.speedMultiplier).coerceAtLeast(0.05)
            val moveSpeed = stepSpeed.coerceAtMost(horizDist)
            val horizDir =
                    Vector(targetLoc.x - current.x, 0.0, targetLoc.z - current.z)
                            .normalize()
                            .multiply(moveSpeed)
            val currentVel = entity.velocity
            val nextY = if (currentVel.y < -0.5) currentVel.y else currentVel.y.coerceAtMost(0.0)
            entity.velocity = Vector(horizDir.x, nextY, horizDir.z)

            val lookDir = Vector(targetLoc.x - current.x, 0.0, targetLoc.z - current.z)
            if (lookDir.lengthSquared() > 1e-4) {
                val lookLoc = current.clone().setDirection(lookDir)
                entity.setRotation(lookLoc.yaw, lookLoc.pitch)
            }
        }

        return PathStepResult.MOVING
    }

    private fun handleRangedCollateral(tdMob: TDMob) {
        val interval = tdMob.archetype.rangedCollateralIntervalTicks
        if (interval <= 0) return

        if (--tdMob.rangedAttackCooldownTicks > 0) return
        tdMob.rangedAttackCooldownTicks = interval

        val targetPlayer =
                onlineBluePlayers()
                        .filter {
                            !it.isDead &&
                                    it.world == tdMob.entity.world &&
                                    it.location.distanceSquared(tdMob.entity.location) <=
                                            28.0 * 28.0
                        }
                        .minByOrNull { it.location.distanceSquared(tdMob.entity.location) }
                        ?: return

        tdMob.archetype.performRangedAttack(tdMob.entity, targetPlayer)
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onMobDamaged(event: EntityDamageEvent) {
        if (!gamemode.isActive) return
        val tdMob = activeMobs[event.entity.uniqueId] ?: return

        if (event is EntityDamageByEntityEvent) {
            val damager = event.damager
            val isMobDamager =
                    activeMobs.containsKey(damager.uniqueId) ||
                            (damager is Projectile &&
                                    (damager.shooter as? LivingEntity)?.uniqueId?.let {
                                        activeMobs.containsKey(it)
                                    } == true)

            if (isMobDamager) {
                event.isCancelled = true
                return
            }
        }

        val isExplosion =
                event.cause == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION ||
                        event.cause == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION

        if (isExplosion) {
            val bypassImmunity = gamemode.upgradeManager.hasConcussionTnt()
            if (tdMob.archetype.onExplosionHit(tdMob, routeProvider(), bypassImmunity)) {
                event.isCancelled = true
                return
            }
        }

        val isMelee = event is EntityDamageByEntityEvent && event.damager is Player
        tdMob.recordDamage(event.finalDamage, isMelee)
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onEntityChangeBlock(event: EntityChangeBlockEvent) {
        if (!gamemode.isActive || event.entity.world != worldProvider()) return
        val tdMob = activeMobs[event.entity.uniqueId] ?: return

        if (tdMob.archetype != MobArchetype.SHIFTER) {
            event.isCancelled = true
            return
        }

        if (event.block.getOwner() == null) {
            event.isCancelled = true
        }
    }

    @EventHandler(priority = EventPriority.NORMAL)
    fun onMobDeath(event: EntityDeathEvent) {
        if (!gamemode.isActive) return
        val tdMob = activeMobs.remove(event.entity.uniqueId) ?: return
        event.drops.clear()
        event.droppedExp = 0

        val bounty =
                (tdMob.archetype.baseBounty * difficultyProvider().bountyMultiplier)
                        .roundToInt()
                        .coerceAtLeast(1)
        gamemode.upgradeManager.addGold(bounty)

        val killer = event.entity.killer
        if (killer != null && tdMob.qualifiesForMeleeReward()) {
            gearManager.onMeleeKill(killer, qualifiedForReward = true)
        }

        tdMob.archetype.onDeathSplit(event.entity.location, routeProvider()) {
                childType,
                loc,
                startIdx ->
            spawnMob(childType, customLocation = loc, startWaypointIndex = startIdx)
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    fun onExplosionCaptureOwned(event: EntityExplodeEvent) {
        if (!gamemode.isActive || event.location.world != worldProvider()) return
        if (!isMobExplosionEntity(event.entity)) return

        val ownedBlocks = event.blockList().filter { it.getOwner() != null }
        if (ownedBlocks.isNotEmpty()) {
            pendingMobExplosionOwnedBlocks[event.entity.uniqueId] = ownedBlocks
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    fun onExplosion(event: EntityExplodeEvent) {
        if (!gamemode.isActive || event.location.world != worldProvider()) return

        val ownedSnapshot = pendingMobExplosionOwnedBlocks.remove(event.entity.uniqueId)
        if (!isMobExplosionEntity(event.entity) && ownedSnapshot == null) return

        // Strip all unowned terrain/map blocks; keep only player-owned blocks
        event.blockList().removeIf { block -> block.getOwner() == null }

        if (ownedSnapshot != null) {
            for (block in ownedSnapshot) {
                if (block.getOwner() != null && block !in event.blockList()) {
                    event.blockList().add(block)
                }
            }
        }

        if (event.blockList().isNotEmpty()) {
            event.isCancelled = false
        }
    }

    private fun isMobExplosionEntity(source: Entity): Boolean {
        if (activeMobs.containsKey(source.uniqueId)) return true
        if (source is Creeper) return true
        if (source is Fireball) {
            val shooterId = (source.shooter as? LivingEntity)?.uniqueId
            if (shooterId != null && activeMobs.containsKey(shooterId)) return true
        }
        return false
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onMobTarget(event: EntityTargetLivingEntityEvent) {
        if (!gamemode.isActive || !activeMobs.containsKey(event.entity.uniqueId)) return
        val target = event.target ?: return

        if (target !is Player ||
                        target.gameMode == GameMode.SPECTATOR ||
                        target.gameMode == GameMode.CREATIVE
        ) {
            event.isCancelled = true
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onPlayerGameModeChange(event: PlayerGameModeChangeEvent) {
        if (!gamemode.isActive) return
        if (event.newGameMode != org.bukkit.GameMode.SPECTATOR) return

        val player = event.player
        for (tdMob in activeMobs.values) {
            val mob = tdMob.entity as? Mob ?: continue
            if (mob.target == player) {
                mob.target = null
                mob.pathfinder.stopPathfinding()
            }
        }
    }

    private fun onlineBluePlayers(): List<Player> =
            PlayerManager.instance
                    .findUsersInTeam(Team.Blue)
                    .mapNotNull { it.bukkitPlayer }
                    .filter {
                        !it.isDead &&
                                it.gameMode != GameMode.SPECTATOR &&
                                it.gameMode != GameMode.CREATIVE
                    }
}
