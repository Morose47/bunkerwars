package com.jeroenvdg.tntwars.game

import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.event.Listener

data class GamemodeRuleEntry(
    val header: String,
    val description: String
)

interface Gamemode : Listener {
    val id: String
    val displayName: String

    val isActive: Boolean

    val rules: List<GamemodeRuleEntry>
        get() = emptyList()

    val hasCustomRules: Boolean
        get() = rules.isNotEmpty()

    fun onStart(map: TNTWarsMap, world: World)
    fun onTick() {}
    fun canAccessItem(team: Team?, item: Material): Boolean {
        return true
    }
    fun onGracePeriodEnd() {}
    fun onTimeOut() {
        GameManager.instance.endMatch(MatchEndReason.TimeLimitReached)
    }

    fun getMatchTime(): Int {
        return 1800
    }

    fun getRespawnTime(): Int {
        return 3
    }

    fun onEnd()
}