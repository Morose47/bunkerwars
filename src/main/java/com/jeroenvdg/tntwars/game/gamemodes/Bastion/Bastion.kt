package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.commands.BastionCommand
import com.jeroenvdg.tntwars.game.Gamemode
import com.jeroenvdg.tntwars.game.GamemodeRuleEntry
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.MatchEndReason
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.SingleTeamGameMode
import com.jeroenvdg.tntwars.interfaces.BastionDifficultyInterface
import com.jeroenvdg.tntwars.managers.mapManager.BastionMapData
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.jeroenvdg.tntwars.player.PlayerManager
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.potion.PotionEffectType
import org.bukkit.scheduler.BukkitRunnable
import org.bukkit.scheduler.BukkitTask
import org.bukkit.GameMode


fun getDefenders(isAlive: Boolean = false): List<Player> {
    val defenders =  Team.Blue.usersInTeam()

    if (isAlive) {
        return defenders.mapNotNull { it.bukkitPlayer }.filter { it.gameMode != GameMode.SPECTATOR &&
                                it.gameMode != GameMode.CREATIVE }
    }

    return defenders.mapNotNull { it.bukkitPlayer }
}

fun broadcast(message: String) {
    getDefenders().forEach { it.sendMessage(Textial.info.format(message)) }
}

class Bastion : Gamemode, SingleTeamGameMode, Listener {
    companion object {
        var instance: Bastion? = null
            private set

        private val BASTION_POTION_EFFECTS = listOf(
            PotionEffectType.SPEED,
            PotionEffectType.STRENGTH,
            PotionEffectType.RESISTANCE,
            PotionEffectType.REGENERATION
        )
    }

    override val id = "Bastion"
    override val displayName = "§9§lBastion"
    override val isActive: Boolean
        get() = instance === this

    override val team = Team.Blue

    var activeMap: TNTWarsMap? = null
    var matchWorld: World? = null

    var difficulty: HoldoutDifficulty = HoldoutDifficulty.NORMAL
        private set
    var lives: Int = HoldoutDifficulty.NORMAL.startingLives
        private set

    private var customDifficultySelected: Boolean = false
    @Volatile private var endingMatch: Boolean = false
    private val joinedSyncIds = ConcurrentHashMap.newKeySet<UUID>()
    private var cachedRouteSet: RouteSet? = null
    private var cachedRouteSetWorldId: UUID? = null

    var elapsedSeconds = 0
    var freeplayRoundsCleared = 0
        private set

    val currentRoundNumber: Int
        get() = roundManager?.currentRound ?: 1

    val maxFreeplayRound: Int
        get() = RoundSchedule.MAX_FREEPLAY_ROUND

    val isInFreeplay: Boolean
        get() = currentRoundNumber > difficulty.maxWaves

    val gearManager = PlayerGearManager()
    val upgradeManager = UpgradeManager(this, gearManager)

    val fancyNpcsBridge = FancyUpgradeNpcBridge(this)

    val mobHandler =
            MobHandler(
                    gamemode = this,
                    gearManager = gearManager,
                    routeProvider = { resolveRoute() },
                    worldProvider = { matchWorld },
                    difficultyProvider = { difficulty },
                    routeSetProvider = { resolveRouteSet() }
            )
    var roundManager: RoundManager? = null
        private set

    private var fastTickTask: BukkitTask? = null

    override val rules: List<GamemodeRuleEntry> =
            listOf(
                    GamemodeRuleEntry(
                            header = "&9&lTeams & Lives",
                            description =
                                    "Everyone defends the exit together on &9Blue Team&7.\nMobs that leak deduct &cLives &7by threat cost—hitting &c0 &7ends the match in defeat."
                    ),
                    GamemodeRuleEntry(
                            header = "&6&lMobs, Knockback & Waves",
                            description =
                                    "Mobs path along the track and aggro nearby players or Golems; melee hits push them back so you can space packs.\nSpecialized units target cannons, and TNT-immune/evasive foes force active combat."
                    ),
                    GamemodeRuleEntry(
                            header = "&b&lBoss Wards & Co-op Scaling",
                            description =
                                    "Final bosses carry a ward (&b🛡&7) that must be cracked for bonus TNT damage during &e⚡VULN&7.\nSwords crack wards fastest; charged bows also help (more shots needed), and solo runs skip boss regen."
                    ),
                    GamemodeRuleEntry(
                            header = "&e&lPrep Phases & Navigation",
                            description =
                                    "Intermissions cap at &e20–35s &7depending on difficulty (shorter before finales).\nUse &f/bastion warp ENTRANCE/EXIT&7 to rotate, and &f/bastion ready &7to skip prep early."
                    ),
                    GamemodeRuleEntry(
                            header = "&6&lShared Gold & Upgrades",
                            description =
                                    "Kills, round clears, and boss bounties feed a shared &6Gold &7pool.\nVisit the &eQuartermaster &7or run &f/bastion upgrades&7—every tier is tuned to answer specific wave and boss threats."
                    ),
                    GamemodeRuleEntry(
                            header = "&d&lFreeplay & Endless Scaling",
                            description =
                                    "Clearing the campaign unlocks &dFreeplay &7up to Round &f${RoundSchedule.MAX_FREEPLAY_ROUND}&7.\nHealth ramps linearly from campaign end toward the Round 250 ceiling while boss encores rotate every 5 rounds."
                    ),
                    GamemodeRuleEntry(
                            header = "&c&lDifficulty & Finales",
                            description =
                                    "Vote on &aEasy &7(20 waves), &eNormal &7(30), &6Hard &7(40), or &cExtreme &7(50 with boss encores).\nHigher tiers cut starting lives and speed up waves; extra players make wards and fights easier."
                    )
            )

    override fun getMatchTime(): Int = Int.MAX_VALUE

    fun setDifficulty(newDifficulty: HoldoutDifficulty) {
        difficulty = newDifficulty
        lives = newDifficulty.startingLives
        customDifficultySelected = true
    }

    fun getCurrentDifficulty(): String = difficulty.displayName
    fun getTeamGold(): String = upgradeManager.state.gold.toString()

    fun formatTime(seconds: Int): String {
        val safeSeconds = seconds.coerceAtLeast(0)
        val hours = safeSeconds / 3600
        val minutes = (safeSeconds % 3600) / 60
        val remainingSeconds = safeSeconds % 60
        return if (hours > 0) {
            String.format("%02d:%02d:%02d", hours, minutes, remainingSeconds)
        } else {
            String.format("%02d:%02d", minutes, remainingSeconds)
        }
    }

    override fun onStart(map: TNTWarsMap, world: World) {
        val previous = instance
        if (previous != null && previous !== this) {
            previous.onEnd()
        }

        instance = this
        endingMatch = false
        elapsedSeconds = 0
        freeplayRoundsCleared = 0
        joinedSyncIds.clear()
        cachedRouteSet = null
        cachedRouteSetWorldId = null
        activeMap = map
        matchWorld = world

        val difficultyInterface = BastionDifficultyInterface.instance
        if (!customDifficultySelected) {
            difficulty = difficultyInterface.resolveWinningDifficulty()
        }
        customDifficultySelected = false
        difficultyInterface.setVisible(false)

        lives = difficulty.startingLives

        Bukkit.getPluginManager().registerEvents(this, TNTWars.instance)

        gearManager.resetToDefaults()
        upgradeManager.reset()
        upgradeManager.applyTntStrength()
        mobHandler.register()

        roundManager =
                RoundManager(
                                gearManager = gearManager,
                                onSpawnMob = { archetype -> mobHandler.spawnMob(archetype) },
                                onRoundCleared = { clearedRound, bonus ->
                                    upgradeManager.addGold(bonus)
                                    if (clearedRound > difficulty.maxWaves) {
                                        freeplayRoundsCleared++
                                        if (clearedRound == RoundSchedule.MAX_FREEPLAY_ROUND) {
                                            broadcast(
                                                    "&d&lLegend! &7You cleared Freeplay Round &f${RoundSchedule.MAX_FREEPLAY_ROUND}&7! Further rounds remain capped at peak scaling."
                                            )
                                        }
                                    }
                                },
                                onAllRoundsCleared = {
                                    broadcast(
                                            "&a&lVictory! &7All ${difficulty.maxWaves} waves defeated with &c$lives &7lives left in &e${formatTime(elapsedSeconds)}&7. &dFreeplay unlocked!"
                                    )
                                },
                                activeMobCount = { mobHandler.activeMobCount },
                                onClearMobs = { mobHandler.clearAll() },
                                difficulty = difficulty
                        )
                        .also { it.start() }

        syncBlueTeam(giveGear = true)

        map.modeData<BastionMapData>()?.let { mapData -> fancyNpcsBridge.spawn(mapData, world) }

        fastTickTask?.cancel()
        fastTickTask =
                object : BukkitRunnable() {
                            override fun run() {
                                if (!isActive || endingMatch) {
                                    cancel()
                                    return
                                }
                                onGameTick()
                            }
                        }
                        .runTaskTimer(TNTWars.instance, 1L, 1L)
    }

    /** Called every 1 second by the minigame framework */
    override fun onTick() {
        if (!isActive || endingMatch) return
        elapsedSeconds++

        syncBlueTeam(giveGear = false)
        if (lives <= 0) return

        roundManager?.tickSecond()
    }

    /** Called every 1 server tick (20 TPS) */
    private fun onGameTick() {
        if (!isActive || endingMatch || lives <= 0) return

        Pathfinding.tick()
        roundManager?.tickFast()
        mobHandler.tickGame()
    }

    override fun onEnd() {
        val isCurrentInstance = instance === this
        endingMatch = true

        fastTickTask?.cancel()
        fastTickTask = null

        HandlerList.unregisterAll(this)
        fancyNpcsBridge.remove()
        mobHandler.unregister()

        val activePlayers = collectMatchPlayers()
        clearPlayerEffectsAndGear(activePlayers)
        gearManager.resetToDefaults(activePlayers)
        upgradeManager.reset()
        joinedSyncIds.clear()
        cachedRouteSet = null
        cachedRouteSetWorldId = null
        freeplayRoundsCleared = 0

        roundManager?.stop()
        roundManager = null

        customDifficultySelected = false
        lives = difficulty.startingLives
        matchWorld = null
        activeMap = null

        if (isCurrentInstance) {
            BastionCommand.clearAllWarpState()
            BastionDifficultyInterface.instance.resetVotes()
            BastionDifficultyInterface.instance.setVisible(true)
            instance = null
        }
    }

    fun handleMobLeak(tdMob: TDMob) {
        if (endingMatch || !isActive) return

        lives = (lives - tdMob.archetype.leakCost).coerceAtLeast(0)
        Soundial.playAll(Soundial.LostLife, 0.8f)
        val roundTag = if (isInFreeplay) " &7[&dFreeplay R$currentRoundNumber&7]" else ""
        broadcast(
                "&c${tdMob.archetype.displayName} &7reached the exit! &c-${tdMob.archetype.leakCost} &7lives (&c$lives &7remaining)$roundTag"
        )

        if (lives <= 0) {
            endingMatch = true
            fastTickTask?.cancel()
            fastTickTask = null
            val summary =
                    if (freeplayRoundsCleared > 0) {
                        " &7(&d$freeplayRoundsCleared &7freeplay rounds cleared)"
                    } else {
                        ""
                    }
            broadcast("&4&lDEFEAT! &cThe mobs breached your defenses!$summary")
            roundManager?.stop()
            GameManager.instance.endMatch(MatchEndReason.BastionLose)
        }
    }

    @EventHandler
    fun onPlayerJoin(event: PlayerJoinEvent) {
        if (!isActive || endingMatch) return
        val world = matchWorld
        if (world != null && event.player.world != world) return
        val user = PlayerManager.instance.get(event.player) ?: return
        user.team = Team.Blue
        if (joinedSyncIds.add(event.player.uniqueId)) {
            gearManager.refreshPlayer(event.player)
            upgradeManager.applyUpgradesToPlayer(event.player)
        }
    }

    private fun clearPlayerEffectsAndGear(players: List<Player>) {
        players.forEach { player ->
            BASTION_POTION_EFFECTS.forEach { effectType ->
                player.removePotionEffect(effectType)
            }
            gearManager.clearAttributes(player)
            gearManager.removeManagedPotions(player)
        }
    }

    private fun collectMatchPlayers(): List<Player> {
        val blue = PlayerManager.instance.findUsersInTeam(Team.Blue).mapNotNull { it.bukkitPlayer }
        val worldPlayers = matchWorld?.players.orEmpty()
        return (blue + worldPlayers).distinctBy { it.uniqueId }
    }

    private fun resolveRouteSet(): RouteSet? {
        val world = matchWorld ?: return null
        val mapData = activeMap?.modeData<BastionMapData>() ?: return null

        if (cachedRouteSet != null && cachedRouteSetWorldId == world.uid) {
            return cachedRouteSet
        }

        val built = if (mapData.routes.any { it.waypoints.isNotEmpty() }) {
            mapData.toRouteSet(world)
        } else {
            val legacy = resolveRoute()
            if (legacy.isNotEmpty()) RouteSet.single(legacy) else null
        }

        if (built != null) {
            cachedRouteSet = built
            cachedRouteSetWorldId = world.uid
        }
        return built
    }

    private fun resolveRoute(): List<Location> {
        val world = matchWorld ?: return emptyList()
        val adData = activeMap?.modeData<BastionMapData>() ?: return emptyList()

        return buildList {
            adData.entrance?.let { add(Location(world, it.x, it.y, it.z)) }
            adData.trackWaypoints.forEach { wp -> add(Location(world, wp.x, wp.y, wp.z)) }
            adData.exit?.let { add(Location(world, it.x, it.y, it.z)) }
        }
    }

    private fun syncBlueTeam(giveGear: Boolean) {
        val world = matchWorld
        val queueUsers = PlayerManager.instance.findUsersInTeam(Team.Queue)
        val blueUsers = PlayerManager.instance.findUsersInTeam(Team.Blue)

        (queueUsers + blueUsers).distinct().forEach { user ->
            val player = user.bukkitPlayer
            if (world != null && player != null && player.world != world) return@forEach
            if (user.team != Team.Blue) {
                user.team = Team.Blue
            }
            if (giveGear && player != null && joinedSyncIds.add(player.uniqueId)) {
                gearManager.refreshPlayer(player)
                upgradeManager.applyUpgradesToPlayer(player)
            }
        }
    }
}