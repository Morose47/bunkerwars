package com.jeroenvdg.tntwars.game.states

import com.jeroenvdg.tntwars.EventBus
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.TeamSelectMode
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.gamemodes.QuadChaos.QuadChaos
import com.jeroenvdg.tntwars.game.gamemodes.TestRound.TestRound
import com.jeroenvdg.tntwars.game.gamemodes.CTF.CTF
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.Bastion
import com.jeroenvdg.tntwars.game.gamemodes.SingleTeamGameMode
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.player.gameContexts.SpectatorPlayerContext

class WaitingState : BaseGameState() {

    override val playerContextProvider = SpectatorPlayerContext.Provider()
    override val teamSelectMode get() = TeamSelectMode.Queue

    override fun onActivate() {
        EventBus.onPlayerTeamChanged += ::handlePlayerTeamChanged

        PlayerManager.instance.updatePlayerVisibility()
    }

    override fun onDeactivate() {
        EventBus.onPlayerTeamChanged -= ::handlePlayerTeamChanged
    }

    private fun handlePlayerTeamChanged(user: TNTWarsPlayer, team: Team) {
        val activeGamemode = GameManager.instance.activeGamemode
        val queueSize = Team.Queue.usersInTeam().size

        val canStart = when (activeGamemode) {
            is SingleTeamGameMode -> queueSize >= 1
            is QuadChaos -> queueSize >= 4
            is CTF -> queueSize == 2 || queueSize >= 4
            else -> queueSize >= 2
        }

        if (!canStart) return
        stateMachine.gotoState(CountdownState::class.java)
    }
}