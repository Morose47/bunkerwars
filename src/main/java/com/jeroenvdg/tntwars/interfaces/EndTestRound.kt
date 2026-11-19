package com.jeroenvdg.tntwars.interfaces

import com.jeroenvdg.minigame_utilities.*
import com.jeroenvdg.minigame_utilities.gui.guibuilders.HopperMenu
import com.jeroenvdg.minigame_utilities.gui.guibuilders.IMenu
import com.jeroenvdg.minigame_utilities.gui.player
import com.jeroenvdg.minigame_utilities.gui.slots.addButton
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.gamemodes.DefenseGameMode
import com.jeroenvdg.tntwars.listeners.GenericItemListener
import com.jeroenvdg.tntwars.managers.mapManager.MapManager
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import kotlin.collections.set
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

class EndTestRound : IPlayerGUI {

    companion object : GUISingleton<EndTestRound>("EndTestRound") {}

    override val name
        get() = guiName

    lateinit var votes: HashMap<String, ETRSkipVote>
        private set

    private lateinit var menu: IMenu

    override fun create() {
        val yes = makeItem(Material.LIME_WOOL) {
                    named("&aYES &7[0]")
                    setLore {
                        line("")
                        line("&aEnd the test round!")
                        line("")
                        defaultLine(
                                "&x&F&C&D&0&5&C▶ ${Textial.toSmallText("click to vote")}"
                        )
                    }
                }

        val no = makeItem(Material.RED_WOOL) {
                    named("&cNO &7[0]")
                    setLore {
                        line("")
                        line("&cWe want to keep testing!")
                        line("")
                        defaultLine(
                                "&x&F&C&D&0&5&C▶ ${Textial.toSmallText("click to vote")}"
                        )
                    }
                }
        votes = HashMap()
        menu = HopperMenu("End Test Round?") {
                addButton(0) {
                    displayItem = yes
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
                            votes[playerKey] = ETRSkipVote(ETRSkipOption.YES, count)
                            Soundial.play(event.player, Soundial.Success)
                            event.player.sendMessage(
                                    Textial.deserialize(
                                            "&7ℹ &aYou voted &aYes&7. &7${count} votes"
                                    )
                            )

                            editItem(yes) {
                                val mapVotes =
                                        votes.values.filter { it.option == ETRSkipOption.YES}.sumOf {
                                            it.amount
                                        }

                                val displayAmount = if (mapVotes > 1) mapVotes else 1
                                yes.amount = displayAmount

                                meta.displayName(
                                        Textial.deserialize(
                                                "&aYES &7[$mapVotes]"
                                        )
                                )
                            }

                            displayItem = yes
                        }
                    }
                }

                addButton(4) {
                    displayItem = no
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
                            votes[playerKey] = ETRSkipVote(ETRSkipOption.NO, count)
                            Soundial.play(event.player, Soundial.Success)
                            event.player.sendMessage(
                                    Textial.deserialize(
                                            "&7ℹ &aYou voted &cNo&7. &7${count} votes"
                                    )
                            )

                            editItem(no) {
                                val mapVotes =
                                        votes.values.filter { it.option == ETRSkipOption.NO }.sumOf {
                                            it.amount
                                        }

                                val displayAmount = if (mapVotes > 1) mapVotes else 1
                                no.amount = displayAmount

                                meta.displayName(
                                        Textial.deserialize(
                                                "&cNO &7[$mapVotes]"
                                        )
                                )
                            }

                            displayItem = no
                        }
                    }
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

enum class ETRSkipOption {
    YES,
    NO,
}

data class ETRSkipVote(val option: ETRSkipOption, val amount: Int)
