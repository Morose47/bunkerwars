package com.jeroenvdg.tntwars.game.gamemodes.TurfWars

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Gamemode
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import com.jeroenvdg.tntwars.player.PlayerManager
import com.sk89q.worldedit.bukkit.BukkitAdapter
import com.sk89q.worldedit.math.BlockVector3
import com.sk89q.worldedit.regions.CuboidRegion
import kotlin.math.abs
import kotlin.math.round
import org.bukkit.Bukkit
import org.bukkit.World
import com.jeroenvdg.tntwars.game.GamemodeRuleEntry

class TurfWars : Gamemode {
    companion object {
        var instance: TurfWars? = null
            private set
    }

    var activeMap: TNTWarsMap? = null
    var matchWorld: World? = null

    var regionExpandRadius: Int = 0

    override val id = "Turf Wars"
    override val displayName = "§9§lTurf §c§lWars"

    override val isActive: Boolean
        get() = instance == this

    override val rules: List<GamemodeRuleEntry> = listOf(
        GamemodeRuleEntry(
                header = "&f&lTeam Objectives",
                description = "Last team standing wins\nEach kill expands a team's territory and reduces the other team's territory"
        ),
        GamemodeRuleEntry(
                header = "&e&lTerritory",
                description = "There is a boundary line that shows the border between each team\nPlayers get pushed back from newly conquered territory\nTerritory expands by initial team island size / max lives"
        )
    )

    override fun onStart(map: TNTWarsMap, world: World) {
        println("Turf Wars initiated!")
        if (instance != null && instance != this) {
            instance?.onEnd()
        }

        instance = this
        this.activeMap = map
        this.matchWorld = world

        setupRegionExpand(map)
    }

    fun updateRegions(player: TNTWarsPlayer) {
        val enemyTeam = if (player.team == Team.Blue) Team.Red else Team.Blue
        Bukkit.broadcast(
                Textial.info.format(
                        "&aExpanding territory for &${enemyTeam.primaryColor.char}&l${enemyTeam.name} Team &aby ${regionExpandRadius} blocks&a!"
                )
        )
        expandTeamRegion(enemyTeam)
        shrinkTeamRegion(player.team)
    }

    fun setupRegionExpand(map: TNTWarsMap) {
        val lives: Int = GameManager.instance.getTeamLives(Team.Blue)
        var mapLength = 0
        map.teams[Team.Blue]?.teamRegion?.let { region ->
            val min = region.minimumPoint
            val max = region.maximumPoint
            mapLength = abs(max.x - min.x)
        }

        regionExpandRadius = round(mapLength / lives.toDouble()).toInt()
    }

    fun expandTeamRegion(team: Team) {
        var newRegionMinPoint: BlockVector3 = BlockVector3.ZERO
        var newRegionMaxPoint: BlockVector3 = BlockVector3.ZERO

        val currentRegion = GameManager.instance.activeMap.teamRegions[team]!!

        val front =
                if (team == Team.Blue) maxOf(currentRegion.minimumPoint.x, currentRegion.maximumPoint.x)
                else minOf(currentRegion.minimumPoint.x, currentRegion.maximumPoint.x)

        newRegionMinPoint =
                BlockVector3.at(currentRegion.minimumPoint.x, currentRegion.minimumPoint.y, currentRegion.minimumPoint.z)
        newRegionMaxPoint =
                BlockVector3.at(currentRegion.maximumPoint.x, currentRegion.maximumPoint.y, currentRegion.maximumPoint.z)

        if (front == currentRegion.minimumPoint.x) {
            newRegionMinPoint =
                    BlockVector3.at(
                            currentRegion.minimumPoint.x - regionExpandRadius,
                            currentRegion.minimumPoint.y,
                            currentRegion.minimumPoint.z
                    )
        } else {
            newRegionMaxPoint =
                    BlockVector3.at(
                            currentRegion.maximumPoint.x + regionExpandRadius,
                            currentRegion.maximumPoint.y,
                            currentRegion.maximumPoint.z
                    )
        }

        val newTeamRegion =
                CuboidRegion(
                        BukkitAdapter.adapt(matchWorld!!),
                        newRegionMinPoint,
                        newRegionMaxPoint
                )
                
        GameManager.instance.activeMap.teamRegions[team] = newTeamRegion
    }

    fun shrinkTeamRegion(team: Team) {
        var newRegionMinPoint: BlockVector3 = BlockVector3.ZERO
        var newRegionMaxPoint: BlockVector3 = BlockVector3.ZERO

        val currentRegion = GameManager.instance.activeMap.teamRegions[team]!!

        val front =
                if (team == Team.Blue)
                        maxOf(currentRegion.minimumPoint.x, currentRegion.maximumPoint.x)
                else minOf(currentRegion.minimumPoint.x, currentRegion.maximumPoint.x)

        newRegionMinPoint =
                BlockVector3.at(
                        currentRegion.minimumPoint.x,
                        currentRegion.minimumPoint.y,
                        currentRegion.minimumPoint.z
                )
        newRegionMaxPoint =
                BlockVector3.at(
                        currentRegion.maximumPoint.x,
                        currentRegion.maximumPoint.y,
                        currentRegion.maximumPoint.z
                )

        if (front == currentRegion.minimumPoint.x) {
            newRegionMinPoint =
                    BlockVector3.at(
                            currentRegion.minimumPoint.x + regionExpandRadius,
                            currentRegion.minimumPoint.y,
                            currentRegion.minimumPoint.z
                    )
        } else {
            newRegionMaxPoint =
                    BlockVector3.at(
                            currentRegion.maximumPoint.x - regionExpandRadius,
                            currentRegion.maximumPoint.y,
                            currentRegion.maximumPoint.z
                    )
        }

        val newTeamRegion =
                CuboidRegion(
                        BukkitAdapter.adapt(matchWorld!!),
                        newRegionMinPoint,
                        newRegionMaxPoint
                )
        GameManager.instance.activeMap.teamRegions[team] = newTeamRegion
        
        team.usersInTeam().forEach{user ->
                user.bukkitPlayer.sendMessage(Textial.info.format("&cYour team territory has shrunk by ${regionExpandRadius} blocks!"))
        }
    }
    

    override fun onEnd() {
        activeMap = null
        matchWorld = null

        // Only clear the global companion pointer if WE are the ones holding it
        if (instance == this) {
            instance = null
        }
    }
}
