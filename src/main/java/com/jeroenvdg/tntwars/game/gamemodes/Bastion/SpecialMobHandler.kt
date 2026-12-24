package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import java.util.UUID
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Enderman
import org.bukkit.entity.Entity
import org.bukkit.entity.TNTPrimed
import org.bukkit.event.entity.EntityTeleportEvent
import org.bukkit.util.Vector

internal class SpecialMobHandler(
    private val worldProvider: () -> World?,
    private val activeMobs: Map<UUID, TDMob>,
    private val explosionHandler: ExplosionHandler
) {
    companion object {
        private const val SHIFTER_CORRIDOR = 5.0
        private const val SHIFTER_CORRIDOR_SQ = SHIFTER_CORRIDOR * SHIFTER_CORRIDOR
        private const val SHIFTER_DODGE_R_SQ = 5.5 * 5.5
        private const val BOOMER_MAX_LATERAL_OFFSET = 1.5
        private const val BOOMER_MAX_FORWARD_OFFSET = 1.5
        private const val BOOMER_MAX_SPAWN_DIST_SQ = 2.5 * 2.5
    }

    private var boomerIdx = 0

    fun reset() {
        boomerIdx = 0
    }

    fun isMobExplosion(damager: Entity): Boolean =
        explosionHandler.isMobOwned(damager) ||
            (damager is TNTPrimed &&
                damager.source?.let {
                    activeMobs[it.uniqueId]?.archetype == MobArchetype.BOOMER
                } == true)

    fun resolveSpawnLocation(
        archetype: MobArchetype,
        base: Location,
        route: List<Location>,
        wp: Int,
        customLocation: Location?
    ): Location =
        if (archetype == MobArchetype.BOOMER && customLocation == null) {
            spreadBoomer(base, route, wp)
        } else {
            base
        }

    fun tickMob(tdMob: TDMob, mobRoute: List<Location>, activeTnt: List<TNTPrimed>) {
        if (tdMob.dodgeCooldownTicks > 0) tdMob.dodgeCooldownTicks--
        if (tdMob.archetype != MobArchetype.SHIFTER) return

        clampShifter(tdMob, mobRoute)
        val entity = tdMob.entity
        if (tdMob.dodgeCooldownTicks <= 0 &&
            activeTnt.any { it.location.distanceSquared(entity.location) <= SHIFTER_DODGE_R_SQ }
        ) {
            tdMob.archetype.onExplosionDodge(tdMob, mobRoute)
            clampShifter(tdMob, mobRoute)
        }
    }

    fun postStep(tdMob: TDMob, mobRoute: List<Location>) {
        if (tdMob.archetype == MobArchetype.SHIFTER) {
            clampShifter(tdMob, mobRoute)
        }
    }

    fun shouldCancelBlockChange(tdMob: TDMob, ownedByPlayer: Boolean): Boolean =
        tdMob.archetype != MobArchetype.SHIFTER || !ownedByPlayer

    fun handleEndermanTeleport(event: EntityTeleportEvent, tdMob: TDMob) {
        if (event.entity is Enderman &&
            tdMob.archetype == MobArchetype.SHIFTER &&
            !tdMob.allowControlledTeleport
        ) {
            event.isCancelled = true
        }
    }

    private fun spreadBoomer(base: Location, route: List<Location>, wp: Int): Location {
        if (route.size < 2) return base
        val a = route[(wp - 1).coerceAtLeast(0)]
        val b = route[wp.coerceAtMost(route.lastIndex)]
        val dir = b.toVector().setY(0.0).subtract(a.toVector().setY(0.0))
        if (dir.lengthSquared() < 1e-4) return base

        val perp = Vector(-dir.z, 0.0, dir.x).normalize()
        val slot = boomerIdx++
        val sign = if (slot == 0) 0.0 else if (slot % 2 == 1) 1.0 else -1.0
        val lateral = (((slot + 1) / 2) * 0.65 * sign)
            .coerceIn(-BOOMER_MAX_LATERAL_OFFSET, BOOMER_MAX_LATERAL_OFFSET)
        val forward = ((slot % 3) * 0.5).coerceIn(0.0, BOOMER_MAX_FORWARD_OFFSET)

        val candidate = base.clone()
            .add(perp.clone().multiply(lateral))
            .add(dir.normalize().multiply(forward))
        if (candidate.distanceSquared(base) > BOOMER_MAX_SPAWN_DIST_SQ) return base

        val hasGround = !candidate.clone().add(0.0, -1.5, 0.0).block.isPassable
        return if (hasGround &&
            candidate.block.isPassable &&
            candidate.clone().add(0.0, 1.0, 0.0).block.isPassable
        ) {
            candidate
        } else {
            base
        }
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
            val t = if (lenSq > 1e-6) {
                p.clone().subtract(a).dot(ab).div(lenSq).coerceIn(0.0, 1.0)
            } else {
                0.0
            }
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
            val clamped = if (offset.lengthSquared() > 1e-6) {
                best.add(offset.normalize().multiply(SHIFTER_CORRIDOR))
            } else {
                best
            }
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
}