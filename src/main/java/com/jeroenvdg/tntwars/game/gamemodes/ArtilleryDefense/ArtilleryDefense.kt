package com.jeroenvdg.tntwars.game.gamemodes.ArtilleryDefense

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.Gamemode
import com.jeroenvdg.tntwars.game.GamemodeRuleEntry
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.jeroenvdg.tntwars.player.PlayerManager
import java.io.File
import java.io.FileInputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.Tag
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.entity.Player
import org.bukkit.entity.TNTPrimed
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.entity.EntitySpawnEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerQuitEvent
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getOwnerAsPlayer
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getOwner

class ArtilleryDefense : Gamemode, Listener {
    companion object {
        var instance: ArtilleryDefense? = null
            private set
    }

    override val id = "Artillery Defense"
    override val displayName = "§9§lArtillery Defense"
    override val isActive: Boolean
        get() = instance == this

    var activeMap: TNTWarsMap? = null
    var matchWorld: World? = null

    override val rules: List<GamemodeRuleEntry> = listOf(
        GamemodeRuleEntry(
            header = "&f&lTeams",
            description = "Everyone is on &9Blue Team &7and has to stop the mobs from getting to the exit"
        ),
        GamemodeRuleEntry(
            header = "&6Mobs",
            description = "The mobs move along the track towards the exit, if you get near them they will start to attack you, as the rounds progress they will try to break your cannons"
        )
    )

    override fun getMatchTime(): Int {
        return Int.MAX_VALUE
    }

    override fun onStart(map: TNTWarsMap, world: World) {
        if (instance != null && instance != this) {
            instance?.onEnd()
        }

        instance = this

        this.activeMap = map
        this.matchWorld = world

        Bukkit.getPluginManager().registerEvents(this, TNTWars.instance)

        PlayerManager.instance.findUsersInTeam(Team.Queue).forEach { user -> user.team = Team.Blue }
        PlayerManager.instance.findUsersInTeam(Team.Blue).forEach { user -> user.team = Team.Blue }
    }

    override fun onTick() {
        PlayerManager.instance.findUsersInTeam(Team.Queue).forEach { user -> user.team = Team.Blue }
        PlayerManager.instance.findUsersInTeam(Team.Blue).forEach { user -> user.team = Team.Blue }
    }

    override fun onEnd() {
        HandlerList.unregisterAll(this)

        matchWorld = null
        activeMap = null
        if (instance == this) {
            instance = null
        }
    }
}