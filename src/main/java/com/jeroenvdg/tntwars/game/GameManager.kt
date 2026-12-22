package com.jeroenvdg.tntwars.game

import com.jeroenvdg.minigame_utilities.Debug
import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.EventBus
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.Bastion
import com.jeroenvdg.tntwars.game.gamemodes.DefenseGameMode
import com.jeroenvdg.tntwars.game.gamemodes.PVPGameMode
import com.jeroenvdg.tntwars.game.gamemodes.QuadChaos.QuadChaos
import com.jeroenvdg.tntwars.game.gamemodes.Scavenge.Scavenge
import com.jeroenvdg.tntwars.game.gamemodes.TestRound.TestRound
import com.jeroenvdg.tntwars.game.states.*
import com.jeroenvdg.tntwars.interfaces.MapSelector
import com.jeroenvdg.tntwars.interfaces.SkipMap
import com.jeroenvdg.tntwars.interfaces.TeamSelector
import com.jeroenvdg.tntwars.managers.PlayerStatsManager
import com.jeroenvdg.tntwars.managers.PollManager
import com.jeroenvdg.tntwars.managers.mapManager.ActiveMap
import com.jeroenvdg.tntwars.managers.mapManager.MapManager
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import com.jeroenvdg.tntwars.services.discord.IDiscordBridge
import com.jeroenvdg.tntwars.services.playerStats.RoundData
import com.jeroenvdg.tntwars.services.webhookService.IWebhookService
import java.time.Duration
import kotlin.random.Random
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.title.Title
import net.kyori.adventure.title.Title.Times
import org.bukkit.Bukkit
import org.bukkit.World
import org.bukkit.plugin.Plugin

class GameManager(val mapManager: MapManager, val plugin: Plugin) {

    companion object {
        val instance
            get() = TNTWars.instance.gameManager
        val config
            get() = TNTWars.instance.config
    }

    var teamSelectMode = TeamSelectMode.None
        private set
    val playerGameContext
        get() = (stateMachine.activeState as BaseGameState).playerContextProvider
    val activeMap
        get() = currentMap!!
    var currentMap: ActiveMap? = null
        private set
    var isActive = false
        private set
    var activeGamemode: Gamemode? = null
        private set
    var activeWorld: World? = null
        private set

    var hasOvertime = false

    private val stateMachine: GameStateMachine = GameStateMachine(this)

    fun activate() {
        if (isActive) return
        loadRandomMap()
        if (currentMap == null) {
            return
        }

        isActive = true
        activeWorld = activeMap.managedWorld.world

        stateMachine.activate()
    }

    fun deactivate() {
        if (!isActive) return
        isActive = false
        PollManager.cancelAll()
        currentMap?.dispose()
        stateMachine.deactivate()
    }

    fun startMatch(): Boolean {
        if (stateMachine.activeState !is WaitingState && stateMachine.activeState !is CountdownState
        ) {
            return false
        }

        SkipMap.hide()

        stateMachine.gotoState(MatchState::class.java)

        val map = currentMap
        if (map != null && config.discordConfig.enabled) {
            val mapData = map.getMapData()
            val isDefense = activeGamemode is DefenseGameMode
            val isTestRound =
                    activeGamemode is TestRound ||
                            mapData.gamemodeName.equals("Test Round", ignoreCase = true)
            val isQuad =
                    mapData.gamemodeName.equals(
                            "Quad Chaos",
                            ignoreCase = true
                    ) // or `activeGamemode is QuadChaosGameMode`
            val bastion = activeGamemode as? Bastion
            val isBastion =
                    bastion != null || mapData.gamemodeName.equals("Bastion", ignoreCase = true)

            val teams = linkedMapOf<String, List<String>>()
            if (isDefense) {
                teams["Defender"] = Team.Blue.usersInTeam().map { it.bukkitPlayer.name }
                teams["Attacker"] = Team.Red.usersInTeam().map { it.bukkitPlayer.name }
            } else if (isQuad) {
                teams["Blue"] = Team.Blue.usersInTeam().map { it.bukkitPlayer.name }
                teams["Red"] = Team.Red.usersInTeam().map { it.bukkitPlayer.name }
                teams["Yellow"] = Team.Yellow.usersInTeam().map { it.bukkitPlayer.name }
                teams["Green"] = Team.Green.usersInTeam().map { it.bukkitPlayer.name }
            } else if (isBastion) {
                teams["Defender"] = Team.Blue.usersInTeam().map { it.bukkitPlayer.name }
            } else {
                teams["Blue"] = Team.Blue.usersInTeam().map { it.bukkitPlayer.name }
                teams["Red"] = Team.Red.usersInTeam().map { it.bukkitPlayer.name }
            }

            val testers =
                    PlayerManager.instance.players.filter { !it.team.isSpectatorTeam }.map {
                        it.bukkitPlayer.name
                    }

            val mapCreator = mapData.creator.ifBlank { "Unknown" }
            val discord = IDiscordBridge.current()

            if (isBastion) {
                val difficulty = (bastion ?: Bastion.instance)?.getCurrentDifficulty() ?: "Normal"
                discord.announceBastionMatchStart(
                        mapName = map.name,
                        mapCreator = mapCreator,
                        difficulty = difficulty,
                        isTestRound = isTestRound,
                        teams = teams,
                        testers = testers
                )
            } else {
                discord.announceMatchStart(
                        mapName = map.name,
                        mapCreator = mapCreator,
                        gamemodeName = mapData.gamemodeName,
                        isTestRound = isTestRound,
                        teams = teams,
                        testers = testers
                )
            }
        }

        return true
    }

    fun overtime() {
        if (hasOvertime) return
        val state = stateMachine.activeState as? MatchState
        state?.overtime()
        hasOvertime = true
    }

    fun endMatch(matchEndReason: MatchEndReason): Boolean {
        SkipMap.reset()
        PollManager.cancelAll()
        if (stateMachine.activeState !is MatchState) {
            return false
        }

        PlayerManager.instance.players.forEach {
            it.bukkitPlayer.removePotionEffect(org.bukkit.potion.PotionEffectType.GLOWING)
        }

        val titleTimes =
                Times.times(Duration.ofSeconds(1), Duration.ofSeconds(5), Duration.ofSeconds(1))
        val title = Title.title(matchEndReason.title, matchEndReason.subtitle, titleTimes)
        Audience.audience(PlayerManager.instance.players.map { it.bukkitPlayer }).showTitle(title)
        Bukkit.broadcast(matchEndReason.message)
        Soundial.playAll(Soundial.MatchEnded, 1f)

        val winningTeam = matchEndReason.teamThatWon
        val playerStatsManager = PlayerStatsManager.instance
        val mostValuablePlayer = playerStatsManager.getMostValuablePlayer(winningTeam)
        val mvpName = mostValuablePlayer?.bukkitPlayer?.name
        if (mostValuablePlayer != null) {
            mostValuablePlayer.stats.mvpCount++
            playerStatsManager.applyRewards(
                    mostValuablePlayer,
                    TNTWars.instance.config.rewardConfig.mvpRewards
            )
        }

        if (winningTeam != null) {
            for (user in winningTeam.usersInTeam()) {
                playerStatsManager.addWin(user)
            }
        }

        val mapName = activeMap.name
        val gamemodeName = activeMap.getMapData().gamemodeName

        val roundData =
                RoundData(
                        mapName,
                        winningTeam?.name,
                        gamemodeName,
                        mostValuablePlayer?.identifier,
                        activeMap.startedTime,
                        System.currentTimeMillis()
                )

        // 1. Send summaries and save stats while activeGamemode is still valid!
        if (activeGamemode !is TestRound) {
            playerStatsManager.sendRoundSummaries(winningTeam)
            playerStatsManager.saveAllUsers()
            playerStatsManager.saveRoundSummary(roundData)
        }

        playerStatsManager.resetRoundStatistics()

        if (config.discordConfig.enabled) {
            val isTestRound = activeGamemode is TestRound
            val bastion = activeGamemode as? Bastion
            val elapsedTime = bastion?.let { it.formatTime(it.elapsedSeconds) }

            IDiscordBridge.current()
                    .announceMatchEnd(
                            winningTeamName = winningTeam?.name,
                            gamemodeName = gamemodeName,
                            mapName = mapName,
                            mvpName = mvpName,
                            isTestRound = isTestRound,
                            elapsedTime = elapsedTime
                    )
        }

        // 2. NOW do the teardown and clean up activeGamemode at the end
        TNTWars.instance.mapMechanicManager.handleMatchEnd()
        activeGamemode?.onEnd()
        activeGamemode = null
        hasOvertime = false

        TeamSelector.instance.create()

        EventBus.onMatchEnded.invoke(matchEndReason)

        if (config.discordConfig.enabled && config.gameConfig.tournamentMode.enabled) {
            val wh = IWebhookService.current()
            var message = "Top Players\n"

            for (player in playerStatsManager.getPlayers()) {
                message += "* ${player.bukkitPlayer.name}: ${player.stats.kills} kills\n"
            }

            wh.send(message)
        }

        stateMachine.gotoState(MatchEndedState::class.java)
        return true
    }

    fun getTeamLives(team: Team): Int {
        val state = stateMachine.activeState as? MatchState
        return state?.getTeamLives(team) ?: 0
    }

    fun getTimeLeft(): Int {
        val state = stateMachine.activeState as? MatchState
        return state?.getTimeLeft() ?: 0
    }

    fun setTeamSelectMode(mode: TeamSelectMode) {
        if (mode == teamSelectMode) return
        teamSelectMode = mode
        EventBus.onTeamSelectorModeChanged.invoke(mode)
    }

    fun loadMap(map: TNTWarsMap) {
        activeGamemode?.onEnd()
        activeGamemode = null

        val previousMap = currentMap
        currentMap = mapManager.activateMap(map)

        val gamemodeName = currentMap!!.getMapData().gamemodeName
        activeGamemode = GamemodeRegistry.create(gamemodeName)

        stateMachine.gotoState(WaitingState::class.java)

        MapSelector.instance.create()

        EventBus.onMapChanged.invoke(currentMap!!)

        Bukkit.broadcast(activeMap.mapMessage)

        previousMap?.dispose()
    }

    fun loadMapFromSelector() {
        val mapsAvailable = MapSelector.instance.maps
        val countedVotes = HashMap<TNTWarsMap, Int>()
        for (tntWarsMap in mapsAvailable) {
            countedVotes[tntWarsMap] = 0
        }

        var highestVotedMap = mapsAvailable.random()
        var highestVoteCount = 0

        for (vote in MapSelector.instance.votes) {
            val count = (countedVotes[vote.value.map] ?: 0) + vote.value.amount
            countedVotes[vote.value.map] = count

            if (count > highestVoteCount || (count == highestVoteCount && Random.nextBoolean())) {
                highestVotedMap = vote.value.map
                highestVoteCount = count
            }
        }

        loadMap(highestVotedMap)
    }

    fun loadRandomMap() {
        if (mapManager.enabledElements.isEmpty()) {
            Debug.broadcast("&cNo maps enabled!")
            return
        }
        loadMap(mapManager.enabledElements.random())
    }

    fun sendQueuedPlayersToTeams() {
        val isTestRound = GameManager.instance.activeGamemode is TestRound
        val isBastion = GameManager.instance.activeGamemode is Bastion
        val isQuadChaos = GameManager.instance.activeGamemode is QuadChaos

        // Force Red only in TestRound; use survivingTeams in QuadChaos; otherwise default Red/Blue
        val activeTeams =
                when {
                    isTestRound -> listOf(Team.Red)
                    isBastion -> listOf(Team.Blue)
                    isQuadChaos -> QuadChaos.instance?.survivingTeams
                                    ?: listOf(Team.Red, Team.Blue, Team.Green, Team.Yellow)
                    else -> listOf(Team.Red, Team.Blue)
                }

        // Safety fallback if activeTeams is somehow empty
        if (activeTeams.isEmpty()) return

        val unselectedPlayers = Team.Queue.usersInTeam().toMutableList()
        val pendingJoins = activeTeams.associateWith { mutableListOf<TNTWarsPlayer>() }

        // 1. Process explicit team preferences for active (non-eliminated) teams
        val preferences = TeamSelector.instance.teamSelectPreferences.toList().shuffled()
        for ((userIdentifier, teamPreference) in preferences) {
            val user = PlayerManager.instance.get(userIdentifier) ?: continue
            // Only assign if the team preference is still alive in the active teams list
            if (teamPreference in activeTeams) {
                unselectedPlayers.remove(user)
                pendingJoins[teamPreference]?.add(user)
            }
        }
        TeamSelector.instance.teamSelectPreferences.clear()

        // 2. Distribute unselected queued players to the surviving team with the lowest projected
        // count
        unselectedPlayers.shuffle()
        for (unselectedPlayer in unselectedPlayers) {
            val targetTeam =
                    activeTeams.minByOrNull { team ->
                        team.usersInTeam().size + (pendingJoins[team]?.size ?: 0)
                    }
                            ?: activeTeams.random()

            pendingJoins[targetTeam]?.add(unselectedPlayer)
        }

        // 3. Rebalance teams if preference skews caused an imbalance
        while (activeTeams.size > 1) {
            val minTeam =
                    activeTeams.minByOrNull { team ->
                        team.usersInTeam().size + (pendingJoins[team]?.size ?: 0)
                    }
                            ?: break
            val maxTeam =
                    activeTeams.maxByOrNull { team ->
                        team.usersInTeam().size + (pendingJoins[team]?.size ?: 0)
                    }
                            ?: break

            val minCount = minTeam.usersInTeam().size + (pendingJoins[minTeam]?.size ?: 0)
            val maxCount = maxTeam.usersInTeam().size + (pendingJoins[maxTeam]?.size ?: 0)

            // Stop if teams are balanced within 1 player or if maxTeam has no pending players to
            // shift
            if (maxCount - minCount <= 1 || pendingJoins[maxTeam].isNullOrEmpty()) {
                break
            }

            val movedPlayer = pendingJoins[maxTeam]?.removeLastOrNull() ?: break
            pendingJoins[minTeam]?.add(movedPlayer)
        }

        // 4. Assign teams and notify players
        val isDefense = activeGamemode is DefenseGameMode

        for (team in activeTeams) {
            val teamName =
                    when {
                        isDefense && team == Team.Red -> "Attacking"
                        isDefense && team == Team.Blue -> "Defending"
                        else -> team.name
                    }

            val joinMsg =
                    Textial.info("&eYou have joined the &${team.primaryColor.char}$teamName&e team")
            val playersToJoin = pendingJoins[team] ?: continue
            playersToJoin.shuffle()

            for (user in playersToJoin) {
                user.team = team
                user.bukkitPlayer.sendMessage(joinMsg)
                (activeGamemode as? PVPGameMode)?.giveWeapons(user.bukkitPlayer)
                (activeGamemode as? Scavenge)?.giveMultitool(user.bukkitPlayer)
            }
        }
    }

    fun addPlayerToRandomTeam(user: TNTWarsPlayer) {
        user.team = Team.Spectator

        val isQuadChaos = GameManager.instance.activeGamemode is QuadChaos

        // Restrict random/auto assignment ONLY to surviving active teams
        val eligibleTeams =
                if (isQuadChaos) {
                    QuadChaos.instance?.survivingTeams
                            ?: listOf(Team.Red, Team.Blue, Team.Green, Team.Yellow)
                } else {
                    listOf(Team.Red, Team.Blue)
                }

        if (eligibleTeams.isEmpty()) return

        // Find the minimum player count across the eligible surviving teams
        val minPlayerCount = eligibleTeams.minOf { it.usersInTeam().size }

        // Filter to only teams that have the lowest player count and pick one randomly
        val targetTeams = eligibleTeams.filter { it.usersInTeam().size == minPlayerCount }
        user.team = targetTeams.random()
    }

    fun isGameWorld(world: World): Boolean {
        return currentMap?.managedWorld?.world == world
    }
}
