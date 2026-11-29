package com.jeroenvdg.tntwars.commands

import com.jeroenvdg.minigame_utilities.Debug
import com.jeroenvdg.minigame_utilities.commands.CommandData
import com.jeroenvdg.minigame_utilities.commands.CommandError
import com.jeroenvdg.minigame_utilities.commands.CommandHandler
import com.jeroenvdg.minigame_utilities.commands.builders.CommandBuilder
import com.jeroenvdg.tntwars.EventBus
import com.jeroenvdg.tntwars.InfluenceType
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.commands.parameters.gamemodeParam
import com.jeroenvdg.tntwars.commands.parameters.mapParam
import com.jeroenvdg.tntwars.commands.parameters.teamParam
import com.jeroenvdg.tntwars.commands.parameters.userParam
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.MatchEndReason
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.Siege.Siege
import com.jeroenvdg.tntwars.game.gamemodes.CoreDefense.CoreDefense
import com.jeroenvdg.tntwars.game.gamemodes.TestRound.TestRound
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.title.Title
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.entity.Player

class GameCommand : CommandHandler() {

    init {
        builder(
                CommandBuilder("game") {
                    helpCommand()
                    subCommand("start") {
                        permissions("tntwars.game.admin")
                        execute(::start)
                    }

                    subCommand("stop") {
                        permissions("tntwars.game.admin")
                        execute(::stop)
                    }

                    subCommand("leave") {
                        permissions("tntwars.game.admin")
                        execute(::leaveSystem)
                    }

                    subCommand("join") {
                        permissions("tntwars.game.admin")
                        execute(::joinSystem)
                    }

                    subCommand("setTeam") {
                        permissions("tntwars.game.admin")
                        userParam("User", true, allowAll = true)
                        teamParam("Team", true)
                        execute(::setUserTeam)
                    }

                    subCommand("skipGracePeriod") {
                        permissions("tntwars.game.admin")
                        execute(::skipGracePeriod)
                    }

                    subCommand("loadMap") {
                        permissions("tntwars.game.admin")
                        mapParam("Map", false, mustBeEnabled = true)
                        execute(::loadMap)
                    }

                    subCommand("loadRandomMap") {
                        permissions("tntwars.game.admin")
                        gamemodeParam("Gamemode", false)
                        execute(::loadRandomMap)
                    }

                    subCommand("setTNTStrength") {
                        permissions("tntwars.game.admin")
                        floatParam("Strength", true)
                        execute { data, sender ->
                            val strength = data.getParam<Float>("strength")
                            if (strength < 0) {
                                GameManager.instance.activeMap.tntStrength = -1f
                            } else {
                                GameManager.instance.activeMap.tntStrength = strength
                            }
                            sender.sendMessage(
                                    data.format(
                                            "The tnt explosion strength has been overridden to &p${GameManager.instance.activeMap.tntStrength}"
                                    )
                            )
                        }
                    }

                    subCommand("setFuseTicks") {
                        permissions("tntwars.game.admin")
                        intParam("Ticks", true)
                        execute { data, sender ->
                            val ticks = data.getParam<Int>("Ticks")
                            if (ticks < 0) {
                                GameManager.instance.activeMap.fuseTicks = -1
                            } else {
                                GameManager.instance.activeMap.fuseTicks = ticks
                            }
                            sender.sendMessage(
                                    data.format(
                                            "The tnt fuse ticks has been overridden to &p${GameManager.instance.activeMap.fuseTicks}"
                                    )
                            )
                        }
                    }

                    subCommand("setTntCount") {
                        permissions("tntwars.game.admin")
                        intParam("Ticks", true)
                        execute { data, sender ->
                            val count = data.getParam<Int>("Count")
                            if (count < 0) {
                                GameManager.instance.activeMap.tntCount = -1
                            } else {
                                GameManager.instance.activeMap.tntCount = count
                            }
                            sender.sendMessage(
                                    data.format(
                                            "The tnt count has been overridden to &p${GameManager.instance.activeMap.tntCount}"
                                    )
                            )
                        }
                    }

                    subCommand("giveCoins") {
                        permissions("tntwars.game.admin")
                        intParam("Amount", true, min = 1)
                        playerParam("Player", false, online = true)
                        execute { data, sender ->
                            val target = data.getParam("Player", sender)
                            val count = data.getParam<Int>("Amount")

                            val targetUser =
                                    PlayerManager.instance.get(target)
                                            ?: throw CommandError("User must be online")
                            targetUser.stats.coins += count

                            sender.sendMessage(
                                    data.format(
                                            "You have given &p${target.name} &s${count}&r coins"
                                    )
                            )
                            target.sendMessage(
                                    data.format("You have been given &p${count}&r coins")
                            )
                        }
                    }

                    subCommand("getInspector") { execute(::getInspector) }

                    subCommand("toggleBorder") { execute(::toggleBorder) }

                    subCommand("refreshGuis") {
                        permissions("tntwars.game.admin")
                        execute(::refreshGUI)
                    }

                    commandGroup("siege") {
                        permissions("tntwars.game.admin")
                        validator { _, _ ->
                            if (GameManager.instance.activeGamemode !is Siege) {
                                throw CommandError("The current gamemode is not Siege!")
                            }
                        }

                        helpCommand()
                        subCommand("setCoreHealth") {
                            intParam("Health", true, positiveOnly = true)
                            execute(::setSiegeCoreHealth)
                        }
                    }
                    
                    commandGroup("coredefense") {
                        permissions("tntwars.game.admin")
                        validator { _, _ ->
                            if (GameManager.instance.activeGamemode !is CoreDefense) {
                                throw CommandError("The current gamemode is not Core Defense!")
                            }
                        }
                        
                        helpCommand()
                        subCommand("setCoreHealth") {
                            teamParam("Team", true, includeSpectatorTeam = false)
                            intParam("Health", true, positiveOnly = true)
                            execute(::setCdCoreHealth)
                        }
                    }

                    commandGroup("testround") {
                        permissions("tntwars.game.admin")
                        validator { _, _ ->
                            if (GameManager.instance.activeGamemode !is TestRound) {
                                throw CommandError("This is not a test round!")
                            }
                        }
                        
                        helpCommand()
                        subCommand("regenTargets") {
                            execute(::TRRegenTargets)
                        }
                        subCommand("regenWall") {
                            execute(::TRRegenWall)
                        }
                    }


                    for (type in InfluenceType.entries) {
                        subCommand(type.name) {
                            for (param in type.params) {
                                add(param)
                            }

                            execute({ data, sender ->
                                val args = type.params.map { data.getParam<Any>(it.name) }
                                EventBus.onAdminGameInfluence.invoke(type, args)
                                sender.sendMessage(
                                        data.format(
                                                "Game action executed, please note that it may not be implemented"
                                        )
                                )
                            })
                        }
                    }
                }
        )
    }

    private fun start(data: CommandData, sender: Player) {
        TNTWars.instance.gameManager.startMatch()
        sender.sendMessage(data.format("Started game"))
    }

    private fun stop(data: CommandData, sender: Player) {
        TNTWars.instance.gameManager.endMatch(MatchEndReason.StaffInterference)
        sender.sendMessage(data.format("Stopped game"))
    }

    private fun leaveSystem(data: CommandData, sender: Player) {
        if (PlayerManager.instance.get(sender) == null)
                throw CommandError("You have not been released from the shackles of god")
        PlayerManager.instance.removePlayer(sender, false)
        sender.gameMode = GameMode.CREATIVE
        sender.inventory.clear()
        sender.sendMessage(data.format("You have been freed from the shackles of god"))
    }

    private fun joinSystem(data: CommandData, sender: Player) {
        if (PlayerManager.instance[sender.uniqueId] != null)
                throw CommandError("You are already shackled by god")
        PlayerManager.instance.addPlayer(sender, false)
        sender.sendMessage(data.format("The shackles of god have restrained you to the game"))
    }

    private fun setUserTeam(data: CommandData, sender: Player) {
        val team = data.getParam<Team>("Team")
        val messageConfig = TNTWars.instance.config.message
        val mapData = GameManager.instance.activeMap.getMapData()
        val gameModeKey = mapData.gamemodeName

        // Helper lambda to update inventory, set team, and send the correct modular title
        fun processTeamChange(user: TNTWarsPlayer) {
            if (user.team == team) return

            if (user.team == Team.Red && gameModeKey == "Bunker Wars") {
                user.bukkitPlayer.inventory.remove(Material.RED_CONCRETE)
                user.bukkitPlayer.inventory.remove(Material.TNT)
                user.bukkitPlayer.inventory.remove(Material.TNT_MINECART)
            }

            user.team = team

            // Fetch modular title from config based on game mode and team
            val isRed = user.team == Team.Red
            val roleTitles = messageConfig?.getRoleTitle(gameModeKey, isRed)

            val hasRoleTitle = roleTitles != null

            if (hasRoleTitle) {
                val (titleComp, subtitleComp) = roleTitles!!

                Audience.audience(user.bukkitPlayer).showTitle(Title.title(titleComp, subtitleComp))
            }

            sender.sendMessage(
                    data.format(
                            "Changed the team of &p${user.bukkitPlayer.name}&r to &s${team.name}"
                    )
            )
        }

        if (data.hasParam<TNTWarsPlayer>("User")) {
            val user = data.getParam<TNTWarsPlayer>("User")
            if (user.team == team) {
                throw CommandError(
                        "&p${user.bukkitPlayer.name}&r is already in team &s${team.name}"
                )
            }
            processTeamChange(user)
            return
        }

        val users = data.getParam<Collection<TNTWarsPlayer>>("User")
        for (user in users) {
            processTeamChange(user)
        }
    }

    private fun loadMap(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")

        TNTWars.instance.gameManager.loadMap(map)
        sender.sendMessage(data.format("Loaded map &p${map.id}"))
    }

    private fun loadRandomMap(data: CommandData, sender: Player) {
        // Check if "Gamemode" was explicitly provided as a String
        val rawParam = data.getParam<Any?>("Gamemode")
        val mode = rawParam as? String

        if (mode != null) {
            val matchingMaps =
                    TNTWars.instance.mapManager.enabledElements.filter {
                        it.gamemodeName == mode &&
                                it.name != TNTWars.instance.gameManager.activeMap.name
                    }

            val map = matchingMaps.randomOrNull()
            if (map == null) {
                sender.sendMessage(data.format("&cNo enabled maps found for mode &p$mode&c!"))
                return
            }

            TNTWars.instance.gameManager.loadMap(map)
            sender.sendMessage(data.format("Loaded a random $mode map"))
        } else {
            TNTWars.instance.gameManager.loadRandomMap()
            sender.sendMessage(data.format("Loaded a random map"))
        }
    }

    private fun getInspector(data: CommandData, sender: Player) {
        sender.inventory.addItem(BlockOwnershipManager.tool)
        sender.sendMessage(data.format("Added ownership inspector tool to your inventory"))
    }

    private fun toggleBorder(data: CommandData, sender: Player) {
        val user =
                PlayerManager.instance.get(sender)
                        ?: throw CommandError(
                                "You must obay god's will before exeuting this command"
                        )
        user.ignoreTeamBounds = !user.ignoreTeamBounds
        if (user.ignoreTeamBounds) {
            sender.sendMessage(data.format("You now ignore team bounds"))
        } else {
            sender.sendMessage(data.format("You no longer ignore team bounds"))
        }
    }

    private fun refreshGUI(data: CommandData, sender: Player) {
        try {
            TNTWars.instance.recreateGuis()
            sender.sendMessage(data.format("Refreshed guis"))
        } catch (e: Exception) {
            sender.sendMessage(data.format("Error refreshing guis, check console"))
            Debug.error(e)
        }
    }

    private fun skipGracePeriod(data: CommandData, sender: Player) {
        TNTWars.instance.gameManager.activeMap.gracePeriodTicks = -1
        sender.sendMessage(data.format("Skipped grace period"))
    }

    private fun setSiegeCoreHealth(data: CommandData, sender: Player) {
        val newHealth = data.getParam<Int>("Health")
        Siege.instance?.blueCore!!.setHealth(newHealth)
        Siege.instance?.coreController?.updateBossBar()
        sender.sendMessage(data.format("The siege core health is now &p${newHealth}"))
    }

    private fun setCdCoreHealth(data: CommandData, sender: Player) {
        val team = data.getParam<Team>("Team")
        val newHealth = data.getParam<Int>("Health")
        if (team == Team.Blue) {
            CoreDefense.instance?.coreManager!!.blueCore!!.setHealth(newHealth)
        } else {
            CoreDefense.instance?.coreManager!!.redCore!!.setHealth(newHealth)
        }

        CoreDefense.instance?.coreManager!!.updateBossBarValues()
        sender.sendMessage(data.format("The &${team.primaryColor.char}${team.name} Core &rhealth is now &p${newHealth}"))
    }

    private fun TRRegenTargets(data: CommandData, sender: Player) {
        TestRound.instance?.regenTargets()
        sender.sendMessage(data.format("Force regenerated targets"))
    }

    private fun TRRegenWall(data: CommandData, sender: Player) {
        TestRound.instance?.regenWall()
        sender.sendMessage(data.format("Force regenerated wall"))
    }
}
