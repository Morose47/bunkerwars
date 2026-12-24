package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import com.jeroenvdg.tntwars.TNTWars
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.entity.Creeper
import org.bukkit.entity.Entity
import org.bukkit.entity.Fireball
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.entity.Projectile
import org.bukkit.entity.TNTPrimed
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockExplodeEvent
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.EntityDamageEvent.DamageCause
import org.bukkit.event.entity.EntityExplodeEvent

class ExplosionHandler(
    private val isActive: () -> Boolean,
    private val worldProvider: () -> World?,
    private val isActiveMobId: (UUID) -> Boolean
) : Listener {
    companion object {
        private const val SOURCE_TTL_MS = 10_000L
        private const val HOMING_R_SQ = 14.0 * 14.0
        private const val BOOMER_RAW_DAMAGE_CAP = 30.0
        private const val BOOMER_BLOCKING_DAMAGE_CAP = 12.0
    }

    private val pendingOwnedBlocks = ConcurrentHashMap<UUID, List<Block>>()
    private val mobExplosionSources = ConcurrentHashMap<UUID, Long>()
    private val recentMobBlastLocations = ConcurrentHashMap<UUID, Long>()

    fun register() = Bukkit.getPluginManager().registerEvents(this, TNTWars.instance)

    fun unregister() {
        HandlerList.unregisterAll(this)
        pendingOwnedBlocks.clear()
        mobExplosionSources.clear()
        recentMobBlastLocations.clear()
    }

    fun registerMobExplosionSource(entityId: UUID) {
        mobExplosionSources[entityId] = System.currentTimeMillis() + SOURCE_TTL_MS
    }

    fun effectiveBlastMultiplier(
        archetype: MobArchetype,
        currentRound: Int,
        introRound: Int,
        concussionTier: Int
    ): Double {
        if (archetype.explosionImmune || archetype.isFinalBoss) return 1.0 // handled separately
        val stacks = ((currentRound - introRound).coerceAtLeast(0) / 5).coerceAtMost(4)
        val resistance = stacks * 0.20            // 0%, 20%, 40%, 60%, 80%
        val shred = concussionTier * 0.20         // 20% resistance shred per tier
        val netResistance = (resistance - shred).coerceIn(0.0, 0.80)
        return 1.0 - netResistance
    }

    fun applyHomingPull(accuracy: Double, targets: Collection<LivingEntity>) {
        if (accuracy <= 0.0 || targets.isEmpty()) return
        val world = worldProvider() ?: return

        val validTargets = targets.filter { it.isValid && !it.isDead && it.world == world }
        if (validTargets.isEmpty()) return

        val steer = accuracy * 0.35
        for (tnt in world.getEntitiesByClass(TNTPrimed::class.java)) {
            if (!tnt.isValid || tnt.isDead) continue
            val nearest = validTargets
                .minByOrNull { it.location.distanceSquared(tnt.location) }
                ?.takeIf { it.location.distanceSquared(tnt.location) <= HOMING_R_SQ }
                ?: continue
            val speed = tnt.velocity.length()
            if (speed < 0.05) continue

            val desired = nearest.location
                .add(0.0, 0.8, 0.0)
                .subtract(tnt.location)
                .toVector()
                .normalize()
            tnt.velocity = tnt.velocity
                .normalize()
                .multiply(1.0 - steer)
                .add(desired.multiply(steer))
                .normalize()
                .multiply(speed)
        }
    }

    fun isMobOwned(source: Entity): Boolean {
        if (source is Creeper || source is Fireball || isActiveMobId(source.uniqueId)) return true
        val expiry = mobExplosionSources[source.uniqueId]
        if (expiry != null) {
            if (System.currentTimeMillis() <= expiry) return true
            mobExplosionSources.remove(source.uniqueId)
        }
        if (source is TNTPrimed) {
            val src = source.source
            if (src != null && isActiveMobId(src.uniqueId)) return true
        }
        val shooterId = (source as? Projectile)?.shooter?.let { (it as? LivingEntity)?.uniqueId }
        return shooterId != null && isActiveMobId(shooterId)
    }

    private fun isAllowedTarget(block: Block): Boolean =
        block.type == Material.DISPENSER || block.type == Material.TNT

    private fun isExplosionCause(cause: DamageCause): Boolean =
        cause == DamageCause.ENTITY_EXPLOSION || cause == DamageCause.BLOCK_EXPLOSION

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    fun onCaptureOwned(event: EntityExplodeEvent) {
        if (!isActive() || event.location.world != worldProvider()) return
        if (!isMobOwned(event.entity)) return

        registerMobExplosionSource(event.entity.uniqueId)
        recentMobBlastLocations[event.entity.uniqueId] = System.currentTimeMillis() + 1_500L
        val allowed = event.blockList().filter(::isAllowedTarget)
        if (allowed.isNotEmpty()) {
            pendingOwnedBlocks[event.entity.uniqueId] = allowed
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    fun onEntityExplode(event: EntityExplodeEvent) {
        if (!isActive() || event.location.world != worldProvider()) return

        val snapshot = pendingOwnedBlocks.remove(event.entity.uniqueId)
        if (!isMobOwned(event.entity)) return

        event.blockList().removeIf { !isAllowedTarget(it) }
        snapshot?.forEach { block ->
            if (isAllowedTarget(block) && block !in event.blockList()) {
                event.blockList().add(block)
            }
        }

        if (event.isCancelled && event.blockList().isNotEmpty()) {
            event.isCancelled = false
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    fun onBlockExplode(event: BlockExplodeEvent) {
        if (!isActive() || event.block.world != worldProvider()) return
        event.blockList().clear()
        event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    fun onMobExplosionDamageByEntityEarly(event: EntityDamageByEntityEvent) {
        cancelIfMobOwnedExplosion(event, event.damager)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    fun onMobExplosionDamageByEntity(event: EntityDamageByEntityEvent) {
        cancelIfMobOwnedExplosion(event, event.damager)
    }

    private fun cancelIfMobOwnedExplosion(event: EntityDamageByEntityEvent, damager: Entity) {
        if (!isActive() || event.entity.world != worldProvider()) return
        if (event.entity is Player) return
        if (!isActiveMobId(event.entity.uniqueId)) return

        if (isMobOwned(damager) &&
            (isExplosionCause(event.cause) || damager is Creeper || damager is Fireball)
        ) {
            event.damage = 0.0
            event.isCancelled = true
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    fun onMobExplosionDamageGeneric(event: EntityDamageEvent) {
        if (event is EntityDamageByEntityEvent) return
        if (!isActive() || event.entity.world != worldProvider()) return
        if (event.entity is Player) return
        if (!isActiveMobId(event.entity.uniqueId)) return
        if (!isExplosionCause(event.cause)) return

        event.damage = 0.0
        event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onPlayerBoomerDamage(event: EntityDamageByEntityEvent) {
        if (!isActive() || event.entity.world != worldProvider()) return
        val player = event.entity as? Player ?: return
        if (event.cause != DamageCause.ENTITY_EXPLOSION) return
        val creeper = event.damager as? Creeper ?: return
        if (!isActiveMobId(creeper.uniqueId)) return

        val cap = if (player.isBlocking) BOOMER_BLOCKING_DAMAGE_CAP else BOOMER_RAW_DAMAGE_CAP
        if (event.damage > cap) {
            event.damage = cap
        }
    }
}