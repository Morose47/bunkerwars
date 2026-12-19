package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getOwner
import com.jeroenvdg.tntwars.player.PlayerManager
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.hypot
import kotlin.math.roundToInt
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.attribute.Attribute
import org.bukkit.block.Block
import org.bukkit.entity.Creeper
import org.bukkit.entity.Entity
import org.bukkit.entity.EntityType
import org.bukkit.entity.Fireball
import org.bukkit.entity.IronGolem
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Mob
import org.bukkit.entity.Phantom
import org.bukkit.entity.Player
import org.bukkit.entity.Projectile
import org.bukkit.entity.TNTPrimed
import org.bukkit.entity.Enderman
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockExplodeEvent
import org.bukkit.event.entity.EntityChangeBlockEvent
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.event.entity.EntityTargetLivingEntityEvent
import org.bukkit.event.entity.EntityTeleportEvent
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
        private const val MAX_ENTITY_HEALTH = 1024.0
        private const val HOMING_SEARCH_RADIUS = 14.0
        private const val HOMING_SEARCH_RADIUS_SQ = HOMING_SEARCH_RADIUS * HOMING_SEARCH_RADIUS
        private const val GOLEM_TARGET_RADIUS_SQ = 24.0 * 24.0
        private const val SHIFTER_MAX_TRACK_CORRIDOR = 5.0
        private const val SHIFTER_MAX_TRACK_CORRIDOR_SQ =
                SHIFTER_MAX_TRACK_CORRIDOR * SHIFTER_MAX_TRACK_CORRIDOR
    }

    val activeMobs = ConcurrentHashMap<UUID, TDMob>()
    val activeMobCount: Int
        get() = activeMobs.size

    private val defenderGolems = ConcurrentHashMap<UUID, Int>()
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

        defenderGolems.keys.forEach { id ->
            Bukkit.getEntity(id)?.let { if (it.isValid) it.remove() }
        }
        defenderGolems.clear()

        pendingMobExplosionOwnedBlocks.clear()
    }

    fun hasActiveGolemBatch(batch: Int): Boolean {
        if (batch <= 0) return false
        pruneDeadGolems()
        return defenderGolems.any { (id, b) ->
            b == batch && Bukkit.getEntity(id)?.let { ent -> ent.isValid && !ent.isDead } == true
        }
    }

    fun spawnGolemBatchAtPlayers(players: List<Player>, batch: Int): Int {
        val world = worldProvider() ?: return 0
        val clampedBatch = batch.coerceAtLeast(1)
        val hp = UpgradePrices.ironGolemHealth(clampedBatch).coerceAtMost(MAX_ENTITY_HEALTH)
        val dmg = UpgradePrices.ironGolemDamage(clampedBatch)

        var spawnedCount = 0
        for (player in players) {
            if (!player.isOnline || player.isDead) continue
            if (player.gameMode == GameMode.SPECTATOR || player.gameMode == GameMode.CREATIVE)
                    continue
            if (player.world != world) continue

            val spawnLoc = player.location.clone().apply { y += 0.1 }
            val golem = world.spawnEntity(spawnLoc, EntityType.IRON_GOLEM) as? IronGolem ?: continue
            golem.customName(Textial.msg.format("&b&lBastion Golem &7(Batch $clampedBatch)"))
            golem.isCustomNameVisible = true
            golem.removeWhenFarAway = false
            golem.isPersistent = true
            golem.isPlayerCreated = true

            golem.getAttribute(Attribute.MAX_HEALTH)?.let { attr ->
                attr.baseValue = hp
                golem.health = hp.coerceAtMost(attr.value)
            }
                    ?: run { golem.health = hp.coerceAtMost(MAX_ENTITY_HEALTH) }

            golem.getAttribute(Attribute.ATTACK_DAMAGE)?.let { attr -> attr.baseValue = dmg }

            defenderGolems[golem.uniqueId] = clampedBatch
            spawnedCount++
        }

        return spawnedCount
    }

    private fun pruneDeadGolems() {
        val iter = defenderGolems.entries.iterator()
        while (iter.hasNext()) {
            val (id, _) = iter.next()
            val ent = Bukkit.getEntity(id)
            if (ent == null || !ent.isValid || ent.isDead) {
                iter.remove()
            }
        }
    }

    private fun applyBossVisualScale(entity: LivingEntity, archetype: MobArchetype) {
        if (!archetype.isFinalBoss) return
        if (archetype == MobArchetype.BOSS_PHANTOM && entity is Phantom) {
            entity.size = 6
        }
        val targetScale =
                when (archetype) {
                    MobArchetype.BOSS_PHANTOM -> 4.5
                    MobArchetype.BOSS_VINDICATOR -> 2.4
                    MobArchetype.BOSS_EVOKER -> 2.3
                    MobArchetype.BOSS_WITCH -> 2.2
                    else -> 2.2
                }
        runCatching {
            val scaleAttr = Attribute.valueOf("GENERIC_SCALE")
            entity.getAttribute(scaleAttr)?.baseValue = targetScale
        }
                .onFailure {
                    runCatching {
                        val scaleAttr = Attribute.valueOf("SCALE")
                        entity.getAttribute(scaleAttr)?.baseValue = targetScale
                    }
                }
    }

    private fun updateMobNameplate(tdMob: TDMob, overrideCurrentHp: Double? = null) {
        val entity = tdMob.entity
        if (!entity.isValid || entity.isDead) return

        val maxHp =
                (entity.getAttribute(Attribute.MAX_HEALTH)?.value ?: entity.maxHealth)
                        .coerceAtLeast(1.0)
        val currentHp = (overrideCurrentHp ?: entity.health).coerceIn(0.0, maxHp)

        val currentDisplay = kotlin.math.ceil(currentHp).toInt()
        val maxDisplay = kotlin.math.ceil(maxHp).toInt()

        val hpColor =
                when {
                    currentHp / maxHp > 0.5 -> "&a"
                    currentHp / maxHp > 0.25 -> "&e"
                    else -> "&c"
                }

        entity.customName(
                Textial.msg.format(
                        "&c${tdMob.archetype.displayName} &7[$hpColor$currentDisplay&7/&f$maxDisplay&c❤&7]"
                )
        )
        entity.isCustomNameVisible = true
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
        applyBossVisualScale(spawned, archetype)

        val currentRound = gamemode.roundManager?.currentRound ?: 1
        val powerMult = RoundSchedule.getPowerMultiplier(archetype, currentRound)
        if (powerMult > 1.0) {
            spawned.getAttribute(Attribute.MAX_HEALTH)?.let { attr ->
                val scaledHp = (attr.baseValue * powerMult).coerceAtMost(MAX_ENTITY_HEALTH)
                attr.baseValue = scaledHp
                spawned.health = scaledHp.coerceAtMost(attr.value)
            }
            spawned.getAttribute(Attribute.ATTACK_DAMAGE)?.let { attr ->
                attr.baseValue *= powerMult
            }
        }

        val clampedIndex = startWaypointIndex.coerceIn(0, route.lastIndex)
        val tdMob = TDMob(spawned.uniqueId, spawned, archetype, clampedIndex)
        activeMobs[spawned.uniqueId] = tdMob
        updateMobNameplate(tdMob)
        return tdMob
    }

    fun tickGame() {
        val route = routeProvider()
        if (route.size < 2) return

        val difficulty = difficultyProvider()
        updateIronGolems(worldProvider())
        val iterator = activeMobs.values.iterator()

        while (iterator.hasNext()) {
            val tdMob = iterator.next()
            val entity = tdMob.entity

            if (!entity.isValid || entity.isDead) {
                iterator.remove()
                continue
            }

            if (tdMob.dodgeCooldownTicks > 0) tdMob.dodgeCooldownTicks--

            if (tdMob.archetype == MobArchetype.SHIFTER) {
                clampShifterToTrackCorridor(tdMob, route)
            }

            val aggroTarget =
                    if (tdMob.archetype == MobArchetype.SHIFTER) null else findNearbyPlayer(tdMob)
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

            if (tdMob.archetype == MobArchetype.SHIFTER) {
                clampShifterToTrackCorridor(tdMob, route)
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

    private fun clampShifterToTrackCorridor(tdMob: TDMob, route: List<Location>) {
        if (route.size < 2) return
        val entity = tdMob.entity
        val loc = entity.location
        val p = loc.toVector().setY(0.0)

        var bestClosestHoriz = route.first().toVector().setY(0.0)
        var bestDistSq = Double.MAX_VALUE
        var bestSegEndIdx = 1

        for (i in 0 until route.lastIndex) {
            val a = route[i].toVector().setY(0.0)
            val b = route[i + 1].toVector().setY(0.0)
            val ab = b.clone().subtract(a)
            val lenSq = ab.lengthSquared()
            val t =
                    if (lenSq > 1e-6) {
                        p.clone().subtract(a).dot(ab).div(lenSq).coerceIn(0.0, 1.0)
                    } else {
                        0.0
                    }
            val closestHoriz = a.clone().add(ab.clone().multiply(t))
            val distSq = p.distanceSquared(closestHoriz)
            if (distSq < bestDistSq) {
                bestDistSq = distSq
                bestClosestHoriz = closestHoriz
                bestSegEndIdx = i + 1
            }
        }

        if (bestDistSq > SHIFTER_MAX_TRACK_CORRIDOR_SQ) {
            val offset = p.clone().subtract(bestClosestHoriz)
            val clampedHoriz =
                    if (offset.lengthSquared() > 1e-6) {
                        bestClosestHoriz
                                .clone()
                                .add(offset.normalize().multiply(SHIFTER_MAX_TRACK_CORRIDOR))
                    } else {
                        bestClosestHoriz
                    }
            val clampedLoc =
                    Location(loc.world, clampedHoriz.x, loc.y, clampedHoriz.z, loc.yaw, loc.pitch)
            entity.teleport(clampedLoc)
        }

        if (tdMob.pathState.waypointIndex < bestSegEndIdx) {
            tdMob.pathState.waypointIndex = bestSegEndIdx.coerceIn(0, route.lastIndex)
        }
    }

    private fun updateIronGolems(world: World?) {
        if (world == null) return
        pruneDeadGolems()
        if (activeMobs.isEmpty()) return

        val aliveMobs =
                activeMobs.values.map { it.entity }.filter {
                    it.isValid && !it.isDead && it.world == world
                }
        if (aliveMobs.isEmpty()) return

        for (golem in world.getEntitiesByClass(IronGolem::class.java)) {
            if (!golem.isValid || golem.isDead) continue
            val currentTarget = golem.target
            val targetValid =
                    currentTarget != null &&
                            currentTarget.isValid &&
                            !currentTarget.isDead &&
                            activeMobs.containsKey(currentTarget.uniqueId)
            if (targetValid) continue

            val nextTarget =
                    aliveMobs.minByOrNull { it.location.distanceSquared(golem.location) }?.takeIf {
                        it.location.distanceSquared(golem.location) <= GOLEM_TARGET_RADIUS_SQ
                    }
            if (nextTarget != null) {
                golem.target = nextTarget
            }
        }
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

        val isExplosion =
                event.cause == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION ||
                        event.cause == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION

        if (event is EntityDamageByEntityEvent) {
            val damager = event.damager
            val isMobDamager =
                    activeMobs.containsKey(damager.uniqueId) ||
                            damager is Creeper ||
                            damager is Fireball ||
                            (damager is Projectile &&
                                    (damager.shooter as? LivingEntity)?.uniqueId?.let {
                                        activeMobs.containsKey(it)
                                    } == true)

            if (isMobDamager) {
                event.isCancelled = true
                return
            }
        }

        if (isExplosion) {
            val isMobSource =
                    when (event) {
                        is EntityDamageByEntityEvent -> isMobExplosionEntity(event.damager)
                        else -> true
                    }
            if (isMobSource) {
                event.isCancelled = true
                return
            }

            val bypassImmunity = gamemode.upgradeManager.hasConcussionTnt()
            if (tdMob.archetype.onExplosionHit(tdMob, routeProvider(), bypassImmunity)) {
                event.isCancelled = true
                return
            }
        }

        val isMelee = event is EntityDamageByEntityEvent && event.damager is Player
        tdMob.recordDamage(event.finalDamage, isMelee)
        val predictedHp = (tdMob.entity.health - event.finalDamage).coerceAtLeast(0.0)
        updateMobNameplate(tdMob, predictedHp)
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

    private fun isAllowedMobExplosionTarget(block: Block): Boolean {
        return block.type == Material.DISPENSER || block.type == Material.TNT
    }

    private fun isMobExplosionEntity(source: Entity): Boolean {
        if (source is Creeper || source is Fireball) return true
        if (activeMobs.containsKey(source.uniqueId)) return true
        if (source is Projectile) {
            val shooterId = (source.shooter as? LivingEntity)?.uniqueId
            if (shooterId != null && activeMobs.containsKey(shooterId)) return true
        }
        return false
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    fun onExplosionCaptureOwned(event: EntityExplodeEvent) {
        val sampleTypes = event.blockList().take(6).map { it.type.name }

        if (!gamemode.isActive || event.location.world != worldProvider()) return
        if (!isMobExplosionEntity(event.entity)) return

        val allowedBlocks = event.blockList().filter(::isAllowedMobExplosionTarget)
        if (allowedBlocks.isNotEmpty()) {
            pendingMobExplosionOwnedBlocks[event.entity.uniqueId] = allowedBlocks
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    fun onExplosion(event: EntityExplodeEvent) {
        if (!gamemode.isActive || event.location.world != worldProvider()) return

        val ownedSnapshot = pendingMobExplosionOwnedBlocks.remove(event.entity.uniqueId)
        if (!isMobExplosionEntity(event.entity)) return

        event.blockList().removeIf { block -> !isAllowedMobExplosionTarget(block) }

        if (ownedSnapshot != null) {
            for (block in ownedSnapshot) {
                if (isAllowedMobExplosionTarget(block) && block !in event.blockList()) {
                    event.blockList().add(block)
                }
            }
        }

        event.isCancelled = event.blockList().isEmpty()
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    fun onBastionBlockExplode(event: BlockExplodeEvent) {
        if (!gamemode.isActive || event.block.world != worldProvider()) return
        event.blockList().clear()
        event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onMobTarget(event: EntityTargetLivingEntityEvent) {
        if (!gamemode.isActive) return
        val target = event.target ?: return

        if (event.entity is IronGolem) {
            if (!activeMobs.containsKey(target.uniqueId)) {
                event.isCancelled = true
            }
            return
        }

        if (!activeMobs.containsKey(event.entity.uniqueId)) return

        if (target !is Player ||
                        target.gameMode == GameMode.SPECTATOR ||
                        target.gameMode == GameMode.CREATIVE
        ) {
            event.isCancelled = true
        }
    }

    @EventHandler(ignoreCancelled = true)
    fun onEndermanTeleport(event: EntityTeleportEvent) {
        val entity = event.entity
        if (entity !is Enderman) return

        val tdMob = activeMobs[entity.uniqueId] ?: return
        if (tdMob.archetype != MobArchetype.SHIFTER) return

        if (!tdMob.allowControlledTeleport) {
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
