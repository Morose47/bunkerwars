package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getOwner
import com.jeroenvdg.tntwars.player.PlayerManager
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.roundToInt
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Sound
import org.bukkit.World
import org.bukkit.attribute.Attribute
import org.bukkit.entity.Arrow
import org.bukkit.entity.Enderman
import org.bukkit.entity.Entity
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
        private val difficultyProvider: () -> HoldoutDifficulty
) : Listener {
    companion object {
        private const val MAX_HP = 1024.0
        private const val HOMING_R_SQ = 14.0 * 14.0
        private const val GOLEM_R_SQ = 24.0 * 24.0
        private const val SHIFTER_CORRIDOR = 5.0
        private const val SHIFTER_CORRIDOR_SQ = SHIFTER_CORRIDOR * SHIFTER_CORRIDOR
        private const val SHIFTER_DODGE_R_SQ = 5.5 * 5.5
        private const val MELEE_KNOCKBACK_GRACE_TICKS = 8L
        private const val BOSS_KNOCKBACK_GRACE_TICKS = 2L
    }

    val activeMobs = ConcurrentHashMap<UUID, TDMob>()
    val activeMobCount: Int
        get() = activeMobs.size

    private val knockbackGraceUntilTick = ConcurrentHashMap<UUID, Long>()
    private val bossHandler = BossHandler()
    private var boomerIdx = 0
    private var tickCounter = 0L

    private val golems = GolemDefenderController(worldProvider, MAX_HP, GOLEM_R_SQ)
    private val explosionGuard =
            ExplosionGuard({ gamemode.isActive }, worldProvider, activeMobs::containsKey)

    fun register() {
        Bukkit.getPluginManager().registerEvents(this, TNTWars.instance)
        explosionGuard.register()
        golems.register()
    }

    fun unregister() {
        HandlerList.unregisterAll(this)
        explosionGuard.unregister()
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
        boomerIdx = 0
        tickCounter = 0L
    }

    fun registerMobExplosionSource(id: UUID) = explosionGuard.registerMobExplosionSource(id)
    fun hasActiveGolemBatch(batch: Int) = golems.hasActiveBatch(batch)
    fun spawnGolemBatchAtPlayers(players: List<Player>, batch: Int) =
            golems.spawnBatchAtPlayers(players, batch)

    fun spawnMob(
            archetype: MobArchetype,
            customLocation: Location? = null,
            startWaypointIndex: Int = 1
    ): TDMob? {
        val world = worldProvider() ?: return null
        val route = routeProvider()
        if (route.isEmpty()) return null

        val wp = startWaypointIndex.coerceIn(0, route.lastIndex)
        val base =
                (customLocation ?: route.first().clone().apply { y += archetype.hoverHeight })
                        .clone()
                        .apply {
                            this.world = world
                            y += 1.0
                        }
        val loc =
                if (archetype == MobArchetype.BOOMER && customLocation == null)
                        spreadBoomer(base, route, wp)
                else base

        val entity = world.spawnEntity(loc, archetype.entityType) as? LivingEntity ?: return null
        archetype.configureBaseStats(entity)

        val difficulty = difficultyProvider()
        val mods = RoundSchedule.modifiersFor(difficulty)
        val round = gamemode.roundManager?.currentRound ?: 1
        val power =
                RoundSchedule.getPowerMultiplier(archetype, round, difficulty.maxWaves, difficulty)

        if (power * mods.healthMult > 1.0) {
            entity.getAttribute(Attribute.MAX_HEALTH)?.let { attr ->
                val hp = (attr.baseValue * power * mods.healthMult).coerceAtMost(MAX_HP)
                attr.baseValue = hp
                entity.health = hp.coerceAtMost(attr.value)
            }
        }
        if (power * mods.damageMult > 1.0) {
            entity.getAttribute(Attribute.ATTACK_DAMAGE)?.let {
                it.baseValue *= power * mods.damageMult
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
        activeMobs[entity.uniqueId] = tdMob
        if (archetype.isFinalBoss) {
            val blueCount = activeBlueCountInWorld(world)
            bossHandler.onBossSpawn(tdMob, blueCount)
        }
        updateNameplate(tdMob)
        return tdMob
    }

    fun tickGame() {
        tickCounter++
        val route = routeProvider()
        if (route.size < 2) return

        val world = worldProvider()
        val difficulty = difficultyProvider()
        golems.tick(activeMobs.keys)

        val activeTnt =
                world?.getEntitiesByClass(TNTPrimed::class.java)
                        ?.filter { it.isValid && !it.isDead }
                        .orEmpty()
        val players = onlineBluePlayers().filter { it.world == world }

        val iter = activeMobs.values.iterator()
        while (iter.hasNext()) {
            val tdMob = iter.next()
            val entity = tdMob.entity
            if (!entity.isValid || entity.isDead) {
                cleanupMob(entity.uniqueId)
                iter.remove()
                continue
            }

            if (tdMob.dodgeCooldownTicks > 0) tdMob.dodgeCooldownTicks--

            if (tdMob.archetype == MobArchetype.SHIFTER) {
                clampShifter(tdMob, route)
                if (tdMob.dodgeCooldownTicks <= 0 &&
                                activeTnt.any {
                                    it.location.distanceSquared(entity.location) <=
                                            SHIFTER_DODGE_R_SQ
                                }
                ) {
                    tdMob.archetype.onExplosionDodge(tdMob, route)
                    clampShifter(tdMob, route)
                }
            }

            val overrideMove =
                    if (bossHandler.isBoss(tdMob)) {
                        val handled =
                                bossHandler.tickBoss(tdMob, route, players) { t, l, i ->
                                    spawnMob(t, l, i)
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
                            stepToward(entity, target, tdMob.archetype, difficulty)
                        } else {
                            Pathfinding.step(
                                    entity = entity,
                                    archetype = tdMob.archetype,
                                    difficulty = difficulty,
                                    state = tdMob.pathState,
                                    waypointProvider = { route }
                            )
                        }
                if (tdMob.archetype == MobArchetype.SHIFTER) clampShifter(tdMob, route)
                if (step == PathStepResult.REACHED_EXIT) {
                    cleanupMob(entity.uniqueId)
                    iter.remove()
                    entity.remove()
                    gamemode.handleMobLeak(tdMob)
                    if (gamemode.lives <= 0) break
                }
            }
        }
        applyHomingPull()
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
            if (isMobExplosion(event.damager)) {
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
                    val mods = RoundSchedule.modifiersFor(difficultyProvider())
                    event.damage =
                            bossHandler.onPlayerMeleeHit(
                                    tdMob = tdMob,
                                    attacker = attacker,
                                    mods = mods,
                                    currentDamage = event.damage,
                                    route = routeProvider()
                            ) { t, l, i -> spawnMob(t, l, i) }
                }
            } else if (shooter != null && bossHandler.isBoss(tdMob)) {
                bossHandler.onArrowHit(tdMob, arrow.isCritical, arrow.velocity.lengthSquared())
            }
        }

        if (isExplosion) {
            if (tdMob.archetype == MobArchetype.BREACHER ||
                            (event is EntityDamageByEntityEvent && isMobExplosion(event.damager)) ||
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

            val concussion = gamemode.upgradeManager.getConcussionTntTier()
            if (tdMob.archetype.onExplosionHit(tdMob, routeProvider(), concussion > 0)) {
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
                                explosionGuard.effectiveBlastMultiplier(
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
        if (tdMob.archetype != MobArchetype.SHIFTER || event.block.getOwner() == null)
                event.isCancelled = true
    }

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
        tdMob.archetype.onDeathSplit(event.entity.location, routeProvider()) { t, l, i ->
            spawnMob(t, l, i)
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
                (target is Player &&
                        target.gameMode != GameMode.SPECTATOR &&
                        target.gameMode != GameMode.CREATIVE) ||
                        (target is IronGolem && golems.isDefender(target.uniqueId))
        if (!valid) event.isCancelled = true
    }

    @EventHandler(ignoreCancelled = true)
    fun onEndermanTeleport(event: EntityTeleportEvent) {
        val tdMob = activeMobs[event.entity.uniqueId] ?: return
        if (event.entity is Enderman &&
                        tdMob.archetype == MobArchetype.SHIFTER &&
                        !tdMob.allowControlledTeleport
        ) {
            event.isCancelled = true
        }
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

    private fun activeBlueCountInWorld(world: World): Int =
            onlineBluePlayers().count { it.world == world }

    private fun cleanupMob(id: UUID) {
        knockbackGraceUntilTick.remove(id)
        bossHandler.onBossRemove(id)
    }

    private fun isMobExplosion(damager: Entity): Boolean =
            explosionGuard.isMobOwned(damager) ||
                    (damager is TNTPrimed &&
                            damager.source?.let {
                                activeMobs[it.uniqueId]?.archetype == MobArchetype.BOOMER
                            } == true)

    private fun spreadBoomer(base: Location, route: List<Location>, wp: Int): Location {
        if (route.size < 2) return base
        val a = route[(wp - 1).coerceAtLeast(0)]
        val b = route[wp.coerceAtMost(route.lastIndex)]
        val dir = b.toVector().setY(0.0).subtract(a.toVector().setY(0.0))
        if (dir.lengthSquared() < 1e-4) return base
        val perp = Vector(-dir.z, 0.0, dir.x).normalize()
        val slot = boomerIdx++
        val sign = if (slot == 0) 0.0 else if (slot % 2 == 1) 1.0 else -1.0
        val candidate =
                base.clone()
                        .add(perp.multiply(((slot + 1) / 2) * 2.25 * sign))
                        .add(dir.normalize().multiply((slot % 3) * 1.4))
        return if (candidate.block.isPassable &&
                        candidate.clone().add(0.0, 1.0, 0.0).block.isPassable
        )
                candidate
        else base
    }

    private fun addAttr(name: String, entity: LivingEntity, delta: Double) {
        runCatching { Attribute.valueOf(name) }.getOrNull()?.let { attr ->
            entity.getAttribute(attr)?.let {
                it.baseValue = (it.baseValue + delta).coerceAtMost(1.0)
            }
        }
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

    private fun clampShifter(tdMob: TDMob, route: List<Location>) {
        val loc = tdMob.entity.location
        val p = loc.toVector().setY(0.0)
        var best = route.first().toVector().setY(0.0)
        var bestDistSq = Double.MAX_VALUE
        var bestEnd = 1
        for (i in 0 until route.lastIndex) {
            val a = route[i].toVector().setY(0.0)
            val b = route[i + 1].toVector().setY(0.0)
            val ab = b.clone().subtract(a)
            val lenSq = ab.lengthSquared()
            val t =
                    if (lenSq > 1e-6) p.clone().subtract(a).dot(ab).div(lenSq).coerceIn(0.0, 1.0)
                    else 0.0
            val closest = a.clone().add(ab.multiply(t))
            val dSq = p.distanceSquared(closest)
            if (dSq < bestDistSq) {
                bestDistSq = dSq
                best = closest
                bestEnd = i + 1
            }
        }
        if (bestDistSq > SHIFTER_CORRIDOR_SQ) {
            val offset = p.clone().subtract(best)
            val clamped =
                    if (offset.lengthSquared() > 1e-6)
                            best.add(offset.normalize().multiply(SHIFTER_CORRIDOR))
                    else best
            tdMob.allowControlledTeleport = true
            try {
                tdMob.entity.teleport(
                        Location(loc.world, clamped.x, loc.y, clamped.z, loc.yaw, loc.pitch)
                )
            } finally {
                tdMob.allowControlledTeleport = false
            }
        }
        tdMob.pathState.waypointIndex =
                maxOf(tdMob.pathState.waypointIndex, bestEnd.coerceIn(0, route.lastIndex))
    }

    private fun applyHomingPull() {
        val world = worldProvider() ?: return
        val acc = gamemode.upgradeManager.getHomingMissileAccuracy()
        if (acc <= 0.0 || activeMobs.isEmpty()) return
        val targets =
                activeMobs.values.map { it.entity }.filter {
                    it.isValid && !it.isDead && it.world == world
                }
        if (targets.isEmpty()) return
        val steer = acc * 0.35
        for (tnt in world.getEntitiesByClass(TNTPrimed::class.java)) {
            if (!tnt.isValid || tnt.isDead) continue
            val nearest =
                    targets.minByOrNull { it.location.distanceSquared(tnt.location) }?.takeIf {
                        it.location.distanceSquared(tnt.location) <= HOMING_R_SQ
                    }
                            ?: continue
            val speed = tnt.velocity.length()
            if (speed < 0.05) continue
            val desired =
                    nearest.location
                            .add(0.0, 0.8, 0.0)
                            .subtract(tnt.location)
                            .toVector()
                            .normalize()
            tnt.velocity =
                    tnt.velocity
                            .normalize()
                            .multiply(1.0 - steer)
                            .add(desired.multiply(steer))
                            .normalize()
                            .multiply(speed)
        }
    }

    private fun findTarget(tdMob: TDMob): LivingEntity? {
        val e = tdMob.entity
        val maxSq = tdMob.archetype.aggroRadius * tdMob.archetype.aggroRadius
        val player =
                onlineBluePlayers()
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
            difficulty: HoldoutDifficulty
    ): PathStepResult {
        val cur = entity.location
        val dst = target.location
        val dist = hypot(dst.x - cur.x, dst.z - cur.z)
        if (dist > 1.15) {
            val speed = (archetype.baseSpeed * difficulty.speedMultiplier).coerceIn(0.05, dist)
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
                onlineBluePlayers()
                        .filter {
                            it.world == tdMob.entity.world &&
                                    it.location.distanceSquared(tdMob.entity.location) <=
                                            28.0 * 28.0
                        }
                        .minByOrNull { it.location.distanceSquared(tdMob.entity.location) }
                        ?: return
        tdMob.archetype.performRangedAttack(tdMob.entity, target)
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