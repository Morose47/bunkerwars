package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.random.Random
import org.bukkit.Location
import org.bukkit.block.data.type.Slab
import org.bukkit.block.data.type.Stairs
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Mob
import org.bukkit.util.Vector

fun interface TrackWaypointProvider {
    fun getWaypoints(): List<Location>
}

enum class PathStepResult {
    MOVING,
    REACHED_EXIT,
    INVALID_PATH
}

enum class LaneSelectionMode {
    ROUND_ROBIN,
    RANDOM,
    WEIGHTED,
    NEAREST_EXIT
}

data class RouteLane(
    val id: String,
    val waypoints: List<Location>,
    val weight: Double = 1.0,
    val allowedArchetypes: Set<MobArchetype>? = null
) {
    val spawn: Location? get() = waypoints.firstOrNull()
    val exit: Location? get() = waypoints.lastOrNull()
}

class RouteSet(val lanes: List<RouteLane>) {
    private val byId: Map<String, RouteLane> = lanes.associateBy { it.id }
    private var cursor: Int = 0

    val primaryLane: RouteLane? get() = lanes.firstOrNull()

    fun lane(id: String?): RouteLane? = id?.let(byId::get)

    fun lanesFor(archetype: MobArchetype): List<RouteLane> {
        val matching = lanes.filter { lane ->
            lane.allowedArchetypes == null || archetype in lane.allowedArchetypes
        }
        return matching.ifEmpty { lanes }
    }

    fun selectLane(
        archetype: MobArchetype,
        mode: LaneSelectionMode = LaneSelectionMode.ROUND_ROBIN,
        origin: Location? = null,
        explicitLaneId: String? = null
    ): RouteLane? {
        lane(explicitLaneId)?.let { return it }
        val candidates = lanesFor(archetype)
        if (candidates.isEmpty()) return null
        if (candidates.size == 1) return candidates.first()

        return when (mode) {
            LaneSelectionMode.ROUND_ROBIN -> {
                val picked = candidates[cursor.mod(candidates.size)]
                cursor++
                picked
            }
            LaneSelectionMode.RANDOM -> candidates.random()
            LaneSelectionMode.WEIGHTED -> {
                val total = candidates.sumOf { it.weight.coerceAtLeast(0.01) }
                var roll = Random.nextDouble(total)
                candidates.firstOrNull { lane ->
                    roll -= lane.weight.coerceAtLeast(0.01)
                    roll <= 0.0
                } ?: candidates.last()
            }
            LaneSelectionMode.NEAREST_EXIT -> {
                val ref = origin ?: return candidates.first()
                candidates.minByOrNull { lane ->
                    val exit = lane.exit ?: return@minByOrNull Double.MAX_VALUE
                    if (exit.world != ref.world) Double.MAX_VALUE else exit.distanceSquared(ref)
                } ?: candidates.first()
            }
        }
    }

    companion object {
        fun single(waypoints: List<Location>, id: String = "default"): RouteSet =
            RouteSet(listOf(RouteLane(id = id, waypoints = waypoints)))
    }
}

object RouteFactory {
    /**
     * Builds a 2-spawn -> 1-exit (Y-junction) route set where both branches converge
     * onto [sharedExitTail].
     */
    fun yJunction(
        leftBranch: List<Location>,
        rightBranch: List<Location>,
        sharedExitTail: List<Location>,
        leftId: String = "spawn_left",
        rightId: String = "spawn_right",
        leftWeight: Double = 1.0,
        rightWeight: Double = 1.0
    ): RouteSet = RouteSet(
        listOf(
            RouteLane(id = leftId, waypoints = leftBranch + sharedExitTail, weight = leftWeight),
            RouteLane(id = rightId, waypoints = rightBranch + sharedExitTail, weight = rightWeight)
        )
    )
}

data class PathFollowerState(
    var waypointIndex: Int = 0,
    var laneId: String? = null
)

object Pathfinding {
    private const val DEFAULT_ARRIVAL_RADIUS = 0.9
    private const val VERTICAL_ARRIVAL_TOLERANCE = 2.25
    private const val STEP_UP_THRESHOLD = 0.65
    private const val STEP_UP_VELOCITY = 0.44
    private const val JUMP_COOLDOWN_TICKS = 9L
    private const val KNOCKBACK_BLEND_SPEED_SQ = 0.22 * 0.22
    private const val LAUNCH_OVERRIDE_SPEED_SQ = 0.85 * 0.85

    private val jumpCooldowns = ConcurrentHashMap<UUID, Long>()
    private var tickCounter = 0L

    fun tick() {
        tickCounter++
        if (tickCounter % 200L == 0L) {
            jumpCooldowns.entries.removeIf { it.value <= tickCounter }
        }
    }

    fun clearEntityState(id: UUID) {
        jumpCooldowns.remove(id)
    }

    /**
     * Legacy single-track adapter: preserves [state.waypointIndex] instead of
     * resetting via nearest-waypoint search, and avoids lookahead corner-skipping.
     */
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

        state.laneId = "default"
        state.waypointIndex = state.waypointIndex.coerceIn(0, waypoints.lastIndex)

        return stepLane(
            entity = entity,
            archetype = archetype,
            difficulty = difficulty,
            state = state,
            lane = RouteLane(id = "default", waypoints = waypoints),
            arrivalRadius = arrivalRadius,
            allowLookaheadSkip = false
        )
    }

    fun step(
        entity: LivingEntity,
        archetype: MobArchetype,
        difficulty: HoldoutDifficulty,
        state: PathFollowerState,
        routes: RouteSet,
        selectionMode: LaneSelectionMode = LaneSelectionMode.ROUND_ROBIN,
        arrivalRadius: Double = DEFAULT_ARRIVAL_RADIUS
    ): PathStepResult {
        if (!entity.isValid || entity.isDead) return PathStepResult.INVALID_PATH

        val existingLane = routes.lane(state.laneId)
        val lane = existingLane ?: routes.selectLane(
            archetype = archetype,
            mode = selectionMode,
            origin = entity.location
        )?.also { picked ->
            state.laneId = picked.id
            if (picked.waypoints.isNotEmpty() && state.waypointIndex !in picked.waypoints.indices) {
                state.waypointIndex = findNearestWaypointIndex(entity.location, picked.waypoints)
            }
        } ?: return PathStepResult.INVALID_PATH

        val isSingleLegacy = routes.lanes.size == 1 && lane.id == "default"
        return stepLane(
            entity = entity,
            archetype = archetype,
            difficulty = difficulty,
            state = state,
            lane = lane,
            arrivalRadius = arrivalRadius,
            allowLookaheadSkip = !isSingleLegacy
        )
    }

    private fun stepLane(
        entity: LivingEntity,
        archetype: MobArchetype,
        difficulty: HoldoutDifficulty,
        state: PathFollowerState,
        lane: RouteLane,
        arrivalRadius: Double,
        allowLookaheadSkip: Boolean = true
    ): PathStepResult {
        if (!entity.isValid || entity.isDead) return PathStepResult.INVALID_PATH
        val waypoints = lane.waypoints
        if (waypoints.isEmpty()) return PathStepResult.INVALID_PATH

        if (state.waypointIndex >= waypoints.size) {
            return PathStepResult.REACHED_EXIT
        }

        val current = entity.location
        val isFlying = archetype.hoverHeight > 0.0

        state.waypointIndex = advanceWaypointIndex(
            location = current,
            waypoints = waypoints,
            currentIndex = state.waypointIndex,
            lookahead = if (allowLookaheadSkip) 2 else 0,
            reachRadius = arrivalRadius,
            isFlying = isFlying,
            hoverHeight = archetype.hoverHeight
        )

        if (state.waypointIndex >= waypoints.size) {
            return PathStepResult.REACHED_EXIT
        }

        val world = entity.world
        val nextTarget = waypoints[state.waypointIndex]
        val goalY = if (isFlying) nextTarget.y + archetype.hoverHeight else nextTarget.y
        val goal = Location(world, nextTarget.x, goalY, nextTarget.z)
        val toGoal = goal.toVector().subtract(current.toVector())

        val goalDist = if (isFlying) {
            toGoal.length()
        } else {
            hypot(goal.x - current.x, goal.z - current.z)
        }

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
                val horizDelta = Vector(goal.x - current.x, 0.0, goal.z - current.z)
                val horizDir = if (horizDelta.lengthSquared() > 1e-6) horizDelta.normalize() else Vector(0.0, 0.0, 0.0)
                val desiredHoriz = horizDir.clone().multiply(moveSpeed)
                val currentVel = entity.velocity
                val horizSpeedSq = currentVel.x * currentVel.x + currentVel.z * currentVel.z

                val nextHoriz = if (horizSpeedSq > KNOCKBACK_BLEND_SPEED_SQ) {
                    Vector(
                        currentVel.x * 0.72 + desiredHoriz.x * 0.28,
                        0.0,
                        currentVel.z * 0.72 + desiredHoriz.z * 0.28
                    )
                } else {
                    desiredHoriz
                }

                val onCooldown = tickCounter < (jumpCooldowns[entity.uniqueId] ?: 0L)
                val elevationDelta = goal.y - current.y
                val stepBlocked = horizDir.lengthSquared() > 1e-6 &&
                    hasBlockingStepAhead(entity, horizDir.x, horizDir.z)

                val wantsStepUp = !onCooldown &&
                    (stepBlocked || elevationDelta > STEP_UP_THRESHOLD) &&
                    entity.isOnGround &&
                    currentVel.y <= 0.05 &&
                    horizSpeedSq <= LAUNCH_OVERRIDE_SPEED_SQ

                val nextY = when {
                    wantsStepUp -> {
                        jumpCooldowns[entity.uniqueId] = tickCounter + JUMP_COOLDOWN_TICKS
                        STEP_UP_VELOCITY
                    }
                    currentVel.y > 0.05 -> currentVel.y * 0.90
                    currentVel.y < -0.5 -> currentVel.y
                    else -> currentVel.y.coerceAtMost(0.0)
                }
                entity.velocity = Vector(nextHoriz.x, nextY, nextHoriz.z)

                runCatching {
                    (entity as? Mob)?.pathfinder?.moveTo(goal, difficulty.speedMultiplier.coerceAtLeast(0.8))
                }
            }

            val lookY = if (isFlying) goal.y - current.y else (goal.y - current.y).coerceIn(-1.5, 1.5)
            val lookDir = Vector(goal.x - current.x, lookY, goal.z - current.z)
            if (lookDir.lengthSquared() > 1e-4) {
                val lookLoc = current.clone().setDirection(lookDir)
                entity.setRotation(lookLoc.yaw, lookLoc.pitch)
            }
        }

        return PathStepResult.MOVING
    }

    private fun isRampBlock(data: org.bukkit.block.data.BlockData): Boolean =
        data is Stairs || data is Slab

    private fun hasBlockingStepAhead(entity: LivingEntity, dirX: Double, dirZ: Double): Boolean {
        val world = entity.world
        val loc = entity.location
        val perpX = -dirZ
        val perpZ = dirX
        val lateralOffsets = doubleArrayOf(0.0, -0.35, 0.35)

        for (offset in lateralOffsets) {
            val probeX = loc.x + dirX * 0.75 + perpX * offset
            val probeZ = loc.z + dirZ * 0.75 + perpZ * offset
            val bx = Location.locToBlock(probeX)
            val bz = Location.locToBlock(probeZ)
            val by = loc.blockY

            val footBlock = world.getBlockAt(bx, by, bz)
            if (isRampBlock(footBlock.blockData)) continue

            val aboveFoot = world.getBlockAt(bx, by + 1, bz)
            val headClearance = world.getBlockAt(bx, by + 2, bz)

            val footBlocked = !footBlock.isPassable && !footBlock.isLiquid
            val stepOpen = aboveFoot.isPassable || aboveFoot.isLiquid
            val headOpen = headClearance.isPassable || headClearance.isLiquid

            if (footBlocked && stepOpen && headOpen) {
                return true
            }
        }
        return false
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

    fun advanceWaypointIndex(
        location: Location,
        waypoints: List<Location>,
        currentIndex: Int,
        lookahead: Int = 3,
        reachRadius: Double = DEFAULT_ARRIVAL_RADIUS,
        isFlying: Boolean = false,
        hoverHeight: Double = 0.0
    ): Int {
        if (waypoints.isEmpty()) return 0
        var idx = currentIndex.coerceIn(0, waypoints.size)
        if (idx >= waypoints.size) return waypoints.size

        fun isReached(wp: Location): Boolean {
            if (wp.world != null && location.world != null && wp.world != location.world) return false
            val targetY = if (isFlying) wp.y + hoverHeight else wp.y
            val dx = wp.x - location.x
            val dy = targetY - location.y
            val dz = wp.z - location.z
            return if (isFlying) {
                sqrt(dx * dx + dy * dy + dz * dz) <= reachRadius
            } else {
                hypot(dx, dz) <= reachRadius && abs(dy) <= VERTICAL_ARRIVAL_TOLERANCE
            }
        }

        while (idx < waypoints.size && isReached(waypoints[idx])) {
            idx++
        }
        if (idx >= waypoints.size) return waypoints.size
        if (lookahead <= 0) return idx

        val windowEnd = (idx + lookahead).coerceAtMost(waypoints.lastIndex)
        var bestIdx = idx
        var bestDistSq = distanceSqToWaypoint(location, waypoints[idx], isFlying, hoverHeight)

        for (i in (idx + 1)..windowEnd) {
            val dSq = distanceSqToWaypoint(location, waypoints[i], isFlying, hoverHeight)
            if (dSq < bestDistSq * 0.75) {
                bestDistSq = dSq
                bestIdx = i
            }
        }
        return bestIdx
    }

    private fun distanceSqToWaypoint(
        location: Location,
        wp: Location,
        isFlying: Boolean,
        hoverHeight: Double
    ): Double {
        if (wp.world != null && location.world != null && wp.world != location.world) return Double.MAX_VALUE
        val targetY = if (isFlying) wp.y + hoverHeight else wp.y
        val dx = wp.x - location.x
        val dy = targetY - location.y
        val dz = wp.z - location.z
        return if (isFlying) dx * dx + dy * dy + dz * dz else dx * dx + dz * dz
    }
}