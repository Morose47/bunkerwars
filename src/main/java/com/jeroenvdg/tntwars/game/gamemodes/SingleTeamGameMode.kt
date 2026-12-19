package com.jeroenvdg.tntwars.game.gamemodes

import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.MatchEndReason

interface SingleTeamGameMode {
    val team: Team
    fun endReasonOnEmpty(): MatchEndReason = MatchEndReason.NotEnoughPlayers
}