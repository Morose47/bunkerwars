package com.jeroenvdg.tntwars.interfaces

import com.jeroenvdg.minigame_utilities.*
import com.jeroenvdg.minigame_utilities.gui.guibuilders.ChestMenu
import com.jeroenvdg.minigame_utilities.gui.guibuilders.IMenu
import com.jeroenvdg.minigame_utilities.gui.player
import com.jeroenvdg.minigame_utilities.gui.slots.addButton
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.listeners.GenericItemListener
import com.jeroenvdg.tntwars.managers.mapManager.MapManager
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import kotlin.collections.set
import kotlin.math.ceil
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

class MapSelector : IPlayerGUI {

    companion object : GUISingleton<MapSelector>("MapSelector") {
        lateinit var mapSelectorItem: ItemStack
            private set

        private const val GAMEMODES_PER_PAGE = 5
        private const val MAPS_PER_ROW = 8
    }

    override val name: String
        get() = guiName

    lateinit var maps: List<TNTWarsMap>
        private set
    lateinit var votes: HashMap<String, MapVote>
        private set

    override fun create() {
        mapSelectorItem =
            makeItem(Material.BOOK) {
                named("&aMap Voting")
                setLore { line("&7Vote for maps") }
                withPersistentData(GenericItemListener.guiKey, name)
                withPersistentData(GenericItemListener.movableKey, PersistentDataType.BOOLEAN, false)
                withPersistentData(GenericItemListener.droppableKey, PersistentDataType.BOOLEAN, false)
            }

        val currentMap = GameManager.instance.currentMap
        val mapData = currentMap?.getMapData()
        maps = MapManager.instance.enabledElements.filter { it != mapData }
        votes = HashMap()
    }

    override fun open(player: Player) {
        openPage(player, page = 1)
        Soundial.play(player, Soundial.UIOpen)
    }

    fun openPage(player: Player, page: Int) {
        val gamemodeOrder = listOf(
            "Bunker Wars" to Material.IRON_DOOR,
            "Core Defense" to Material.DIAMOND_BLOCK,
            "Siege" to Material.IRON_SWORD,
            "Quad Chaos" to Material.NETHER_STAR,
            "Attrition" to Material.SHIELD,
            "TNTWars" to Material.TNT,
            "Turf Wars" to Material.GLASS,
            "Scavenge" to Material.CHEST,
            "Capture the Flag" to Material.RED_BANNER,
            "Test Round" to null
        )

        val mapsByGamemode = maps.groupBy { it.gamemodeName }

        // 1. Filter down to gamemodes that actually have enabled maps
        val activeGamemodes = gamemodeOrder.filter { (gamemodeName, _) ->
            (mapsByGamemode[gamemodeName]?.size ?: 0) > 0
        }

        // 2. Calculate max pages based on 5 gamemode rows per GUI page
        val maxPages = maxOf(1, ceil(activeGamemodes.size.toDouble() / GAMEMODES_PER_PAGE).toInt())
        val currentPage = page.coerceIn(1, maxPages)

        // 3. Get gamemodes belonging to the current page
        val startIndex = (currentPage - 1) * GAMEMODES_PER_PAGE
        val pageGamemodes = activeGamemodes.drop(startIndex).take(GAMEMODES_PER_PAGE)

        val menu: IMenu = ChestMenu("Vote for the next map (pg. $currentPage/$maxPages)", 6) {
            var currentRow = 0

            for ((gamemodeName, headerMaterial) in pageGamemodes) {
                val gamemodeMaps = mapsByGamemode[gamemodeName] ?: continue
                var currentSlot = currentRow * 9

                // Add Header Item if present
                if (headerMaterial != null) {
                    val headerItem = makeItem(headerMaterial) {
                        named("&e&l$gamemodeName")
                        setLore {
                            line("")
                            line("&7Available Maps: &f${gamemodeMaps.size}")
                        }
                    }
                    addButton(currentSlot) { displayItem = headerItem }
                    currentSlot++
                }

                // Add up to 8 maps for this gamemode row
                val displayMaps = gamemodeMaps.take(MAPS_PER_ROW)

                for (map in displayMaps) {
                    if (currentSlot >= (currentRow + 1) * 9) break

                    val mapVotes = votes.values.filter { it.map == map }.sumOf { it.amount }
                    val mapItem = makeItem(map.itemMaterial) {
                        named("&a${map.name} &7[$mapVotes]")
                        setLore {
                            line("")
                            line("&7Gamemode: &f${map.gamemodeName}")
                            line("&7Creator: &f${map.creator}")
                            line("")
                            defaultLine("&x&F&C&D&0&5&C▶ ${Textial.toSmallText("click to vote")}")
                        }
                    }

                    addButton(currentSlot) {
                        displayItem = mapItem
                        onClick { event ->
                            val playerKey = event.player.uniqueId.toString()
                            if (votes[playerKey] != null) {
                                Soundial.play(event.player, Soundial.Fail)
                                event.player.sendMessage(Textial.deserialize("&cYou have already voted for a map"))
                            } else {
                                val count = getVoteCount(event.player)
                                votes[playerKey] = MapVote(map, count)
                                Soundial.play(event.player, Soundial.Success)
                                event.player.sendMessage(
                                    Textial.deserialize("&7ℹ &aYou voted for &e&l${map.name}&a. &7${count} votes")
                                )

                                openPage(event.player, currentPage)
                            }
                        }
                    }
                    currentSlot++
                }

                currentRow++
            }

            // Navigation Controls in Row 6 (Slot 45 and 53)
            if (currentPage > 1) {
                val prevItem = makeItem(Material.ARROW) {
                    named("&a◀ Previous Page")
                    setLore { line("&7Go to page ${currentPage - 1}") }
                }
                addButton(45) {
                    displayItem = prevItem
                    onClick { openPage(player, currentPage - 1) }
                }
            }

            if (currentPage < maxPages) {
                val nextItem = makeItem(Material.ARROW) {
                    named("&aNext Page ▶")
                    setLore { line("&7Go to page ${currentPage + 1}") }
                }
                addButton(53) {
                    displayItem = nextItem
                    onClick { openPage(player, currentPage + 1) }
                }
            }
        }

        menu.open(player)
    }

    private fun getVoteCount(player: Player): Int {
        var value = 1

        for (permission in player.effectivePermissions.filter { it.permission.startsWith("cubedcraft.mapvotes.") }) {
            val num = permission.permission.substring("cubedcraft.mapvotes.".length)
            try {
                Debug.log("${player.name} is eligible for $num")
                value = num.toInt()
            } catch (exception: Exception) {
                Debug.error(Exception("num $num is not a valid number", exception))
            }
        }

        Debug.log("${player.name} has $value votes")
        return value
    }
}

data class MapVote(val map: TNTWarsMap, val amount: Int)