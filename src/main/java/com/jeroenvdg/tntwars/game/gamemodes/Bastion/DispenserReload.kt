package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import kotlin.math.abs
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.block.Dispenser
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

data class DispenserReloadResult(
    val dispensersReloaded: Int,
    val tntAdded: Int
) {
    val succeeded: Boolean get() = dispensersReloaded > 0
}

object DispenserReload {
    const val RELOAD_RANGE = 10

    /**
     * Reloads TNT into every [Dispenser] within [range] blocks across all 6 axes
     * (±X, ±Y, ±Z) of any player in [players].
     *
     * @param targetPerDispenser Target total TNT across the dispenser's inventory.
     * @param maxStackSize Stack cap per slot (normally 64).
     */
    fun reloadNearbyDispensers(
        world: World?,
        players: Collection<Player>,
        targetPerDispenser: Int,
        range: Int = RELOAD_RANGE,
        maxStackSize: Int = Material.TNT.maxStackSize.coerceAtLeast(1)
    ): DispenserReloadResult {
        if (world == null || players.isEmpty() || targetPerDispenser <= 0 || range < 0) {
            return DispenserReloadResult(0, 0)
        }

        val seenBlockKeys = HashSet<Long>()
        var dispensersReloaded = 0
        var totalTntAdded = 0

        for (player in players) {
            if (!player.isOnline || player.world != world) continue
            val origin = player.location
            val baseX = origin.blockX
            val baseY = origin.blockY
            val baseZ = origin.blockZ

            val minX = baseX - range
            val maxX = baseX + range
            val minY = (baseY - range).coerceAtLeast(world.minHeight)
            val maxY = (baseY + range).coerceAtMost(world.maxHeight - 1)
            val minZ = baseZ - range
            val maxZ = baseZ + range

            for (x in minX..maxX) {
                for (z in minZ..maxZ) {
                    val chunkX = x shr 4
                    val chunkZ = z shr 4
                    if (!world.isChunkLoaded(chunkX, chunkZ)) continue

                    for (y in minY..maxY) {
                        val block = world.getBlockAt(x, y, z)
                        if (block.type != Material.DISPENSER) continue

                        val key = block.blockKey
                        if (!seenBlockKeys.add(key)) continue

                        val dispenser = block.state as? Dispenser ?: continue
                        val added = topUpDispenserTnt(dispenser, targetPerDispenser, maxStackSize)
                        if (added > 0) {
                            dispensersReloaded++
                            totalTntAdded += added
                        }
                    }
                }
            }
        }

        return DispenserReloadResult(dispensersReloaded, totalTntAdded)
    }

    /**
     * Checks whether [target] lies inside the ±[range] axis-aligned box around [origin].
     */
    fun isWithinReloadBox(
        origin: Location,
        target: Location,
        range: Int = RELOAD_RANGE
    ): Boolean =
        origin.world == target.world &&
            abs(origin.blockX - target.blockX) <= range &&
            abs(origin.blockY - target.blockY) <= range &&
            abs(origin.blockZ - target.blockZ) <= range

    private fun topUpDispenserTnt(
        dispenser: Dispenser,
        targetTotal: Int,
        maxStackSize: Int
    ): Int {
        val inv = dispenser.inventory
        val contents = inv.contents

        var currentTnt = 0
        for (stack in contents) {
            if (stack != null && stack.type == Material.TNT) {
                currentTnt += stack.amount
            }
        }

        var needed = (targetTotal - currentTnt).coerceAtLeast(0)
        if (needed == 0) return 0

        var added = 0

        // 1. Top off existing partial TNT stacks first
        for (i in contents.indices) {
            if (needed <= 0) break
            val stack = contents[i] ?: continue
            if (stack.type != Material.TNT) continue
            val room = (maxStackSize - stack.amount).coerceAtLeast(0)
            if (room <= 0) continue
            val delta = room.coerceAtMost(needed)
            val updated = stack.clone().apply { amount += delta }
            inv.setItem(i, updated)
            needed -= delta
            added += delta
        }

        // 2. Fill empty slots up to targetTotal
        for (i in contents.indices) {
            if (needed <= 0) break
            if (contents[i] != null) continue
            val delta = maxStackSize.coerceAtMost(needed)
            inv.setItem(i, ItemStack(Material.TNT, delta))
            needed -= delta
            added += delta
        }

        return added
    }
}