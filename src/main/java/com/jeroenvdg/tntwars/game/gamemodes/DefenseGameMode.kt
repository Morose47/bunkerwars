package com.jeroenvdg.tntwars.game.gamemodes

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Gamemode
import com.jeroenvdg.tntwars.game.MatchEndReason
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getTeam
import com.jeroenvdg.tntwars.managers.mapManager.RegionType
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import java.util.LinkedList
import java.util.Queue
import java.util.UUID
import kotlin.comparisons.maxOf
import kotlin.math.sqrt
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.data.Waterlogged
import org.bukkit.entity.Player
import org.bukkit.entity.TNTPrimed
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockPistonExtendEvent
import org.bukkit.event.block.BlockPistonRetractEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.block.SpongeAbsorbEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.event.entity.EntitySpawnEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryType
import org.bukkit.util.BoundingBox
import org.bukkit.util.Vector

abstract class DefenseGameMode : Gamemode, Listener {
    var activeMap: TNTWarsMap? = null
    var matchWorld: World? = null

    open var canGlow = false
    open val glowingInterval = 120
    open val glowingDuration = 45
    open var isFirstTick = true
    open var isGlowing = false
    open var glowingUntil = 0
    private var nextGlowStartTime = -1
    private var lastPreGlowWarningSec = -1
    private var lastEndGlowWarningSec = -1

    private val wallBufferBlocks = 1.5
    private val tntHalfWidth = 0.49

    private var cachedWallBoxes: List<BoundingBox> = emptyList()
    private var attackerBoxes: List<BoundingBox> = emptyList()
    private var defenderBoxes: List<BoundingBox> = emptyList()

    private val tntLastLocations = HashMap<UUID, Location>()
    private val driedOnceLocations = HashSet<Location>()
    private val pendingDryTasks = HashMap<Location, Int>()

    private val cartesianFaces =
            arrayOf(
                    BlockFace.UP,
                    BlockFace.DOWN,
                    BlockFace.NORTH,
                    BlockFace.SOUTH,
                    BlockFace.EAST,
                    BlockFace.WEST
            )

    override fun canAccessItem(team: Team?, item: Material): Boolean {
        val forbiddenItems =
                listOf(
                        Material.TNT_MINECART,
                        Material.RED_CONCRETE,
                        Material.SULFUR_CUBE_SPAWN_EGG,
                        Material.SULFUR
                )
        if (item in forbiddenItems) {
            return team != Team.Blue
        }
        return true
    }

    fun buildWallCache() {
        val map = activeMap ?: return
        val walls = map.regions.filter { it.type == RegionType.Wall }

        // 1. Core Wall Boxes
        cachedWallBoxes =
                walls.mapNotNull { mapRegion ->
                    mapRegion.region?.let { r ->
                        val min = r.minimumPoint
                        val max = r.maximumPoint
                        BoundingBox(
                                minOf(min.x, max.x).toDouble(),
                                -64.0,
                                minOf(min.z, max.z).toDouble(),
                                maxOf(min.x, max.x).toDouble() + 1.0,
                                320.0,
                                maxOf(min.z, max.z).toDouble() + 1.0
                        )
                    }
                }

        // 2. Attacker (Red) Region Boxes
        attackerBoxes =
                map.teams[Team.Red]?.teamRegion?.let { r ->
                    val min = r.minimumPoint
                    val max = r.maximumPoint
                    listOf(
                            BoundingBox(
                                    minOf(min.x, max.x).toDouble(),
                                    -64.0,
                                    minOf(min.z, max.z).toDouble(),
                                    maxOf(min.x, max.x).toDouble() + 1.0,
                                    320.0,
                                    maxOf(min.z, max.z).toDouble() + 1.0
                            )
                    )
                }
                        ?: emptyList()

        // 3. Defender (Blue) Region Boxes
        defenderBoxes =
                map.teams[Team.Blue]?.teamRegion?.let { r ->
                    val min = r.minimumPoint
                    val max = r.maximumPoint
                    listOf(
                            BoundingBox(
                                    minOf(min.x, max.x).toDouble(),
                                    -64.0,
                                    minOf(min.z, max.z).toDouble(),
                                    maxOf(min.x, max.x).toDouble() + 1.0,
                                    320.0,
                                    maxOf(min.z, max.z).toDouble() + 1.0
                            )
                    )
                }
                        ?: emptyList()
    }

    override fun onStart(map: TNTWarsMap, world: World) {
        this.activeMap = map
        this.matchWorld = world
        this.nextGlowStartTime = -1
        this.lastPreGlowWarningSec = -1
        this.lastEndGlowWarningSec = -1

        buildWallCache()
        val pm = Bukkit.getPluginManager()
        pm.registerEvents(this, TNTWars.instance)
    }

    private fun isDefenderTNT(tnt: TNTPrimed): Boolean {
        val team = tnt.getTeam()
        if (team != null) {
            return team == Team.Blue
        }
        val pos = tnt.location.toVector()
        return defenderBoxes.any { it.contains(pos) }
    }

    /** True if a position is inside Attacker territory (excluding Blue and Wall boxes). */
    private fun isInAttackerTerritory(pos: Vector): Boolean {
        val inRed = attackerBoxes.any { it.contains(pos) }
        val inBlue = defenderBoxes.any { it.contains(pos) }
        val inWall = cachedWallBoxes.any { it.contains(pos) }
        return inRed && !inBlue && !inWall
    }

    private fun isNearWallBuffer(pos: Vector): Boolean {
        return cachedWallBoxes.any { box -> distanceToBoxXZ(pos, box) <= wallBufferBlocks }
    }

    private fun distanceToBoxXZ(pos: Vector, box: BoundingBox): Double {
        val dx = maxOf(box.minX - pos.x, 0.0, pos.x - box.maxX)
        val dz = maxOf(box.minZ - pos.z, 0.0, pos.z - box.maxZ)
        return sqrt(dx * dx + dz * dz)
    }

    /**
     * Stops defender TNT at the Blue-facing side of any wall it hits or passes through, zeroing
     * horizontal velocity on the blocked axis while keeping vertical motion.
     */
    private fun stopAtBlueSideOfWall(tnt: TNTPrimed, prevPos: Vector, nextPos: Vector): Boolean {
        for (wallBox in cachedWallBoxes) {
            val hitZone = wallBox.clone().expand(tntHalfWidth, 0.0, tntHalfWidth)
            val crossedX =
                    (prevPos.x < wallBox.minX && nextPos.x >= wallBox.minX) ||
                            (prevPos.x > wallBox.maxX && nextPos.x <= wallBox.maxX)
            val crossedZ =
                    (prevPos.z < wallBox.minZ && nextPos.z >= wallBox.minZ) ||
                            (prevPos.z > wallBox.maxZ && nextPos.z <= wallBox.maxZ)

            if (!hitZone.contains(nextPos) && !crossedX && !crossedZ) continue

            val vel = tnt.velocity.clone()
            var targetX = nextPos.x
            var targetZ = nextPos.z

            // Clamp to the Blue-facing edge of the wall box
            if (prevPos.x <= wallBox.minX && nextPos.x >= wallBox.minX - tntHalfWidth) {
                targetX = wallBox.minX - tntHalfWidth - 0.02
                vel.x = 0.0
            } else if (prevPos.x >= wallBox.maxX && nextPos.x <= wallBox.maxX + tntHalfWidth) {
                targetX = wallBox.maxX + tntHalfWidth + 0.02
                vel.x = 0.0
            }

            if (prevPos.z <= wallBox.minZ && nextPos.z >= wallBox.minZ - tntHalfWidth) {
                targetZ = wallBox.minZ - tntHalfWidth - 0.02
                vel.z = 0.0
            } else if (prevPos.z >= wallBox.maxZ && nextPos.z <= wallBox.maxZ + tntHalfWidth) {
                targetZ = wallBox.maxZ + tntHalfWidth + 0.02
                vel.z = 0.0
            }

            // Fallback if already inside or in attacker territory without a clear prior edge
            if (targetX == nextPos.x && targetZ == nextPos.z) {
                if (wallBox.contains(nextPos) || isInAttackerTerritory(nextPos)) {
                    targetX =
                            if (nextPos.x < wallBox.centerX) wallBox.minX - tntHalfWidth - 0.02
                            else wallBox.maxX + tntHalfWidth + 0.02
                    targetZ =
                            if (nextPos.z < wallBox.centerZ) wallBox.minZ - tntHalfWidth - 0.02
                            else wallBox.maxZ + tntHalfWidth + 0.02
                    vel.x = 0.0
                    vel.z = 0.0
                }
            }

            tnt.teleport(
                    Location(
                            tnt.world,
                            targetX,
                            nextPos.y,
                            targetZ,
                            tnt.location.yaw,
                            tnt.location.pitch
                    )
            )
            tnt.velocity = vel
            return true
        }

        return false
    }

    fun defenderShield() {
        val world = matchWorld ?: return
        val tntEntities = world.getEntitiesByClass(TNTPrimed::class.java)
        if (tntEntities.isEmpty()) return

        tntLastLocations.keys.retainAll(tntEntities.map { it.uniqueId }.toSet())

        for (tnt in tntEntities) {
            if (!tnt.isValid) continue
            if (!isDefenderTNT(tnt)) continue

            val currentLoc = tnt.location
            val currentPos = currentLoc.toVector()
            val prevLoc = tntLastLocations[tnt.uniqueId] ?: currentLoc
            val prevPos = prevLoc.toVector()

            // Sub-tick trajectory interpolation so fast TNT never skips past a wall
            val delta = currentPos.clone().subtract(prevPos)
            val dist = delta.length()
            val steps = maxOf(1, (dist * 4).toInt())
            val stepVec = delta.multiply(1.0 / steps)

            var hitWall = false
            var lastSafePos = prevPos.clone()
            val checkPos = prevPos.clone()

            for (i in 1..steps) {
                checkPos.add(stepVec)
                if (stopAtBlueSideOfWall(tnt, lastSafePos, checkPos)) {
                    hitWall = true
                    break
                }
                lastSafePos = checkPos.clone()
            }

            // Extra safeguard: if defender TNT ever ends up in attacker territory, snap back to
            // Blue side
            if (!hitWall && isInAttackerTerritory(currentPos)) {
                stopAtBlueSideOfWall(tnt, prevPos, currentPos)
                hitWall = true
            }

            tntLastLocations[tnt.uniqueId] =
                    if (hitWall) tnt.location.clone() else currentLoc.clone()
        }
    }

    private fun computeNextGlowTime(currentGlowTime: Int): Int {
        val next = currentGlowTime - glowingInterval
        return if (next >= 0) next else -1
    }

    override fun onTick() {
        defenderShield()

        val timeLeft = GameManager.instance.getTimeLeft()
        if (!canGlow || timeLeft < 0) return

        if (isFirstTick || (nextGlowStartTime >= 0 && timeLeft <= nextGlowStartTime)) {
            val triggerTime = if (isFirstTick) timeLeft else nextGlowStartTime
            isFirstTick = false
            lastPreGlowWarningSec = -1
            lastEndGlowWarningSec = -1

            val activeDuration = minOf(glowingDuration, triggerTime)
            if (activeDuration > 0) {
                PlayerManager.instance.findUsersInTeam(Team.Blue).forEach { user ->
                    applyGlowEffect(user, activeDuration)
                }

                isGlowing = true
                glowingUntil = triggerTime - activeDuration
            } else {
                isGlowing = false
                glowingUntil = 0
            }

            nextGlowStartTime = computeNextGlowTime(triggerTime)

            Bukkit.broadcast(
                    Textial.info.format(
                            "&9&lThe Defenders &n&bare glowing for $activeDuration seconds!"
                    )
            )
            Soundial.playAll(Soundial.PlayersGlowing)
        }

        // 5-second countdown before glow starts
        if (!isGlowing && nextGlowStartTime >= 0) {
            val secondsUntilGlow = timeLeft - nextGlowStartTime
            if (secondsUntilGlow in 1..5 && secondsUntilGlow != lastPreGlowWarningSec) {
                lastPreGlowWarningSec = secondsUntilGlow
                Bukkit.broadcast(
                        Textial.info.format(
                                "&9&lDefender Glow &7starts in &e&l${secondsUntilGlow}s&7!"
                        )
                )
                Soundial.playAll(Soundial.Countdown)
            }
        }

        // 5-second warning before glow ends
        if (isGlowing) {
            val secondsRemaining = timeLeft - glowingUntil
            if (secondsRemaining in 1..5 && secondsRemaining != lastEndGlowWarningSec) {
                lastEndGlowWarningSec = secondsRemaining
                Bukkit.broadcast(
                        Textial.info.format(
                                "&9&lDefender Glow &7ends in &e&l${secondsRemaining}s&7!"
                        )
                )
                Soundial.playAll(Soundial.Countdown)
            }

            if (timeLeft <= glowingUntil) {
                isGlowing = false
                lastEndGlowWarningSec = -1
            }
        }
    }

    fun applyGlow(user: TNTWarsPlayer) {
        if (!isGlowing) return
        if (user.team != Team.Blue) return

        val timeLeft = GameManager.instance.getTimeLeft()
        val seconds = timeLeft - glowingUntil

        if (seconds > 0) {
            applyGlowEffect(user, seconds)
        }
    }

    fun removeGlow(user: TNTWarsPlayer) {
        if (!isGlowing) return
        if (user.team != Team.Blue) return

        user.bukkitPlayer.removePotionEffect(org.bukkit.potion.PotionEffectType.GLOWING)
    }

    fun applyGlowEffect(user: TNTWarsPlayer, durationSeconds: Int) {
        user.bukkitPlayer.addPotionEffect(
                org.bukkit.potion.PotionEffect(
                        org.bukkit.potion.PotionEffectType.GLOWING,
                        durationSeconds * 20,
                        0,
                        false,
                        false
                )
        )
    }

    override fun onGracePeriodEnd() {
        canGlow = true
        isFirstTick = true
        onTick()
    }

    @EventHandler(priority = EventPriority.HIGH)
    open fun onTntSpawn(event: EntitySpawnEvent) {
        val tnt = event.entity as? TNTPrimed ?: return
        if (!isDefenderTNT(tnt)) return

        val loc = event.location.clone()
        val pos = loc.toVector()
        tntLastLocations[tnt.uniqueId] = loc

        if (isInAttackerTerritory(pos)) {
            event.isCancelled = true
            tnt.remove()
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    open fun onEntityExplode(event: EntityExplodeEvent) {
        val tnt = event.entity as? TNTPrimed ?: return
        if (!isDefenderTNT(tnt)) return

        val pos = tnt.location.toVector()
        if (isInAttackerTerritory(pos)) {
            event.isCancelled = true
            event.blockList().clear()
            tnt.remove()
            return
        }

        // Prevent defender explosions from breaking blocks inside the wall buffer
        event.blockList().removeIf { block ->
            val vec =
                    Vector(
                            block.x.toDouble() + 0.5,
                            block.y.toDouble() + 0.5,
                            block.z.toDouble() + 0.5
                    )
            isNearWallBuffer(vec)
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onSpongeBroken(event: BlockBreakEvent) {
        val type = event.block.type
        if (type == Material.SPONGE || type == Material.WET_SPONGE) {
            val loc = event.block.location.toBlockLocation()
            cancelDryTask(loc)
            driedOnceLocations.remove(loc)
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onPistonExtend(event: BlockPistonExtendEvent) {
        migrateMovingSponges(event.blocks.map { it.location.toBlockLocation() }, event.direction)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onPistonRetract(event: BlockPistonRetractEvent) {
        migrateMovingSponges(event.blocks.map { it.location.toBlockLocation() }, event.direction)
    }

    private fun migrateMovingSponges(oldLocations: List<Location>, direction: BlockFace) {
        for (oldLoc in oldLocations) {
            val block = oldLoc.block
            if (block.type != Material.SPONGE && block.type != Material.WET_SPONGE) continue

            val newLoc =
                    oldLoc.clone()
                            .add(
                                    direction.modX.toDouble(),
                                    direction.modY.toDouble(),
                                    direction.modZ.toDouble()
                            )
                            .toBlockLocation()

            val wasDriedOnce = driedOnceLocations.remove(oldLoc)
            if (wasDriedOnce) {
                driedOnceLocations.add(newLoc)
            }

            val existingTaskId = pendingDryTasks.remove(oldLoc)
            if (existingTaskId != null) {
                Bukkit.getScheduler().cancelTask(existingTaskId)
                if (!wasDriedOnce) {
                    scheduleDryOnce(newLoc, 40L)
                }
            } else if (block.type == Material.WET_SPONGE && !wasDriedOnce) {
                scheduleDryOnce(newLoc, 40L)
            }
        }
    }

    private fun cancelDryTask(location: Location) {
        pendingDryTasks.remove(location)?.let { taskId -> Bukkit.getScheduler().cancelTask(taskId) }
    }

    @EventHandler
    fun onSpongeAbsorb(event: SpongeAbsorbEvent) {
        event.isCancelled = true
        executeCustomAbsorb(event.block)
    }

    @EventHandler
    fun onSpongePlace(event: BlockPlaceEvent) {
        if (event.block.type == Material.SPONGE) {
            executeCustomAbsorb(event.block)
        }
    }

    fun executeCustomAbsorb(sponge: Block) {
        val baseRadius = activeMap?.spongeRadius ?: return
        val halfRadius = maxOf(1, baseRadius / 2)
        val maxBlocks = 4500

        val totalDrained =
                drainPass(sponge, baseRadius, maxBlocks) + drainPass(sponge, halfRadius, maxBlocks)

        if (totalDrained > 0) {
            val loc = sponge.location.toBlockLocation()
            sponge.setType(Material.WET_SPONGE, true)

            if (loc !in driedOnceLocations && loc !in pendingDryTasks) {
                scheduleDryOnce(loc, 40L)
            }
        }
    }

    private fun scheduleDryOnce(location: Location, delayTicks: Long) {
        cancelDryTask(location)
        val task =
                Bukkit.getScheduler()
                        .runTaskLater(
                                TNTWars.instance,
                                Runnable {
                                    pendingDryTasks.remove(location)
                                    val block = location.block
                                    if (block.type == Material.WET_SPONGE &&
                                                    driedOnceLocations.add(location)
                                    ) {
                                        block.setType(Material.SPONGE, true)
                                    }
                                },
                                delayTicks
                        )
        pendingDryTasks[location] = task.taskId
    }

    private fun drainPass(sponge: Block, maxRadius: Int, maxBlocks: Int): Int {
        val queue: Queue<Block> = LinkedList()
        val visited = HashSet<Block>()
        val blocksToDrain = ArrayList<Block>()

        for (face in cartesianFaces) {
            queue.add(sponge.getRelative(face))
        }

        while (queue.isNotEmpty() && blocksToDrain.size < maxBlocks) {
            val current = queue.poll()
            if (!visited.add(current)) continue

            val distance =
                    kotlin.math.abs(current.x - sponge.x) +
                            kotlin.math.abs(current.y - sponge.y) +
                            kotlin.math.abs(current.z - sponge.z)

            if (distance > maxRadius) continue

            val blockData = current.blockData
            val isLiquid = current.type == Material.WATER || current.type == Material.BUBBLE_COLUMN
            val isWaterlogged = blockData is Waterlogged && blockData.isWaterlogged
            val isSolid = current.type.isSolid

            // 1. Drain pure water, bubble columns, or waterlogged wall blocks on the boundary
            if (isLiquid || isWaterlogged) {
                blocksToDrain.add(current)
            }

            // 2. STRICT PROPAGATION: Only continue searching through open fluid blocks.
            // Solid wall blocks (even waterlogged slabs/stairs) block search propagation
            // completely.
            if (isLiquid && !isSolid) {
                for (face in cartesianFaces) {
                    queue.add(current.getRelative(face))
                }
            }
        }

        if (blocksToDrain.isEmpty()) return 0

        blocksToDrain.forEach { block ->
            val data = block.blockData

            when {
                block.type == Material.WATER || block.type == Material.BUBBLE_COLUMN -> {
                    block.setType(Material.AIR, true)
                }
                data is Waterlogged && data.isWaterlogged -> {
                    data.isWaterlogged = false
                    block.setBlockData(data, true)
                }
            }
        }

        return blocksToDrain.size
    }

    @EventHandler
    open fun onInventoryClick(event: InventoryClickEvent) {
        val view = event.view
        if (view.topInventory.type == InventoryType.DISPENSER) {
            val isDispenserSlot = event.rawSlot < view.topInventory.size

            if (isDispenserSlot) {
                val clickedItem = event.currentItem
                val bukkitPlayer = event.whoClicked as? Player ?: return
                val player = PlayerManager.instance.get(bukkitPlayer)

                if (clickedItem != null && clickedItem.type == Material.TNT) {
                    if (player?.team == Team.Blue) {
                        event.isCancelled = true
                        Soundial.play(bukkitPlayer, Soundial.Harp)
                        bukkitPlayer.sendMessage(
                                "§cYou are not allowed to take TNT out of dispensers!"
                        )
                        return
                    }
                }
            }
        }
    }

    override fun onEnd() {
        HandlerList.unregisterAll(this)
        matchWorld = null
        activeMap = null
        tntLastLocations.clear()
        driedOnceLocations.clear()
        pendingDryTasks.values.forEach { taskId -> Bukkit.getScheduler().cancelTask(taskId) }
        pendingDryTasks.clear()
    }

    override fun onTimeOut() {
        GameManager.instance.endMatch(MatchEndReason.DefendersWon)
    }
}