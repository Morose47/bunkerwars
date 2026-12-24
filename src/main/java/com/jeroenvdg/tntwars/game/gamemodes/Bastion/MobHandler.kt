package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getOwner
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.roundToInt
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.attribute.Attribute
import org.bukkit.entity.Arrow
import org.bukkit.entity.IronGolem
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Mob
import org.bukkit.entity.Player
import org.bukkit.entity.TNTPrimed
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityChangeBlockEvent
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.EntityDamageEvent.DamageCause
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
        private val difficultyProvider: () -> HoldoutDifficulty,
        private val routeSetProvider: (() -> RouteSet?)? = null,
        private val laneSelectionMode: LaneSelectionMode = LaneSelectionMode.ROUND_ROBIN
) : Listener {
    companion object {
        private const val MAX_HP = 100240.0
        private const val GOLEM_R_SQ = 24.0 * 24.0
        private const val MELEE_KNOCKBACK_GRACE_TICKS = 8L
        private const val BOSS_KNOCKBACK_GRACE_TICKS = 2L
    }

    val activeMobs = ConcurrentHashMap<UUID, TDMob>()
    val activeMobCount: Int
        get() = activeMobs.size

    private val knockbackGraceUntilTick = ConcurrentHashMap<UUID, Long>()
    private val bossHandler = BossHandler()
    private var tickCounter = 0L

    private val golems = GolemDefenderController(worldProvider, MAX_HP, GOLEM_R_SQ)
    private val explosionHandler =
            ExplosionHandler({ gamemode.isActive }, worldProvider, activeMobs::containsKey)
    private val specialMobs =
            SpecialMobHandler(
                    worldProvider = worldProvider,
                    activeMobs = activeMobs,
                    explosionHandler = explosionHandler
            )

    fun register() {
        Bukkit.getPluginManager().registerEvents(this, TNTWars.instance)
        explosionHandler.register()
        golems.register()
    }

    fun unregister() {
        HandlerList.unregisterAll(this)
        explosionHandler.unregister()
        golems.unregister()
        clearAll()
    }

    fun clearAll() {
        activeMobs.values.forEach {
            bossHandler.onBossRemove(it.id)
            if (it.entity.isValid) it.entity.remove()
        }
        activeMobs.clear()
        knockbackGraceUntilTick.clear()
        golems.clearAll()
        specialMobs.reset()
        tickCounter = 0L
    }

    fun registerMobExplosionSource(id: UUID) = explosionHandler.registerMobExplosionSource(id)
    fun hasActiveGolemBatch(batch: Int) = golems.hasActiveBatch(batch)
    fun spawnGolemBatchAtPlayers(players: List<Player>, batch: Int) =
            golems.spawnBatchAtPlayers(players, batch)

    private fun resolveRouteSet(): RouteSet? {
        val provided = routeSetProvider?.invoke()
        if (provided != null && provided.lanes.any { it.waypoints.isNotEmpty() }) {
            return provided
        }
        val fallback = routeProvider()
        return if (fallback.isNotEmpty()) RouteSet.single(fallback) else null
    }

    private fun laneFor(tdMob: TDMob, routeSet: RouteSet?): RouteLane? {
        val set = routeSet ?: return null
        return set.lane(tdMob.pathState.laneId) ?: set.primaryLane
    }

    fun spawnMob(
            archetype: MobArchetype,
            customLocation: Location? = null,
            startWaypointIndex: Int = 1,
            laneId: String? = null
    ): TDMob? {
        val world = worldProvider() ?: return null
        val routeSet = resolveRouteSet() ?: return null

        val lane =
                routeSet.selectLane(
                        archetype = archetype,
                        mode = laneSelectionMode,
                        origin = customLocation,
                        explicitLaneId = laneId
                )
                        ?: return null
        val route = lane.waypoints
        if (route.isEmpty()) return null

        val wp =
                if (customLocation != null) {
                    Pathfinding.findNearestWaypointIndex(customLocation, route)
                            .coerceAtLeast(startWaypointIndex.coerceIn(0, route.lastIndex))
                } else {
                    startWaypointIndex.coerceIn(0, route.lastIndex)
                }

        val spawnOrigin =
                customLocation
                        ?: (lane.spawn ?: route.first()).clone().apply {
                            y += archetype.hoverHeight
                        }
        val base =
                spawnOrigin.clone().apply {
                    this.world = world
                    y += 1.0
                }
        val loc = specialMobs.resolveSpawnLocation(archetype, base, route, wp, customLocation)

        val entity = world.spawnEntity(loc, archetype.entityType) as? LivingEntity ?: return null
        archetype.configureBaseStats(entity)

        val difficulty = difficultyProvider()
        val round = gamemode.roundManager?.currentRound ?: 1
        val mods = RoundSchedule.modifiersForRound(difficulty, round, difficulty.maxWaves)
        val power =
                RoundSchedule.getPowerMultiplier(archetype, round, difficulty.maxWaves, difficulty)
        val damagePower =
                RoundSchedule.getDamageMultiplier(archetype, round, difficulty.maxWaves, difficulty)

        if (!archetype.isFinalBoss) {
            // modifiersForRound already applies freeplayHealthMultiplier; strip it from power to
            // avoid squaring it.
            val freeplayMult = RoundSchedule.freeplayHealthMultiplier(round, difficulty.maxWaves)
            val campaignPower =
                    if (round > difficulty.maxWaves && freeplayMult > 0.0) {
                        power / freeplayMult
                    } else {
                        power
                    }
            val totalHealthMult = campaignPower * mods.healthMult

            if (totalHealthMult > 1.0) {
                entity.getAttribute(Attribute.MAX_HEALTH)?.let { attr ->
                    val hp = (attr.baseValue * totalHealthMult).coerceAtMost(MAX_HP)
                    attr.baseValue = hp
                    entity.health = hp.coerceAtMost(attr.value)
                }
            }
        }
        if (damagePower * mods.damageMult > 1.0) {
            entity.getAttribute(Attribute.ATTACK_DAMAGE)?.let {
                it.baseValue *= damagePower * mods.damageMult
            }
        }
        entity.getAttribute(Attribute.MOVEMENT_SPEED)?.let { it.baseValue *= mods.speedMult }
        if (mods.bonusArmor > 0.0) addAttr("ARMOR", entity, mods.bonusArmor)
        if (mods.knockbackResist > 0.0) {
            val kbDelta =
                    if (archetype.isFinalBoss) mods.knockbackResist else mods.knockbackResist * 0.25
            addAttr("KNOCKBACK_RESISTANCE", entity, kbDelta)
        }

        val tdMob = TDMob(entity.uniqueId, entity, archetype, wp)
        tdMob.pathState.laneId = lane.id
        activeMobs[entity.uniqueId] = tdMob
        if (archetype.isFinalBoss) {
            val blueCount = getDefenders().size
            bossHandler.onBossSpawn(tdMob, blueCount, round, difficulty)
        }
        updateNameplate(tdMob)
        return tdMob
    }

    fun tickGame() {
        tickCounter++
        val routeSet = resolveRouteSet() ?: return
        val fallbackRoute = routeProvider()
        if (routeSet.lanes.none { it.waypoints.size >= 2 } && fallbackRoute.size < 2) return

        val world = worldProvider()
        val difficulty = difficultyProvider()
        val round = gamemode.roundManager?.currentRound ?: 1
        val mods = RoundSchedule.modifiersForRound(difficulty, round, difficulty.maxWaves)
        golems.tick(activeMobs.keys)

        val activeTnt =
                world?.getEntitiesByClass(TNTPrimed::class.java)
                        ?.filter { it.isValid && !it.isDead }
                        .orEmpty()
        val players = getDefenders().filter { it.world == world }

        val iter = activeMobs.values.iterator()
        while (iter.hasNext()) {
            val tdMob = iter.next()
            val entity = tdMob.entity
            if (!entity.isValid || entity.isDead) {
                cleanupMob(entity.uniqueId)
                iter.remove()
                continue
            }

            val mobLane = laneFor(tdMob, routeSet)
            val mobRoute = mobLane?.waypoints?.takeIf { it.isNotEmpty() } ?: fallbackRoute
            if (mobRoute.size < 2) continue

            specialMobs.tickMob(tdMob, mobRoute, activeTnt)

            val overrideMove =
                    if (bossHandler.isBoss(tdMob)) {
                        val handled =
                                bossHandler.tickBoss(tdMob, mobRoute, players) { t, l, i ->
                                    spawnMob(t, l, i, laneId = tdMob.pathState.laneId)
                                }
                        updateNameplate(tdMob)
                        handled
                    } else false

            val target = if (tdMob.archetype == MobArchetype.SHIFTER) null else findTarget(tdMob)
            (entity as? Mob)?.let { mob ->
                if (mob.target != target) mob.target = target
                if (target == null) mob.pathfinder.stopPathfinding()
            }
            if (!bossHandler.isBoss(tdMob)) handleRanged(tdMob)

            val inKnockbackGrace = tickCounter < (knockbackGraceUntilTick[entity.uniqueId] ?: 0L)
            if (!overrideMove && !inKnockbackGrace) {
                val step =
                        if (target != null && tdMob.archetype.hoverHeight <= 0.0) {
                            stepToward(entity, target, tdMob.archetype, difficulty, mods.speedMult)
                        } else {
                            Pathfinding.step(
                                    entity = entity,
                                    archetype = tdMob.archetype,
                                    difficulty = difficulty,
                                    state = tdMob.pathState,
                                    routes = routeSet,
                                    selectionMode = laneSelectionMode
                            )
                        }
                specialMobs.postStep(tdMob, mobRoute)
                if (step == PathStepResult.REACHED_EXIT) {
                    cleanupMob(entity.uniqueId)
                    iter.remove()
                    entity.remove()
                    gamemode.handleMobLeak(tdMob)
                    if (gamemode.lives <= 0) break
                }
            }
        }

        val homingTargets =
                activeMobs.values
                        .filter { it.archetype != MobArchetype.BREACHER }
                        .map { it.entity }
        explosionHandler.applyHomingPull(
                accuracy = gamemode.upgradeManager.getHomingMissileAccuracy(),
                targets = homingTargets
        )
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onProjectileExplode(event: EntityExplodeEvent) {
        if (gamemode.isActive) bossHandler.onProjectileExplode(event)
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onMobDamaged(event: EntityDamageEvent) {
        if (!gamemode.isActive) return
        val isExplosion =
                event.cause == DamageCause.BLOCK_EXPLOSION ||
                        event.cause == DamageCause.ENTITY_EXPLOSION

        if (event.entity is IronGolem && golems.isDefender(event.entity.uniqueId)) {
            if (isExplosion) {
                event.isCancelled = true
                golems.absorbExplosion(event.entity as IronGolem)
            }
            return
        }

        val tdMob = activeMobs[event.entity.uniqueId] ?: return
        var isMeleePlayerHit = false

        if (event is EntityDamageByEntityEvent) {
            if (specialMobs.isMobExplosion(event.damager)) {
                event.isCancelled = true
                return
            }
            if (event.entity is Player && bossHandler.isMatronSwarmer(event.damager.uniqueId)) {
                bossHandler.onSwarmerHitPlayer(event.damager.uniqueId, event.entity as Player)
            }

            val attacker = event.damager as? Player
            val arrow = event.damager as? Arrow
            val shooter = arrow?.shooter as? Player

            if (attacker != null) {
                isMeleePlayerHit = true
                val isBoss = bossHandler.isBoss(tdMob)
                val grace = if (isBoss) BOSS_KNOCKBACK_GRACE_TICKS else MELEE_KNOCKBACK_GRACE_TICKS
                knockbackGraceUntilTick[tdMob.entity.uniqueId] = tickCounter + grace

                if (isBoss) {
                    val diff = difficultyProvider()
                    val round = gamemode.roundManager?.currentRound ?: 1
                    val mods = RoundSchedule.modifiersForRound(diff, round, diff.maxWaves)
                    val mobRoute = laneFor(tdMob, resolveRouteSet())?.waypoints ?: routeProvider()
                    event.damage =
                            bossHandler.onPlayerMeleeHit(
                                    tdMob = tdMob,
                                    attacker = attacker,
                                    mods = mods,
                                    currentDamage = event.damage,
                                    route = mobRoute
                            ) { t, l, i -> spawnMob(t, l, i, laneId = tdMob.pathState.laneId) }
                }
            } else if (shooter != null && bossHandler.isBoss(tdMob)) {
                bossHandler.onArrowHit(tdMob, arrow.isCritical, arrow.velocity.lengthSquared())
            }
        }

        if (isExplosion) {
            if (tdMob.archetype == MobArchetype.BREACHER ||
                            (event is EntityDamageByEntityEvent &&
                                    specialMobs.isMobExplosion(event.damager)) ||
                            event !is EntityDamageByEntityEvent
            ) {
                event.isCancelled = true
                return
            }

            if (bossHandler.isBoss(tdMob)) {
                val tntMult = bossHandler.evaluateTntDamage(tdMob, event.damager as? TNTPrimed)
                if (tntMult == null) {
                    event.isCancelled = true
                    return
                }
                event.damage *= tntMult
            }

            val mobRoute = laneFor(tdMob, resolveRouteSet())?.waypoints ?: routeProvider()
            val concussion = gamemode.upgradeManager.getConcussionTntTier()
            if (tdMob.archetype.onExplosionHit(tdMob, mobRoute, concussion > 0)) {
                event.isCancelled = true
                return
            }
            if (!tdMob.archetype.explosionImmune && !bossHandler.isBoss(tdMob)) {
                val diff = difficultyProvider()
                val round = gamemode.roundManager?.currentRound ?: 1
                val intro = RoundSchedule.introRoundFor(tdMob.archetype, diff) ?: 1
                val mult =
                        if (diff == HoldoutDifficulty.EASY) 1.0
                        else
                                explosionHandler.effectiveBlastMultiplier(
                                        tdMob.archetype,
                                        round,
                                        intro,
                                        concussion
                                )
                if (mult <= 0.0) {
                    event.isCancelled = true
                    return
                }
                event.damage *= mult
            }
        }

        tdMob.recordDamage(event.finalDamage, isMeleePlayerHit)
        updateNameplate(tdMob, (tdMob.entity.health - event.finalDamage).coerceAtLeast(0.0))
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onEntityChangeBlock(event: EntityChangeBlockEvent) {
        if (!gamemode.isActive || event.entity.world != worldProvider()) return
        val tdMob = activeMobs[event.entity.uniqueId] ?: return
        if (specialMobs.shouldCancelBlockChange(tdMob, event.block.getOwner() != null)) {
            event.isCancelled = true
        }
    }

    private fun isAlive(player: Player): Boolean =
            !player.isDead &&
                    player.gameMode != GameMode.SPECTATOR &&
                    player.gameMode != GameMode.CREATIVE

    @EventHandler(priority = EventPriority.NORMAL)
    fun onMobDeath(event: EntityDeathEvent) {
        if (!gamemode.isActive) return
        golems.remove(event.entity.uniqueId)
        bossHandler.onSwarmerDeath(event.entity.uniqueId)
        cleanupMob(event.entity.uniqueId)
        val tdMob = activeMobs.remove(event.entity.uniqueId) ?: return
        event.drops.clear()
        event.droppedExp = 0

        if (!tdMob.isSummoned) {
            val bounty =
                    (tdMob.archetype.baseBounty * difficultyProvider().bountyMultiplier)
                            .roundToInt()
                            .coerceAtLeast(1)
            val reason =
                    if (tdMob.archetype.isFinalBoss) "${tdMob.archetype.displayName} bounty"
                    else null
            gamemode.upgradeManager.addGold(bounty, reason)
        }
        event.entity.killer?.takeIf { tdMob.qualifiesForMeleeReward() }?.let {
            gearManager.onMeleeKill(it, true)
        }
        val mobRoute = laneFor(tdMob, resolveRouteSet())?.waypoints ?: routeProvider()
        tdMob.archetype.onDeathSplit(event.entity.location, mobRoute) { t, l, i ->
            spawnMob(t, l, i, laneId = tdMob.pathState.laneId)
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onMobTarget(event: EntityTargetLivingEntityEvent) {
        if (!gamemode.isActive) return
        val target = event.target ?: return
        if (event.entity is IronGolem) {
            if (!activeMobs.containsKey(target.uniqueId)) event.isCancelled = true
            return
        }
        if (!activeMobs.containsKey(event.entity.uniqueId)) return
        val valid =
                (target is Player && isAlive(target)) ||
                        (target is IronGolem && golems.isDefender(target.uniqueId))
        if (!valid) event.isCancelled = true
    }

    @EventHandler(ignoreCancelled = true)
    fun onEndermanTeleport(event: EntityTeleportEvent) {
        val tdMob = activeMobs[event.entity.uniqueId] ?: return
        specialMobs.handleEndermanTeleport(event, tdMob)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onPlayerGameModeChange(event: PlayerGameModeChangeEvent) {
        if (!gamemode.isActive || event.newGameMode != GameMode.SPECTATOR) return
        activeMobs.values.forEach { td ->
            val mob = td.entity as? Mob ?: return@forEach
            if (mob.target == event.player) {
                mob.target = null
                mob.pathfinder.stopPathfinding()
            }
        }
    }

    private fun cleanupMob(id: UUID) {
        knockbackGraceUntilTick.remove(id)
        bossHandler.onBossRemove(id)
    }

    private fun addAttr(name: String, entity: LivingEntity, delta: Double) {
        val attr =
                when (name) {
                    "ARMOR" -> Attribute.ARMOR
                    "KNOCKBACK_RESISTANCE" -> Attribute.KNOCKBACK_RESISTANCE
                    else -> null
                }
                        ?: return
        entity.getAttribute(attr)?.let { it.baseValue = (it.baseValue + delta).coerceAtMost(1.0) }
    }

    private fun updateNameplate(tdMob: TDMob, overrideHp: Double? = null) {
        val entity = tdMob.entity
        if (!entity.isValid || entity.isDead) return
        val maxHp =
                (entity.getAttribute(Attribute.MAX_HEALTH)?.value ?: entity.maxHealth)
                        .coerceAtLeast(1.0)
        val hp = (overrideHp ?: entity.health).coerceIn(0.0, maxHp)
        val color =
                when {
                    hp / maxHp > 0.5 -> "&a"
                    hp / maxHp > 0.25 -> "&e"
                    else -> "&c"
                }
        val ward = if (bossHandler.isBoss(tdMob)) bossHandler.wardTag(entity.uniqueId) else ""
        entity.customName(
                Textial.msg.format(
                        "&c${tdMob.archetype.displayName} &7[$color${ceil(hp).toInt()}&7/&f${ceil(maxHp).toInt()}&c❤&7]$ward"
                )
        )
        entity.isCustomNameVisible = true
    }

    private fun findTarget(tdMob: TDMob): LivingEntity? {
        val e = tdMob.entity
        val maxSq = tdMob.archetype.aggroRadius * tdMob.archetype.aggroRadius
        val player =
                getDefenders(true)
                        .filter { it.world == e.world }
                        .minByOrNull { it.location.distanceSquared(e.location) }
                        ?.takeIf { it.location.distanceSquared(e.location) <= maxSq }
        val golem = golems.findNearestInRange(e.location, maxSq)
        return when {
            player == null -> golem
            golem == null -> player
            golem.location.distanceSquared(e.location) <=
                    player.location.distanceSquared(e.location) -> golem
            else -> player
        }
    }

    private fun stepToward(
            entity: LivingEntity,
            target: LivingEntity,
            archetype: MobArchetype,
            difficulty: HoldoutDifficulty,
            speedMultiplier: Double = difficulty.speedMultiplier
    ): PathStepResult {
        val cur = entity.location
        val dst = target.location
        val dist = hypot(dst.x - cur.x, dst.z - cur.z)
        if (dist > 1.15) {
            val speed = (archetype.baseSpeed * speedMultiplier).coerceIn(0.05, dist)
            val desiredHoriz = Vector(dst.x - cur.x, 0.0, dst.z - cur.z).normalize().multiply(speed)
            val currentVel = entity.velocity
            val horizSpeedSq = currentVel.x * currentVel.x + currentVel.z * currentVel.z

            val nextHoriz =
                    if (horizSpeedSq > 0.22 * 0.22) {
                        Vector(
                                currentVel.x * 0.72 + desiredHoriz.x * 0.28,
                                0.0,
                                currentVel.z * 0.72 + desiredHoriz.z * 0.28
                        )
                    } else {
                        desiredHoriz
                    }

            val nextY =
                    when {
                        currentVel.y > 0.05 -> currentVel.y * 0.85
                        currentVel.y < -0.5 -> currentVel.y
                        else -> currentVel.y.coerceAtMost(0.0)
                    }

            entity.velocity = Vector(nextHoriz.x, nextY, nextHoriz.z)
            if (desiredHoriz.lengthSquared() > 1e-4) {
                val look = cur.clone().setDirection(desiredHoriz)
                entity.setRotation(look.yaw, look.pitch)
            }
        }
        return PathStepResult.MOVING
    }

    private fun handleRanged(tdMob: TDMob) {
        val interval = tdMob.archetype.rangedCollateralIntervalTicks
        if (interval <= 0 || --tdMob.rangedAttackCooldownTicks > 0) return
        tdMob.rangedAttackCooldownTicks = interval
        val target =
                getDefenders(true)
                        .filter {
                            it.world == tdMob.entity.world &&
                                    it.location.distanceSquared(tdMob.entity.location) <=
                                            28.0 * 28.0
                        }
                        .minByOrNull { it.location.distanceSquared(tdMob.entity.location) }
                        ?: return
        tdMob.archetype.performRangedAttack(tdMob.entity, target)
    }
}