package com.jeroenvdg.tntwars.game.states

import com.jeroenvdg.minigame_utilities.Scheduler
import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.EventBus
import com.jeroenvdg.tntwars.InfluenceType
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.MatchEndReason
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.TeamSelectMode
import com.jeroenvdg.tntwars.game.gamemodes.CoreDefense.CoreDefense
import com.jeroenvdg.tntwars.game.gamemodes.DefenseGameMode
import com.jeroenvdg.tntwars.game.gamemodes.QuadChaos.QuadChaos
import com.jeroenvdg.tntwars.game.gamemodes.Siege.Siege
import com.jeroenvdg.tntwars.game.gamemodes.TestRound.TestRound
import com.jeroenvdg.tntwars.game.gamemodes.TurfWars.TurfWars
import com.jeroenvdg.tntwars.game.gamemodes.Scavenge.Scavenge
import com.jeroenvdg.tntwars.game.gamemodes.CTF.CTF
import com.jeroenvdg.tntwars.game.gamemodes.PVPGameMode
import com.jeroenvdg.tntwars.managers.mapManager.RegionType
import com.jeroenvdg.tntwars.misc.PlayerDeathContext
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import com.jeroenvdg.tntwars.player.gameContexts.ClassicGameContext
import com.sk89q.worldedit.bukkit.BukkitAdapter
import kotlin.math.max
import kotlin.math.round
import net.kyori.adventure.text.Component
import org.bukkit.Bukkit
import org.bukkit.boss.BarColor
import org.bukkit.boss.BarStyle
import org.bukkit.boss.BossBar
import org.bukkit.entity.TNTPrimed

class MatchState : BaseGameState() {

    companion object {
        val tournamentModeConfig
            get() = TNTWars.instance.config.gameConfig.tournamentMode
    }

    override val playerContextProvider = ClassicGameContext.Provider()
    override val teamSelectMode
        get() = TeamSelectMode.Join

    private var maxLives = 0
    private val teamLives = hashMapOf<Team, Int>()
    private var bossbar: BossBar? = null
    private var timeLeft = 0
    private var debugTickCounter = 0

    override fun onActivate() {
        gameManager.sendQueuedPlayersToTeams()
        PlayerManager.instance.updatePlayerVisibility()

        
        val playerCount =
        Team.Red.usersInTeam().size +
        Team.Blue.usersInTeam().size +
        Team.Green.usersInTeam().size +
        Team.Yellow.usersInTeam().size
        
        maxLives =
        if (tournamentModeConfig.enabled) {
            tournamentModeConfig.lives
        } else {
            when {
                playerCount <= 6 -> 8
                playerCount <= 10 -> 12
                else -> 15
                    }
                }
                
                if (gameManager.activeMap.getMapData().gamemodeName == "Bunker Wars") {
                    teamLives[Team.Red] = maxLives * 2
                } else {
                    teamLives[Team.Red] = maxLives
                }
                
                teamLives[Team.Blue] = maxLives
                
                if (gameManager.activeGamemode is QuadChaos) {
                    teamLives[Team.Red] = maxLives / 2
                    teamLives[Team.Blue] = maxLives / 2
                    teamLives[Team.Green] = maxLives / 2
                    teamLives[Team.Yellow] = maxLives / 2
                }

        if (gameManager.activeGamemode is TurfWars) {
            teamLives[Team.Red] = round(maxLives * 1.5).toInt()
            teamLives[Team.Blue] = round(maxLives * 1.5).toInt()
        }

        EventBus.onPlayerDeath += ::handlePlayerDeath
        EventBus.onPlayerTeamChanged += ::handleTeamChanged
        EventBus.onPlayerJoined += ::handlePlayerJoined
        EventBus.onPlayerLeft += ::handlePlayerLeft
        EventBus.onAdminGameInfluence += ::handleGameInfluence
        
        gameManager.activeGamemode?.onStart(
                gameManager.activeMap.getMapData(),
                gameManager.activeMap.managedWorld.world!!
        )
        
        gameManager.activeMap.startedTime = System.currentTimeMillis()
        
        timeLeft = gameManager.activeGamemode?.getMatchTime() ?: TNTWars.instance.config.gameConfig.matchTime
        
        startCoroutine { countdownRoutine() }
    }
    
    override fun onDeactivate() {
        // 🎯 HOOK: Safeguard cleanup to clear boss bars and glow frameworks instantly
        CoreDefense.instance?.onEnd()

        teamLives.clear()
        if (bossbar != null) {
            bossbar!!.removeAll()
            bossbar!!.isVisible = false
            bossbar = null
        }
        EventBus.onPlayerDeath -= ::handlePlayerDeath
        EventBus.onPlayerTeamChanged -= ::handleTeamChanged
        EventBus.onPlayerJoined -= ::handlePlayerJoined
        EventBus.onPlayerLeft -= ::handlePlayerLeft
        EventBus.onAdminGameInfluence -= ::handleGameInfluence
    }

    fun getTeamLives(team: Team): Int? {
        return teamLives[team]
    }

    fun getTimeLeft(): Int {
        return timeLeft
    }

    fun overtime() {
        timeLeft += 600
    }

    fun gracePeriodShield() {
        if (gameManager.activeMap.gracePeriodTicks <= 0) return

        val world = PlayerManager.instance.players.firstOrNull()?.bukkitPlayer?.world ?: return

        val walls = gameManager.activeMap.getMapData().regions.filter { it.type == RegionType.Wall }
        if (walls.isEmpty()) return

        val tntEntities = world.getEntitiesByClass(TNTPrimed::class.java)

        for (tnt in tntEntities) {
            val tntLocation = tnt.location
            val tntVector = BukkitAdapter.asBlockVector(tntLocation)

            for (mapRegion in walls) {
                val region = mapRegion.region ?: continue

                if (region.contains(tntVector)) {
                    tnt.remove()
                    break
                }
            }
        }
    }

    private suspend fun countdownRoutine() {
        val walls = gameManager.activeMap.getMapData().regions.filter { it.type == RegionType.Wall }
        val runningGamemode = gameManager.activeGamemode

        var completedNormally = false

        try {
            TNTWars.instance.mapMechanicManager.handleMatchStart(gameManager.activeMap.name)
            runningGamemode?.onTick()

            // --- GRACE PERIOD LOOP ---
            if (gameManager.activeMap.gracePeriodTicks > 0) {
                if (walls.isNotEmpty()) {
                    gameManager.activeMap.protectedRegions.addAll(walls)
                } else if (gameManager.activeMap.gracePeriodTicks > 0) {
                    Bukkit.broadcast(
                            Textial.bc.format(
                                    "Warning! Could not start grace period: No walls defined"
                            )
                    )
                    gameManager.activeMap.gracePeriodTicks = 0
                }

                val initialGraceTicks = maxOf(1, gameManager.activeMap.gracePeriodTicks)

                Bukkit.broadcast(
                        Textial.info.format(
                                "The match has started with a &p${round(gameManager.activeMap.gracePeriodTicks / 60.0 / 20.0 * 10.0) / 10.0}&r minute grace period"
                        )
                )

                val name = Component.text("Grace Period: ")
                bossbar = Bukkit.createBossBar(name.content(), BarColor.GREEN, BarStyle.SEGMENTED_6)
                val currentBossbar = bossbar!!

                for (user in PlayerManager.instance.players) {
                    currentBossbar.addPlayer(user.bukkitPlayer)
                }
                currentBossbar.isVisible = true

                // Read gracePeriodTicks dynamically so updating/skipping takes effect immediately
                while (gameManager.activeMap.gracePeriodTicks > 0) {
                    if (gameManager.activeGamemode != runningGamemode) break

                    gracePeriodShield()

                    val i = gameManager.activeMap.gracePeriodTicks

                    val format =
                            when (i) {
                                2 * 60 * 20, 3 * 60 * 20, 4 * 60 * 20, 5 * 60 * 20 ->
                                        "&p${i / 60 / 20}&r minutes"
                                2 * 20, 3 * 20, 4 * 20, 5 * 20, 10 * 20, 30 * 20, 60 * 20 ->
                                        "&p${i / 20}&r seconds"
                                1 * 20 -> "&p1&r second"
                                else -> null
                            }

                    if (format != null) {
                        Bukkit.broadcast(Textial.bc.format("Grace period ends in $format"))
                        Soundial.playAll(Soundial.Countdown)
                    }

                    if (i > 60 * 20) {
                        currentBossbar.setTitle(
                                "Grace Period: §a${round(i / 60f / 20f * 10) / 10}§r minutes"
                        )
                    } else {
                        currentBossbar.setTitle("Grace Period: §a${max(i / 20, 1)}§r seconds")
                    }

                    // Safe progress calculation clamped between 0.0 and 1.0
                    val progress = (i.toDouble() / initialGraceTicks.toDouble()).coerceIn(0.0, 1.0)
                    currentBossbar.progress = progress

                    Scheduler.delay(1)
                    gameManager.activeMap.gracePeriodTicks--
                }

                bossbar?.removeAll()
                bossbar = null

                gameManager.activeMap.protectedRegions.removeAll(walls)
                runningGamemode?.onGracePeriodEnd()
            }

            if (gameManager.activeGamemode != runningGamemode) return

            Bukkit.broadcast(Textial.bc.format("The match has started"))
            Soundial.playAll(Soundial.MatchStarted)

            // --- MAIN MATCH LOOP ---
            while (timeLeft > 0) {
                if (runningGamemode?.isActive == false ||
                                gameManager.activeGamemode != runningGamemode
                ) {
                    break
                }

                timeLeft--
                Scheduler.delay(20)

                runningGamemode?.onTick()

                val didDoMessage =
                        when (timeLeft) {
                            20 * 60 ->
                                    Bukkit.broadcast(
                                            Textial.info.format("Game ends in &p20&r minutes")
                                    )
                            15 * 60 ->
                                    Bukkit.broadcast(
                                            Textial.info.format("Game ends in &p15&r minutes")
                                    )
                            10 * 60 ->
                                    Bukkit.broadcast(
                                            Textial.info.format("Game ends in &p10&r minutes")
                                    )
                            5 * 60 ->
                                    Bukkit.broadcast(
                                            Textial.info.format("Game ends in &p5&r minutes")
                                    )
                            1 * 60 ->
                                    Bukkit.broadcast(
                                            Textial.info.format("Game ends in &p1&r minutes")
                                    )
                            30 ->
                                    Bukkit.broadcast(
                                            Textial.info.format("Game ends in &p30&r seconds")
                                    )
                            10 ->
                                    Bukkit.broadcast(
                                            Textial.info.format("Game ends in &p10&r seconds")
                                    )
                            5 -> {
                                Bukkit.broadcast(Textial.info.format("Game ends in &p5&r seconds"))
                                Bukkit.broadcast(Textial.info.format("&bNeed more time? You can vote for 10 more minutes by typing &e&l/overtime"))
                            }
                            4 -> Bukkit.broadcast(Textial.info.format("Game ends in &p4&r seconds"))
                            3 -> Bukkit.broadcast(Textial.info.format("Game ends in &p3&r seconds"))
                            2 -> Bukkit.broadcast(Textial.info.format("Game ends in &p2&r seconds"))
                            1 -> Bukkit.broadcast(Textial.info.format("Game ends in &p1&r second"))
                            else -> null
                        } != null

                if (didDoMessage) {
                    Soundial.playAll(Soundial.Countdown)
                }

                if (timeLeft <= 0) {
                    completedNormally = true
                    break
                }
            }
        } catch (e: Exception) {
            Bukkit.getLogger().severe("[TNTWars] ERROR: Countdown routine crashed!")
            e.printStackTrace()
        } finally {
            TNTWars.instance.mapMechanicManager.handleMatchEnd()
            gameManager.activeMap.protectedRegions.removeAll(walls)

            if (completedNormally) {
                if (runningGamemode != null) {
                    try {
                        // Call the gamemode's timeout logic
                        runningGamemode.onTimeOut()
                    } catch (e: Exception) {
                        e.printStackTrace()
                        // Fallback if an error occurs inside onTimeOut
                        gameManager.endMatch(MatchEndReason.TimeLimitReached)
                    }
                } else {
                    // Default fallback if no gamemode is active
                    gameManager.endMatch(MatchEndReason.TimeLimitReached)
                }
            }

            if (runningGamemode != null && gameManager.activeGamemode == runningGamemode) {
                runningGamemode.onEnd()
            }

            bossbar?.removeAll()
            bossbar = null
        }
    }

    private suspend fun disableJoinRoutine() {
        gameManager.setTeamSelectMode(TeamSelectMode.TempDisable)
        Scheduler.delay(1 * 60 * 20)
        gameManager.setTeamSelectMode(TeamSelectMode.Join)
    }

    private fun handlePlayerDeath(deathContext: PlayerDeathContext) {
        val player = deathContext.user.bukkitPlayer
        val activeGamemode = gameManager.activeGamemode

        if (activeGamemode is TestRound) {
            return
        }

        if (activeGamemode is PVPGameMode) {
            (activeGamemode as? PVPGameMode)?.giveWeapons(deathContext.user.bukkitPlayer)
            (activeGamemode as? CTF)?.flagCarrierDied(deathContext.user.bukkitPlayer)
            return
        }

        if (activeGamemode is Scavenge) {
            Scavenge.instance?.giveMultitool(deathContext.user.bukkitPlayer)
        }

        if (activeGamemode is CoreDefense) {
            CoreDefense.instance?.overchargeManager?.clearOvercharge(
                    deathContext.user.bukkitPlayer,
                    "&cYou died and lost your overcharge!"
            )
            return
        }

        if (activeGamemode is TurfWars) {
            TurfWars.instance?.updateRegions(deathContext.user)
        }

        val user = deathContext.user
        val team = user.team

        if (!team.isGameTeam) return

        // Safe decrement (clamp to 0 so lives don't drop negative)
        val remainingLives = ((teamLives[team] ?: 0) - 1).coerceAtLeast(0)
        teamLives[team] = remainingLives

        
        // If team still has lives remaining, keep playing normally
        if (remainingLives > 0) return

        // Reassign eliminated team in Quad Chaos when lives reach 0
        if (activeGamemode is QuadChaos && remainingLives == 0) {
            QuadChaos.instance?.eliminateAndReassignTeam(team, teamLives)
        }

        // Determine active game teams
        val activeTeams =
                if (activeGamemode is QuadChaos) {
                    listOf(Team.Red, Team.Blue, Team.Green, Team.Yellow)
                } else {
                    listOf(Team.Red, Team.Blue)
                }

        // Filter teams with remaining lives
        val aliveTeams = activeTeams.filter { (teamLives[it] ?: 0) > 0 }

        // Match continues if more than 1 team is still standing
        if (aliveTeams.size > 1) return

        val winningTeam = aliveTeams.firstOrNull() ?: return

        val isFlawless = teamLives[winningTeam] == maxLives
        if (isFlawless) {
            EventBus.onFlawlessMatchEnded.invoke(winningTeam)
        }

        // ✅ FIXED: Red = Attackers, Blue = Defenders
        val endReason =
                when (gameManager.activeGamemode) {
                    is DefenseGameMode -> {
                        if (winningTeam == Team.Red) MatchEndReason.AttackersWon
                        else MatchEndReason.DefendersWon
                    }
                    is QuadChaos -> {
                        when (winningTeam) {
                            Team.Blue -> MatchEndReason.QuadBlueTeamWon
                            Team.Green -> MatchEndReason.GreenTeamWon
                            Team.Yellow -> MatchEndReason.YellowTeamWon
                            else -> MatchEndReason.QuadRedTeamWon
                        }
                    }
                    else -> {
                        when (winningTeam) {
                            Team.Blue -> MatchEndReason.BlueTeamWon
                            else -> MatchEndReason.RedTeamWon
                        }
                    }
                }

        gameManager.endMatch(endReason)
    }

    private fun handleTeamChanged(user: TNTWarsPlayer, oldTeam: Team) {
        PlayerManager.instance.updatePlayerVisibility(user)

        if (oldTeam == Team.Blue) {
            user.bukkitPlayer.removePotionEffect(org.bukkit.potion.PotionEffectType.GLOWING)
            return
        }

        (gameManager.activeGamemode as? DefenseGameMode)?.applyGlow(user)
        (gameManager.activeGamemode as? Siege)?.addPlayerToScoreboardTeam(
                user.bukkitPlayer,
                user.team
        )
    }

    private fun handlePlayerJoined(user: TNTWarsPlayer) {
        if (bossbar != null) {
            bossbar!!.addPlayer(user.bukkitPlayer)
        }

        (gameManager.activeGamemode as? DefenseGameMode)?.applyGlow(user)

        (gameManager.activeGamemode as? Siege)?.addPlayerToScoreboardTeam(
                user.bukkitPlayer,
                user.team
        )
    }

    private fun handlePlayerLeft(user: TNTWarsPlayer) {
        bossbar?.removePlayer(user.bukkitPlayer)

        (gameManager.activeGamemode as? DefenseGameMode)?.removeGlow(user)

        if (!user.team.isGameTeam) return

        // Count how many participating teams still have active players
        val remainingTeamsCount =
                Team.values().count { team -> team.isGameTeam && team.usersInTeam().isNotEmpty() }

        if (gameManager.activeGamemode is QuadChaos && user.team.usersInTeam().isEmpty()) {
            QuadChaos.instance?.eliminateAndReassignTeam(user.team, teamLives)
        }

        // Match only ends if fewer than 2 teams remain
        if (remainingTeamsCount < 2 && gameManager.activeGamemode !is TestRound) {
            gameManager.endMatch(MatchEndReason.NotEnoughPlayers)
        }

        if (gameManager.activeGamemode is TestRound) {
            val activePlayers: Int  = Team.Red.usersInTeam().size

            if (activePlayers < 1) {
                gameManager.endMatch(MatchEndReason.TestRoundOver)
            }
        }
    }

    private fun handleGameInfluence(influenceType: InfluenceType, data: List<Any>) {
        when (influenceType) {
            InfluenceType.setLives -> {
                val team = data[0] as Team
                val lives = data[1] as Int
                teamLives[team] = lives
            }
            InfluenceType.setTimer -> {
                timeLeft = (data[0] as Int) * 60
            }
            InfluenceType.setGracePeriod -> {
                gameManager.activeMap.gracePeriodTicks = (data[0] as Int) * 60 * 20
            }
            else -> {}
        }
    }

    fun setTeamLives(team: Team, lives: Int) {
        teamLives[team] = lives
    }
}
