package com.jeroenvdg.tntwars.game.gamemodes.ArtilleryDefense

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.Gamemode
import com.jeroenvdg.tntwars.game.GamemodeRuleEntry
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.managers.mapManager.ADMapData
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.jeroenvdg.tntwars.player.PlayerManager
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.scheduler.BukkitRunnable
import org.bukkit.scheduler.BukkitTask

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

    var difficulty: HoldoutDifficulty = HoldoutDifficulty.MEDIUM
        private set
    var lives: Int = HoldoutDifficulty.MEDIUM.startingLives
        private set

    val gearManager = PlayerGearManager()
    val mobHandler = MobHandler(
        gamemode = this,
        gearManager = gearManager,
        routeProvider = { resolveRoute() },
        worldProvider = { matchWorld },
        difficultyProvider = { difficulty }
    )
    var roundManager: RoundManager? = null
        private set

    private var fastTickTask: BukkitTask? = null

    override val rules: List<GamemodeRuleEntry> = listOf(
        GamemodeRuleEntry(
            header = "&f&lTeams",
            description = "Everyone is on &9Blue Team &7and has to stop the mobs from getting to the exit"
        ),
        GamemodeRuleEntry(
            header = "&6Mobs",
            description = "The mobs move along the track towards the exit, if you get near them they will start to attack you, as the rounds progress they will try to break your cannons regardless\nSpecial mobs will be described before the start of the round they appear in"
        )
    )

    override fun getMatchTime(): Int = Int.MAX_VALUE

    fun setDifficulty(newDifficulty: HoldoutDifficulty) {
        difficulty = newDifficulty
        lives = newDifficulty.startingLives
    }

    override fun onStart(map: TNTWarsMap, world: World) {
        if (instance != null && instance != this) {
            instance?.onEnd()
        }

        instance = this
        activeMap = map
        matchWorld = world
        lives = difficulty.startingLives

        gearManager.resetToDefaults()
        mobHandler.register()

        roundManager = RoundManager(
            gearManager = gearManager,
            onSpawnMob = { archetype -> mobHandler.spawnMob(archetype) },
            onRoundCleared = { _, _ -> },
            onAllRoundsCleared = {
                broadcast("&a&lPrototype run complete! &7All test waves defeated with &c$lives &7lives left.")
            },
            activeMobCount = { mobHandler.activeMobCount },
            difficulty = difficulty
        ).also { it.start() }

        syncBlueTeam(giveGear = true)

        fastTickTask?.cancel()
        fastTickTask = object : BukkitRunnable() {
            override fun run() {
                if (!isActive) {
                    cancel()
                    return
                }
                onGameTick()
            }
        }.runTaskTimer(TNTWars.instance, 1L, 1L)
    }

    /** Called every 1 second by the minigame framework */
    override fun onTick() {
        syncBlueTeam(giveGear = false)
        if (lives <= 0) return

        roundManager?.tickSecond()
    }

    /** Called every 1 server tick (20 TPS) */
    private fun onGameTick() {
        if (lives <= 0) return

        roundManager?.tickFast()
        mobHandler.tickGame()
    }

    override fun onEnd() {
        fastTickTask?.cancel()
        fastTickTask = null

        HandlerList.unregisterAll(this)
        mobHandler.unregister()

        roundManager?.stop()
        roundManager = null

        lives = difficulty.startingLives
        matchWorld = null
        activeMap = null

        if (instance == this) {
            instance = null
        }
    }

    fun handleMobLeak(tdMob: TDMob) {
        lives = (lives - tdMob.archetype.leakCost).coerceAtLeast(0)
        Soundial.playAll(Soundial.LostLife, 0.8f)
        broadcast("&c${tdMob.archetype.displayName} &7reached the exit! &c-${tdMob.archetype.leakCost} &7lives (&c$lives &7remaining)")

        if (lives <= 0) {
            broadcast("&4&lDEFEAT! &cThe mobs breached your defenses!")
            roundManager?.stop()
        }
    }

    @EventHandler
    fun onPlayerJoin(event: PlayerJoinEvent) {
        if (!isActive) return
        val user = PlayerManager.instance.get(event.player) ?: return
        user.team = Team.Blue
        gearManager.refreshPlayer(event.player)
    }

    private fun resolveRoute(): List<Location> {
        val world = matchWorld ?: return emptyList()
        val adData = activeMap?.modeData<ADMapData>() ?: return emptyList()

        return buildList {
            adData.entrance?.let { add(Location(world, it.x, it.y, it.z)) }
            adData.trackWaypoints.forEach { wp ->
                add(Location(world, wp.x, wp.y, wp.z))
            }
            adData.exit?.let { add(Location(world, it.x, it.y, it.z)) }
        }
    }

    private fun syncBlueTeam(giveGear: Boolean) {
        val queueUsers = PlayerManager.instance.findUsersInTeam(Team.Queue)
        val blueUsers = PlayerManager.instance.findUsersInTeam(Team.Blue)

        (queueUsers + blueUsers).distinct().forEach { user ->
            if (user.team != Team.Blue) {
                user.team = Team.Blue
            }
            if (giveGear) {
                gearManager.refreshPlayer(user.bukkitPlayer)
            }
        }
    }

    private fun onlineBluePlayers(): List<Player> =
        PlayerManager.instance.findUsersInTeam(Team.Blue)
            .mapNotNull { it.bukkitPlayer }

    private fun broadcast(message: String) {
        onlineBluePlayers().forEach { it.sendMessage(Textial.info.format(message)) }
    }
}