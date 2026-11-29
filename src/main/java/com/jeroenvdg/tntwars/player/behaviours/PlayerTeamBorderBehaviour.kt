package com.jeroenvdg.tntwars.player.behaviours

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.managers.mapManager.RegionType
import com.jeroenvdg.tntwars.player.PlayerBehaviour
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import com.sk89q.worldedit.bukkit.BukkitAdapter
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.player.PlayerMoveEvent

class PlayerTeamBorderBehaviour(user: TNTWarsPlayer) : PlayerBehaviour(user) {

    private var lastBlockY: Int? = null
    private var lastHeightWarningTime: Long = 0L
    private val heightWarningCooldownMs: Long = 10_000L

    override fun onActivate() {
        lastBlockY = null
        lastHeightWarningTime = 0L
        user.onPlayerMoved += ::handlePlayerMoved
        user.onBlockPlaced += ::handleBlockPlaced
    }

    override fun onDeactivate() {
        user.onPlayerMoved -= ::handlePlayerMoved
        user.onBlockPlaced -= ::handleBlockPlaced
        lastBlockY = null
    }

    private fun handlePlayerMoved(e: PlayerMoveEvent) {
        val team = user.team
        if (user.ignoreTeamBounds) return
        if (team.isSpectatorTeam) return

        val region = GameManager.instance.activeMap.teamRegions[team] ?: return
        val location = player.location

        val walls =
                GameManager.instance.activeMap.getMapData().regions.filter {
                    it.type == RegionType.Wall
                }

        var changed = false
        if (location.x > region.maximumX + 1) {
            location.x = region.maximumX.toDouble() + 1
            changed = true
        }
        if (location.x < region.minimumX) {
            location.x = region.minimumX.toDouble()
            changed = true
        }
        if (location.z > region.maximumZ + 1) {
            location.z = region.maximumZ.toDouble() + 1
            changed = true
        }
        if (location.z < region.minimumZ) {
            location.z = region.minimumZ.toDouble()
            changed = true
        }

        val warnY = region.maximumY - 5
        val currentBlockY = location.blockY
        val prevBlockY = lastBlockY
        lastBlockY = currentBlockY

        if (prevBlockY != null && prevBlockY < warnY && currentBlockY >= warnY) {
            val now = System.currentTimeMillis()
            if (now - lastHeightWarningTime >= heightWarningCooldownMs) {
                lastHeightWarningTime = now
                player.sendMessage(
                        Textial.info.format(
                                "&6You are 5 blocks below the height limit (y = ${region.maximumY})"
                        )
                )
            }
        }

        if (location.y > (region.maximumY + 3)) {
            location.y = region.maximumY.toDouble()
            player.sendMessage(Textial.msg.format("&cYou have reached the height limit"))
            changed = true
        }

        if (walls.isNotEmpty() && GameManager.instance.activeMap.gracePeriodTicks > 0) {
            val toLocation = e.to
            val insideWall =
                    walls.any { wall ->
                        val cuboid = wall.region ?: return@any false
                        val min = cuboid.minimumPoint
                        val max = cuboid.maximumPoint

                        val minX = minOf(min.x, max.x)
                        val maxX = maxOf(min.x, max.x)
                        val minZ = minOf(min.z, max.z)
                        val maxZ = maxOf(min.z, max.z)

                        val sizeX = maxX - minX
                        val sizeZ = maxZ - minZ
                        val rawMinY = minOf(min.y, max.y)
                        val rawMaxY = maxOf(min.y, max.y)
                        val sizeY = rawMaxY - rawMinY

                        // Flat ceiling/floor slabs (height is smaller than both width and length)
                        val isHorizontalSlab = sizeY < sizeX && sizeY < sizeZ

                        // Horizontal slabs use their exact Y bounds; vertical walls span the whole
                        // world (0 to 320)
                        val minY = if (isHorizontalSlab) rawMinY else 0
                        val maxY = if (isHorizontalSlab) rawMaxY else 320

                        toLocation.blockX in minX..maxX &&
                                toLocation.blockY in minY..maxY &&
                                toLocation.blockZ in minZ..maxZ
                    }

            if (insideWall) {
                // Push player back to their previous position
                location.x = e.from.x
                location.y = e.from.y
                location.z = e.from.z
                player.sendMessage(
                        Textial.msg.format("&cYou cannot go past the wall during grace period!")
                )
                changed = true
            }
        }

        if (changed) {
            player.teleport(location)
        }
    }

    private fun handleBlockPlaced(e: BlockPlaceEvent) {
        val team = user.team
        if (team.isSpectatorTeam) return

        val region = GameManager.instance.activeMap.teamRegions[team] ?: return
        if (region.contains(BukkitAdapter.adapt(e.block.location).toBlockPoint())) return
        e.isCancelled = true
    }
}