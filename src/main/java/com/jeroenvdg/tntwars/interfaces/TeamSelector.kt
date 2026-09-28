package com.jeroenvdg.tntwars.interfaces

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.gui.guibuilders.HopperMenu
import com.jeroenvdg.minigame_utilities.gui.guibuilders.IMenu
import com.jeroenvdg.minigame_utilities.gui.player
import com.jeroenvdg.minigame_utilities.gui.slots.addButton
import com.jeroenvdg.minigame_utilities.makeItem
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.TeamSelectMode
import com.jeroenvdg.tntwars.game.gamemodes.DefenseGameMode
import com.jeroenvdg.tntwars.game.gamemodes.QuadWars.QuadWars
import com.jeroenvdg.tntwars.listeners.GenericItemListener
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.services.userIdentifier.UserIdentifier
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

class TeamSelector : IPlayerGUI {

    companion object : GUISingleton<TeamSelector>("TeamSelector") {
        val config
            get() = TNTWars.instance.config

        val teamSelectorItem =
                makeItem(Material.RECOVERY_COMPASS) {
                    named("&aTeams")
                    setLore("Click to open the team selector")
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
    }

    override val name
        get() = guiName

    val teamSelectPreferences = HashMap<UserIdentifier, Team>()

    private lateinit var menu: IMenu

    private val isDefense: Boolean
        get() = GameManager.instance.activeGamemode is DefenseGameMode

    private val isFourTeams: Boolean
        get() = GameManager.instance.activeGamemode is QuadWars

    private val redName: String
        get() = if (isDefense) "Attacking" else "Red"

    private val blueName: String
        get() = if (isDefense) "Defending" else "Blue"

    private fun createRedItem(): ItemStack =
            makeItem(Material.RED_BANNER) {
                named("&c$redName Team")
                setLore("Click to select this team")
            }

    private fun createBlueItem(): ItemStack =
            makeItem(Material.BLUE_BANNER) {
                named("&9$blueName Team")
                setLore("Click to select this team")
            }

    private fun createGreenItem(): ItemStack =
            makeItem(Material.GREEN_BANNER) {
                named("&aGreen Team")
                setLore("Click to select this team")
            }

    private fun createYellowItem(): ItemStack =
            makeItem(Material.YELLOW_BANNER) {
                named("&eYellow Team")
                setLore("Click to select this team")
            }

    private fun createAutoItem(): ItemStack =
            makeItem(Material.CLOCK) {
                named("&aAuto Team")
                setLore("Click to select a random team")
            }

    private fun makeDisabledItem(nameProvider: () -> String): ItemStack {
        return makeItem(Material.BARRIER) {
            named(nameProvider())
            setLore("&7Disabled in tournament mode")
        }
    }

    override fun open(player: Player) {
        // Rebuild menu dynamically to evaluate current gamemode state
        create()
        menu.open(player)
        Soundial.play(player, Soundial.UIOpen)
    }

    override fun create() {
        teamSelectPreferences.clear()

        menu =
                HopperMenu("Pick a team") {
                    if (config.gameConfig.tournamentMode.enabled) {
                        addButton(0) { displayItem = makeDisabledItem { "&9$blueName Team" } }
                    } else {
                        addButton(0) {
                            displayItem = createBlueItem()
                            onClick { event -> teamButtonClickedHandler(event, Team.Blue) }
                        }
                    }

                    if (isFourTeams) {
                        addButton(1) {
                            displayItem = createGreenItem()
                            onClick { event -> teamButtonClickedHandler(event, Team.Green) }
                        }

                        addButton(3) {
                            displayItem = createYellowItem()
                            onClick { event -> teamButtonClickedHandler(event, Team.Yellow) }
                        }
                    }

                    addButton(2) {
                        displayItem = createAutoItem()
                        onClick { event ->
                            val player = event.player
                            val user = TNTWars.instance.playerManager.get(player) ?: return@onClick

                            val isQuadWars = GameManager.instance.activeGamemode is QuadWars

                            val activeTeams =
                                    if (isQuadWars) {
                                        listOf(Team.Red, Team.Blue, Team.Green, Team.Yellow)
                                    } else {
                                        listOf(Team.Red, Team.Blue)
                                    }

                            fun getRole(team: Team): String {
                                return if (isDefense && (team == Team.Red || team == Team.Blue)) {
                                    if (team == Team.Blue) "Defending" else "Attacking"
                                } else {
                                    team.name
                                }
                            }

                            when (GameManager.instance.teamSelectMode) {
                                TeamSelectMode.Queue -> {
                                    user.team = Team.Queue
                                    player.sendMessage(Textial.info("&eYou have joined the queue"))
                                    Soundial.play(player, Soundial.Success)
                                }
                                TeamSelectMode.Join -> {
                                    if (user.team.isSpectatorTeam) {
                                        GameManager.instance.addPlayerToRandomTeam(user)
                                        val role = getRole(user.team)
                                        player.sendMessage(
                                                Textial.info(
                                                        "&eYou have joined the &${user.team.primaryColor.char}${role}&e team"
                                                )
                                        )
                                        Soundial.play(player, Soundial.Success)
                                    } else {
                                        // Find the active team with the lowest player count
                                        val otherTeams = activeTeams.filter { it != user.team }
                                        val targetTeam =
                                                otherTeams.minByOrNull { it.usersInTeam().size }

                                        val currentTeamCount = user.team.usersInTeam().size
                                        val targetTeamCount = targetTeam?.usersInTeam()?.size ?: 0

                                        // Only allow swapping if the current team has at least 2
                                        // more players than the target team
                                        if (targetTeam == null ||
                                                        currentTeamCount - targetTeamCount < 2
                                        ) {
                                            player.sendMessage(
                                                    Textial.info.parse(
                                                            "&cYou cannot switch to this team right now"
                                                    )
                                            )
                                            Soundial.play(player, Soundial.UIFail)
                                            return@onClick
                                        }

                                        user.team = targetTeam
                                        val role = getRole(user.team)
                                        player.sendMessage(
                                                Textial.info.parse(
                                                        "&eYou have swapped to the &${user.team.primaryColor.char}${role}&e team"
                                                )
                                        )
                                        Soundial.play(player, Soundial.Success)
                                    }
                                }
                                TeamSelectMode.None, TeamSelectMode.TempDisable -> {
                                    player.sendMessage(
                                            Textial.info.parse(
                                                    "&aHow did you even open this menu at this stage?"
                                            )
                                    )
                                    Soundial.play(player, Soundial.UIFail)
                                }
                            }

                            player.closeInventory()
                        }
                    }

                    if (config.gameConfig.tournamentMode.enabled) {
                        addButton(4) { displayItem = makeDisabledItem { "&c$redName Team" } }
                    } else {
                        addButton(4) {
                            displayItem = createRedItem()
                            onClick { event -> teamButtonClickedHandler(event, Team.Red) }
                        }
                    }
                }
    }

    private fun teamButtonClickedHandler(event: InventoryClickEvent, team: Team) {
        val player = event.player
        val user = PlayerManager.instance.get(player) ?: return

        var role = team.name

        if (isDefense) {
            role = if (team == Team.Blue) "Defending" else "Attacking"
        }

        when (GameManager.instance.teamSelectMode) {
            TeamSelectMode.Queue -> {
                user.team = Team.Queue
                teamSelectPreferences[user.identifier] = team
                player.sendMessage(
                        Textial.info(
                                "&eYou have joined the queue with preference for the &${team.primaryColor.char}${role} &r&eteam"
                        )
                )
                Soundial.play(player, Soundial.Success)
            }
            TeamSelectMode.Join -> {
                if (user.team == team) {
                    player.sendMessage(Textial.msg.parse("&cYou are already in this team"))
                } else if (user.team.isGameTeam) {
                    val usersInTeam = user.team.usersInTeam()
                    val usersInTargetTeam = team.usersInTeam()
                    if (usersInTeam.size - 1 <= usersInTargetTeam.size) {
                        player.sendMessage(
                                Textial.msg.parse("&cYou cannot switch to this team right now")
                        )
                        Soundial.play(player, Soundial.UIFail)
                        return
                    }
                    user.team = team
                    player.sendMessage(
                            Textial.info(
                                    "&eYou have switched to the &${team.primaryColor.char}${role}&e team"
                            )
                    )
                    Soundial.play(player, Soundial.Success)
                } else {
                    val usersInTargetTeam = team.usersInTeam()
                    val usersInOtherTeam =
                            (if (team == Team.Blue) Team.Red else Team.Blue).usersInTeam()
                    if (usersInTargetTeam.size > usersInOtherTeam.size) {
                        player.sendMessage(
                                Textial.msg.parse("&cYou cannot switch to this team right now")
                        )
                        Soundial.play(player, Soundial.UIFail)
                        return
                    }
                    user.team = team
                    player.sendMessage(
                            Textial.info(
                                    "&eYou have joined the &${team.primaryColor.char}${role}&e team"
                            )
                    )
                    Soundial.play(player, Soundial.Success)
                }
            }
            TeamSelectMode.None, TeamSelectMode.TempDisable -> {
                player.sendMessage(
                        Textial.msg.parse("&aHow did you even open this menu at this stage?")
                )
                Soundial.play(player, Soundial.UIFail)
            }
        }
    }
}
