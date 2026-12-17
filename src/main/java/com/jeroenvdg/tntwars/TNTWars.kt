package com.jeroenvdg.tntwars

import com.jeroenvdg.minigame_utilities.Debug
import com.jeroenvdg.minigame_utilities.Scheduler
import com.jeroenvdg.minigame_utilities.Textial.Companion.deserialize
import com.jeroenvdg.minigame_utilities.commands.CommandHandler
import com.jeroenvdg.minigame_utilities.gui.MenuListener
import com.jeroenvdg.tntwars.commands.*
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.mechanics.*
import com.jeroenvdg.tntwars.game.gamemodes.TestRound.TestRound
import com.jeroenvdg.tntwars.game.gamemodes.Siege.Siege
import com.jeroenvdg.tntwars.interfaces.*
import com.jeroenvdg.tntwars.listeners.*
import com.jeroenvdg.tntwars.managers.*
import com.jeroenvdg.tntwars.managers.achievements.AchievementsManager
import com.jeroenvdg.tntwars.managers.mapManager.MapManager
import com.jeroenvdg.tntwars.managers.mapManager.MapStorage
import com.jeroenvdg.tntwars.misc.PlayerDeathHelper
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.services.ServiceManager
import java.io.File
import org.bukkit.Bukkit
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.plugin.java.JavaPlugin
import org.bukkit.scheduler.BukkitTask
import com.jeroenvdg.tntwars.game.Team

class TNTWars : JavaPlugin() {

    companion object {
        lateinit var instance: TNTWars
            private set
    }

    lateinit var config: Config
        private set
    lateinit var ranksConfig: RanksConfig
        private set
    lateinit var services: ServiceManager
        private set
    lateinit var mapManager: MapManager
        private set
    lateinit var gameManager: GameManager
        private set
    lateinit var playerManager: PlayerManager
        private set
    lateinit var guiManager: GUIManager
        private set
    lateinit var schematicManager: SchematicManager
        private set
    lateinit var playerDeathHelper: PlayerDeathHelper
        private set
    lateinit var playerStatsManager: PlayerStatsManager
        private set
    lateinit var boosterManager: BoosterManager
        private set
    lateinit var achievementManager: AchievementsManager
        private set

    lateinit var mapMechanicManager: MapMechanicManager
        private set

    private var placeholderAPI: PlaceholderAPI? = null

    var statsTask: BukkitTask? = null

    init {
        instance = this
    }

    override fun onEnable() {
        val sqliteCacheDir = java.io.File(dataFolder, "sqlite-cache")
        if (!sqliteCacheDir.exists()) {
            sqliteCacheDir.mkdirs()
        }

        // 2. Force the JVM to unpack SQLite binaries here instead of the blocked /tmp folder
        System.setProperty("org.sqlite.tmpdir", sqliteCacheDir.absolutePath)

        Debug.setup(this)
        Debug.log("Initializing helpers")
        Scheduler.setup(this)
        com.jeroenvdg.minigame_utilities.ItemBuilder.setup(this)
        Schematic.setup()
        playerDeathHelper = PlayerDeathHelper()

        Debug.log("Loading configs")
        saveDefaultConfig()
        config = Config.from(this.getConfig())
        saveResource("ranks.yml", false)
        ranksConfig =
                RanksConfig.from(YamlConfiguration.loadConfiguration(File(dataFolder, "ranks.yml")))

        Debug.log("Initializing services")
        services = ServiceManager()
        services.initServices()

        Debug.log("Loading world and map manager")
        val worldManager = WorldManager(server.worldContainer)
        mapManager = MapManager(worldManager, MapStorage(this, server.worldContainer))
        mapManager.loadAll()
        mapManager.cleanupLeftoverMaps()

        Debug.log("Creating managers")
        playerManager = PlayerManager()
        gameManager = GameManager(mapManager, this)
        guiManager = GUIManager()
        schematicManager = SchematicManager(this)
        playerStatsManager = PlayerStatsManager()
        boosterManager = BoosterManager()
        achievementManager = AchievementsManager()

        mapMechanicManager = MapMechanicManager(this)
        mapMechanicManager.registerMechanic(Fireball())
        mapMechanicManager.registerMechanic(Stadium())
        mapMechanicManager.registerMechanic(Piston())

        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            placeholderAPI = PlaceholderAPI(this)
            placeholderAPI!!.register()
        }

        addEventListener(playerManager)
        addEventListener(BlockListener())
        addEventListener(MissileListener())
        addEventListener(BlockOwnershipManager(this))
        addEventListener(GenericItemListener())
        addEventListener(PlayerEventListener())
        addEventListener(TNTSpawnListener(this))
        addEventListener(MenuListener())

        Debug.log("Registering commands")
        addCommand(MapManagerCommand(mapManager))
        addCommand(GameCommand())
        addCommand(SettingsCommand())
        addCommand(ShopCommand())
        addCommand(TeamChatCommand())
        addCommand(MapCommand())
        addCommand(ProfileCommand())
        addCommand(TeamCommand())
        addCommand(BoosterCommand())
        addCommand(SkipCommand())
        addCommand(SurrenderCommand())
        addCommand(OvertimeCommand())
        addCommand(TestRoundCommand())
        addCommand(BastionCommand())
        addCommand(RulesCommand())
        addCommand(ChangelogsCommand())

        Debug.log("Creating GUIs")
        recreateGuis()

        statsTask = server.scheduler.runTaskTimer(this, Runnable { showStatsActionbar() }, 0L, 1L)

        gameManager.activate()
        if (!gameManager.isActive) {
            Debug.log("TNTWars had no maps! Reload the plugin after enabling some")
            return
        }

        playerManager.repair()
        Debug.log("TNTWars is ready!")
    }

    private fun showStatsActionbar() {
        val testRound = TestRound.instance?.takeIf { it.isActive }
        val siegeContestActive = Siege.instance?.takeIf { it.isActive && it.isContestOvertimeActive } != null

        playerManager.players.forEach {
            // Skip this player on this tick if their database data hasn't loaded yet
            if (!it.isLoaded) return@forEach

            val activePoll = PollManager.getActivePollFor(it.bukkitPlayer)
            val timerSnapshot = testRound?.getTimerSnapshot(it.bukkitPlayer.uniqueId)

            if (timerSnapshot != null) {
                if (!timerSnapshot.isRunning) {
                    // Armed, waiting for block placement
                    it.bukkitPlayer.sendActionBar(
                            deserialize("&e&lTIMER PRIMED, PLACE A BLOCK TO START")
                    )
                } else {
                    // Running! Calculate elapsed time going up
                    val seconds = timerSnapshot.elapsedMillis.toDouble() / 1000.0
                    it.bukkitPlayer.sendActionBar(
                            deserialize("&a&lTIMER: &f&l%.2f&a s".format(seconds))
                    )
                }
            } else if (siegeContestActive && (it.team == Team.Blue || it.team == Team.Red)) {
                val message =
                        if (it.team == Team.Blue) {
                            "&c&lCORE CONTESTED — CLEAR THEM OUT"
                        } else {
                            "&6&lCONTESTING CORE — BREAK THE CORE"
                        }
                it.bukkitPlayer.sendActionBar(deserialize(message))
            } else if (activePoll != null) {
                it.bukkitPlayer.sendActionBar(
                        deserialize(
                                "&x&3&3&9&8&D&2${activePoll.title} &8• &aYES: &f${activePoll.yesCount} &8• &cNO: &f${activePoll.noCount}"
                        )
                )
            } else {
                it.bukkitPlayer.sendActionBar(
                        deserialize(
                                "&x&3&3&9&8&D&2Rank: &f${it.getRank().replace("[", "").replace("]", "")} &8• &x&3&3&9&8&D&2Exp: &f${it.stats.score} &8• &x&3&3&9&8&D&2Killstreak: &f${it.stats.killSteak}"
                        )
                )
            }
        }
    }

    override fun onDisable() {
        if (::mapMechanicManager.isInitialized) {
            mapMechanicManager.handleMatchEnd()
        }

        gameManager.deactivate()
        services.dispose()
        statsTask?.cancel()
        statsTask = null

        if (placeholderAPI != null) {
            placeholderAPI!!.unregister()
            placeholderAPI = null
        }

        while (playerManager.size > 0) {
            playerManager.removePlayer(playerManager.players.first().bukkitPlayer, false)
        }

        EventBus.reset()
        Debug.log("TNTWars is disabled!")
    }

    fun recreateGuis() {
        guiManager.clear()
        guiManager.add(TeamSelector())
        guiManager.add(ItemSelector())
        guiManager.add(ExperimentalItemSelector())
        guiManager.add(MapSelector())
        guiManager.add(SettingsInterface())
        guiManager.add(ShopInterface())
        guiManager.add(ProfileInterface())
        guiManager.add(AchievementsInterface())
        guiManager.add(BoosterInterface())
        guiManager.add(BastionUpgradeInterface())
        guiManager.add(BastionDifficultyInterface())
    }

    fun addEventListener(listener: Listener) = server.pluginManager.registerEvents(listener, this)
    fun removeEventListener(listener: Listener) = HandlerList.unregisterAll(listener)
    private fun addCommand(command: CommandHandler) {
        val bukkitCommand = getCommand(command.name)!!
        bukkitCommand.setExecutor(command)
        bukkitCommand.tabCompleter = command
    }
}
