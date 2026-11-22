package com.jeroenvdg.tntwars.interfaces

import com.jeroenvdg.minigame_utilities.*
import com.jeroenvdg.minigame_utilities.gui.guibuilders.HopperMenu
import com.jeroenvdg.minigame_utilities.gui.guibuilders.IMenu
import com.jeroenvdg.minigame_utilities.gui.player
import com.jeroenvdg.minigame_utilities.gui.slots.addButton
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.MatchEndReason
import com.jeroenvdg.tntwars.listeners.GenericItemListener
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import kotlin.collections.set

class SkipMap : IPlayerGUI {

    companion object : GUISingleton<SkipMap>("SkipMap") {
        lateinit var mapSkipItem: ItemStack
            private set
    }

    override val name
        get() = guiName

    var isVoting: Boolean = false
        private set

    var isVisible: Boolean = true
        private set

    lateinit var votes: HashMap<String, MapSkipVote>
        private set

    private lateinit var menu: IMenu
    private lateinit var yesItem: ItemStack
    private lateinit var noItem: ItemStack

    override fun create() {
        mapSkipItem = makeItem(Material.ARROW) {
            named("&cSkip Current Map")
            setLore("Click to open the ballot to skip this map")
            withPersistentData(GenericItemListener.guiKey, guiName)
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

        yesItem = makeItem(Material.LIME_WOOL) {
            named("&aYES &7[0]")
            setLore {
                line("")
                line("&aSkip the current map!")
                line("")
                defaultLine(
                    "&x&F&C&D&0&5&C▶ ${Textial.toSmallText("click to vote")}"
                )
            }
        }

        noItem = makeItem(Material.RED_WOOL) {
            named("&cNO &7[0]")
            setLore {
                line("")
                line("&cStay on the current map!")
                line("")
                defaultLine(
                    "&x&F&C&D&0&5&C▶ ${Textial.toSmallText("click to vote")}"
                )
            }
        }

        votes = HashMap()

        menu = HopperMenu("Skip Current Map?") {
            addButton(0) {
                displayItem = yesItem
                onClick { event ->
                    val playerKey = event.player.uniqueId.toString()
                    if (votes[playerKey] != null) {
                        Soundial.play(event.player, Soundial.Fail)
                        event.player.sendMessage(
                            Textial.deserialize(
                                "&cYou have already voted for an option"
                            )
                        )
                    } else {
                        val count = getVoteCount(event.player)
                        votes[playerKey] = MapSkipVote(MapSkipOption.YES, count)
                        Soundial.play(event.player, Soundial.Success)
                        event.player.sendMessage(
                            Textial.deserialize(
                                "&7ℹ &aYou voted &aYes&7. &7${count} votes"
                            )
                        )

                        editItem(yesItem) {
                            val mapVotes =
                                votes.values.filter { it.option == MapSkipOption.YES }.sumOf {
                                    it.amount
                                }

                            yesItem.amount = if (mapVotes > 1) mapVotes else 1
                            meta.displayName(
                                Textial.deserialize(
                                    "&aYES &7[$mapVotes]"
                                )
                            )
                        }

                        displayItem = yesItem
                    }
                }
            }

            addButton(4) {
                displayItem = noItem
                onClick { event ->
                    val playerKey = event.player.uniqueId.toString()
                    if (votes[playerKey] != null) {
                        Soundial.play(event.player, Soundial.Fail)
                        event.player.sendMessage(
                            Textial.deserialize(
                                "&cYou have already voted for an option"
                            )
                        )
                    } else {
                        val count = getVoteCount(event.player)
                        votes[playerKey] = MapSkipVote(MapSkipOption.NO, count)
                        Soundial.play(event.player, Soundial.Success)
                        event.player.sendMessage(
                            Textial.deserialize(
                                "&7ℹ &aYou voted &cNo&7. &7${count} votes"
                            )
                        )

                        editItem(noItem) {
                            val mapVotes =
                                votes.values.filter { it.option == MapSkipOption.NO }.sumOf {
                                    it.amount
                                }

                            noItem.amount = if (mapVotes > 1) mapVotes else 1
                            meta.displayName(
                                Textial.deserialize(
                                    "&cNO &7[$mapVotes]"
                                )
                            )
                        }

                        displayItem = noItem
                    }
                }
            }
        }
    }

    /**
     * Entry point when a player clicks the mapSkipItem in their inventory/hotbar.
     */
    override fun open(player: Player) {
        if (isVoting) {
            openMenu(player)
        } else {
            startVote(player)
        }
    }

    fun reset() {
        isVisible = true
        isVoting = false
        if (::votes.isInitialized) {
            votes.clear()
        }
        if (::yesItem.isInitialized && ::noItem.isInitialized) {
            resetItemDisplays()
        }
    }

    private fun startVote(sender: Player) {
        isVoting = true
        votes.clear()
        resetItemDisplays()

        val activePlayers =
            PlayerManager.instance.findUsersInTeam(Team.Spectator) +
                    PlayerManager.instance.findUsersInTeam(Team.Queue)

        // Open GUI for every player on active teams
        activePlayers.forEach { user -> 
            if (user.team == Team.Queue) {
                user.team = Team.Spectator
            }
            
            open(user.bukkitPlayer) 
        }

        Bukkit.broadcast(
            Textial.bc.format("&6A vote to skip the map has started! You have 15 seconds to vote.")
        )

        // Schedule 15-second vote evaluation
        Bukkit.getScheduler().runTaskLater(TNTWars.instance, Runnable {
            val skipVotes = votes.values

            val yesVotes = skipVotes
                .filter { it.option == MapSkipOption.YES }
                .sumOf { it.amount }

            val noVotes = skipVotes
                .filter { it.option == MapSkipOption.NO }
                .sumOf { it.amount }

            val passed = yesVotes > noVotes && yesVotes > 0

            if (passed) {
                Bukkit.broadcast(
                    Textial.bc.format("&aMap skip vote PASSED! (&a$yesVotes&r YES / &c$noVotes NO)")
                )
                GameManager.instance.loadMapFromSelector()
            } else {
                Bukkit.broadcast(
                    Textial.bc.format("&cMap skip vote FAILED! (&a$yesVotes&r YES / &c$noVotes NO)")
                )
                // Remove the skip item from all active players on failure
                isVisible = false
                activePlayers.forEach { user -> user.resetInventory() }
            }

            isVoting = false
            votes.clear()
        }, 15 * 20L)
    }

    private fun openMenu(player: Player) {
        menu.open(player)
        Soundial.play(player, Soundial.UIOpen)
    }

    private fun resetItemDisplays() {
        yesItem.amount = 1
        editItem(yesItem) {
            meta.displayName(Textial.deserialize("&aYES &7[0]"))
        }

        noItem.amount = 1
        editItem(noItem) {
            meta.displayName(Textial.deserialize("&cNO &7[0]"))
        }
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

    fun hide() {
        isVisible = false
    }
}

enum class MapSkipOption {
    YES,
    NO,
}

data class MapSkipVote(val option: MapSkipOption, val amount: Int)