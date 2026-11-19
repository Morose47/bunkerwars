package com.jeroenvdg.tntwars.player

import com.jeroenvdg.minigame_utilities.*
import com.jeroenvdg.tntwars.EventBus
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.Siege.Siege
import com.jeroenvdg.tntwars.game.gamemodes.Scavenge.Scavenge
import com.jeroenvdg.tntwars.game.gamemodes.CTF.CTF
import com.jeroenvdg.tntwars.managers.achievements.AchievementsManager
import com.jeroenvdg.tntwars.misc.PlayerDeathContext
import com.jeroenvdg.tntwars.services.achievements.CompletedAchievement
import com.jeroenvdg.tntwars.services.boosterService.Booster
import com.jeroenvdg.tntwars.services.boosterService.IBoosterService
import com.jeroenvdg.tntwars.services.playerSettings.IPlayerSettingsService
import com.jeroenvdg.tntwars.services.playerSettings.PlayerSettings
import com.jeroenvdg.tntwars.services.playerStats.IPlayerStatsService
import com.jeroenvdg.tntwars.services.playerStats.PlayerStats
import com.jeroenvdg.tntwars.services.userIdentifier.IUserIdentifierService
import com.jeroenvdg.tntwars.services.userIdentifier.UserIdentifier
import com.jeroenvdg.tntwars.services.vanishService.IPlayerVanishService
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.bukkit.attribute.Attribute
import org.bukkit.entity.Player
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerMoveEvent
import org.bukkit.event.player.PlayerSwapHandItemsEvent

class TNTWarsPlayer(player: Player) {

    val bukkitPlayer = player
    val behaviourCollection = PlayerBehaviourCollection(this)

    lateinit var identifier: UserIdentifier
        private set
    lateinit var settings: PlayerSettings
        private set
    lateinit var stats: PlayerStats
        private set
    lateinit var achievements: Array<CompletedAchievement?>
        private set
    lateinit var boosters: MutableList<Booster>
        private set
    val isLoaded
        get() = ::stats.isInitialized

    val onTeamChanged = Event2<Team, Team>()
    val onDamaged = Event1<EntityDamageEvent>()
    val onPlayerDeath = Event1<PlayerDeathContext>()
    val onBlockPlaced = Event1<BlockPlaceEvent>()
    val onPlayerMoved = Event1<PlayerMoveEvent>()
    val onInteract = Event1<PlayerInteractEvent>()
    val onHandItemSwap = Event1<PlayerSwapHandItemsEvent>()
    val onInventoryReset = Event0()

    val isVanishMode
        get() = IPlayerVanishService.current().isPlayerVanish(this)
    val canSeeVanish
        get() = bukkitPlayer.hasPermission("cubedcraft.staff")

    var isGodMode = false
    var teamChatEnabled = false
    var ignoreTeamBounds = false
    var testRoundTimerOn = false
    var testRoundTimerStarted = false
    var testRoundStartTimestamp: Long? = null
    var testRoundEndTimestamp: Long? = null

    private val stateMachine =
            PlayerStateMachine(
                    this
            ) // Trust me, exposing this will do more harm than good, if one ever wants to expose
    // this, contact Jeroen!!
    private var cachedDisplayRank: String? = null

    var team: Team = Team.Spectator
        set(value) {
            if (field == value) return
            val previous = field
            field = value
            onTeamChanged.invoke(previous, value)
            EventBus.onPlayerTeamChanged.invoke(this, previous)
        }

    fun init(): Job {
        return launchCoroutine { scope ->
            val identifierResult = IUserIdentifierService.current().getIdentifier(this)
            identifier =
                    identifierResult.getOrElse {
                        bukkitPlayer.kick(
                                Textial.msg.parse(
                                        "Unable to load your user identifier, please contact staff if this is a reoccurring issue"
                                )
                        )
                        throw it
                    }

            var statsResult: Result<PlayerStats>? = null
            var settingsResult: Result<PlayerSettings>? = null
            var achievementsResult: Result<Array<CompletedAchievement?>>? = null
            var boosterResult: Result<List<Booster>>? = null

            statsResult = IPlayerStatsService.current().load(this@TNTWarsPlayer)

            val jobs =
                    arrayOf(
                            scope.launch {
                                settingsResult =
                                        IPlayerSettingsService.current()
                                                .loadSettings(this@TNTWarsPlayer)
                            },
                            scope.launch {
                                achievementsResult =
                                        AchievementsManager.instance.loadPlayerAchievements(
                                                this@TNTWarsPlayer
                                        )
                            },
                            scope.launch {
                                boosterResult =
                                        IBoosterService.current()
                                                .getBoostersForPlayer(this@TNTWarsPlayer)
                            }
                    )

            for (job in jobs) {
                job.await()
            }

            stats =
                    statsResult.getOrElse {
                        bukkitPlayer.kick(
                                Textial.msg.parse(
                                        "Unable to load your stats, please contact staff if this is a reoccurring issue"
                                )
                        )
                        throw it
                    }

            settings =
                    settingsResult!!.getOrElse {
                        bukkitPlayer.kick(
                                Textial.msg.parse(
                                        "Unable to load your settings, please contact staff if this is a reoccurring issue"
                                )
                        )
                        throw it
                    }

            achievements =
                    achievementsResult!!.getOrElse {
                        bukkitPlayer.kick(
                                Textial.msg.parse(
                                        "Unable to load your achievements, please contact staff if this is a reoccuring issue"
                                )
                        )
                        throw it
                    }

            boosters =
                    boosterResult!!
                            .getOrElse {
                                bukkitPlayer.kick(
                                        Textial.msg.parse(
                                                "Unable to load your boosters, please contact staff if this is a reoccuring issue"
                                        )
                                )
                                throw it
                            }
                            .toMutableList()

            // updateUserTab()
            stateMachine.activate()
        }
    }

    fun dispose(): Job {
        stateMachine.deactivate()
        for (behaviour in behaviourCollection.behaviours) {
            behaviour.value.deactivate()
        }

        return launchCoroutine { scope ->
            val jobs = mutableListOf<Job>()

            // Only save settings if they actually finished loading
            if (::settings.isInitialized) {
                jobs.add(
                        scope.launch {
                            IPlayerSettingsService.current()
                                    .saveSettings(this@TNTWarsPlayer, settings)
                        }
                )
            }

            // Only save stats if they actually finished loading
            if (::stats.isInitialized) {
                jobs.add(
                        scope.launch {
                            IPlayerStatsService.current().save(this@TNTWarsPlayer, stats)
                        }
                )
            }

            for (job in jobs) {
                job.await()
            }
        }
    }

    fun heal() {
        bukkitPlayer.health = bukkitPlayer.getAttribute(Attribute.MAX_HEALTH)?.defaultValue ?: 20.0
        bukkitPlayer.foodLevel = 20
    }

    fun resetInventory() {
        bukkitPlayer.inventory.clear()

        if (GameManager.instance.activeGamemode is Siege) {
            if (team != Team.Spectator && team != Team.Queue) {
                Siege.instance?.giveWeapons(bukkitPlayer)
            }
        }

        if (GameManager.instance.activeGamemode is CTF) {
            if (team != Team.Spectator && team != Team.Queue) {
                CTF.instance?.giveWeapons(bukkitPlayer)
            }
        }

        if (GameManager.instance.activeGamemode is Scavenge) {
            if (team != Team.Spectator && team != Team.Queue) {
                Scavenge.instance?.giveMultitool(bukkitPlayer)
            }
        }
        
        onInventoryReset.invoke()
    }

    fun getRank(): String {
        // Guard: If stats aren't loaded yet, return the very first default rank name safely
        if (!::stats.isInitialized) {
            return TNTWars.instance.ranksConfig.ranks.firstOrNull()?.rank ?: "Loading..."
        }
        if (cachedDisplayRank == null) updateRank()
        return cachedDisplayRank!!
    }

    fun updateRank() {
        // Guard: Prevent execution if stats aren't available yet
        if (!::stats.isInitialized) return

        val availableRanks = TNTWars.instance.ranksConfig.ranks
        val playerScore = stats.score
        var currentRank = availableRanks.firstOrNull() ?: return
        for (rank in availableRanks) {
            if (rank.score > playerScore) break
            currentRank = rank
        }

        val previousDisplayRank = cachedDisplayRank
        cachedDisplayRank = currentRank.rank

        // if (previousDisplayRank != cachedDisplayRank) {
        //     updateUserTab()
        // }
    }

    private fun handleDamaged(event: EntityDamageEvent) {
        if (!isGodMode) return
        event.isCancelled = true
        event.damage = 0.0
    }

    fun startSelfTimer() {
        if (!testRoundTimerOn) return
        testRoundStartTimestamp = System.currentTimeMillis()
        testRoundTimerStarted = true
    }

    fun stopSelfTimer() {
        if (!testRoundTimerOn) return
        testRoundTimerOn = false
        testRoundTimerStarted = false

        val start = testRoundStartTimestamp ?: return
        testRoundStartTimestamp = null

        val elapsedTime = System.currentTimeMillis() - start
        val seconds = elapsedTime.toDouble() / 1000.0
        bukkitPlayer.sendMessage(Textial.info.format("&aYour end time is: &f&l%.2fs".format(seconds)))
    }
}
