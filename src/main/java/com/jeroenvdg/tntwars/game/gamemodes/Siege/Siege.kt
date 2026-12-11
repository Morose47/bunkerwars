package com.jeroenvdg.tntwars.game.gamemodes.Siege

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.intersects
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.GamemodeRuleEntry
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.DefenseGameMode
import com.jeroenvdg.tntwars.game.gamemodes.PVPGameMode
import com.jeroenvdg.tntwars.managers.mapManager.SiegeMapData
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.jeroenvdg.tntwars.misc.PlayerDeathContext
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import java.util.UUID
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.entity.Projectile
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntitySpawnEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.potion.PotionEffectType
import org.bukkit.scoreboard.Scoreboard
import org.bukkit.scoreboard.Team as BukkitTeam

class Siege : DefenseGameMode(), PVPGameMode {
    companion object {
        var instance: Siege? = null
            private set
    }

    override val id = "Siege"
    override val displayName = "§c§lSiege"

    override val isActive: Boolean
        get() = instance == this

    override val glowingDuration = 15

    private var nextGlowStartTime = -1
    private var lastPreGlowWarningSec = -1
    private var lastEndGlowWarningSec = -1

    val coreController =
            CoreController(isMatchActive = { isActive }, matchWorldProvider = { matchWorld })

    val blueCore: Core?
        get() = coreController.blueCore

    // Tracks timestamp (ms) until which Speed I is suppressed after PvP combat
    private val combatSpeedSuppressUntil = mutableMapOf<UUID, Long>()
    private val combatSuppressDurationMs = 4000L // 4 seconds after dealing or taking PvP damage
    private val defendersInAttackerBase = HashSet<UUID>()

    private var isGracePeriodActive = true
    private val corePenaltyRadiusSq = 14.0 * 14.0

    private val respawnPenalty = SiegeRespawnPenalty(corePenaltyRadiusSq = corePenaltyRadiusSq)
    private val lastStand = LastStand(radiusSq = corePenaltyRadiusSq)

    val isContestOvertimeActive: Boolean
        get() = lastStand.isContestOvertimeActive

    private var activeSettings: SiegeSettings =
            SiegeSettings(coreHealth = 18, matchSeconds = 30 * 60)

    private fun resolveSiegeSettings(playerCount: Int): SiegeSettings {
        return when {
            playerCount <= 6 -> SiegeSettings(coreHealth = 10, matchSeconds = 15 * 60)
            playerCount <= 10 -> SiegeSettings(coreHealth = 14, matchSeconds = 20 * 60)
            else -> SiegeSettings(coreHealth = 18, matchSeconds = 30 * 60)
        }
    }

    private fun markCombatSuppressed(player: Player) {
        combatSpeedSuppressUntil[player.uniqueId] =
                System.currentTimeMillis() + combatSuppressDurationMs
        player.removePotionEffect(PotionEffectType.SPEED)
    }

    private fun isSpeedSuppressed(uuid: UUID): Boolean {
        val expiry = combatSpeedSuppressUntil[uuid] ?: return false
        if (System.currentTimeMillis() >= expiry) {
            combatSpeedSuppressUntil.remove(uuid)
            return false
        }
        return true
    }

    fun onPlayerDeath(deathContext: PlayerDeathContext) {
        respawnPenalty.handlePlayerDeath(
                deathContext = deathContext,
                activeMap = activeMap,
                core = blueCore,
                isGracePeriodActive = isGracePeriodActive,
                baseRespawn = getRespawnTime()
        )
    }

    fun shouldHoldMatchTimerForContest(timeLeft: Int): Boolean {
        return lastStand.shouldHoldMatchTimerForContest(
                core = blueCore,
                isGracePeriodActive = isGracePeriodActive,
                timeLeft = timeLeft
        )
    }

    override val rules: List<GamemodeRuleEntry> =
            listOf(
                    GamemodeRuleEntry(
                            header = "&f&lTeam Objectives",
                            description =
                                    "&c&lAttackers &7have to destroy the &9&lDefender's Core &7to win\n&9&lDefenders &7have to protect their core till time runs out to win"
                    ),
                    GamemodeRuleEntry(
                            header = "&b&lMap Changes",
                            description =
                                    "&c&l&nANTI-GRIEF IS TURNED OFF&7, be careful where you blow stuff up, you could kill your own teammates\n&c&lAttackers &7get &eResistance III &7and &eStrength III &7inside their base\n&9&lDefenders &7get &eSpeed I &7inside their base (paused in combat) and &eWeakness III &7in the &c&lAttacker &7base\n&n&cRespawn time is 6s instead of 3s"
                    ),
                    GamemodeRuleEntry(
                            header = "&9&lThe Core",
                            description =
                                    "The ultimate defense target inside the defender base\nThe core &c&lMUST BE MINED BY HAND &7explosions cannot damage the core!"
                    ),
                    GamemodeRuleEntry(
                            header = "&c&lRespawn Penalties",
                            description =
                                    "&c&lAbandoning the Core: &7Committing suicide &e20+ blocks &7from base while the core is under attack increases respawn time to &e10s\n&c&lCore Friendly-Fire: &7Suicide bombing near the core adds &e+3s &7respawn time, plus &e+3s per teammate killed &7(up to &e15s&7, shared with caught teammates)"
                    ),
                    GamemodeRuleEntry(
                            header = "&6&lLast Stand",
                            description =
                                    "&c&lAttackers &7can trigger Last Stand &7by entering the core room in the final &e10 seconds&7, keeping the match alive until they win or are forced out"
                    ),
                    GamemodeRuleEntry(
                            header = "&c&lArsenal",
                            description =
                                    "Both teams will have access to &fStone Swords, Punch I Bow, 16 arrows, 4 golden apples, Knockback II Wooden Spears, and Fishing Rods&7\nGolden Apples and Arrows are replenished on respawn\nArmor points are made to match &f&lIron Armor&7 for increased durability"
                    ),
                    GamemodeRuleEntry(
                            header = "&6&lGlow Periods",
                            description =
                                    "Every &e2 minutes&7 everybody glows for 15 seconds, exposing their location through walls across the map"
                    ),
                    GamemodeRuleEntry(
                            header = "&e&lBlock Changes",
                            description =
                                    "&eSponges &7have double the absorption radius, can unwaterlog blocks, and remove bubble columns"
                    ),
                    GamemodeRuleEntry(
                            header = "&b&lItem Changes",
                            description = "Spear knockback is capped to &f&lKnockback II"
                    )
            )

    override fun canAccessItem(team: Team?, item: Material): Boolean = item != Material.WOODEN_SPEAR

    private fun getOrCreateScoreboardTeam(sb: Scoreboard, team: Team): BukkitTeam {
        val teamName = "Siege_${team.name}"
        return sb.getTeam(teamName)
                ?: sb.registerNewTeam(teamName).apply {
                    setAllowFriendlyFire(true)
                    setOption(
                            BukkitTeam.Option.COLLISION_RULE,
                            BukkitTeam.OptionStatus.FOR_OWN_TEAM
                    )
                    color(team.primaryColor.namedColor)
                }
    }

    private fun setupScoreboardTeams() {
        val gameTeams = listOf(Team.Red, Team.Blue)

        for (onlinePlayer in Bukkit.getOnlinePlayers()) {
            val sb = onlinePlayer.scoreboard
            for (team in gameTeams) {
                val sbTeam = getOrCreateScoreboardTeam(sb, team)
                PlayerManager.instance.findUsersInTeam(team).forEach { user ->
                    val entry = user.bukkitPlayer.name
                    if (!sbTeam.hasEntry(entry)) sbTeam.addEntry(entry)
                }
            }
        }
    }

    private fun cleanupScoreboardTeams() {
        val gameTeams = listOf(Team.Red, Team.Blue)
        for (onlinePlayer in Bukkit.getOnlinePlayers()) {
            val sb = onlinePlayer.scoreboard
            for (team in gameTeams) {
                sb.getTeam("Siege_${team.name}")?.unregister()
            }
        }
    }

    fun addPlayerToScoreboardTeam(player: Player, team: Team) {
        val targetTeamName = "Siege_${team.name}"

        for (onlinePlayer in Bukkit.getOnlinePlayers()) {
            val sb = onlinePlayer.scoreboard
            val targetTeam = getOrCreateScoreboardTeam(sb, team)

            val currentTeam = sb.getEntryTeam(player.name)
            if (currentTeam != null && currentTeam.name != targetTeamName) {
                currentTeam.removeEntry(player.name)
            }

            if (!targetTeam.hasEntry(player.name)) {
                targetTeam.addEntry(player.name)
            }
        }
    }

    fun applyPerk(user: TNTWarsPlayer, effect: PotionEffectType, strength: Int) {
        user.bukkitPlayer.addPotionEffect(
                org.bukkit.potion.PotionEffect(effect, 1 * 20, strength, false, false)
        )
    }

    fun attackerBasePerks() {
        val siegeData = activeMap?.modeData<SiegeMapData>() ?: return
        val redRegion = siegeData.siegeTeams[Team.Red]?.teamRegion ?: return

        val attackers = Team.Red.usersInTeam()
        val defenders = Team.Blue.usersInTeam()

        attackers.forEach { user ->
            if (redRegion.intersects(user.bukkitPlayer.location)) {
                applyPerk(user, PotionEffectType.RESISTANCE, 2)
                applyPerk(user, PotionEffectType.STRENGTH, 2)
            }
        }

        defenders.forEach { user ->
            val player = user.bukkitPlayer
            val isInside = redRegion.intersects(player.location)

            if (isInside) {
                applyPerk(user, PotionEffectType.WEAKNESS, 2)

                // Only fires on the tick they cross into the region
                if (defendersInAttackerBase.add(player.uniqueId)) {
                    player.sendMessage(
                        Textial.info.format("&c&lWARNING! &7You have entered Attacker territory and are weakened!")
                    )
                    Soundial.play(player, Soundial.Bass)
                }
            } else {
                defendersInAttackerBase.remove(player.uniqueId)
            }
        }

        // Clean up disconnected or team-switched players
        val activeDefenderIds = defenders.mapTo(HashSet()) { it.bukkitPlayer.uniqueId }
        defendersInAttackerBase.retainAll(activeDefenderIds)
    }

    fun defenderBasePerks() {
        val siegeData = activeMap?.modeData<SiegeMapData>() ?: return
        val blueRegion = siegeData.siegeTeams[Team.Blue]?.teamRegion ?: return

        val defenders = Team.Blue.usersInTeam()

        defenders.forEach { user ->
            val bukkitPlayer = user.bukkitPlayer
            if (blueRegion.intersects(bukkitPlayer.location)) {
                if (isSpeedSuppressed(bukkitPlayer.uniqueId)) {
                    bukkitPlayer.removePotionEffect(PotionEffectType.SPEED)
                } else {
                    applyPerk(user, PotionEffectType.SPEED, 0)
                }
            }
        }
    }

    override fun onStart(map: TNTWarsMap, world: World) {
        if (instance != null && instance != this) {
            instance?.onEnd()
        }

        instance = this
        this.activeMap = map
        this.matchWorld = world
        isGracePeriodActive = true
        nextGlowStartTime = -1
        lastPreGlowWarningSec = -1
        lastEndGlowWarningSec = -1
        combatSpeedSuppressUntil.clear()
        respawnPenalty.reset()
        lastStand.reset()

        val playerCount = Team.Red.usersInTeam().size + Team.Blue.usersInTeam().size
        activeSettings = resolveSiegeSettings(playerCount)

        coreController.register(TNTWars.instance)
        coreController.setupBlueCore(world, map, activeSettings)
        setupScoreboardTeams()

        Bukkit.getPluginManager().registerEvents(this, TNTWars.instance)
    }

    override fun onGracePeriodEnd() {
        super.onGracePeriodEnd()
        isGracePeriodActive = false
        coreController.setupBossBar(activeSettings)
    }

    private fun computeNextSiegeGlowTime(currentGlowTime: Int): Int {
        val next = currentGlowTime - glowingInterval
        return if (next >= 0) next else -1
    }

    override fun onTick() {
        attackerBasePerks()
        defenderBasePerks()
        val timeLeft = GameManager.instance.getTimeLeft()
        val activePlayers =
                PlayerManager.instance.findUsersInTeam(Team.Blue) +
                        PlayerManager.instance.findUsersInTeam(Team.Red)

        coreController.ensureCoreBlockIntact()

        val activeUuids = activePlayers.map { it.bukkitPlayer.uniqueId }.toSet()
        lastStand.updateZoneIndicator(blueCore, isGracePeriodActive, timeLeft, activeUuids)

        activePlayers.forEach { user ->
            addPlayerToScoreboardTeam(user.bukkitPlayer, user.team)
            coreController.addPlayerToBossBar(user.bukkitPlayer)
        }

        if (canGlow && timeLeft >= 0) {
            if (isFirstTick || (nextGlowStartTime >= 0 && timeLeft <= nextGlowStartTime)) {
                val triggerTime = if (isFirstTick) timeLeft else nextGlowStartTime
                isFirstTick = false
                lastPreGlowWarningSec = -1
                lastEndGlowWarningSec = -1

                val activeDuration = minOf(glowingDuration, triggerTime)
                if (activeDuration > 0) {
                    activePlayers.forEach { user -> applyGlowEffect(user, activeDuration) }
                    isGlowing = true
                    glowingUntil = triggerTime - activeDuration
                } else {
                    isGlowing = false
                    glowingUntil = 0
                }

                nextGlowStartTime = computeNextSiegeGlowTime(triggerTime)

                Bukkit.broadcast(
                        Textial.info.format(
                                "&bEverybody is glowing for $activeDuration seconds!"
                        )
                )
                Soundial.playAll(Soundial.PlayersGlowing)
            }

            // 5-second countdown before glow starts
            if (!isGlowing && nextGlowStartTime >= 0) {
                val secondsUntilGlow = timeLeft - nextGlowStartTime
                if (secondsUntilGlow in 1..5 && secondsUntilGlow != lastPreGlowWarningSec) {
                    lastPreGlowWarningSec = secondsUntilGlow
                    Bukkit.broadcast(
                            Textial.info.format(
                                    "&bGlow &7starts in &e&l${secondsUntilGlow}s&7!"
                            )
                    )
                    Soundial.playAll(Soundial.Countdown)
                }
            }

            // 5-second warning before glow ends
            if (isGlowing) {
                val secondsRemaining = timeLeft - glowingUntil
                if (secondsRemaining in 1..5 && secondsRemaining != lastEndGlowWarningSec) {
                    lastEndGlowWarningSec = secondsRemaining
                    Bukkit.broadcast(
                            Textial.info.format(
                                    "&bGlow &7ends in &e&l${secondsRemaining}s&7!"
                            )
                    )
                    Soundial.playAll(Soundial.Countdown)
                }

                if (timeLeft <= glowingUntil) {
                    isGlowing = false
                    lastEndGlowWarningSec = -1
                }
            }
        }
    }

    override fun getMatchTime(): Int {
        return activeSettings.matchSeconds
    }

    override fun getRespawnTime(): Int {
        return 6
    }

    override fun onEnd() {
        isGracePeriodActive = true
        nextGlowStartTime = -1
        lastPreGlowWarningSec = -1
        lastEndGlowWarningSec = -1
        combatSpeedSuppressUntil.clear()
        respawnPenalty.reset()
        lastStand.reset()
        defendersInAttackerBase.clear()

        PlayerManager.instance.findUsersInTeam(Team.Blue).forEach { it.respawnTime = null }
        PlayerManager.instance.findUsersInTeam(Team.Red).forEach { it.respawnTime = null }

        coreController.cleanup()

        cleanupScoreboardTeams()
        HandlerList.unregisterAll(this)
        matchWorld = null
        activeMap = null

        if (instance == this) {
            instance = null
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onPlayerPvpDamage(event: EntityDamageByEntityEvent) {
        if (!isActive || matchWorld == null || event.entity.world != matchWorld) return

        val victim = event.entity as? Player ?: return
        val attacker =
                when (val damager = event.damager) {
                    is Player -> damager
                    is Projectile -> damager.shooter as? Player
                    else -> null
                }
                        ?: return

        if (victim.uniqueId == attacker.uniqueId) return

        val victimTntPlayer = PlayerManager.instance.get(victim)
        val attackerTntPlayer = PlayerManager.instance.get(attacker)

        if (victimTntPlayer?.team == Team.Blue) {
            markCombatSuppressed(victim)
        }
        if (attackerTntPlayer?.team == Team.Blue) {
            markCombatSuppressed(attacker)
        }
    }

    @EventHandler(priority = EventPriority.HIGH) override fun onTntSpawn(event: EntitySpawnEvent) {}

    @EventHandler override fun onInventoryClick(event: InventoryClickEvent) {}
}