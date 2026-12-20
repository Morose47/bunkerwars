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
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.World
import org.bukkit.attribute.Attribute
import org.bukkit.entity.Enderman
import org.bukkit.entity.Entity
import org.bukkit.entity.IronGolem
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Mob
import org.bukkit.entity.Phantom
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
        private const val HOMING_RADIUS_SQ = 14.0 * 14.0
        private const val GOLEM_TARGET_RADIUS_SQ = 24.0 * 24.0
        private const val SHIFTER_MAX_CORRIDOR = 5.0
        private const val SHIFTER_MAX_CORRIDOR_SQ = SHIFTER_MAX_CORRIDOR * SHIFTER_MAX_CORRIDOR
        private const val BOSS_RETALIATION_RADIUS_SQ = 3.75 * 3.75
        private const val BOSS_RETALIATION_COOLDOWN_MS = 1100L
        private const val BOSS_SUMMON_COOLDOWN_MS = 5500L
        private const val BOSS_SHIELD_BREAK_TICKS = 260
        private const val BOSS_SHIELD_RECHARGE = 2
    }

    val activeMobs = ConcurrentHashMap<UUID, TDMob>()
    val activeMobCount: Int
        get() = activeMobs.size

    private var boomerSpawnIndex = 0

    private data class BossShieldState(
            var charges: Int = 3,
            var breakWindowTicks: Int = 0,
            var lastHintMs: Long = 0L
    )

    private val bossShields = ConcurrentHashMap<UUID, BossShieldState>()

    private fun shieldFor(tdMob: TDMob): BossShieldState? {
        if (!tdMob.archetype.isFinalBoss) return null
        return bossShields.computeIfAbsent(tdMob.entity.uniqueId) { BossShieldState() }
    }

    private val golems =
            GolemDefenderController(
                    worldProvider = worldProvider,
                    maxEntityHealth = MAX_ENTITY_HEALTH,
                    targetRadiusSq = GOLEM_TARGET_RADIUS_SQ
            )
    private val explosionGuard =
            ExplosionGuard(
                    isActive = { gamemode.isActive },
                    worldProvider = worldProvider,
                    isActiveMobId = activeMobs::containsKey
            )
    private val retaliationCooldowns = ConcurrentHashMap<UUID, Long>()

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
        activeMobs.values.forEach { if (it.entity.isValid) it.entity.remove() }
        activeMobs.clear()
        bossShields.clear()
        golems.clearAll()
        retaliationCooldowns.clear()
        boomerSpawnIndex = 0
    }

    fun registerMobExplosionSource(entityId: UUID) {
        explosionGuard.registerMobExplosionSource(entityId)
    }

    fun hasActiveGolemBatch(batch: Int): Boolean = golems.hasActiveBatch(batch)

    fun spawnGolemBatchAtPlayers(players: List<Player>, batch: Int): Int =
            golems.spawnBatchAtPlayers(players, batch)

    fun spawnMob(
            archetype: MobArchetype,
            customLocation: Location? = null,
            startWaypointIndex: Int = 1
    ): TDMob? {
        val world = worldProvider() ?: return null
        val route = routeProvider()
        if (route.isEmpty()) return null

        val clampedWaypoint = startWaypointIndex.coerceIn(0, route.lastIndex)
        val baseSpawnLoc =
                (customLocation ?: route.first().clone().apply { y += archetype.hoverHeight })
                        .clone()
                        .apply {
                            this.world = world
                            y += 1.0
                        }
        val spawnLoc =
                if (archetype == MobArchetype.BOOMER && customLocation == null) {
                    spreadBoomerLocation(baseSpawnLoc, route, clampedWaypoint)
                } else {
                    baseSpawnLoc
                }

        val spawned =
                world.spawnEntity(spawnLoc, archetype.entityType) as? LivingEntity ?: return null
        archetype.configureBaseStats(spawned)
        applyBossScale(spawned, archetype)

        val difficulty = difficultyProvider()
        val mods = RoundSchedule.modifiersFor(difficulty)
        val round = gamemode.roundManager?.currentRound ?: 1
        val powerMult =
                RoundSchedule.getPowerMultiplier(archetype, round, difficulty.maxWaves, difficulty)

        val hpMult = powerMult * mods.healthMult
        if (hpMult > 1.0) {
            spawned.getAttribute(Attribute.MAX_HEALTH)?.let { attr ->
                val scaled = (attr.baseValue * hpMult).coerceAtMost(MAX_ENTITY_HEALTH)
                attr.baseValue = scaled
                spawned.health = scaled.coerceAtMost(attr.value)
            }
        }

        val dmgMult = powerMult * mods.damageMult
        if (dmgMult > 1.0) {
            spawned.getAttribute(Attribute.ATTACK_DAMAGE)?.let { it.baseValue *= dmgMult }
        }

        spawned.getAttribute(Attribute.MOVEMENT_SPEED)?.let { it.baseValue *= mods.speedMult }
        if (mods.bonusArmor > 0.0) setAttribute("ARMOR", spawned, mods.bonusArmor, add = true)
        if (mods.knockbackResist > 0.0)
                setAttribute("KNOCKBACK_RESISTANCE", spawned, mods.knockbackResist, add = true)

        val tdMob =
                TDMob(
                        spawned.uniqueId,
                        spawned,
                        archetype,
                        clampedWaypoint
                )
        activeMobs[spawned.uniqueId] = tdMob
        if (archetype.isFinalBoss) {
            bossShields[spawned.uniqueId] = BossShieldState(charges = 3)
        }
        updateNameplate(tdMob)
        return tdMob
    }

    private fun spreadBoomerLocation(
            base: Location,
            route: List<Location>,
            waypointIndex: Int
    ): Location {
        if (route.size < 2) return base
        val a = route[(waypointIndex - 1).coerceAtLeast(0)]
        val b = route[waypointIndex.coerceAtMost(route.lastIndex)]
        val dir = b.toVector().setY(0.0).subtract(a.toVector().setY(0.0))
        if (dir.lengthSquared() < 1e-4) return base

        val perp = Vector(-dir.z, 0.0, dir.x).normalize()
        val slot = boomerSpawnIndex++
        val mag = ((slot + 1) / 2) * 2.25
        val sign = if (slot == 0) 0.0 else if (slot % 2 == 1) 1.0 else -1.0
        val offset = perp.multiply(mag * sign)
        val forward = dir.normalize().multiply((slot % 3) * 1.4)

        val candidate = base.clone().add(offset).add(forward)
        if (candidate.block.isPassable && candidate.clone().add(0.0, 1.0, 0.0).block.isPassable) {
            return candidate
        }
        return base
    }

    fun tickGame() {
        val route = routeProvider()
        if (route.size < 2) return

        val difficulty = difficultyProvider()
        golems.tick(activeMobs.keys)

        val iter = activeMobs.values.iterator()
        while (iter.hasNext()) {
            val tdMob = iter.next()
            val entity = tdMob.entity
            if (!entity.isValid || entity.isDead) {
                iter.remove()
                bossShields.remove(entity.uniqueId)
                retaliationCooldowns.remove(entity.uniqueId)
                continue
            }

            if (tdMob.dodgeCooldownTicks > 0) tdMob.dodgeCooldownTicks--
            tickBossShield(tdMob)

            if (tdMob.archetype == MobArchetype.SHIFTER) clampShifterCorridor(tdMob, route)

            val target =
                    if (tdMob.archetype == MobArchetype.SHIFTER) null else findNearestTarget(tdMob)
            updateMobTarget(entity, target)
            handleRangedCollateral(tdMob)

            val stepResult =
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

            if (tdMob.archetype == MobArchetype.SHIFTER) clampShifterCorridor(tdMob, route)

            if (stepResult == PathStepResult.REACHED_EXIT) {
                iter.remove()
                bossShields.remove(entity.uniqueId)
                retaliationCooldowns.remove(entity.uniqueId)
                entity.remove()
                gamemode.handleMobLeak(tdMob)
                if (gamemode.lives <= 0) break
            }
        }

        applyHomingPull()
    }

    private fun tickBossShield(tdMob: TDMob) {
        val shield = shieldFor(tdMob) ?: return
        if (shield.breakWindowTicks <= 0) return
        shield.breakWindowTicks--
        if (shield.breakWindowTicks == 0 && shield.charges <= 0) {
            shield.charges = BOSS_SHIELD_RECHARGE
            updateNameplate(tdMob)
        }
    }

    private fun setAttribute(name: String, entity: LivingEntity, delta: Double, add: Boolean) {
        runCatching { Attribute.valueOf(name) }.getOrNull()?.let { attr ->
            entity.getAttribute(attr)?.let { inst ->
                inst.baseValue = if (add) (inst.baseValue + delta).coerceAtMost(1.0) else delta
            }
        }
    }

    private fun applyBossScale(entity: LivingEntity, archetype: MobArchetype) {
        if (!archetype.isFinalBoss) return
        if (archetype == MobArchetype.BOSS_PHANTOM && entity is Phantom) entity.size = 6

        val scale =
                when (archetype) {
                    MobArchetype.BOSS_PHANTOM -> 4.5
                    MobArchetype.BOSS_VINDICATOR -> 2.4
                    MobArchetype.BOSS_EVOKER -> 2.3
                    else -> 2.2
                }
        val attr =
                runCatching { Attribute.valueOf("GENERIC_SCALE") }
                        .recoverCatching { Attribute.valueOf("SCALE") }
                        .getOrNull()
        attr?.let { entity.getAttribute(it)?.baseValue = scale }
    }

    private fun updateNameplate(tdMob: TDMob, overrideHp: Double? = null) {
        val entity = tdMob.entity
        if (!entity.isValid || entity.isDead) return

        val maxHp =
                (entity.getAttribute(Attribute.MAX_HEALTH)?.value ?: entity.maxHealth)
                        .coerceAtLeast(1.0)
        val hp = (overrideHp ?: entity.health).coerceIn(0.0, maxHp)
        val hpColor =
                when {
                    hp / maxHp > 0.5 -> "&a"
                    hp / maxHp > 0.25 -> "&e"
                    else -> "&c"
                }
        val shield = if (tdMob.archetype.isFinalBoss) bossShields[tdMob.entity.uniqueId] else null
        val ward =
                when {
                    shield == null -> ""
                    shield.breakWindowTicks > 0 -> " &e⚡VULN"
                    shield.charges > 0 -> " &b🛡${shield.charges}"
                    else -> ""
                }

        entity.customName(
                Textial.msg.format(
                        "&c${tdMob.archetype.displayName} &7[$hpColor${ceil(hp).toInt()}&7/&f${ceil(maxHp).toInt()}&c❤&7]$ward"
                )
        )
        entity.isCustomNameVisible = true
    }

    private fun clampShifterCorridor(tdMob: TDMob, route: List<Location>) {
        val loc = tdMob.entity.location
        val p = loc.toVector().setY(0.0)
        var bestClosest = route.first().toVector().setY(0.0)
        var bestDistSq = Double.MAX_VALUE
        var bestSegEnd = 1

        for (i in 0 until route.lastIndex) {
            val a = route[i].toVector().setY(0.0)
            val b = route[i + 1].toVector().setY(0.0)
            val ab = b.clone().subtract(a)
            val lenSq = ab.lengthSquared()
            val t =
                    if (lenSq > 1e-6) p.clone().subtract(a).dot(ab).div(lenSq).coerceIn(0.0, 1.0)
                    else 0.0
            val closest = a.clone().add(ab.multiply(t))
            val distSq = p.distanceSquared(closest)
            if (distSq < bestDistSq) {
                bestDistSq = distSq
                bestClosest = closest
                bestSegEnd = i + 1
            }
        }

        if (bestDistSq > SHIFTER_MAX_CORRIDOR_SQ) {
            val offset = p.clone().subtract(bestClosest)
            val clamped =
                    if (offset.lengthSquared() > 1e-6) {
                        bestClosest.add(offset.normalize().multiply(SHIFTER_MAX_CORRIDOR))
                    } else {
                        bestClosest
                    }
            tdMob.entity.teleport(
                    Location(loc.world, clamped.x, loc.y, clamped.z, loc.yaw, loc.pitch)
            )
        }
        tdMob.pathState.waypointIndex =
                maxOf(tdMob.pathState.waypointIndex, bestSegEnd.coerceIn(0, route.lastIndex))
    }

    private fun applyHomingPull() {
        val world = worldProvider() ?: return
        val accuracy = gamemode.upgradeManager.getHomingMissileAccuracy()
        if (accuracy <= 0.0 || activeMobs.isEmpty()) return

        val targets =
                activeMobs.values.map { it.entity }.filter {
                    it.isValid && !it.isDead && it.world == world
                }
        if (targets.isEmpty()) return

        val steer = accuracy * 0.35
        for (tnt in world.getEntitiesByClass(TNTPrimed::class.java)) {
            if (!tnt.isValid || tnt.isDead) continue
            val nearest =
                    targets.minByOrNull { it.location.distanceSquared(tnt.location) }?.takeIf {
                        it.location.distanceSquared(tnt.location) <= HOMING_RADIUS_SQ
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
            val dir =
                    tnt.velocity
                            .normalize()
                            .multiply(1.0 - steer)
                            .add(desired.multiply(steer))
                            .normalize()
            tnt.velocity = dir.multiply(speed)
        }
    }

    private fun findNearestTarget(tdMob: TDMob): LivingEntity? {
        val entity = tdMob.entity
        val maxDistSq = tdMob.archetype.aggroRadius * tdMob.archetype.aggroRadius
        val player =
                onlineBluePlayers()
                        .filter { it.world == entity.world }
                        .minByOrNull { it.location.distanceSquared(entity.location) }
                        ?.takeIf { it.location.distanceSquared(entity.location) <= maxDistSq }
        val golem = golems.findNearestInRange(entity.location, maxDistSq)

        return when {
            player == null -> golem
            golem == null -> player
            golem.location.distanceSquared(entity.location) <=
                    player.location.distanceSquared(entity.location) -> golem
            else -> player
        }
    }

    private fun updateMobTarget(entity: LivingEntity, target: LivingEntity?) {
        val mob = entity as? Mob ?: return
        if (mob.target != target) mob.target = target
        if (target == null) mob.pathfinder.stopPathfinding()
    }

    private fun stepToward(
            entity: LivingEntity,
            target: LivingEntity,
            archetype: MobArchetype,
            difficulty: HoldoutDifficulty
    ): PathStepResult {
        val cur = entity.location
        val dst = target.location
        val horizDist = hypot(dst.x - cur.x, dst.z - cur.z)
        if (horizDist > 1.15) {
            val speed =
                    (archetype.baseSpeed * difficulty.speedMultiplier)
                            .coerceAtLeast(0.05)
                            .coerceAtMost(horizDist)
            val horiz = Vector(dst.x - cur.x, 0.0, dst.z - cur.z).normalize().multiply(speed)
            val nextY =
                    if (entity.velocity.y < -0.5) entity.velocity.y
                    else entity.velocity.y.coerceAtMost(0.0)
            entity.velocity = Vector(horiz.x, nextY, horiz.z)
            if (horiz.lengthSquared() > 1e-4) {
                val look = cur.clone().setDirection(horiz)
                entity.setRotation(look.yaw, look.pitch)
            }
        }
        return PathStepResult.MOVING
    }

    private fun handleRangedCollateral(tdMob: TDMob) {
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

    private fun isBoomerExplosionSource(damager: Entity): Boolean {
        if (damager is TNTPrimed) {
            val src = damager.source
            if (src != null && activeMobs[src.uniqueId]?.archetype == MobArchetype.BOOMER) {
                return true
            }
        }
        return false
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

        if (event is EntityDamageByEntityEvent) {
            if (explosionGuard.isMobOwned(event.damager) || isBoomerExplosionSource(event.damager)) {
                event.isCancelled = true
                return
            }

            val attacker = event.damager as? Player
            if (attacker != null) {
                val mods = RoundSchedule.modifiersFor(difficultyProvider())
                if (tdMob.archetype.isFinalBoss &&
                                !attacker.isOnGround &&
                                attacker.fallDistance > 0f &&
                                !attacker.isSprinting
                ) {
                    event.damage *= mods.bossCritDamageMult
                }
                if (tdMob.archetype.isFinalBoss) {
                    crackBossShieldOnMelee(tdMob)
                    triggerBossRetaliation(tdMob, attacker, mods)
                }
            }
        }

        if (isExplosion) {
            if (tdMob.archetype == MobArchetype.BREACHER) {
                event.isCancelled = true
                return
            }

            val mobSource =
                    if (event is EntityDamageByEntityEvent) {
                        explosionGuard.isMobOwned(event.damager) ||
                                isBoomerExplosionSource(event.damager)
                    } else {
                        true
                    }
            if (mobSource) {
                event.isCancelled = true
                return
            }

            val shield = shieldFor(tdMob)
            if (shield != null && shield.charges > 0 && shield.breakWindowTicks <= 0) {
                event.isCancelled = true
                val loc = tdMob.entity.location.add(0.0, 1.1, 0.0)
                loc.world?.spawnParticle(Particle.ENCHANTED_HIT, loc, 14, 0.5, 0.6, 0.5, 0.06)
                loc.world?.playSound(loc, Sound.ITEM_SHIELD_BLOCK, 1.0f, 0.9f)
                val owner =
                        (event as? EntityDamageByEntityEvent)?.let {
                            (it.damager as? TNTPrimed)?.source as? Player
                        }
                val now = System.currentTimeMillis()
                if (owner != null && now - shield.lastHintMs > 3000L) {
                    shield.lastHintMs = now
                    owner.sendMessage(
                            Textial.msg.parse(
                                    "&bBoss Ward active! &7Land &e${shield.charges} &7melee hits to crack it for TNT."
                            )
                    )
                }
                return
            }

            val concussionTier = gamemode.upgradeManager.getConcussionTntTier()
            val hasConcussion = concussionTier > 0
            if (tdMob.archetype.onExplosionHit(tdMob, routeProvider(), hasConcussion)) {
                event.isCancelled = true
                return
            }

            if (!tdMob.archetype.explosionImmune && !tdMob.archetype.isFinalBoss) {
                val difficulty = difficultyProvider()
                val round = gamemode.roundManager?.currentRound ?: 1
                val effectiveTier = if (difficulty == HoldoutDifficulty.EASY) 0 else concussionTier
                val introRound = RoundSchedule.introRoundFor(tdMob.archetype, difficulty) ?: 1
                val blastMult =
                        if (difficulty == HoldoutDifficulty.EASY) {
                            1.0
                        } else {
                            explosionGuard.effectiveBlastMultiplier(
                                    archetype = tdMob.archetype,
                                    currentRound = round,
                                    introRound = introRound,
                                    concussionTier = effectiveTier
                            )
                        }
                if (blastMult <= 0.0) {
                    event.isCancelled = true
                    return
                }
                event.damage *= blastMult
            }
        }

        val isMelee = event is EntityDamageByEntityEvent && event.damager is Player
        tdMob.recordDamage(event.finalDamage, isMelee)
        updateNameplate(tdMob, (tdMob.entity.health - event.finalDamage).coerceAtLeast(0.0))
    }

    private fun crackBossShieldOnMelee(tdMob: TDMob) {
        val shield = shieldFor(tdMob) ?: return
        if (shield.breakWindowTicks > 0) {
            shield.breakWindowTicks = maxOf(shield.breakWindowTicks, 120)
            updateNameplate(tdMob)
            return
        }
        if (shield.charges <= 0) return
        shield.charges--
        val loc = tdMob.entity.location.add(0.0, 1.0, 0.0)
        if (shield.charges == 0) {
            shield.breakWindowTicks = BOSS_SHIELD_BREAK_TICKS
            loc.world?.playSound(loc, Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, 1.2f, 0.7f)
            loc.world?.spawnParticle(Particle.CRIT, loc, 25, 0.7, 0.7, 0.7, 0.15)
        } else {
            loc.world?.playSound(loc, Sound.BLOCK_ANVIL_LAND, 0.5f, 1.6f)
        }
        updateNameplate(tdMob)
    }

    private fun triggerBossRetaliation(tdMob: TDMob, attacker: Player, mods: DifficultyModifiers) {
        val boss = tdMob.entity
        if (boss.location.distanceSquared(attacker.location) > BOSS_RETALIATION_RADIUS_SQ) return

        val now = System.currentTimeMillis()
        if (now < (retaliationCooldowns[boss.uniqueId] ?: 0L)) return
        val cooldown =
                if (tdMob.archetype == MobArchetype.BOSS_WITCH) BOSS_SUMMON_COOLDOWN_MS
                else BOSS_RETALIATION_COOLDOWN_MS
        retaliationCooldowns[boss.uniqueId] = now + cooldown

        val handled =
                tdMob.archetype.onMeleeRetaliation(
                        tdMob,
                        attacker,
                        mods.damageMult,
                        routeProvider()
                ) { type, loc, idx ->
                    spawnMob(type, customLocation = loc, startWaypointIndex = idx)
                }
        if (!handled) {
            attacker.velocity =
                    attacker.location
                            .toVector()
                            .subtract(boss.location.toVector())
                            .setY(0.45)
                            .normalize()
                            .multiply(0.95)
            attacker.damage((4.5 * mods.damageMult).coerceAtLeast(2.0), boss)
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onEntityChangeBlock(event: EntityChangeBlockEvent) {
        if (!gamemode.isActive || event.entity.world != worldProvider()) return
        val tdMob = activeMobs[event.entity.uniqueId] ?: return
        if (tdMob.archetype != MobArchetype.SHIFTER || event.block.getOwner() == null) {
            event.isCancelled = true
        }
    }

    @EventHandler(priority = EventPriority.NORMAL)
    fun onMobDeath(event: EntityDeathEvent) {
        if (!gamemode.isActive) return
        golems.remove(event.entity.uniqueId)
        bossShields.remove(event.entity.uniqueId)
        val tdMob = activeMobs.remove(event.entity.uniqueId) ?: return
        retaliationCooldowns.remove(event.entity.uniqueId)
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
            gearManager.onMeleeKill(it, qualifiedForReward = true)
        }

        tdMob.archetype.onDeathSplit(event.entity.location, routeProvider()) { type, loc, idx ->
            spawnMob(type, customLocation = loc, startWaypointIndex = idx)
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

        val validPlayer =
                target is Player &&
                        target.gameMode != GameMode.SPECTATOR &&
                        target.gameMode != GameMode.CREATIVE
        val validGolem = target is IronGolem && golems.isDefender(target.uniqueId)
        if (!validPlayer && !validGolem) event.isCancelled = true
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
        for (tdMob in activeMobs.values) {
            val mob = tdMob.entity as? Mob ?: continue
            if (mob.target == event.player) {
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