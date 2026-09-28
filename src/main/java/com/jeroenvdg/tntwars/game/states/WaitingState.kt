package com.jeroenvdg.tntwars.game.states

import com.jeroenvdg.tntwars.EventBus
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.TeamSelectMode
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.gamemodes.QuadChaos.QuadChaos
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
        val isQuadChaos = GameManager.instance.activeGamemode is QuadChaos
        val minPlayers = if (isQuadChaos) 3 else 1
        if (Team.Queue.usersInTeam().size <= minPlayers) return
        stateMachine.gotoState(CountdownState::class.java)
    }
}