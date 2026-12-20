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
import org.bukkit.entity.Projectile
import org.bukkit.entity.TNTPrimed
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockExplodeEvent
import org.bukkit.event.entity.EntityExplodeEvent

class ExplosionGuard(
    private val isActive: () -> Boolean,
    private val worldProvider: () -> World?,
    private val isActiveMobId: (UUID) -> Boolean
) : Listener {
    companion object {
        private const val SOURCE_TTL_MS = 10_000L
    }

    private val pendingOwnedBlocks = ConcurrentHashMap<UUID, List<Block>>()
    private val mobExplosionSources = ConcurrentHashMap<UUID, Long>()

    fun register() = Bukkit.getPluginManager().registerEvents(this, TNTWars.instance)

    fun unregister() {
        HandlerList.unregisterAll(this)
        pendingOwnedBlocks.clear()
        mobExplosionSources.clear()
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

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    fun onCaptureOwned(event: EntityExplodeEvent) {
        if (!isActive() || event.location.world != worldProvider()) return
        if (!isMobOwned(event.entity)) return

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
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    fun onBlockExplode(event: BlockExplodeEvent) {
        if (!isActive() || event.block.world != worldProvider()) return
        event.blockList().clear()
        event.isCancelled = true
    }
}