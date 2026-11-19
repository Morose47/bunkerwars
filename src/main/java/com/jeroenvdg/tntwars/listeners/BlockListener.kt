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
import com.sk89q.worldedit.bukkit.BukkitAdapter
import com.sk89q.worldedit.math.BlockVector3
import com.sk89q.worldedit.regions.CuboidRegion
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.entity.EntityType
import org.bukkit.entity.EntityType.WIND_CHARGE
import org.bukkit.entity.FallingBlock
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.*
import org.bukkit.event.entity.EntityChangeBlockEvent
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.event.entity.EntitySpawnEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.util.Vector

class BlockListener : Listener {

    private val pendingTransitions = HashMap<Location, Pair<Team?, String?>>()
    private val movingBlocks = HashMap<Location, Long>()

    private val missileBlocks =
            setOf(
                    Material.SLIME_BLOCK,
                    Material.HONEY_BLOCK,
                    Material.PISTON,
                    Material.STICKY_PISTON,
                    Material.OBSERVER,
                    Material.REDSTONE_BLOCK,
                    Material.RAIL,
                    Material.POWERED_RAIL,
                    Material.ACTIVATOR_RAIL,
                    Material.DETECTOR_RAIL,
                    Material.TNT,
                    Material.SPONGE,
                    Material.FURNACE_MINECART,
            )

    private val movingTimeout = 500L

    @EventHandler
    private fun onBlockPlaced(event: BlockPlaceEvent) {
        val user = TNTWars.instance.playerManager.get(event.player) ?: return

        if (user.team.isSpectatorTeam) {
            event.isCancelled = true
            return
        }

        if (user.testRoundTimerOn && !user.testRoundTimerStarted) {
            user.startSelfTimer()
        }

        val block = event.blockPlaced

        if (isBlockInRegion(block.location, TNTWars.instance.gameManager.activeMap)) {
            event.isCancelled = true
            return
        }

        user.onBlockPlaced.invoke(event)

        if (event.isCancelled) return

        val material = block.type

        val specialBlocks = setOf(Material.DISPENSER, Material.POINTED_DRIPSTONE) + missileBlocks

        if (material !in specialBlocks) return

        block.setOwner(event.player)
        block.setTeam(user.team)
    }

    @EventHandler
    private fun onBlockBreak(event: BlockBreakEvent) {
        val map = TNTWars.instance.gameManager.activeMap
        val block = event.block

        if (!isBlockInRegion(block.location, map)) return

        // If block is currently inside protectedRegions (e.g. walls during grace period), block
        // breaking
        val vector = BukkitAdapter.adapt(block.location).toBlockPoint()
        val isProtected =
                map.protectedRegions.any { mapRegion -> mapRegion.region?.contains(vector) == true }

        if (isProtected) {
            event.isCancelled = true
            event.player.sendMessage(
                    Component.text("You cannot break this block during the grace period!")
                            .color(NamedTextColor.RED)
            )
            return
        }

        val bTeam = block.getTeam()
        val bOwner = block.getOwner()
        val player = TNTWars.instance.playerManager.get(event.player)

        if (bTeam != null && bOwner != null && block.type in missileBlocks) {
            val playerTeam = player?.team
            val playerName = event.player.name
            val moving = isMoving(block.location)

            if (playerName == bOwner) {
                event.isCancelled = false
                return
            }

            if (playerTeam != null && playerTeam != bTeam) {
                event.isCancelled = false
                return
            }

            if (!map.antiGrief) {
                event.isCancelled = false
                return
            }

            if (playerTeam == bTeam && !moving) {
                event.isCancelled = false
                return
            }

            event.isCancelled = true
            return
        }

        val location = block.location.clone()
        location.y += 1

        if (TNTWars.instance.server.onlinePlayers
                        .filter {
                            it.name != event.player.name && it in location.getNearbyPlayers(1.0)
                        }
                        .any { it.location.toBlockLocation() == location.toBlockLocation() }
        ) {
            event.player.sendMessage(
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
        if (block.location.y > map.voidHeight) return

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

                    if (bTeam == null && bOwner == null) {
                        null
                    } else {
                        val srcLoc = block.location.clone()
                        val targetLoc = srcLoc.clone().add(directionVector)

                        Triple(srcLoc, targetLoc, Pair(bTeam, bOwner))
                    }
                }

        for (trans in transitions) {
            pendingTransitions[trans.first] = trans.third
            pendingTransitions[trans.second] = trans.third

            if (trans.first.block.type in missileBlocks || trans.second.block.type in missileBlocks
            ) {
                movingBlocks[trans.first] = System.currentTimeMillis()
                movingBlocks[trans.second] = System.currentTimeMillis()
            }
        }

        if (transitions.isEmpty()) return

        Bukkit.getScheduler()
                .runTaskLater(
                        TNTWars.instance,
                        Runnable {
                            for (trans in transitions) {
                                val nextBlock = trans.second.block

                                if (trans.third.first != null) {
                                    nextBlock.setTeam(trans.third.first!!)
                                }

                                if (trans.third.second != null) {
                                    nextBlock.setOwner(trans.third.second!!)
                                }

                                pendingTransitions.remove(trans.first)
                                pendingTransitions.remove(trans.second)
                            }
                        },
                        4L
                )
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

                    if (bTeam == null && bOwner == null) {
                        null
                    } else {
                        val srcLoc = block.location.clone()
                        val targetLoc = srcLoc.clone().add(pullDirection)

                        Triple(srcLoc, targetLoc, Pair(bTeam, bOwner))
                    }
                }

        for (trans in transitions) {
            pendingTransitions[trans.first] = trans.third
            pendingTransitions[trans.second] = trans.third

            if (trans.first.block.type in missileBlocks || trans.second.block.type in missileBlocks
            ) {
                movingBlocks[trans.first] = System.currentTimeMillis()
                movingBlocks[trans.second] = System.currentTimeMillis()
            }
        }

        if (transitions.isEmpty()) return

        Bukkit.getScheduler()
                .runTaskLater(
                        TNTWars.instance,
                        Runnable {
                            for (trans in transitions) {
                                val nextBlock = trans.second.block

                                if (trans.third.first != null) {
                                    nextBlock.setTeam(trans.third.first!!)
                                }

                                if (trans.third.second != null) {
                                    nextBlock.setOwner(trans.third.second!!)
                                }

                                pendingTransitions.remove(trans.first)
                                pendingTransitions.remove(trans.second)
                            }
                        },
                        4L
                )
    }

    @EventHandler(priority = EventPriority.LOWEST)
    private fun onFallingBlockSpawn(event: EntitySpawnEvent) {
        val fallingBlock = event.entity as? FallingBlock ?: return
        if (fallingBlock.blockData.material != Material.POINTED_DRIPSTONE) return

        val loc = fallingBlock.location
        val owner = loc.block.getOwner() ?: pendingTransitions[loc]?.second
        val team = loc.block.getTeam() ?: pendingTransitions[loc]?.first

        if (owner != null) {
            fallingBlock.setOwner(owner)
        }
        if (team != null) {
            fallingBlock.setTeam(team)
        }
    }

    @EventHandler
    private fun onEntityChangeToBlock(event: EntityChangeBlockEvent) {
        val map = TNTWars.instance.gameManager.activeMap
        val entity = event.entity

        // If it's a falling pointed dripstone landing, transfer ownership back to the resulting block
        if (entity is FallingBlock && entity.blockData.material == Material.POINTED_DRIPSTONE) {
            val owner = entity.getOwner()
            val team = entity.getTeam()
            val landedBlock = event.block

            if (owner != null) landedBlock.setOwner(owner)
            if (team != null) landedBlock.setTeam(team)
            return
        }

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
        if (event.getEntityType() == WIND_CHARGE) return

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

        if (team != null) {
            block.setTeam(team)
        }

        if (owner != null) {
            block.setOwner(owner)
        }

        event.isCancelled = true
        event.location.world.createExplosion(event.location, map.tntStrength)
    }

    @EventHandler
    private fun onWaterFreeze(event: BlockFormEvent) {
        if (event.newState.type == Material.ICE) {
            event.isCancelled = true
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    fun onInteractTNT(event: PlayerInteractEvent) {
        if (event.action != Action.RIGHT_CLICK_BLOCK) return

        val block = event.clickedBlock ?: return
        if (block.type != Material.TNT) return

        val player = event.player
        val item = event.item
        if (item == null || item.type != Material.FLINT_AND_STEEL) return

        val map = GameManager.instance.activeMap
        val vector = BukkitAdapter.adapt(block.location).toBlockPoint()

        val isProtected =
                map.protectedRegions.any { mapRegion -> mapRegion.region?.contains(vector) == true }

        if (isProtected) {
            event.isCancelled = true
            player.sendMessage(
                    Component.text("You cannot ignite TNT during grace period!").color(NamedTextColor.RED)
            )
        }
    }

    @EventHandler
    private fun onMinecartFriendlyFire(event: EntityDamageByEntityEvent) {
        val victim = event.entity

        if (victim.type != EntityType.TNT_MINECART) return

        val damager = event.damager
        val victimTeam = victim.getTeam()
        val victimOwner = victim.getOwner()

        if (damager is Player) {
            val playerData = TNTWars.instance.playerManager.get(damager)
            val damagerTeam = playerData?.team

            if (victimTeam == null || damagerTeam == null) return

            if (victimOwner == damager.name) {
                event.isCancelled = false
                return
            }

            if (victimTeam != damagerTeam) {
                event.isCancelled = false
                return
            }

            if (isMoving(victim.location)) {
                event.isCancelled = true
                return
            }

            event.isCancelled = false
            return
        }

        if (event.cause != EntityDamageEvent.DamageCause.ENTITY_EXPLOSION &&
                        event.cause != EntityDamageEvent.DamageCause.BLOCK_EXPLOSION
        ) {
            return
        }

        val damagerTeam = damager.getTeam()

        if (victimTeam != null && victimTeam == damagerTeam) {
            val damagerOwner = damager.getOwner()

            if (victimOwner != null && victimOwner == damagerOwner) {
                return
            }

            if (isMoving(victim.location)) {
                event.isCancelled = true
                return
            }

            event.isCancelled = false
        }
    }

    private fun isMoving(location: Location): Boolean {
        val now = System.currentTimeMillis()
        val lastMovement = movingBlocks[location]

        if (lastMovement == null) {
            return false
        }

        if (now - lastMovement <= movingTimeout) {
            return true
        }

        movingBlocks.remove(location)
        return false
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
        val map = GameManager.instance.activeMap
        val antiGrief = map.antiGrief

        val tntBounds = CuboidRegion.fromCenter(BukkitAdapter.adapt(center).toBlockPoint(), 7)
        val mapRegions = map.protectedRegions

        // Automatically protects anything currently in protectedRegions (walls during grace period,
        // etc.)
        for (mapRegion in mapRegions) {
            val region = mapRegion.region ?: continue

            if (!region.intersects(tntBounds)) continue

            blocklist.removeIf { block ->
                val point = BukkitAdapter.adapt(block.location).toBlockPoint()
                region.contains(point)
            }

            if (blocklist.isEmpty()) {
                return false
            }
        }

        if (team != null) {
            if (team.isSpectatorTeam) return true

            if (!antiGrief) {
                return false
            }

            val teamRegionCache =
                    map.teamRegions.entries.mapNotNull { entry ->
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
                val vector = BukkitAdapter.adapt(block.location).toBlockPoint()

                val territoryTeam =
                        teamRegionCache
                                .filter { it.second.contains(vector) }
                                .minByOrNull { it.third }
                                ?.first

                val pending = pendingTransitions[block.location]

                val bTeam = block.getTeam() ?: pending?.first

                val bOwner = block.getOwner() ?: pending?.second

                if (bTeam != null && bTeam != team) {
                    return@removeIf false
                }

                if (bTeam == team) {
                    if (bOwner == owner &&
                                    (block.type == Material.TNT ||
                                            block.type == Material.DISPENSER ||
                                            block.type in missileBlocks)
                    ) {
                        return@removeIf false
                    }

                    if (isMoving(block.location)) {
                        return@removeIf true
                    }

                    return@removeIf true
                }

                if (territoryTeam == team) {
                    return@removeIf true
                }

                return@removeIf false
            }
        }

        return false
    }
}