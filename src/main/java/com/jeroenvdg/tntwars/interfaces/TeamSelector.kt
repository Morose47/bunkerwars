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
import com.jeroenvdg.tntwars.game.gamemodes.QuadChaos.QuadChaos
import com.jeroenvdg.tntwars.game.gamemodes.TestRound.TestRound
import com.jeroenvdg.tntwars.game.gamemodes.ArtilleryDefense.ArtilleryDefense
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
        get() = GameManager.instance.activeGamemode is QuadChaos

    private val activeTeams: List<Team>
        get() =
                if (isFourTeams) {
                    listOf(Team.Red, Team.Blue, Team.Green, Team.Yellow)
                } else {
                    listOf(Team.Red, Team.Blue)
                }

    private val redName: String
        get() = if (isDefense) "Attacking" else "Red"

    private val blueName: String
        get() = if (isDefense) "Defending" else "Blue"

    private fun isTeamEliminated(team: Team): Boolean {
        val gamemode = GameManager.instance.activeGamemode
        if (gamemode is QuadChaos) {
            return team !in gamemode.survivingTeams
        }
        return false
    }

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

    private fun makeEliminatedTeam(eliminatedTeam: () -> String): ItemStack {
        return makeItem(Material.SKELETON_SKULL) {
            named(eliminatedTeam())
            setLore("&cHas been eliminated from the match")
        }
    }

    private fun getRoleName(team: Team): String {
        return if (isDefense && (team == Team.Red || team == Team.Blue)) {
            if (team == Team.Blue) "Defending" else "Attacking"
        } else {
            team.name
        }
    }

    override fun open(player: Player) {
        val forcedTeam = when (GameManager.instance.activeGamemode) {
            is TestRound -> Team.Red
            is ArtilleryDefense -> Team.Blue
            else -> null
        }

        if (forcedTeam != null) {
            selectTeam(player, forcedTeam)
            return
        }

        create()
        menu.open(player)
        Soundial.play(player, Soundial.UIOpen)
    }

    private fun selectTeam(player: Player, team: Team) {
        val user = PlayerManager.instance.get(player) ?: return
        val role = getRoleName(team)

        when (GameManager.instance.teamSelectMode) {
            TeamSelectMode.Queue -> {
                user.team = Team.Queue
                teamSelectPreferences[user.identifier] = team
                sendQueueJoinedMessage(
                    player,
                    "&eYou have joined the queue with preference for the &${team.primaryColor.char}${role} &r&eteam"
                )
                Soundial.play(player, Soundial.Success)
            }
            TeamSelectMode.Join -> {
                if (user.team == team) {
                    player.sendMessage(Textial.msg.parse("&cYou are already in this team"))
                    Soundial.play(player, Soundial.UIFail)
                    return
                }

                val actionWord = if (user.team in activeTeams) "switched to the" else "joined the"
                user.team = team
                sendQueueJoinedMessage(
                    player,
                    "&eYou have $actionWord &${team.primaryColor.char}${role}&e team"
                )
                Soundial.play(player, Soundial.Success)
            }
            TeamSelectMode.None, TeamSelectMode.TempDisable -> {
                teamSelectPreferences[user.identifier] = team
                player.sendMessage(
                    Textial.info.parse("&eTeam preference set to &${team.primaryColor.char}${role} &r&eteam")
                )
                Soundial.play(player, Soundial.Success)
            }
        }
    }

    override fun create() {
        teamSelectPreferences.clear()

        menu =
                HopperMenu("Pick a team") {
                    // --- BLUE SLOT (Slot 0) ---
                    if (config.gameConfig.tournamentMode.enabled) {
                        addButton(0) { displayItem = makeDisabledItem { "&9$blueName Team" } }
                    } else if (isTeamEliminated(Team.Blue)) {
                        addButton(0) { displayItem = makeEliminatedTeam { "&9$blueName Team" } }
                    } else {
                        addButton(0) {
                            displayItem = createBlueItem()
                            onClick { event -> teamButtonClickedHandler(event, Team.Blue) }
                        }
                    }

                    // --- FOUR TEAMS SLOTS (Green: 1, Yellow: 3) ---
                    if (isFourTeams) {
                        if (isTeamEliminated(Team.Green)) {
                            addButton(1) { displayItem = makeEliminatedTeam { "&aGreen Team" } }
                        } else {
                            addButton(1) {
                                displayItem = createGreenItem()
                                onClick { event -> teamButtonClickedHandler(event, Team.Green) }
                            }
                        }

                        if (isTeamEliminated(Team.Yellow)) {
                            addButton(3) { displayItem = makeEliminatedTeam { "&eYellow Team" } }
                        } else {
                            addButton(3) {
                                displayItem = createYellowItem()
                                onClick { event -> teamButtonClickedHandler(event, Team.Yellow) }
                            }
                        }
                    }

                    // --- AUTO TEAM SLOT (Slot 2) ---
                    addButton(2) {
                        displayItem = createAutoItem()
                        onClick { event ->
                            val player = event.player
                            val user = TNTWars.instance.playerManager.get(player) ?: return@onClick

                            when (GameManager.instance.teamSelectMode) {
                                TeamSelectMode.Queue -> {
                                    user.team = Team.Queue
                                    sendQueueJoinedMessage(player, "&eYou have joined the queue")
                                    Soundial.play(player, Soundial.Success)
                                }
                                TeamSelectMode.Join -> {
                                    if (user.team.isSpectatorTeam) {
                                        GameManager.instance.addPlayerToRandomTeam(user)
                                        val role = getRoleName(user.team)
                                        sendQueueJoinedMessage(player, "&eYou have joined the &${user.team.primaryColor.char}${role}&e team")
                                        Soundial.play(player, Soundial.Success)
                                    } else {
                                        val otherTeams = activeTeams.filter { it != user.team && !isTeamEliminated(it) }
                                        val targetTeam =
                                                otherTeams.minByOrNull { it.usersInTeam().size }

                                        val currentCount = user.team.usersInTeam().size
                                        val targetCount = targetTeam?.usersInTeam()?.size ?: 0

                                        if (targetTeam == null || currentCount - targetCount < 2) {
                                            player.sendMessage(
                                                    Textial.info.parse(
                                                            "&cYou cannot switch to this team right now"
                                                    )
                                            )
                                            Soundial.play(player, Soundial.UIFail)
                                            return@onClick
                                        }

                                        user.team = targetTeam
                                        val role = getRoleName(user.team)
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

                    // --- RED SLOT (Slot 4) ---
                    if (config.gameConfig.tournamentMode.enabled) {
                        addButton(4) { displayItem = makeDisabledItem { "&c$redName Team" } }
                    } else if (isTeamEliminated(Team.Red)) {
                        addButton(4) { displayItem = makeEliminatedTeam { "&c$redName Team" } }
                    } else {
                        addButton(4) {
                            displayItem = createRedItem()
                            onClick { event -> teamButtonClickedHandler(event, Team.Red) }
                        }
                    }
                }
    }

    private fun sendQueueJoinedMessage(player: Player, baseMessage: String) {
        player.sendMessage(Textial.info(baseMessage))

        val activeMode = GameManager.instance.activeGamemode
        if (activeMode != null && activeMode.hasCustomRules) {
            player.sendMessage(Textial.info("&bThis gamemode has its own rules, type &e&l/rules &bto see them"))
        }
    }

    private fun teamButtonClickedHandler(event: InventoryClickEvent, targetTeam: Team) {
        val player = event.player
        val user = PlayerManager.instance.get(player) ?: return
        val role = getRoleName(targetTeam)

        // Prevent selecting an eliminated team defensively
        if (isTeamEliminated(targetTeam)) {
            player.sendMessage(Textial.msg.parse("&cThis team has been eliminated"))
            Soundial.play(player, Soundial.UIFail)
            return
        }

        when (GameManager.instance.teamSelectMode) {
            TeamSelectMode.Queue -> {
                user.team = Team.Queue
                teamSelectPreferences[user.identifier] = targetTeam
                sendQueueJoinedMessage(
                        player,
                        "&eYou have joined the queue with preference for the &${targetTeam.primaryColor.char}${role} &r&eteam"
                )
                Soundial.play(player, Soundial.Success)
            }
            TeamSelectMode.Join -> {
                if (user.team == targetTeam) {
                    player.sendMessage(Textial.msg.parse("&cYou are already in this team"))
                    return
                }

                val isCurrentlyPlaying = user.team in activeTeams
                val currentCounts =
                        activeTeams.associateWith { it.usersInTeam().size }.toMutableMap()

                if (isCurrentlyPlaying) {
                    currentCounts[user.team] = (currentCounts[user.team] ?: 1) - 1
                }
                currentCounts[targetTeam] = (currentCounts[targetTeam] ?: 0) + 1

                val maxCount = currentCounts.values.maxOrNull() ?: 0
                val minCount = currentCounts.values.minOrNull() ?: 0

                if (maxCount - minCount > 1) {
                    player.sendMessage(
                            Textial.msg.parse("&cYou cannot switch to this team right now")
                    )
                    Soundial.play(player, Soundial.UIFail)
                    return
                }

                val actionWord = if (isCurrentlyPlaying) "switched to the" else "joined the"
                user.team = targetTeam
                sendQueueJoinedMessage(player, "&eYou have $actionWord &${targetTeam.primaryColor.char}${role}&e team")
                Soundial.play(player, Soundial.Success)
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