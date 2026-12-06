
package com.jeroenvdg.tntwars.listeners

import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getOwner
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getTeam
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.setOwner
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.setTeam
import java.util.UUID
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.entity.Entity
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
import org.bukkit.event.player.PlayerInteractEntityEvent
import org.bukkit.event.vehicle.VehicleDamageEvent
import org.bukkit.util.Vector

class MissileListener : Listener {

    private val movingBlocks = HashMap<Location, Long>()
    private val movingTimeout = 650L
    private val teammateTriggeredMinecarts = HashSet<UUID>()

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

    private fun blockKey(location: Location): Location {
        return Location(
            location.world,
            location.blockX.toDouble(),
            location.blockY.toDouble(),
            location.blockZ.toDouble()
        )
    }

    private fun resolveTeam(team: Team?, owner: String?): Team? {
        if (team != null) return team
        if (owner == null) return null

        val onlinePlayer = Bukkit.getPlayerExact(owner)
        if (onlinePlayer != null) {
            TNTWars.instance.playerManager.get(onlinePlayer)?.team?.let {
                return it
            }
        }

        return TNTWars.instance.playerManager.players
            .firstOrNull { it.bukkitPlayer.name.equals(owner, ignoreCase = true) }
            ?.team
    }

    private fun resolveEntityOrigin(entity: Entity?): Pair<Team?, String?> {
        if (entity == null) return null to null
        val owner = entity.getOwner()
        val team = resolveTeam(entity.getTeam(), owner)
        return team to owner
    }

    private fun resolveBlockOrigin(block: Block): Pair<Team?, String?> {
        val owner = block.getOwner()
        val team = resolveTeam(block.getTeam(), owner)
        return team to owner
    }

    private fun isInTeamBase(location: Location, team: Team): Boolean {
        val map = TNTWars.instance.gameManager.activeMap ?: return false
        val teamRegion = map.teamRegions[team] ?: return false

        val x = location.blockX
        val y = location.blockY
        val z = location.blockZ

        val min = teamRegion.minimumPoint
        val max = teamRegion.maximumPoint

        return x in min.blockX..max.blockX &&
            y in min.blockY..max.blockY &&
            z in min.blockZ..max.blockZ
    }

    private fun isInEnemyBase(location: Location, ownerTeam: Team): Boolean {
        val enemyTeam =
            when (ownerTeam) {
                Team.Red -> Team.Blue
                Team.Blue -> Team.Red
                else -> return false
            }

        return isInTeamBase(location, enemyTeam)
    }

    private fun isInAnyBase(location: Location): Boolean {
        return isInTeamBase(location, Team.Red) ||
            isInTeamBase(location, Team.Blue)
    }

    private fun isSameOwner(ownerA: String?, ownerB: String?): Boolean {
        return ownerA != null &&
            ownerB != null &&
            ownerA.equals(ownerB, ignoreCase = true)
    }

    @EventHandler
    private fun onMissileBlockPlaced(event: BlockPlaceEvent) {
        if (event.isCancelled) return
        if (event.blockPlaced.type !in missileBlocks) return

        val user = TNTWars.instance.playerManager.get(event.player) ?: return
        if (user.team.isSpectatorTeam) return

        event.blockPlaced.setOwner(event.player)
        event.blockPlaced.setTeam(user.team)
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    private fun onMissileBlockBreak(event: BlockBreakEvent) {
        if (event.isCancelled) return
        if (event.block.type !in missileBlocks) return

        val (blockTeam, blockOwner) = resolveBlockOrigin(event.block)
        val playerTeam =
            TNTWars.instance.playerManager.get(event.player)?.team ?: return

        if (blockTeam == null) return
        if (isSameOwner(blockOwner, event.player.name)) return
        if (playerTeam != blockTeam) return

        val allowed =
            !isMoving(event.block.location) &&
                isInEnemyBase(event.block.location, blockTeam)

        if (!allowed) {
            event.isCancelled = true
        }
    }

    @EventHandler
    private fun onMissilePistonExtend(event: BlockPistonExtendEvent) {
        if (event.isCancelled) return
        markMovingAndPropagate(event.blocks, event.direction.direction)
    }

    @EventHandler
    private fun onMissilePistonRetract(event: BlockPistonRetractEvent) {
        if (event.isCancelled) return
        markMovingAndPropagate(
            event.blocks,
            event.direction.oppositeFace.direction
        )
    }

    private fun markMovingAndPropagate(
        blocks: List<Block>,
        direction: Vector
    ) {
        val now = System.currentTimeMillis()

        val transitions =
            blocks.mapNotNull { block ->
                val isMissile = block.type in missileBlocks
                val bTeam = block.getTeam()
                val bOwner = block.getOwner()

                val srcLoc = block.location.clone()
                val targetLoc = srcLoc.clone().add(direction)

                if (isMissile || targetLoc.block.type in missileBlocks) {
                    movingBlocks[blockKey(srcLoc)] = now
                    movingBlocks[blockKey(targetLoc)] = now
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

    @EventHandler(priority = EventPriority.HIGHEST)
    private fun onMinecartInteract(event: PlayerInteractEntityEvent) {
        val target = event.rightClicked
        if (target.type != EntityType.TNT_MINECART) return

        val owner = target.getOwner()
        val team = resolveTeam(target.getTeam(), owner) ?: return
        val playerTeam =
            TNTWars.instance.playerManager.get(event.player)?.team ?: return

        if (playerTeam != team || isSameOwner(owner, event.player.name)) return

        if (isInAnyBase(target.location)) {
            event.isCancelled = true
            return
        }

        teammateTriggeredMinecarts.add(target.uniqueId)
    }

    @EventHandler(
        priority = EventPriority.HIGHEST,
        ignoreCancelled = true
    )
    private fun onMinecartVehicleDamage(event: VehicleDamageEvent) {
        val minecart = event.vehicle

        if (minecart.type != EntityType.TNT_MINECART) return

        val attacker = event.attacker ?: return
        if (attacker.type != EntityType.TNT) return

        val minecartOwner = minecart.getOwner()
        val minecartTeam =
            resolveTeam(minecart.getTeam(), minecartOwner) ?: return

        val (attackerTeam, attackerOwner) = resolveEntityOrigin(attacker)

        // Teammates cannot ignite one another's TNT minecarts.
        if (
            attackerTeam == minecartTeam &&
            !isSameOwner(minecartOwner, attackerOwner)
        ) {
            event.isCancelled = true
            teammateTriggeredMinecarts.add(minecart.uniqueId)
        }
    }

    @EventHandler(
        priority = EventPriority.HIGHEST,
        ignoreCancelled = true
    )
    private fun onMinecartDamage(event: EntityDamageEvent) {
        val victim = event.entity
        if (victim.type != EntityType.TNT_MINECART) return

        val victimOwner = victim.getOwner()
        val victimTeam =
            resolveTeam(victim.getTeam(), victimOwner) ?: return

        if (event !is EntityDamageByEntityEvent) return

        val damager = event.damager

        val (damagerTeam, damagerOwner) =
            when (damager) {
                is Player -> {
                    val team =
                        TNTWars.instance.playerManager.get(damager)?.team
                    team to damager.name
                }
                else -> resolveEntityOrigin(damager)
            }

        if (damagerTeam != victimTeam) return

        if (isSameOwner(victimOwner, damagerOwner)) return

        if (
            isMoving(victim.location) ||
            isInAnyBase(victim.location)
        ) {
            event.isCancelled = true
            return
        }

        teammateTriggeredMinecarts.add(victim.uniqueId)
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    private fun onMissileEntityExplode(event: EntityExplodeEvent) {
        if (event.entityType == WIND_CHARGE) return

        val (blastTeam, blastOwner) = resolveEntityOrigin(event.entity)

        val isMinecart = event.entityType == EntityType.TNT_MINECART

        val wasTeammateTriggered =
            isMinecart &&
                teammateTriggeredMinecarts.remove(event.entity.uniqueId)

        applyMissileExplosionRules(
            event.location,
            blastTeam,
            blastOwner,
            event.blockList(),
            treatAsTeammateBlast = wasTeammateTriggered
        )
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    private fun onMissileBlockExplode(event: BlockExplodeEvent) {
        val (blastTeam, blastOwner) = resolveBlockOrigin(event.block)

        applyMissileExplosionRules(
            event.block.location,
            blastTeam,
            blastOwner,
            event.blockList(),
            treatAsTeammateBlast = false
        )
    }

    private fun applyMissileExplosionRules(
        blastCenter: Location,
        blastTeam: Team?,
        blastOwner: String?,
        blocklist: MutableList<Block>,
        treatAsTeammateBlast: Boolean
    ) {
        fun shouldProtectMissileBlock(block: Block): Boolean {
            if (block.type !in missileBlocks) return false

            val bOwner = block.getOwner()
            val bTeam =
                resolveTeam(block.getTeam(), bOwner) ?: return false

            // Only apply these rules to blocks belonging to the TNT's team.
            if (blastTeam == null || bTeam != blastTeam) return false

            val moving = isMoving(block.location)
            val inOwnBase = isInTeamBase(block.location, bTeam)
            val inEnemyBase = isInEnemyBase(block.location, bTeam)
            val sameOwner = isSameOwner(blastOwner, bOwner)

            // Allow an owner's TNT blocks to chain-detonate,
            // even inside their own base.
            // Teammate-triggered explosions retain their existing protection.
            if (
                block.type == Material.TNT &&
                sameOwner &&
                !treatAsTeammateBlast
            ) {
                return false
            }

            val canDestroy =
                if (treatAsTeammateBlast || !sameOwner) {
                    // Teammates can only destroy stopped missiles in the enemy base.
                    !moving && inEnemyBase
                } else {
                    // Owners can destroy their own missile blocks anywhere
                    // outside their own base, whether moving or stopped.
                    !inOwnBase
                }

            return !canDestroy
        }

        // 1. Remove protected missile blocks from the original explosion list.
        blocklist.removeIf { block ->
            shouldProtectMissileBlock(block)
        }

        // 2. Scan for nearby missile blocks that should also be affected.
        val world = blastCenter.world ?: return
        val maxBlastRadius = 6
        val maxRadiusSq = (maxBlastRadius * maxBlastRadius).toDouble()

        val minX = blastCenter.blockX - maxBlastRadius
        val maxX = blastCenter.blockX + maxBlastRadius
        val minY = blastCenter.blockY - maxBlastRadius
        val maxY = blastCenter.blockY + maxBlastRadius
        val minZ = blastCenter.blockZ - maxBlastRadius
        val maxZ = blastCenter.blockZ + maxBlastRadius

        for (x in minX..maxX) {
            for (y in minY..maxY) {
                for (z in minZ..maxZ) {
                    val candidate = world.getBlockAt(x, y, z)

                    if (candidate.type !in missileBlocks) continue
                    if (
                        candidate.location.distanceSquared(blastCenter) >
                        maxRadiusSq
                    ) continue

                    // Never add protected friendly missile blocks back into the explosion.
                    if (shouldProtectMissileBlock(candidate)) continue

                    if (candidate !in blocklist) {
                        blocklist.add(candidate)
                    }
                }
            }
        }
    }

    private fun isMoving(location: Location): Boolean {
        val key = blockKey(location)
        val now = System.currentTimeMillis()
        val lastMovement = movingBlocks[key] ?: return false

        if (now - lastMovement <= movingTimeout) {
            return true
        }

        movingBlocks.remove(key)
        return false
    }
}
