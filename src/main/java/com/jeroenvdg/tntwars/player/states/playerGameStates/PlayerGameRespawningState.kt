package com.jeroenvdg.tntwars.player.states.playerGameStates

import com.jeroenvdg.tntwars.misc.PlayerDeathContext
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import com.jeroenvdg.minigame_utilities.Scheduler
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.game.GameManager
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.title.Title
import org.bukkit.GameMode
import java.time.Duration

class PlayerGameRespawningState(user: TNTWarsPlayer) : BasePlayerGameState(user) {
    override fun onActivate() {
        super.onActivate()
        player.gameMode = GameMode.SPECTATOR
        startCoroutine { respawnRoutine() }
    }
    
    override fun onDeactivate() {
        if (user.respawnTime != null) {
            user.respawnTime = null
        }

        super.onDeactivate()
    }
    
    override fun onDeath(deathContext: PlayerDeathContext) {
    }
    
    private suspend fun respawnRoutine() {
        Scheduler.delay(1)

        var lastTotal = user.respawnTime ?: GameManager.instance.activeGamemode?.getRespawnTime() ?: 3
        var remaining = lastTotal
        var firstFrame = true

        while (remaining > 0) {
            val currentTotal = user.respawnTime ?: lastTotal
            if (currentTotal > lastTotal) {
                remaining += (currentTotal - lastTotal)
                lastTotal = currentTotal
            }

            val title = Title.title(
                Component.text("YOU DIED").color(NamedTextColor.RED).decorate(TextDecoration.BOLD),
                Textial.deserialize("&eRespawning in &b$remaining&e seconds"),
                Title.Times.times(
                    Duration.ofMillis(if (firstFrame) 250 else 0),
                    Duration.ofMillis(1500),
                    Duration.ofMillis(250)
                )
            )

            Audience.audience(player).showTitle(title)
            firstFrame = false
            remaining--
            Scheduler.delay(25)
        }

        gameStateMachine.playerContext.onRespawn()
    }
}