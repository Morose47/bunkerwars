package com.jeroenvdg.tntwars.game.gamemodes.QuadChaos

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.game.Gamemode
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.jeroenvdg.tntwars.player.PlayerManager
import java.util.UUID
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.World
import org.bukkit.entity.Player

class QuadChaos : Gamemode {
    companion object {
        var instance: QuadChaos? = null
            private set
    }

    override val id = "Quad Chaos"
    override val displayName = "§8Quad Chaos"
    override val isActive: Boolean
        get() = instance == this

    var activeMap: TNTWarsMap? = null
    var matchWorld: World? = null

    var isFirstTick = true

    val activeTeams: List<Team> = listOf(Team.Red, Team.Blue, Team.Green, Team.Yellow)
    var survivingTeams: List<Team> = listOf(Team.Red, Team.Blue, Team.Green, Team.Yellow)

    // Holds players waiting to be reassigned after their 3-second respawn timer completes
    val pendingReassignments = mutableMapOf<UUID, Team>()

    private fun broadcastMatchRules() {
        val lines =
                arrayOf(
                        "&b&m===================================================",
                        "                  &c&l✦ QUAD CHAOS OBJECTIVES ✦",
                        "",
                        " &f&l 🏴 TEAM OBJECTIVES",
                        " &7 - Be the last team standing in this chaotic 4 team TNTWars match",
                        "",
                        " &b&l GAMEPLAY CHANGES",
                        " &7 - If a team gets eliminated, the remaining teams get the members of the eliminated team and extra lives",
                        "",
                        "&b&m==================================================="
                )

        for (line in lines) {
            Bukkit.broadcast(Textial.bc.format(line))
        }
    }

    override fun onStart(map: TNTWarsMap, world: World) {
        if (instance != null && instance != this) {
            instance?.onEnd()
        }

        instance = this

        this.activeMap = map
        this.matchWorld = world
        this.isFirstTick = true
        this.pendingReassignments.clear()
    }

    override fun onEnd() {
        pendingReassignments.clear()
        matchWorld = null
        activeMap = null
        if (instance == this) {
            instance = null
        }
    }

    /** Queues players for reassignment and grants bonus lives. */
    fun eliminateAndReassignTeam(eliminatedTeam: Team, teamLives: MutableMap<Team, Int>) {
        survivingTeams = activeTeams.filter { it != eliminatedTeam && (teamLives[it] ?: 0) > 0 }

        if (survivingTeams.isEmpty()) return

        val eliminatedPlayers = PlayerManager.instance.findUsersInTeam(eliminatedTeam).shuffled()

        Bukkit.broadcast(
                Textial.bc.format(
                        "&c&lTEAM ELIMINATED! &${eliminatedTeam.primaryColor.char}${eliminatedTeam.name}&e team has run out of lives!"
                )
        )

        if (survivingTeams.size > 1) Soundial.playAll(Soundial.TeamEliminated, 1f)

        for (user in eliminatedPlayers) {
            // Factor in pending reassignments so team counts stay balanced
            val targetTeam =
                    survivingTeams.minByOrNull { team ->
                        team.usersInTeam().size + pendingReassignments.values.count { it == team }
                    }
                            ?: survivingTeams.random()

            // Queue the reassignment for after the 3s timer
            if (user.bukkitPlayer.gameMode != GameMode.SPECTATOR) {
                user.team = targetTeam
                user.bukkitPlayer.sendMessage(
                        Textial.info.format(
                                "&eYour team was eliminated! You have been reassigned to &${targetTeam.primaryColor.char}${targetTeam.name}&e team (+1 team life granted)!"
                        )
                )
                user.heal()
                user.resetInventory()
            } else {
                pendingReassignments[user.bukkitPlayer.uniqueId] = targetTeam
            }

            // Grant +1 extra life to target team
            teamLives[targetTeam] = (teamLives[targetTeam] ?: 0) + 1
        }
    }

    /** Call this when the 3-second respawn process completes and the player is spawned back in. */
    fun applyPendingReassignment(player: Player) {
        val targetTeam = pendingReassignments.remove(player.uniqueId) ?: return
        val user = PlayerManager.instance.get(player) ?: return

        // 1. Assign team now that player has respawned
        user.team = targetTeam
        user.heal()
        user.resetInventory()

        // 2. Notify player
        player.sendMessage(
                Textial.info.format(
                        "&eYour team was eliminated! You have been reassigned to &${targetTeam.primaryColor.char}${targetTeam.name}&e team (+1 team life granted)!"
                )
        )
        Soundial.play(player, Soundial.Success)
    }
}
