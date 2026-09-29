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
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

class MapSelector : IPlayerGUI {

    companion object : GUISingleton<MapSelector>("MapSelector") {
        lateinit var mapSelectorItem: ItemStack
            private set
    }

    override val name
        get() = guiName

    lateinit var maps: List<TNTWarsMap>
        private set
    lateinit var votes: HashMap<String, MapVote>
        private set

    private lateinit var menu: IMenu

    override fun create() {
        mapSelectorItem =
                makeItem(Material.BOOK) {
                    named("&aMap Voting")
                    setLore { line("&7Vote for maps") }
                    withPersistentData(GenericItemListener.guiKey, name)
                    withPersistentData(
                            GenericItemListener.movableKey,
                            PersistentDataType.BOOLEAN,
                            false
                    )
                    withPersistentData(
                            GenericItemListener.droppableKey,
                            PersistentDataType.BOOLEAN,
                            false
                    )
                }

        val currentMap = GameManager.instance.currentMap
        val mapData = currentMap?.getMapData()
        maps = MapManager.instance.enabledElements.filter { it != mapData }
        votes = HashMap()

        // 6 rows (54 slots) for gamemode rows
        menu =
                ChestMenu("Vote for the next map", 6) {
                    val gamemodeOrder =
                            listOf(
                                    "Bunker Wars" to Material.IRON_DOOR,
                                    "Core Defense" to Material.DIAMOND_BLOCK,
                                    "Siege" to Material.IRON_SWORD,
                                    "Quad Chaos" to Material.NETHER_STAR,
                                    "TNTWars" to Material.TNT,
                                    "Test Round" to null // Places map directly in slot 0 of its row
                            )

                    val mapsByGamemode = maps.groupBy { it.gamemodeName }
                    var currentRow = 0

                    for ((gamemodeName, headerMaterial) in gamemodeOrder) {
                        val gamemodeMaps = mapsByGamemode[gamemodeName] ?: continue
                        var currentSlot = currentRow * 9

                        // 1. Add Header Item if a material is defined
                        if (headerMaterial != null) {
                            val headerItem =
                                    makeItem(headerMaterial) {
                                        named("&e&l$gamemodeName")
                                        setLore {
                                            line("")
                                            line("&7Available Maps: &f${gamemodeMaps.size}")
                                        }
                                    }

                            // ✅ Replaced setItem with addButton (no onClick listener = decorative
                            // display item)
                            addButton(currentSlot) { displayItem = headerItem }
                            currentSlot++
                        }

                        // 2. Add Maps for this Gamemode
                        for (map in gamemodeMaps) {
                            if (currentSlot >= (currentRow + 1) * 9) break

                            val mapItem =
                                    makeItem(map.itemMaterial) {
                                        named("&a${map.name} &7[0]")
                                        setLore {
                                            line("")
                                            line("&7Gamemode: &f${map.gamemodeName}")
                                            line("&7Creator: &f${map.creator}")
                                            line("")
                                            defaultLine(
                                                    "&x&F&C&D&0&5&C▶ ${Textial.toSmallText("click to vote")}"
                                            )
                                        }
                                    }

                            addButton(currentSlot) {
                                displayItem = mapItem
                                onClick { event ->
                                    val playerKey = event.player.uniqueId.toString()
                                    if (votes[playerKey] != null) {
                                        Soundial.play(event.player, Soundial.Fail)
                                        event.player.sendMessage(
                                                Textial.deserialize(
                                                        "&cYou have already voted for a map"
                                                )
                                        )
                                    } else {
                                        val count = getVoteCount(event.player)
                                        votes[playerKey] = MapVote(map, count)
                                        Soundial.play(event.player, Soundial.Success)
                                        event.player.sendMessage(
                                                Textial.deserialize(
                                                        "&7ℹ &aYou voted for &e&l${map.name}&a. &7${count} votes"
                                                )
                                        )

                                        editItem(mapItem) {
                                            val mapVotes =
                                                    votes.values.filter { it.map == map }.sumOf {
                                                        it.amount
                                                    }

                                            val displayAmount = if (mapVotes > 1) mapVotes else 1
                                            meta.setMaxStackSize(maxOf(64, displayAmount))
                                            mapItem.amount = displayAmount

                                            meta.displayName(
                                                    Textial.deserialize(
                                                            "&a${map.name} &7[$mapVotes]"
                                                    )
                                            )
                                        }

                                        displayItem = mapItem
                                    }
                                }
                            }
                            currentSlot++
                        }

                        currentRow++
                    }
                }
    }

    override fun open(player: Player) {
        menu.open(player)
        Soundial.play(player, Soundial.UIOpen)
    }

    private fun getVoteCount(player: Player): Int {
        var value = 1

        for (permission in
                player.effectivePermissions.filter {
                    it.permission.startsWith("cubedcraft.mapvotes.")
                }) {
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
