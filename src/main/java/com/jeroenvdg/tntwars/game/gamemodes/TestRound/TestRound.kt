package com.jeroenvdg.tntwars.game.gamemodes.TestRound

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.TNTWars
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

    var isFirstTick = true

    private fun broadcastMatchRules() {
        val lines =
                arrayOf(
                        "&b&m===================================================",
                        "                  &c&l✦ TEST ROUND RULES ✦",
                        "",
                        " &f&l 🏴 TEAMS",
                        " &7 - Everybody will be on &c&lRed Team &7and share an island to build cannons on, team griefing is still not allowed",
                        " &7 - Flight is enabled in this mode, fall damage is disabled",
                        "",
                        " &6&l SELF TIMER",
                        " &7 - &f&l/testround selfTimer &7can allow you to time your cannon building, starting from the first block placed, ending when TNT is activated",
                        "",
                        " &6&l STATS",
                        " &7 - Your stats during this round will not be tracked",
                        "",
                        " &e&l ✍️ SHOP CHANGES",
                        " &7 - All platforms are free, the prices are the same but you don't lose any coins",
                        "",
                        " &b&l ✍️ MAP CHANGES",
                        " &7 - &c&lThis mode has no time limit&7, to end it do &f&l/testround endGame",
                        " &7 - The targets can be regenerated with &f&l/testround regenTargets",
                        " &7 - The wall can be regenerated with &f&l/testround regenWall",
                        "&b&m==================================================="
                )

        for (line in lines) {
            Bukkit.broadcast(Textial.bc.format(line))
        }
    }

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
        this.isFirstTick = true

        PlayerManager.instance.findUsersInTeam(Team.Queue).forEach { user -> user.team = Team.Red }
        PlayerManager.instance.findUsersInTeam(Team.Blue).forEach { user -> user.team = Team.Red }

        broadcastMatchRules()
    }

    override fun onTick() {
        PlayerManager.instance.findUsersInTeam(Team.Queue).forEach { user -> user.team = Team.Red }
        PlayerManager.instance.findUsersInTeam(Team.Blue).forEach { user -> user.team = Team.Red }
    }

    fun regenTargets() {
        Bukkit.broadcast(Textial.info.format("&aTargets are regenerating"))

        val schemFile = File(TNTWars.instance.dataFolder, "firing_range_targets.schem")
        if (!schemFile.exists()) {
            Bukkit.broadcast(
                    Textial.info.format("&cSchematic file not found at: ${schemFile.path}")
            )
            return
        }

        // 1. Detect format
        val format = ClipboardFormats.findByFile(schemFile)
        if (format == null) {
            Bukkit.broadcast(
                    Textial.info.format(
                            "&cFAWE could not detect format for ${schemFile.name}! Check file extension/header."
                    )
            )
            return
        }

        // 2. Validate matchWorld
        val currentWorld = matchWorld
        if (currentWorld == null) {
            Bukkit.broadcast(Textial.info.format("&cmatchWorld is null! Cannot paste schematic."))
            return
        }

        // 3. Load clipboard & paste with Fast Mode (bypasses NullRelighter)
        try {
            val clipboard =
                    format.getReader(FileInputStream(schemFile)).use { reader -> reader.read() }
            val weWorld = BukkitAdapter.adapt(currentWorld)
            val targetVector = BlockVector3.at(0, 121, 0)

            // Build EditSession with fastMode(true) to disable relight processor errors
            WorldEdit.getInstance()
                    .newEditSessionBuilder()
                    .world(weWorld)
                    .fastMode(true)
                    .build()
                    .use { editSession ->
                        val operation =
                                ClipboardHolder(clipboard)
                                        .createPaste(editSession)
                                        .to(targetVector)
                                        .ignoreAirBlocks(true)
                                        .build()

                        Operations.complete(operation)
                    }

            Bukkit.broadcast(Textial.info.format("&aTargets regenerated"))
        } catch (e: Exception) {
            Bukkit.broadcast(Textial.info.format("&cError pasting schematic: ${e.message}"))
            e.printStackTrace()
        }
    }

    fun regenWall() {
        Bukkit.broadcast(Textial.info.format("&aThe wall is regenerating"))

        val schemFile = File(TNTWars.instance.dataFolder, "firing_range_wall.schem")
        if (!schemFile.exists()) {
            Bukkit.broadcast(
                    Textial.info.format("&cSchematic file not found at: ${schemFile.path}")
            )
            return
        }

        // 1. Detect format
        val format = ClipboardFormats.findByFile(schemFile)
        if (format == null) {
            Bukkit.broadcast(
                    Textial.info.format(
                            "&cFAWE could not detect format for ${schemFile.name}! Check file extension/header."
                    )
            )
            return
        }

        // 2. Validate matchWorld
        val currentWorld = matchWorld
        if (currentWorld == null) {
            Bukkit.broadcast(Textial.info.format("&cmatchWorld is null! Cannot paste schematic."))
            return
        }

        // 3. Load clipboard & paste with Fast Mode (bypasses NullRelighter)
        try {
            val clipboard =
                    format.getReader(FileInputStream(schemFile)).use { reader -> reader.read() }
            val weWorld = BukkitAdapter.adapt(currentWorld)
            val targetVector = BlockVector3.at(0, 121, 0)

            // Build EditSession with fastMode(true) to disable relight processor errors
            WorldEdit.getInstance()
                    .newEditSessionBuilder()
                    .world(weWorld)
                    .fastMode(true)
                    .build()
                    .use { editSession ->
                        val operation =
                                ClipboardHolder(clipboard)
                                        .createPaste(editSession)
                                        .to(targetVector)
                                        .ignoreAirBlocks(true)
                                        .build()

                        Operations.complete(operation)
                    }

            Bukkit.broadcast(Textial.info.format("&aWall regenerated"))
        } catch (e: Exception) {
            Bukkit.broadcast(Textial.info.format("&cError pasting schematic: ${e.message}"))
            e.printStackTrace()
        }
    }

    override fun onEnd() {
        matchWorld = null
        activeMap = null
        if (instance == this) {
            instance = null
        }

        Team.Red.usersInTeam().forEach { user ->
            if (user.testRoundTimerOn) {
                user.stopSelfTimer()
            }
        }
    }
}
