package com.jeroenvdg.tntwars.listeners

import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getOwner
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getTeam
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.setOwner
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.setTeam
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.entity.EntityType
import org.bukkit.entity.EntityType.WIND_CHARGE
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockExplodeEvent
import org.bukkit.event.block.BlockPistonExtendEvent
import org.bukkit.event.block.BlockPistonRetractEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.util.Vector

class MissileListener : Listener {

    private val movingBlocks = HashMap<Location, Long>()
    private val movingTimeout = 500L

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

    @EventHandler
    private fun onMissileBlockPlaced(event: BlockPlaceEvent) {
        if (event.isCancelled) return
        if (event.blockPlaced.type !in missileBlocks) return

        val user = TNTWars.instance.playerManager.get(event.player) ?: return
        if (user.team.isSpectatorTeam) return

        event.blockPlaced.setOwner(event.player)
        event.blockPlaced.setTeam(user.team)
    }

    @EventHandler(priority = EventPriority.HIGH)
    private fun onMissileBlockBreak(event: BlockBreakEvent) {
        if (event.isCancelled) return
        if (event.block.type !in missileBlocks) return

        // Players can break missile blocks directly; explosion protection is handled separately
        event.isCancelled = false
    }

    @EventHandler
    private fun onMissilePistonExtend(event: BlockPistonExtendEvent) {
        if (event.isCancelled) return
        markMovingAndPropagate(event.blocks, event.direction.direction)
    }

    @EventHandler
    private fun onMissilePistonRetract(event: BlockPistonRetractEvent) {
        if (event.isCancelled) return
        markMovingAndPropagate(event.blocks, event.direction.oppositeFace.direction)
    }

    private fun markMovingAndPropagate(blocks: List<Block>, direction: Vector) {
        val now = System.currentTimeMillis()
        val transitions =
                blocks.mapNotNull { block ->
                    val isMissile = block.type in missileBlocks
                    val bTeam = block.getTeam()
                    val bOwner = block.getOwner()

                    val srcLoc = block.location.clone()
                    val targetLoc = srcLoc.clone().add(direction)

                    if (isMissile || targetLoc.block.type in missileBlocks) {
                        movingBlocks[srcLoc] = now
                        movingBlocks[targetLoc] = now
                    }

                    if (bTeam == null && bOwner == null) {
                        null
                    } else {
                        Triple(srcLoc, targetLoc, Pair(bTeam, bOwner))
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
                            }
                        },
                        4L
                )
    }

    @EventHandler(priority = EventPriority.HIGH)
    private fun onMissileEntityExplode(event: EntityExplodeEvent) {
        if (event.isCancelled || event.entityType == WIND_CHARGE) return

        val blastTeam = event.entity.getTeam()
        val blastOwner = event.entity.getOwner()
        filterProtectedMissileBlocks(blastTeam, blastOwner, event.blockList())
    }

    @EventHandler(priority = EventPriority.HIGH)
    private fun onMissileBlockExplode(event: BlockExplodeEvent) {
        if (event.isCancelled) return

        val blastTeam = event.block.getTeam()
        val blastOwner = event.block.getOwner()
        filterProtectedMissileBlocks(blastTeam, blastOwner, event.blockList())
    }

    private fun filterProtectedMissileBlocks(
            blastTeam: Team?,
            blastOwner: String?,
            blocklist: MutableList<Block>
    ) {
        blocklist.removeIf { block ->
            if (block.type !in missileBlocks) return@removeIf false
            if (!isMoving(block.location)) return@removeIf false

            val bTeam = block.getTeam() ?: return@removeIf false
            if (blastTeam == null || blastTeam != bTeam) return@removeIf false

            // Allow explosions from the missile owner's cannon or the missile itself;
            // block explosions from other teammates while the missile is in transit
            val bOwner = block.getOwner()
            val isOwnOrMissileSource = blastOwner != null && blastOwner == bOwner
            !isOwnOrMissileSource
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    private fun onMinecartFriendlyFire(event: EntityDamageByEntityEvent) {
        if (event.isCancelled) return
        val victim = event.entity
        if (victim.type != EntityType.TNT_MINECART) return

        val victimTeam = victim.getTeam() ?: return
        val victimOwner = victim.getOwner()
        val damager = event.damager

        if (damager is Player) {
            val damagerTeam = TNTWars.instance.playerManager.get(damager)?.team ?: return
            if (victimOwner == damager.name || victimTeam != damagerTeam) {
                event.isCancelled = false
                return
            }
            event.isCancelled = isMoving(victim.location)
            return
        }

        if (event.cause != EntityDamageEvent.DamageCause.ENTITY_EXPLOSION &&
                        event.cause != EntityDamageEvent.DamageCause.BLOCK_EXPLOSION
        ) {
            return
        }

        val damagerTeam = damager.getTeam()
        if (victimTeam == damagerTeam) {
            val damagerOwner = damager.getOwner()
            if (victimOwner != null && victimOwner == damagerOwner) {
                event.isCancelled = false
                return
            }
            event.isCancelled = isMoving(victim.location)
        }
    }

    private fun isMoving(location: Location): Boolean {
        val now = System.currentTimeMillis()
        val lastMovement = movingBlocks[location] ?: return false

        if (now - lastMovement <= movingTimeout) {
            return true
        }

        movingBlocks.remove(location)
        return false
    }
}