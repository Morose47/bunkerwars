package com.jeroenvdg.tntwars.game.gamemodes.TestRound

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Gamemode
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.jeroenvdg.tntwars.player.PlayerManager
import com.sk89q.worldedit.WorldEdit
import com.sk89q.worldedit.bukkit.BukkitAdapter
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormats
import com.sk89q.worldedit.function.operation.Operations
import com.sk89q.worldedit.math.BlockVector3
import com.sk89q.worldedit.session.ClipboardHolder
import java.io.File
import java.io.FileInputStream
import org.bukkit.Bukkit
import org.bukkit.World

class TestRound : Gamemode {
    companion object {
        var instance: TestRound? = null
            private set
    }

    override val id = "Test Round"
    override val displayName = "§a§lTest Round"
    override val isActive: Boolean
    get() = instance == this
    
    var activeMap: TNTWarsMap? = null
    var matchWorld: World? = null
    
    private var lastPastedTime: Int = -1

    private fun broadcastMatchRules() {
        val lines =
                arrayOf(
                        "&b&m===================================================",
                        "                  &c&l✦ TEST ROUND RULES ✦",
                        "",
                        " &f&l 🏴 TEAMS",
                        " &7 - Everybody will be on &c&lRed Team &7and share an island to build cannons on, team griefing is still not allowed",
                        "",
                        " &6&l STATS",
                        " &7 - Your stats during this round will not be tracked",
                        "",
                        " &e&l ✍️ SHOP CHANGES",
                        " &7 - All platforms are free",
                        "",
                        " &b&l ✍️ MAP CHANGES",
                        " &7 - Every 10 minutes the blue side of the map will regenerate",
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

        PlayerManager.instance.findUsersInTeam(Team.Blue).forEach { user -> user.team = Team.Red }

        broadcastMatchRules()
    }

    override fun onTick() {
        PlayerManager.instance.findUsersInTeam(Team.Blue).forEach { user -> user.team = Team.Red }

        val timeLeft = GameManager.instance.getTimeLeft()

        if (timeLeft > 0 && timeLeft <= 1200 && timeLeft % 600 == 0 && lastPastedTime != timeLeft) {
            lastPastedTime = timeLeft

            Bukkit.broadcast(Textial.info.format("&aTargets are regenerating"))

            val schemFile = File(TNTWars.instance.dataFolder, "firing_range_targets.schem")
            if (!schemFile.exists()) {
                println("Schematic file not found at: ${schemFile.path}")
                return
            }

            val format = ClipboardFormats.findByFile(schemFile) ?: return
            val clipboard =
                    format.getReader(FileInputStream(schemFile)).use { reader -> reader.read() }

            val weWorld = BukkitAdapter.adapt(matchWorld)
            val targetVector = BlockVector3.at(0, 121, 0)

            WorldEdit.getInstance().newEditSession(weWorld).use { editSession ->
                val operation =
                        ClipboardHolder(clipboard)
                                .createPaste(editSession)
                                .to(targetVector)
                                .ignoreAirBlocks(true)
                                .build()

                Operations.complete(operation)
            }
        }
    }

    override fun onEnd() {}
}
