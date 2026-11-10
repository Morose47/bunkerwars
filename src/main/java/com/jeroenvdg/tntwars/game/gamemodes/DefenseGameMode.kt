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

    private var cachedWallBoxes: List<BoundingBox> = emptyList()
    private var attackerBoxes: List<BoundingBox> = emptyList()
    private var defenderBoxes: List<BoundingBox> = emptyList()

    private val tntLastLocations = HashMap<UUID, Location>()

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
        val forbiddenItems = listOf(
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

        buildWallCache()
        val pm = Bukkit.getPluginManager()
        pm.registerEvents(this, TNTWars.instance)
    }

    private fun isDefenderTNT(tnt: TNTPrimed): Boolean {
        val team = tnt.getTeam()
        if (team != null) {
            return team == Team.Blue
        }
        // Fallback: Check if TNT spawned inside Defender territory
        val pos = tnt.location.toVector()
        return defenderBoxes.any { it.contains(pos) }
    }

    /** Determines if a location violates Defender TNT restrictions. */
    private fun isInRestrictedZone(pos: Vector): Boolean {
        // 1. Distance check to all wall regions (8-block buffer on X/Z plane)
        for (wallBox in cachedWallBoxes) {
            if (distanceToBoxXZ(pos, wallBox) <= 8.0) return true
        }

        // 2. Must remain inside Defender territory
        if (defenderBoxes.isNotEmpty()) {
            val insideDefender = defenderBoxes.any { it.contains(pos) }
            if (!insideDefender) return true
        }

        // 3. Attacker territory check (Handles nested Boxing Ring map geometry)
        // A position is in Attacker Territory ONLY if it is inside Red's box AND NOT in Blue's box
        // or Wall
        val inRed = attackerBoxes.any { it.contains(pos) }
        val inBlue = defenderBoxes.any { it.contains(pos) }
        val inWall = cachedWallBoxes.any { it.contains(pos) }
        val isAttackerTerritory = inRed && !inBlue && !inWall

        if (isAttackerTerritory) return true

        return false
    }

    private fun distanceToBoxXZ(pos: Vector, box: BoundingBox): Double {
        val dx = maxOf(box.minX - pos.x, 0.0, pos.x - box.maxX)
        val dz = maxOf(box.minZ - pos.z, 0.0, pos.z - box.maxZ)
        return sqrt(dx * dx + dz * dz)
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
            tntLastLocations[tnt.uniqueId] = currentLoc.clone()

            // Sub-tick trajectory interpolation to catch fast-moving TNT cannons
            val delta = currentPos.clone().subtract(prevPos)
            val dist = delta.length()
            val steps = maxOf(1, (dist * 2).toInt())
            val stepVec = delta.multiply(1.0 / steps)

            var shouldDelete = false
            val checkPos = prevPos.clone()
            for (i in 0..steps) {
                if (isInRestrictedZone(checkPos)) {
                    shouldDelete = true
                    break
                }
                checkPos.add(stepVec)
            }

            if (shouldDelete) {
                tnt.remove()
                tntLastLocations.remove(tnt.uniqueId)
            }
        }
    }

    override fun onTick() {
        defenderShield()

        val timeLeft = GameManager.instance.getTimeLeft()

        if ((isFirstTick || (timeLeft >= 0 && timeLeft % glowingInterval == 0)) && canGlow) {
            isFirstTick = false

            PlayerManager.instance.findUsersInTeam(Team.Blue).forEach { user ->
                applyGlowEffect(user, glowingDuration)
            }

            isGlowing = true
            glowingUntil = timeLeft - glowingDuration

            Bukkit.broadcast(
                    Textial.info.format(
                            "&9&lThe Defenders &n&bare glowing for $glowingDuration seconds!"
                    )
            )
            Soundial.playAll(Soundial.Bit)
        }

        if (timeLeft <= glowingUntil) {
            isGlowing = false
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
        onTick()
    }

    @EventHandler(priority = EventPriority.HIGH)
    open fun onTntSpawn(event: EntitySpawnEvent) {
        val tnt = event.entity as? TNTPrimed ?: return
        if (isDefenderTNT(tnt)) {
            val loc = event.location.clone()
            tntLastLocations[tnt.uniqueId] = loc

            // Instantly delete TNT if spawned inside wall buffer or restricted area
            if (isInRestrictedZone(loc.toVector())) {
                event.isCancelled = true
                tnt.remove()
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    open fun onEntityExplode(event: EntityExplodeEvent) {
        val tnt = event.entity as? TNTPrimed ?: return
        if (!isDefenderTNT(tnt)) return

        val pos = tnt.location.toVector()
        if (isInRestrictedZone(pos)) {
            event.isCancelled = true
            event.blockList().clear()
            tnt.remove()
            return
        }

        // Failsafe: Remove any wall blocks within 8 blocks of an explosion
        event.blockList().removeIf { block ->
            val vec =
                    Vector(
                            block.x.toDouble() + 0.5,
                            block.y.toDouble() + 0.5,
                            block.z.toDouble() + 0.5
                    )
            cachedWallBoxes.any { box -> distanceToBoxXZ(vec, box) <= 8.0 }
        }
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
        val maxRadius = activeMap!!.spongeRadius
        val maxBlocks = 4500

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

        if (blocksToDrain.isNotEmpty()) {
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
            sponge.setType(Material.WET_SPONGE, true)
        }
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
    }

    override fun onTimeOut() {
        GameManager.instance.endMatch(MatchEndReason.DefendersWon)
    }
}
