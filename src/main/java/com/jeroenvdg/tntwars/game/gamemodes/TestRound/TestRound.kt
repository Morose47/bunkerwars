package com.jeroenvdg.tntwars.game.gamemodes.TestRound

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.Gamemode
import com.jeroenvdg.tntwars.game.GamemodeRuleEntry
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.SingleTeamGameMode
import com.jeroenvdg.tntwars.game.MatchEndReason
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

class TestRound : Gamemode, SingleTeamGameMode, Listener {
    companion object {
        var instance: TestRound? = null
            private set

        private const val TNT_CHECK_RADIUS_SQUARED = 16.0 * 16.0
        private const val TRIGGER_WINDOW_NANOS = 2_000_000_000L // 2 seconds after lever/button/torch
    }

    private enum class TimerPhase {
        ARMED,
        RUNNING
    }

    private enum class TriggerKind(val label: String) {
        LEVER("lever"),
        BUTTON("button"),
        REDSTONE_TORCH("redstone torch")
    }

    private data class LastTrigger(
        val kind: TriggerKind,
        val nanos: Long
    )

    private data class PlayerTimerState(
        val phase: TimerPhase,
        val startNanos: Long? = null,
        val lastTrigger: LastTrigger? = null
    )

    private data class BlockKey(
        val worldId: UUID,
        val x: Int,
        val y: Int,
        val z: Int
    ) {
        companion object {
            fun of(block: Block): BlockKey = BlockKey(block.world.uid, block.x, block.y, block.z)
        }
    }

    data class TimerSnapshot(
        val isRunning: Boolean,
        val elapsedMillis: Long
    )

    fun getTimerSnapshot(playerUuid: UUID): TimerSnapshot? {
        val state = playerTimers[playerUuid] ?: return null
        val start = state.startNanos
        return if (state.phase == TimerPhase.RUNNING && start != null) {
            val elapsedMs = ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(0L)
            TimerSnapshot(isRunning = true, elapsedMillis = elapsedMs)
        } else {
            TimerSnapshot(isRunning = false, elapsedMillis = 0L)
        }
    }

    override val id = "Test Round"
    override val displayName = "§a§lTest Round"
    override val isActive: Boolean
        get() = instance == this

    override val team = Team.Red
    override fun endReasonOnEmpty() = MatchEndReason.TestRoundOver

    var activeMap: TNTWarsMap? = null
    var matchWorld: World? = null

    var isFirstTick = true
    private val playerTimers = ConcurrentHashMap<UUID, PlayerTimerState>()
    private val playerFuseTimes = ConcurrentHashMap<UUID, Int>()
    private val blockOwners = ConcurrentHashMap<BlockKey, UUID>()

    override val rules: List<GamemodeRuleEntry> = listOf(
        GamemodeRuleEntry(
            header = "&f&lTeams",
            description = "Everyone is on &cRed Team &7and shares an island to build cannons on (no team griefing)."
        ),
        GamemodeRuleEntry(
            header = "&6&lFlight",
            description = "Flight is &aenabled&r by default, if you wish to toggle flight you can use &f/testround fly"
        ),
        GamemodeRuleEntry(
            header = "&6&lSelf Timer",
            description = "Use &f/testround selfTimer &7to time cannon building from first block placed until TNT is activated."
        ),
        GamemodeRuleEntry(
            header = "&6&lFuse Times",
            description = "Use &f/testround fuseTime <seconds> &7to change the fuse time of &nyour &r&7TNT\nUse the command without the seconds to reset the fuse time back to normal"
        ),
        GamemodeRuleEntry(
            header = "&6&lSelf Healing",
            description = "Use &f/testround heal &7to heal yourself"
        ),
        GamemodeRuleEntry(
            header = "&6&lTeleporting",
            description = "Use &f/testround tp <user> &7to teleport to another player"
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
            description = "The mode has no time limit, end the game with &f/testround endGame&7. Regenerate targets with &f/testround regenTargets &7and the wall with &f/testround regenWall&7."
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
        playerTimers.clear()
        blockOwners.clear()

        Bukkit.getPluginManager().registerEvents(this, TNTWars.instance)

        PlayerManager.instance.findUsersInTeam(Team.Queue).forEach { user -> user.team = Team.Red }
        PlayerManager.instance.findUsersInTeam(Team.Blue).forEach { user -> user.team = Team.Red }
    }

    override fun onTick() {
        PlayerManager.instance.findUsersInTeam(Team.Queue).forEach { user -> user.team = Team.Red }
        PlayerManager.instance.findUsersInTeam(Team.Blue).forEach { user -> user.team = Team.Red }
    }

    /**
     * Call this when a player runs `/tr selfTimer` or `/testround selfTimer`.
     * Arms the timer silently if idle; stops/cancels it if already armed or running.
     */
    fun toggleSelfTimer(playerUuid: UUID) {
        val player = Bukkit.getPlayer(playerUuid)
        val current = playerTimers[playerUuid]

        if (current != null) {
            playerTimers.remove(playerUuid)
            val elapsedSuffix = if (current.phase == TimerPhase.RUNNING && current.startNanos != null) {
                " &7(${formatElapsed(System.nanoTime() - current.startNanos)})"
            } else {
                ""
            }
            player?.sendMessage(Textial.info.format("&eSelf timer stopped$elapsedSuffix&e."))
            return
        }

        playerTimers[playerUuid] = PlayerTimerState(phase = TimerPhase.ARMED)
    }

    fun setFuseTime(playerUuid: UUID, fuseTime: Int) {
        val player = Bukkit.getPlayer(playerUuid)
        if (fuseTime <= 0) {
            playerFuseTimes.remove(playerUuid)
            player?.sendMessage(Textial.info.format("&eYour TNT fuse time has been reset"))
            return
        }

        playerFuseTimes[playerUuid] = fuseTime * 20
        
        player?.sendMessage(Textial.info.format("&eYour TNT fuse time has been set to &6${fuseTime}s"))
    }

    fun isTimerActive(playerUuid: UUID): Boolean = playerTimers.containsKey(playerUuid)

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBlockPlace(event: BlockPlaceEvent) {
        val world = matchWorld ?: return
        if (event.block.world.uid != world.uid) return

        val uuid = event.player.uniqueId
        blockOwners[BlockKey.of(event.block)] = uuid

        val state = playerTimers[uuid] ?: return
        val now = System.nanoTime()

        when (state.phase) {
            TimerPhase.ARMED -> {
                playerTimers[uuid] = PlayerTimerState(
                    phase = TimerPhase.RUNNING,
                    startNanos = now
                )
            }

            TimerPhase.RUNNING -> {
                if (isRedstoneTorch(event.block)) {
                    playerTimers[uuid] = state.copy(
                        lastTrigger = LastTrigger(kind = TriggerKind.REDSTONE_TORCH, nanos = now)
                    )
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBlockBreak(event: BlockBreakEvent) {
        val world = matchWorld ?: return
        if (event.block.world.uid != world.uid) return
        blockOwners.remove(BlockKey.of(event.block))
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onPlayerInteract(event: PlayerInteractEvent) {
        if (event.action != Action.RIGHT_CLICK_BLOCK) return
        val clickedBlock = event.clickedBlock ?: return

        val world = matchWorld ?: return
        if (clickedBlock.world.uid != world.uid) return

        val uuid = event.player.uniqueId
        val state = playerTimers[uuid] ?: return
        if (state.phase != TimerPhase.RUNNING) return

        if (isLeverOrButton(clickedBlock)) {
            val kind = if (clickedBlock.type == Material.LEVER) TriggerKind.LEVER else TriggerKind.BUTTON
            playerTimers[uuid] = state.copy(
                lastTrigger = LastTrigger(kind = kind, nanos = System.nanoTime())
            )
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onTntIgnite(event: EntitySpawnEvent) {
        val tnt = event.entity as? TNTPrimed ?: return
        val world = matchWorld ?: return
        if (tnt.world.uid != world.uid) return

        val ownerUuid = resolveTntOwner(tnt) ?: return
        val state = playerTimers[ownerUuid] ?: return
        if (state.phase != TimerPhase.RUNNING) return

        val trigger = state.lastTrigger ?: return
        val now = System.nanoTime()
        if (now - trigger.nanos > TRIGGER_WINDOW_NANOS) return

        val owner = Bukkit.getPlayer(ownerUuid) ?: return
        if (owner.world.uid != world.uid) return
        if (owner.location.distanceSquared(tnt.location) > TNT_CHECK_RADIUS_SQUARED) return

        finishTimer(ownerUuid, "TNT spawned after ${trigger.kind.label}")
    }

    @EventHandler
    fun onPlayerQuit(event: PlayerQuitEvent) {
        playerTimers.remove(event.player.uniqueId)
        playerFuseTimes.remove(event.player.uniqueId)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    private fun changeFuseTime(event: EntitySpawnEvent) {
        val entity = event.entity as? TNTPrimed ?: return
        val ownerUuid = entity.getOwnerAsPlayer()?.uniqueId ?: return
        val fuseTime = playerFuseTimes[ownerUuid] ?: return
        entity.fuseTicks = fuseTime
    }

    private fun resolveTntOwner(tnt: TNTPrimed): UUID? {
        val sourcePlayer = tnt.source as? Player
        if (sourcePlayer != null) {
            return sourcePlayer.uniqueId
        }

        val originBlock = tnt.location.block
        blockOwners[BlockKey.of(originBlock)]?.let { return it }

        val adjacentFaces = arrayOf(
            BlockFace.NORTH,
            BlockFace.SOUTH,
            BlockFace.EAST,
            BlockFace.WEST,
            BlockFace.UP,
            BlockFace.DOWN
        )
        for (face in adjacentFaces) {
            val neighbor = originBlock.getRelative(face)
            if (neighbor.type == Material.DISPENSER) {
                blockOwners[BlockKey.of(neighbor)]?.let { return it }
            }
        }

        return null
    }

    private fun finishTimer(uuid: UUID, reason: String) {
        val state = playerTimers.remove(uuid) ?: return
        val start = state.startNanos ?: return
        val elapsedFormatted = formatElapsed(System.nanoTime() - start)

        val player = Bukkit.getPlayer(uuid)
        player?.sendMessage(
            Textial.info.format("&aSelf timer finished in &f$elapsedFormatted &7($reason)&a.")
        )
    }

    private fun formatElapsed(elapsedNanos: Long): String {
        val totalMillis = (elapsedNanos / 1_000_000L).coerceAtLeast(0L)
        val seconds = totalMillis / 1000.0
        return String.format("%.2fs", seconds)
    }

    private fun isLeverOrButton(block: Block): Boolean {
        val type = block.type
        return type == Material.LEVER || Tag.BUTTONS.isTagged(type)
    }

    private fun isRedstoneTorch(block: Block): Boolean {
        return block.type == Material.REDSTONE_TORCH || block.type == Material.REDSTONE_WALL_TORCH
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

        val format = ClipboardFormats.findByFile(schemFile)
        if (format == null) {
            Bukkit.broadcast(
                Textial.info.format(
                    "&cFAWE could not detect format for ${schemFile.name}! Check file extension/header."
                )
            )
            return
        }

        val currentWorld = matchWorld
        if (currentWorld == null) {
            Bukkit.broadcast(Textial.info.format("&cmatchWorld is null! Cannot paste schematic."))
            return
        }

        try {
            val clipboard =
                format.getReader(FileInputStream(schemFile)).use { reader -> reader.read() }
            val weWorld = BukkitAdapter.adapt(currentWorld)
            val targetVector = BlockVector3.at(0, 121, 0)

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

        val format = ClipboardFormats.findByFile(schemFile)
        if (format == null) {
            Bukkit.broadcast(
                Textial.info.format(
                    "&cFAWE could not detect format for ${schemFile.name}! Check file extension/header."
                )
            )
            return
        }

        val currentWorld = matchWorld
        if (currentWorld == null) {
            Bukkit.broadcast(Textial.info.format("&cmatchWorld is null! Cannot paste schematic."))
            return
        }

        try {
            val clipboard =
                format.getReader(FileInputStream(schemFile)).use { reader -> reader.read() }
            val weWorld = BukkitAdapter.adapt(currentWorld)
            val targetVector = BlockVector3.at(0, 121, 0)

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
        playerTimers.clear()
        blockOwners.clear()
        HandlerList.unregisterAll(this)

        matchWorld = null
        activeMap = null
        if (instance == this) {
            instance = null
        }
    }
}