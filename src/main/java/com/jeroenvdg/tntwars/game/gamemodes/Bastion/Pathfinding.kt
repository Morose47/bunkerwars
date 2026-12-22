package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import org.bukkit.Location
import org.bukkit.entity.LivingEntity
import org.bukkit.util.Vector
import kotlin.math.hypot

fun interface TrackWaypointProvider {
    fun getWaypoints(): List<Location>
}

enum class PathStepResult {
    MOVING,
    REACHED_EXIT,
    INVALID_PATH
}

data class PathFollowerState(
    var waypointIndex: Int = 0
)

object Pathfinding {
    private const val DEFAULT_ARRIVAL_RADIUS = 0.9
    private const val KNOCKBACK_BLEND_SPEED_SQ = 0.22 * 0.22

    fun step(
        entity: LivingEntity,
        archetype: MobArchetype,
        difficulty: HoldoutDifficulty,
        state: PathFollowerState,
        waypointProvider: TrackWaypointProvider,
        arrivalRadius: Double = DEFAULT_ARRIVAL_RADIUS
    ): PathStepResult {
        if (!entity.isValid || entity.isDead) return PathStepResult.INVALID_PATH

        val waypoints = waypointProvider.getWaypoints()
        if (waypoints.isEmpty()) return PathStepResult.INVALID_PATH

        if (state.waypointIndex !in waypoints.indices) {
            return PathStepResult.REACHED_EXIT
        }

        val world = entity.world
        val rawTarget = waypoints[state.waypointIndex]
        val isFlying = archetype.hoverHeight > 0.0
        val target = Location(
            world,
            rawTarget.x,
            if (isFlying) rawTarget.y + archetype.hoverHeight else entity.location.y,
            rawTarget.z
        )

        val current = entity.location
        val dx = target.x - current.x
        val dy = target.y - current.y
        val dz = target.z - current.z

        // Ground mobs check horizontal distance so minor Y/block differences don't block advancing
        val distance = if (isFlying) {
            Math.sqrt(dx * dx + dy * dy + dz * dz)
        } else {
            hypot(dx, dz)
        }

        if (distance <= arrivalRadius) {
            state.waypointIndex++
            if (state.waypointIndex >= waypoints.size) {
                return PathStepResult.REACHED_EXIT
            }
        }

        val nextTarget = waypoints.getOrNull(state.waypointIndex) ?: return PathStepResult.REACHED_EXIT
        val goal = Location(
            world,
            nextTarget.x,
            if (isFlying) nextTarget.y + archetype.hoverHeight else current.y,
            nextTarget.z
        )
        val toGoal = goal.toVector().subtract(current.toVector())
        val goalDist = if (isFlying) toGoal.length() else hypot(goal.x - current.x, goal.z - current.z)

        if (goalDist > 1e-4) {
            val stepSpeed = (archetype.baseSpeed * difficulty.speedMultiplier).coerceAtLeast(0.05)
            val moveSpeed = stepSpeed.coerceAtMost(goalDist)

            if (isFlying) {
                entity.setGravity(false)
                val currentVel = entity.velocity
                val desiredVel = toGoal.normalize().multiply(moveSpeed)
                entity.velocity = currentVel.multiply(0.55).add(desiredVel.multiply(0.45))
            } else {
                entity.setGravity(true)
                val desiredHoriz = Vector(goal.x - current.x, 0.0, goal.z - current.z).normalize().multiply(moveSpeed)
                val currentVel = entity.velocity
                val horizSpeedSq = currentVel.x * currentVel.x + currentVel.z * currentVel.z

                // Let residual knockback decay naturally instead of snapping back on frame 1
                val nextHoriz = if (horizSpeedSq > KNOCKBACK_BLEND_SPEED_SQ) {
                    Vector(
                        currentVel.x * 0.72 + desiredHoriz.x * 0.28,
                        0.0,
                        currentVel.z * 0.72 + desiredHoriz.z * 0.28
                    )
                } else {
                    desiredHoriz
                }

                val nextY = when {
                    currentVel.y > 0.05 -> currentVel.y * 0.85
                    currentVel.y < -0.5 -> currentVel.y
                    else -> currentVel.y.coerceAtMost(0.0)
                }
                entity.velocity = Vector(nextHoriz.x, nextY, nextHoriz.z)
            }

            val lookDir = Vector(goal.x - current.x, if (isFlying) goal.y - current.y else 0.0, goal.z - current.z)
            if (lookDir.lengthSquared() > 1e-4) {
                val lookLoc = current.clone().setDirection(lookDir)
                entity.setRotation(lookLoc.yaw, lookLoc.pitch)
            }
        }

        return PathStepResult.MOVING
    }

    fun findNearestWaypointIndex(location: Location, waypoints: List<Location>): Int {
        if (waypoints.isEmpty()) return 0
        var bestIndex = 0
        var bestDistSq = Double.MAX_VALUE
        for (i in waypoints.indices) {
            val wp = waypoints[i]
            if (wp.world != null && location.world != null && wp.world != location.world) continue
            val dx = wp.x - location.x
            val dy = wp.y - location.y
            val dz = wp.z - location.z
            val distSq = dx * dx + dy * dy + dz * dz
            if (distSq < bestDistSq) {
                bestDistSq = distSq
                bestIndex = i
            }
        }
        return bestIndex
    }
}