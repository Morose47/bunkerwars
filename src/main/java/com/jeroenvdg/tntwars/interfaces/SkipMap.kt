package com.jeroenvdg.tntwars.interfaces

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.makeItem
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.listeners.GenericItemListener
import com.jeroenvdg.tntwars.managers.PollManager
import com.jeroenvdg.tntwars.player.PlayerManager
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

object SkipMap {
    const val ACTION_KEY = "SkipMap"
    private const val POLL_ID = "skip_map"

    var isVisible: Boolean = true
        private set

    val mapSkipItem: ItemStack = makeItem(Material.ARROW) {
        named("&cSkip Current Map")
        setLore("Click to open the ballot to skip this map")
        withPersistentData(GenericItemListener.guiKey, ACTION_KEY)
        withPersistentData(GenericItemListener.movableKey, PersistentDataType.BOOLEAN, false)
        withPersistentData(GenericItemListener.droppableKey, PersistentDataType.BOOLEAN, false)
    }

    fun reset() {
        isVisible = true
        PollManager.getPoll(POLL_ID)?.cancel()
    }

    fun hide() {
        isVisible = false
    }

    /**
     * Call this when a player right-clicks [mapSkipItem] in their hotbar.
     */
    fun handleItemClick(sender: Player) {
        // Re-open the dialog if this map-skip poll is already running
        PollManager.getPoll(POLL_ID)?.let { active ->
            active.openFor(sender)
            return
        }

        if (!isVisible || PollManager.isVoting) {
            return
        }

        val lobbyUsers =
            PlayerManager.instance.findUsersInTeam(Team.Spectator) +
                PlayerManager.instance.findUsersInTeam(Team.Queue)

        // Move queued players back to Spectator just like your original startVote logic
        lobbyUsers.forEach { user ->
            if (user.team == Team.Queue) {
                user.team = Team.Spectator
            }
        }

        val participants = lobbyUsers.map { it.bukkitPlayer }.distinct()
        if (participants.isEmpty()) return

        if (participants.size == 1) {
            Bukkit.broadcast(Textial.bc.format("&aSkipping the current map..."))
            GameManager.instance.loadMapFromSelector()
            return
        }

        Bukkit.broadcast(
            Textial.bc.format("&6A vote to skip the map has started! You have 15 seconds to vote.")
        )

        PollManager.startPoll(
            id = POLL_ID,
            title = "Skip Current Map",
            question = "&7Skip the current map?\n\n&f&lDon't forget to vote for the map you want!",
            yesDescription = "&aSkip the current map!",
            noDescription = "&cStay on the current map!",
            participants = participants,
            durationSeconds = 15,
            failCooldownSeconds = 0, // Map skip disables the item on fail instead of using a timer cooldown
            shouldCancelEarly = { !isVisible },
            onPass = { yesVotes, noVotes ->
                Bukkit.broadcast(
                    Textial.bc.format("&aMap skip vote PASSED! (&a$yesVotes&r YES / &c$noVotes NO)")
                )
                GameManager.instance.loadMapFromSelector()
            },
            onFail = { yesVotes, noVotes ->
                Bukkit.broadcast(
                    Textial.bc.format("&cMap skip vote FAILED! (&a$yesVotes&r YES / &c$noVotes NO)")
                )
                isVisible = false
                lobbyUsers.forEach { user -> user.resetInventory() }
            }
        )
    }
}