package com.jeroenvdg.tntwars.listeners

import com.jeroenvdg.minigame_utilities.intersects
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getOwner
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getTeam
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.setOwner
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.setTeam
import com.jeroenvdg.tntwars.managers.mapManager.ActiveMap
import com.jeroenvdg.tntwars.managers.mapManager.RegionType
import com.sk89q.worldedit.bukkit.BukkitAdapter
import com.sk89q.worldedit.math.BlockVector3
import com.sk89q.worldedit.regions.CuboidRegion
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.entity.EntityType
import org.bukkit.entity.EntityType.WIND_CHARGE
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.*
import org.bukkit.event.entity.EntityChangeBlockEvent
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.util.Vector

class BlockListener : Listener {

    // Tracks locations currently in transit during the 4-tick MOVING_PISTON animation
    private val pendingTransitions = HashMap<Location, Pair<Team?, String?>>()

    @EventHandler
    private fun onBlockPlaced(event: BlockPlaceEvent) {
        val user = TNTWars.instance.playerManager.get(event.player) ?: return
        if (user.team.isSpectatorTeam) {
            event.isCancelled = true
            return
        }

        val block = event.blockPlaced
        if (isBlockInRegion(block.location, TNTWars.instance.gameManager.activeMap)) {
            event.isCancelled = true
            return
        }

        user.onBlockPlaced.invoke(event)
        if (event.isCancelled) return

        val material = block.type

        val specialBlocks =
                setOf(
                        Material.TNT,
                        Material.DISPENSER,
                        Material.PISTON,
                        Material.STICKY_PISTON,
                        Material.REDSTONE_BLOCK,
                        Material.TNT_MINECART,
                        Material.SLIME_BLOCK,
                        Material.HONEY_BLOCK,
                        Material.SPONGE,
                        Material.RAIL,
                        Material.POWERED_RAIL,
                        Material.ACTIVATOR_RAIL,
                        Material.DETECTOR_RAIL,
                        Material.FURNACE_MINECART,
                        Material.OBSERVER
                )

        val isSpecial = material in specialBlocks
        if (!isSpecial) return

        event.block.setOwner(event.player)
        event.block.setTeam(user.team)
    }

    @EventHandler
    private fun onBlockBreak(event: BlockBreakEvent) {
        val map = TNTWars.instance.gameManager.activeMap
        if (!isBlockInRegion(event.block.location, map)) return
        val player = event.player
        val location = event.block.location.clone()
        location.y = location.y + 1
        if (TNTWars.instance.server.onlinePlayers
                        .filter { it.name != player.name && it in location.getNearbyPlayers(1.0) }
                        .any { it.location.toBlockLocation() == location.toBlockLocation() }
        ) {
            player.sendMessage(
                    Component.text("You cannot break blocks under your teammate")
                            .color(NamedTextColor.RED)
            )
        }
        event.isCancelled = true
    }

    @EventHandler
    private fun onLiquidFlowEvent(event: BlockFromToEvent) {
        val block = event.toBlock
        if (block.type != Material.AIR) return
        val map = GameManager.instance.activeMap
        if (map.managedWorld.world != block.world) return
        if (block.location.y > GameManager.instance.activeMap.voidHeight) return
        event.isCancelled = true
    }

    @EventHandler
    private fun onBlockPush(event: BlockPistonExtendEvent) {
        val map = TNTWars.instance.gameManager.activeMap
        val directionVector = event.direction.direction

        for (block in event.blocks.plus(event.block)) {
            if (!isVectorInRegion(block.location.toVector().add(directionVector), map) &&
                            !isBlockInRegion(block.location, map)
            ) {
                continue
            }
            event.isCancelled = true
            return
        }

        val transitions =
                event.blocks.mapNotNull { block ->
                    val bTeam = block.getTeam()
                    val bOwner = block.getOwner()
                    if (bTeam == null && bOwner == null) null
                    else {
                        val srcLoc = block.location.clone()
                        val targetLoc = srcLoc.clone().add(directionVector)
                        Triple(srcLoc, targetLoc, Pair(bTeam, bOwner))
                    }
                }

        if (transitions.isNotEmpty()) {
            for (trans in transitions) {
                pendingTransitions[trans.first] = trans.third
                pendingTransitions[trans.second] = trans.third
            }

            org.bukkit.Bukkit.getScheduler()
                    .runTaskLater(
                            TNTWars.instance,
                            Runnable {
                                for (trans in transitions) {
                                    val nextBlock = trans.second.block
                                    if (trans.third.first != null)
                                            nextBlock.setTeam(trans.third.first!!)
                                    if (trans.third.second != null)
                                            nextBlock.setOwner(trans.third.second!!)

                                    pendingTransitions.remove(trans.first)
                                    pendingTransitions.remove(trans.second)
                                }
                            },
                            4L
                    )
        }
    }

    @EventHandler
    private fun onBlockPull(event: BlockPistonRetractEvent) {
        val map = TNTWars.instance.gameManager.activeMap
        val pullDirection = event.direction.oppositeFace.direction

        for (block in event.blocks) {
            if (!isVectorInRegion(block.location.toVector().add(pullDirection), map) &&
                            !isBlockInRegion(block.location, map)
            ) {
                continue
            }
            event.isCancelled = true
            return
        }

        val transitions =
                event.blocks.mapNotNull { block ->
                    val bTeam = block.getTeam()
                    val bOwner = block.getOwner()
                    if (bTeam == null && bOwner == null) null
                    else {
                        val srcLoc = block.location.clone()
                        val targetLoc = srcLoc.clone().add(pullDirection)
                        Triple(srcLoc, targetLoc, Pair(bTeam, bOwner))
                    }
                }

        if (transitions.isNotEmpty()) {
            for (trans in transitions) {
                pendingTransitions[trans.first] = trans.third
                pendingTransitions[trans.second] = trans.third
            }

            org.bukkit.Bukkit.getScheduler()
                    .runTaskLater(
                            TNTWars.instance,
                            Runnable {
                                for (trans in transitions) {
                                    val nextBlock = trans.second.block
                                    if (trans.third.first != null)
                                            nextBlock.setTeam(trans.third.first!!)
                                    if (trans.third.second != null)
                                            nextBlock.setOwner(trans.third.second!!)

                                    pendingTransitions.remove(trans.first)
                                    pendingTransitions.remove(trans.second)
                                }
                            },
                            4L
                    )
        }
    }

    @EventHandler
    private fun onEntityChaneToBlock(event: EntityChangeBlockEvent) {
        val map = TNTWars.instance.gameManager.activeMap
        if (!isBlockInRegion(event.block.location, map)) return
        event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.LOWEST)
    private fun onTNTKaboom(event: BlockExplodeEvent) {
        event.yield = 0f

        val block = event.block
        if (handleExplosion(block.getTeam(), block.getOwner(), block.location, event.blockList())) {
            event.isCancelled = true
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    private fun onTNTExploded(event: EntityExplodeEvent) {
        if (event.getEntityType() == WIND_CHARGE) {
            return
        }

        val entity = event.entity

        val map = GameManager.instance.activeMap
        val team = entity.getTeam()
        val owner = entity.getOwner()

        if (map.tntStrength < 0 ||
                        (team != null && map.teamRegions[team]?.intersects(entity.location) == true)
        ) {
            event.yield = 0f
            if (handleExplosion(team, owner, entity.location, event.blockList())) {
                event.isCancelled = true
            }
            return
        }

        val block = entity.location.block
        if (team != null) block.setTeam(team)
        if (owner != null) block.setOwner(owner)

        event.isCancelled = true
        event.location.world.createExplosion(event.location, map.tntStrength)
    }

    @EventHandler
    fun onWaterFreeze(event: BlockFormEvent) {
        if (event.newState.type == Material.ICE) {
            event.isCancelled = true
        }
    }

    @EventHandler
    fun onMinecartFriendlyFire(event: EntityDamageByEntityEvent) {
        val victim = event.entity

        if (victim.type != EntityType.TNT_MINECART) return

        if (event.cause != EntityDamageEvent.DamageCause.ENTITY_EXPLOSION &&
                        event.cause != EntityDamageEvent.DamageCause.BLOCK_EXPLOSION
        ) {
            return
        }

        val damager = event.damager

        val victimTeam = victim.getTeam()
        val damagerTeam = damager.getTeam()

        if (victimTeam != null && victimTeam == damagerTeam) {
            val victimOwner = victim.getOwner()
            val damagerOwner = damager.getOwner()

            if (victimOwner != null && victimOwner == damagerOwner) {
                return
            }

            event.isCancelled = true
        }
    }

    private fun isBlockInRegion(location: Location, map: ActiveMap): Boolean {
        val point = BukkitAdapter.adapt(location).toBlockPoint()
        return isBlockPointInRegion(point, map)
    }

    private fun isVectorInRegion(vector: Vector, map: ActiveMap): Boolean {
        val point = BlockVector3.at(vector.x, vector.y, vector.z)
        return isBlockPointInRegion(point, map)
    }

    private fun isBlockPointInRegion(point: BlockVector3, map: ActiveMap): Boolean {
        for (mapRegion in map.protectedRegions) {
            val region = mapRegion.region ?: continue
            if (!region.intersects(point)) continue
            return true
        }
        return false
    }

    private fun handleExplosion(
            team: Team?,
            owner: String?,
            center: Location,
            blocklist: MutableList<Block>
    ): Boolean {
        val mapData = GameManager.instance.activeMap.getMapData()
        val wallRegions = mapData.regions.filter { it.type == RegionType.Wall }

        fun isWall(loc: Location): Boolean {
            val vector = BukkitAdapter.adapt(loc).toBlockPoint()
            return wallRegions.any { mapRegion ->
                val region = mapRegion.region ?: return@any false
                region.contains(vector)
            }
        }

        // 1. GRACE PERIOD & PROTECTED MAP REGIONS
        val tntBounds = CuboidRegion.fromCenter(BukkitAdapter.adapt(center).toBlockPoint(), 7)
        val mapRegions = GameManager.instance.activeMap.protectedRegions

        for (mapRegion in mapRegions) {
            val region = mapRegion.region ?: continue
            if (!region.intersects(tntBounds)) continue

            blocklist.removeIf { region.intersects(it.location) }

            if (blocklist.isEmpty()) {
                return false
            }
        }

        // 2. PER-BLOCK OWNERSHIP & TERRITORY EVALUATION
        if (team != null) {
            if (team.isSpectatorTeam) return true

            val teamRegionCache =
                    GameManager.instance.activeMap.teamRegions.entries.mapNotNull { entry ->
                        val region = entry.value ?: return@mapNotNull null
                        val min = region.minimumPoint
                        val max = region.maximumPoint
                        val volume =
                                Math.abs(max.x - min.x).toLong() *
                                        Math.abs(max.y - min.y).toLong() *
                                        Math.abs(max.z - min.z).toLong()
                        Triple(entry.key, region, volume)
                    }

            blocklist.removeIf { block ->
                if (isWall(block.location)) return@removeIf false

                val vector = BukkitAdapter.adapt(block.location).toBlockPoint()

                val territoryTeam =
                        teamRegionCache
                                .filter { it.second.contains(vector) }
                                .minByOrNull { it.third }
                                ?.first

                // Retrieve block ownership (PDC first, then pending 4-tick transition fallback)
                val pending = pendingTransitions[block.location]
                val bTeam = block.getTeam() ?: pending?.first
                val bOwner = block.getOwner() ?: pending?.second

                // ------------------------------------------------------------------
                // A. ENEMY BLOCKS (Belonging to a different team than the TNT owner)
                // ------------------------------------------------------------------
                if (bTeam != null && bTeam != team) {
                    return@removeIf false // Destroy enemy blocks everywhere!
                }

                // ------------------------------------------------------------------
                // B. FRIENDLY BLOCKS (Belonging to the same team as the TNT owner)
                // ------------------------------------------------------------------
                if (bTeam == team) {
                    // Friendly TNT should always detonate/chain react
                    if (block.type == Material.TNT) {
                        return@removeIf false
                    }

                    // Inside your own base: allow player who placed dispensers to blow them up
                    if (territoryTeam == team && bOwner == owner && block.type == Material.DISPENSER) {
                        return@removeIf false
                    }

                    // Protect all non-TNT friendly blocks everywhere else
                    return@removeIf true
                }

                // ------------------------------------------------------------------
                // C. UNOWNED / MAP ENVIRONMENT BLOCKS (bTeam == null)
                // ------------------------------------------------------------------
                if (territoryTeam == team) {
                    return@removeIf true // Protect base structure/floor in home base
                }

                // Unowned blocks in neutral or enemy territory are destructible
                return@removeIf false
            }
        }

        return false
    }
}