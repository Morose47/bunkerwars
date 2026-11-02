package com.jeroenvdg.tntwars.game.gamemodes.Scavenge

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.game.Gamemode
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import org.bukkit.Bukkit
import org.bukkit.World
import org.bukkit.event.EventHandler
import com.jeroenvdg.minigame_utilities.intersects
import org.bukkit.Material
import com.jeroenvdg.tntwars.managers.mapManager.RegionType
import com.sk89q.worldedit.math.BlockVector3
import org.bukkit.block.BlockFace
import kotlin.random.Random
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.GameManager
class Scavenge : Gamemode {
    companion object {
        var instance: Scavenge? = null
            private set
    }

    override val id = "Scavenge"
    override val displayName = "§b§lScavenge"

    override val isActive: Boolean
        get() = instance == this

    var activeMap: TNTWarsMap? = null
    var matchWorld: World? = null

    val shulkers = HashMap<BlockVector3, Team>()

    private fun broadcastMatchRules() {
        val lines =
                arrayOf(
                        "&b&m===================================================",
                        "                  &c&l✦ SCAVENGE OBJECTIVES ✦",
                        "",
                        " &f&l 🏴 TEAM OBJECTIVES",
                        " &7 - No longer having the item selector, both teams must scavenge for items on their islands to build cannons",
                        " &7 - With limited resources, teams must work together to eliminate the enemy team",
                        "",
                        " &f&l 📦 SHULKER BOXES",
                        " &7 - They are indestructible and carry loot with the color of the box representing it's rarity",
                        " &7 - &fWhite &7shulker boxes are &fCommon&7, they have TNT, stone bricks, redstone dust, and redstone torches",
                        " &7 - &aLime &7shulker boxes are &aUncommon&7, they have dispensers, water buckets, levers, and redstone repeaters",
                        " &7 - &9Blue &7shulker boxes are &9Rare&7, they have fences, regular pistons, stone brick stairs, smooth stone slabs, iron chains, and ladders",
                        " &7 - &5Purple &7shulker boxes are &5Epic&7, they have soul sand, slime blocks, sticky pistons, observers, redstone comparators, redstone block and, sponges",
                        " &7 - &eYellow &7shulker boxes are &eLegendary&7, they have TNT Minecarts, powered rail, activator rail, rails, and knockback spear",
                        "",
                        " &6&l RESTOCK PERIODS",
                        " &7 - Every &e2 minutes &7the shulker boxes restock with more items",
                        "",
                        " &e&l ✍️ BLOCK CHANGES",
                        " &7 - &cDispensers no longer come pre-filled&7, you must manually load dispensers with TNT",
                        "",
                        " &b&l ✍️ ITEM CHANGES",
                        " &7 - &cWater Buckets are no longer infinite&7, the data centers are using them so we can't provide you with more water",
                        "&b&m==================================================="
                )

        for (line in lines) {
            Bukkit.broadcast(Textial.bc.format(line))
        }
    }

    override fun onStart(map: TNTWarsMap, world: World) {
        println("Scavenge initiated! on ${map.worldName}")
        if (instance != null && instance != this) {
            instance?.onEnd()
        }

        instance = this

        this.activeMap = map
        this.matchWorld = world

        broadcastMatchRules()
    }

    override fun onEnd() {
        matchWorld = null
        activeMap = null
        if (instance == this) {
            instance = null
        }
    }

    private fun spawn(perTeam: Int) {
        if (matchWorld == null) return

        val map = GameManager.instance.activeMap
        val protected = map.getMapData().regions.filter { it.type == RegionType.Protected || it.type == RegionType.Wall }
        val spawns = map.spawns.values.flatten()
        val shulkerTypes = listOf(Material.WHITE_SHULKER_BOX, Material.BLUE_SHULKER_BOX, Material.PURPLE_SHULKER_BOX, Material.YELLOW_SHULKER_BOX)

        for (team in listOf(Team.Red, Team.Blue)) {
            val region = map.teamRegions[team] ?: continue
            val min = region.minimumPoint
            val max = region.maximumPoint
            val bottom = maxOf(min.blockY, matchWorld!!.minHeight + 1, map.voidHeight + 1)
            val top = minOf(max.blockY, matchWorld!!.maxHeight - 1)
            if (bottom > top) continue

            var placed = 0
            val columns = HashSet<Pair<Int, Int>>()
            // Bound the work for sparse/empty maps; never scan the entire region volume.
            for (attempt in 0 until perTeam * 30) {
                if (placed >= perTeam) break
                val x = Random.nextInt(min.blockX, max.blockX + 1)
                val z = Random.nextInt(min.blockZ, max.blockZ + 1)
                if (!columns.add(x to z)) continue

                // Pick a random starting height instead of always using the highest block
                val startY = Random.nextInt(bottom, top + 1)

                for (y in startY downTo bottom) {
                    val block = matchWorld!!.getBlockAt(x, y, z)
                    if (!block.type.isAir || !block.getRelative(BlockFace.DOWN).type.isSolid) continue
                    if (protected.any { it.region?.intersects(block.location) == true }) break
                    if (spawns.any { it.distanceSquared(block.location) < 9 }) break
                    if (map.teamRegions.any { it.key != team && it.value.intersects(block.location) }) break

                    // 3x3 Flat Surface Check:
                    // If all 9 blocks below are solid AND all 9 blocks at/above are air/replaceable,
                    // it's a flat surface (plateau), so we skip it.
                    var isFlat = true
                    for (dx in -1..1) {
                        for (dz in -1..1) {
                            val supportBelow = matchWorld!!.getBlockAt(x + dx, y - 1, z + dz)
                            val atOrAbove = matchWorld!!.getBlockAt(x + dx, y, z + dz)

                            val belowIsSolid = !supportBelow.type.isAir
                            val aboveIsClear = atOrAbove.type.isAir || !atOrAbove.type.isSolid

                            if (!belowIsSolid || !aboveIsClear) {
                                isFlat = false
                                break
                            }
                        }
                        if (!isFlat) break
                    }
                    if (isFlat) break // Skip flat surfaces, keep edges/cliffs/staircases

                    // Spawn a random type of SHULKER_BOX
                    val shulkerType = shulkerTypes.random()
                    block.setType(shulkerType, false)
                    shulkers[BlockVector3.at(x, y, z)] = team
                    placed++
                    break
                }
            }
        }
    }
}
