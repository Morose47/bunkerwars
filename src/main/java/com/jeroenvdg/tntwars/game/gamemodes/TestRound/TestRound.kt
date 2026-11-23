package com.jeroenvdg.tntwars.game.gamemodes.TestRound

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.Gamemode
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.GamemodeRuleEntry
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

    override val rules: List<GamemodeRuleEntry> = listOf(
        GamemodeRuleEntry(
            header = "&f&lTeams",
            description = "Everyone is on &cRed Team &7and shares an island to build cannons on (no team griefing). Flight is enabled, fall damage is disabled."
        ),
        GamemodeRuleEntry(
            header = "&6&lSelf Timer",
            description = "Use &f/testround selfTimer &7to time cannon building from first block placed until TNT is activated."
        ),
        GamemodeRuleEntry(
            header = "&6&lStats",
            description = "Your stats during this round are not tracked."
        ),
        GamemodeRuleEntry(
            header = "&e&lShop Changes",
            description = "All platforms are free; prices are the same without spending coins."
        ),
        GamemodeRuleEntry(
            header = "&b&lMap Controls",
            description = "No time limit—end with &f/testround endGame&7. Regenerate targets with &f/testround regenTargets &7and the wall with &f/testround regenWall&7."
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
        this.isFirstTick = true

        PlayerManager.instance.findUsersInTeam(Team.Queue).forEach { user -> user.team = Team.Red }
        PlayerManager.instance.findUsersInTeam(Team.Blue).forEach { user -> user.team = Team.Red }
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
