package com.jeroenvdg.tntwars.player.gameContexts

import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import com.jeroenvdg.tntwars.game.Team

data class CoreDamageContext(
    val attacker: TNTWarsPlayer, // Nullable in case damage comes from unowned/environmental TNT
    val damage: Int,
)

data class FlagCapturedContext(
    val capturer: TNTWarsPlayer,
    val team: Team
)