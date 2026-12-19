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
        get() = instance == this

    override val team = Team.Blue
    
    var activeMap: TNTWarsMap? = null
    var matchWorld: World? = null

    var difficulty: HoldoutDifficulty = HoldoutDifficulty.NORMAL
        private set
    var lives: Int = HoldoutDifficulty.NORMAL.startingLives
        private set

    private var customDifficultySelected: Boolean = false

    val gearManager = PlayerGearManager()
    val upgradeManager = UpgradeManager(this, gearManager)

    val fancyNpcsBridge = FancyUpgradeNpcBridge(this)

    val mobHandler =
            MobHandler(
                    gamemode = this,
                    gearManager = gearManager,
                    routeProvider = { resolveRoute() },
                    worldProvider = { matchWorld },
                    difficultyProvider = { difficulty }
            )
    var roundManager: RoundManager? = null
        private set

    private var fastTickTask: BukkitTask? = null

    override val rules: List<GamemodeRuleEntry> =
            listOf(
                    GamemodeRuleEntry(
                            header = "&9&lTeams & Lives",
                            description =
                                    "Everyone plays together on &9Blue Team &7to defend the exit.\nEach mob that reaches the exit deducts &cLives &7based on its threat level—if lives hit &c0&7, the team loses."
                    ),
                    GamemodeRuleEntry(
                            header = "&6&lMobs & Waves",
                            description =
                                    "Mobs follow the track toward the exit and will aggro onto players who get too close.\nIn later rounds, specialized mobs will actively target and destroy player-built cannons.\nNew special mob types are introduced before the first round they appear."
                    ),
                    GamemodeRuleEntry(
                            header = "&b&lPrep Phases & Navigation",
                            description =
                                    "Each wave starts after a &e60s prep phase&7—upgrades for an upcoming round unlock right when its prep phase begins.\nUse &f/bastion warp ENTRANCE/EXIT&7 to cross the map quickly, and &f/bastion ready &7to skip prep early."
                    ),
                    GamemodeRuleEntry(
                            header = "&e&lShared Gold & Upgrades",
                            description =
                                    "Killing mobs earns &6Gold &7into a shared team pool.\nVisit the &eQuartermaster &7(or run &f/bastion upgrades&7) to unlock weapons, armor, potion effects, TNT & dispenser upgrades, and enchantments for the whole team."
                    ),
                    GamemodeRuleEntry(
                            header = "&d&lMilestone Progression",
                            description =
                                    "Stronger gear and upgrades unlock as you survive deeper into the holdout:\n&7• &fRound 10+: &bSpeed&7, &cStrength&7, &9Resistance&7, &fIron Gear & Crossbows\n&7• &fRound 15–20+: &bDiamond & Netherite Gear&7, &cTNT Damage&7, &eDispenser Capacity&7, &5Concussion&7 & &6Homing TNT\n&7• &fRound 30+: &dSharpness&7, &dPower&7, &dProtection&7, &dSweeping&7, &dPiercing & Quick Charge"
                    ),
                    GamemodeRuleEntry(
                            header = "&5&lLate-Game Attributes & Potions",
                            description =
                                    "Push into the deepest rounds for permanent stat scaling and tactical splash potions:\n&7• &fRound 40+: &cMax Health&7, &bMove Speed&7, &6Attack Damage&7, &9Toughness & &eAttack Speed\n&7• &fRound 60+: Repeatable &bSlowness&7, &8Wither & &7Weakness &7splash potions"
                    ),
                    GamemodeRuleEntry(
                            header = "&c&lDifficulty",
                            description =
                                    "Vote on difficulty (&aEasy&7, &eNormal&7, &6Hard&7, or &cExtreme&7) in the lobby before the match starts.\nHigher difficulties reduce starting lives and gold bounties while scaling wave counts (&a40&7 / &e60&7 / &c80&7) and mob speed."
                    )
            )

    override fun getMatchTime(): Int = Int.MAX_VALUE

    fun setDifficulty(newDifficulty: HoldoutDifficulty) {
        difficulty = newDifficulty
        lives = newDifficulty.startingLives
        customDifficultySelected = true
    }

    fun getCurrentDifficulty(): String = difficulty.displayName
    fun getTeamGold(): String {
        return upgradeManager.state.gold.toString()
    }

    override fun onStart(map: TNTWarsMap, world: World) {
        if (instance != null && instance != this) {
            instance?.onEnd()
        }

        instance = this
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
                                onRoundCleared = { _, bonus -> upgradeManager.addGold(bonus) },
                                onAllRoundsCleared = {
                                    broadcast(
                                            "&a&lVictory! &7All waves defeated with &c$lives &7lives left."
                                    )
                                },
                                activeMobCount = { mobHandler.activeMobCount },
                                difficulty = difficulty
                        )
                        .also { it.start() }

        syncBlueTeam(giveGear = true)

        map.modeData<BastionMapData>()?.let { mapData -> fancyNpcsBridge.spawn(mapData, world) }

        fastTickTask?.cancel()
        fastTickTask =
                object : BukkitRunnable() {
                            override fun run() {
                                if (!isActive) {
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
        fancyNpcsBridge.remove()
        mobHandler.unregister()

        val activePlayers = collectMatchPlayers()
        clearPlayerEffectsAndGear(activePlayers)
        gearManager.resetToDefaults(activePlayers)
        upgradeManager.reset()
        BastionCommand.clearAllWarpState()

        roundManager?.stop()
        roundManager = null

        BastionDifficultyInterface.instance.resetVotes()
        BastionDifficultyInterface.instance.setVisible(true)

        difficulty = HoldoutDifficulty.NORMAL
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
        broadcast(
                "&c${tdMob.archetype.displayName} &7reached the exit! &c-${tdMob.archetype.leakCost} &7lives (&c$lives &7remaining)"
        )

        if (lives <= 0) {
            broadcast("&4&lDEFEAT! &cThe mobs breached your defenses!")
            roundManager?.stop()
            GameManager.instance.endMatch(MatchEndReason.BastionLose)
        }
    }

    @EventHandler
    fun onPlayerJoin(event: PlayerJoinEvent) {
        if (!isActive) return
        val user = PlayerManager.instance.get(event.player) ?: return
        user.team = Team.Blue
        gearManager.refreshPlayer(event.player)
        upgradeManager.applyUpgradesToPlayer(event.player)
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
        val queueUsers = PlayerManager.instance.findUsersInTeam(Team.Queue)
        val blueUsers = PlayerManager.instance.findUsersInTeam(Team.Blue)

        (queueUsers + blueUsers).distinct().forEach { user ->
            if (user.team != Team.Blue) {
                user.team = Team.Blue
            }
            if (giveGear) {
                user.bukkitPlayer?.let { p ->
                    gearManager.refreshPlayer(p)
                    upgradeManager.applyUpgradesToPlayer(p)
                }
            }
        }
    }

    private fun onlineBluePlayers(): List<Player> =
            PlayerManager.instance.findUsersInTeam(Team.Blue).mapNotNull { it.bukkitPlayer }

    private fun broadcast(message: String) {
        onlineBluePlayers().forEach { it.sendMessage(Textial.info.format(message)) }
    }
}