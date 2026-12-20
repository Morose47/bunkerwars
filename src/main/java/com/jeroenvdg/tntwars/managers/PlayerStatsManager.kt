package com.jeroenvdg.tntwars.managers

import com.jeroenvdg.minigame_utilities.Debug
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.launchCoroutine
import com.jeroenvdg.tntwars.EventBus
import com.jeroenvdg.tntwars.RewardConfig
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.CTF.CTF
import com.jeroenvdg.tntwars.game.gamemodes.CoreDefense.CoreDefense
import com.jeroenvdg.tntwars.game.gamemodes.DefenseGameMode
import com.jeroenvdg.tntwars.game.gamemodes.Siege.Siege
import com.jeroenvdg.tntwars.game.gamemodes.TestRound.TestRound
import com.jeroenvdg.tntwars.game.gamemodes.PVPGameMode
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.Bastion
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.HoldoutDifficulty
import com.jeroenvdg.tntwars.misc.DeathReason
import com.jeroenvdg.tntwars.misc.PlayerDeathContext
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import com.jeroenvdg.tntwars.player.gameContexts.CoreDamageContext
import com.jeroenvdg.tntwars.player.gameContexts.FlagCapturedContext
import com.jeroenvdg.tntwars.services.playerStats.IPlayerStatsService
import com.jeroenvdg.tntwars.services.playerStats.RoundData
import com.jeroenvdg.tntwars.services.userIdentifier.UserIdentifier
import kotlinx.coroutines.Job
import net.kyori.adventure.text.Component
import org.bukkit.Bukkit

class PlayerStatsManager {

    companion object {
        val instance
            get() = TNTWars.instance.playerStatsManager
        val winRewards
            get() = TNTWars.instance.config.rewardConfig.winRewards
        val killRewards
            get() = TNTWars.instance.config.rewardConfig.killRewards
        val config
            get() = TNTWars.instance.config
    }

    private val summaryMap = HashMap<UserIdentifier, PlayerRoundSummary>()

    init {
        EventBus.onPlayerDeath += ::handlePlayerDeath
        EventBus.onPlayerJoined += ::handlePlayerJoined
        EventBus.onPlayerTeamChanged += ::handlePlayerTeamChanged
        EventBus.onPlayerDamageCore += ::handlePlayerDamageCore
        EventBus.onPlayerCaptureFlag += ::handlePlayerCaptureFlag
    }

    fun dispose() {
        EventBus.onPlayerDeath -= ::handlePlayerDeath
        EventBus.onPlayerJoined -= ::handlePlayerJoined
        EventBus.onPlayerTeamChanged -= ::handlePlayerTeamChanged
    }

    private fun circledNumberUnicode(n: Int): String {
        return if (n in 1..10) {
            (0x2775 + n).toChar().toString()
        } else {
            n.toString()
        }
    }

    fun getMvpColor(index: Int): String {
        return when (index) {
            0 -> "&6"
            1 -> "&7"
            2 -> "&3"
            else -> "&8"
        }
    }

    fun sendRoundSummaries(winningTeam: Team? = null) {
        val activeGamemode = GameManager.instance.activeGamemode
        val lineComponent = Textial.msg.format("&7&m        &r &pRound Summary &8&m        &r")

        for ((userIdentifier, summary) in summaryMap) {
            val component = Component.text().append(lineComponent).appendNewline()

            if (config.gameConfig.tournamentMode.enabled) {
                val mostValuablePlayers = getMostValuablePlayers(3, winningTeam)
                for ((index, mvp) in mostValuablePlayers.withIndex()) {
                    val mvpSummary = summaryMap[mvp.identifier]
                    val statText =
                            when (activeGamemode) {
                                is CoreDefense -> "${mvpSummary?.coreDamage ?: 0} core damage"
                                is Siege ->
                                        if (mvpSummary?.team == Team.Red)
                                                "${mvpSummary.coreDamage} core damage"
                                        else "${mvpSummary?.kills ?: 0} kills"
                                is CTF -> "${mvpSummary?.flagsCaptured ?: 0} flags"
                                else -> "${mvpSummary?.kills ?: 0} kills"
                            }
                    component
                            .append(
                                    Textial.msg.format(
                                            " ${getMvpColor(index)}${circledNumberUnicode(index + 1)} &${mvp.team.primaryColor.char}${mvp.bukkitPlayer.name} &7($statText)"
                                    )
                            )
                            .appendNewline()
                }
            } else {
                val mostValuablePlayer = getMostValuablePlayer(winningTeam)
                val showCoreDamage =
                        when (activeGamemode) {
                            is CoreDefense -> true
                            is Siege -> summary.team == Team.Red
                            else -> false
                        }

                component
                        .append(
                                Textial.msg.format(
                                        " &fMatch MVP: &p${mostValuablePlayer?.bukkitPlayer?.name ?: "None"}"
                                )
                        )
                        .appendNewline()
                        .append(Textial.msg.format(" "))
                        .appendNewline()
                        .append(Textial.msg.format(" &fKills: &p${summary.kills}"))
                        .appendNewline()

                if (showCoreDamage) {
                    component
                            .append(Textial.msg.format(" &fCore Damage: &p${summary.coreDamage}"))
                            .appendNewline()
                }

                if (activeGamemode is CTF) {
                    component
                            .append(
                                    Textial.msg.format(
                                            " &fFlags Captured: &p${summary.flagsCaptured}"
                                    )
                            )
                            .appendNewline()
                }

                component
                        .append(Textial.msg.format(" &fDeaths: &p${summary.deaths}"))
                        .appendNewline()
                        .append(Textial.msg.format(" &fCoins: &p${summary.coins}"))
                        .appendNewline()
                        .append(Textial.msg.format(" &fScore: &p${summary.score}"))
                        .appendNewline()
            }

            component.append(lineComponent)

            Bukkit.getPlayer(userIdentifier.uuid)?.sendMessage(component)
        }
    }

    fun getMostValuablePlayer(winningTeam: Team? = null): TNTWarsPlayer? {
        return rankAvailableMVPs(winningTeam).firstOrNull()
    }

    private fun getMostValuablePlayers(
            amount: Int,
            winningTeam: Team? = null
    ): List<TNTWarsPlayer> {
        return rankAvailableMVPs(winningTeam).take(amount)
    }

    private fun rankAvailableMVPs(winningTeam: Team? = null): List<TNTWarsPlayer> {
        val activeGamemode = GameManager.instance.activeGamemode

        // Pair each still-online player with their summary
        val candidates =
                summaryMap.mapNotNull { (identifier, summary) ->
                    val player = PlayerManager.instance.get(identifier) ?: return@mapNotNull null
                    player to summary
                }

        if (candidates.isEmpty()) return emptyList()

        val rankedCandidates =
                when (activeGamemode) {
                    is CoreDefense -> {
                        candidates.sortedWith(
                                compareByDescending<Pair<TNTWarsPlayer, PlayerRoundSummary>> {
                                    it.second.coreDamage
                                }
                                        .thenByDescending { it.second.kills }
                        )
                    }
                    is Siege -> {
                        // Attackers = Red, Defenders = Blue
                        val attackersWon =
                                winningTeam == Team.Red // Or check activeGamemode.coreHealth <= 0
                        if (attackersWon) {
                            val attackers =
                                    candidates.filter { it.first.team == Team.Red }.ifEmpty {
                                        candidates
                                    }
                            attackers.sortedWith(
                                    compareByDescending<Pair<TNTWarsPlayer, PlayerRoundSummary>> {
                                        it.second.coreDamage
                                    }
                                            .thenByDescending { it.second.kills }
                            )
                        } else {
                            val defenders =
                                    candidates.filter { it.first.team == Team.Blue }.ifEmpty {
                                        candidates
                                    }
                            defenders.sortedByDescending { it.second.kills }
                        }
                    }
                    is CTF -> {
                        candidates.sortedWith(
                                compareByDescending<Pair<TNTWarsPlayer, PlayerRoundSummary>> {
                                    it.second.flagsCaptured
                                }
                                        .thenByDescending { it.second.kills }
                        )
                    }
                    else -> {
                        candidates.sortedByDescending { it.second.kills }
                    }
                }

        return rankedCandidates.map { it.first }
    }

    fun getPlayers(): List<TNTWarsPlayer> {
        return summaryMap.entries.sortedByDescending { it.value.kills }.toList().mapNotNull {
                (uuid, _) ->
            PlayerManager.instance.get(uuid)
        }
    }

    fun saveAllUsers(): Job {
        return launchCoroutine {
            val users =
                    summaryMap.filter { PlayerManager.instance.get(it.key) != null }.map {
                        val user = PlayerManager.instance.get(it.key)!!
                        Pair(user, user.stats)
                    }
            val saveResult = IPlayerStatsService.current().saveBulk(users)
            if (saveResult.isFailure) {
                Debug.error(
                        Exception(
                                "Bulk save failed! THE ROOM IS ON FIRE",
                                saveResult.exceptionOrNull()
                        )
                )
            }
        }
    }

    fun saveOne(user: TNTWarsPlayer): Job {
        return launchCoroutine {
            val saveResult = IPlayerStatsService.current().save(user, user.stats)
            if (saveResult.isFailure) {
                Debug.error(
                        Exception("Save failed! THE ROOM IS ON FIRE", saveResult.exceptionOrNull())
                )
            }
        }
    }

    fun saveRoundSummary(roundData: RoundData): Job {
        return launchCoroutine {
            val saveResult =
                    IPlayerStatsService.current()
                            .saveRoundSummary(
                                    roundData,
                                    summaryMap.filter { it.value.team.isGameTeam }.toList()
                            )
            if (saveResult.isFailure) {
                Debug.error(
                        Exception("Save failed! THE ROOM IS ON FIRE", saveResult.exceptionOrNull())
                )
            }
        }
    }

    fun resetRoundStatistics() {
        summaryMap.clear()
        for (user in PlayerManager.instance.players) {
            summaryMap[user.identifier] = PlayerRoundSummary(user.team)
        }
    }

    fun addKill(user: TNTWarsPlayer) {
        user.stats.kills++
        user.stats.killSteak++
        summaryMap.getOrPut(user.identifier) { PlayerRoundSummary(user.team) }.kills++
        applyRewards(user, killRewards)
    }

    fun addDeath(user: TNTWarsPlayer) {
        if (GameManager.instance.activeGamemode is TestRound) {
            return
        }

        user.stats.deaths++
        user.stats.killSteak = 0
        summaryMap[user.identifier]!!.deaths++
    }

    fun addWin(user: TNTWarsPlayer) {
        if (GameManager.instance.activeGamemode is TestRound) {
            return
        }

        user.stats.wins++
        applyRewards(user, winRewards)
    }

    fun addTeamBalance(user: TNTWarsPlayer) {
        if (GameManager.instance.activeGamemode is TestRound) {
            return
        }

        user.stats.teamBalances++
    }

    fun removeCoins(user: TNTWarsPlayer, coins: Int) {
        if (GameManager.instance.activeGamemode is TestRound) {
            return
        }

        user.stats.coins -= coins
    }

    fun applyRewards(user: TNTWarsPlayer, reward: RewardConfig, refreshScoreboard: Boolean = true) {
        val activeMode = GameManager.instance.activeGamemode
        val booster = BoosterManager.instance.multiplier

        if (activeMode is DefenseGameMode) {
            if (user.team == Team.Blue) {
                addScore(user, (reward.score * booster * 2).toInt())
                addCoins(user, (reward.coins * booster * 2).toInt())
                return
            }
        }

        if (activeMode is Bastion) {
            val bastion = Bastion.instance
            val difficulty = bastion?.difficulty ?: HoldoutDifficulty.NORMAL
            val baseScore = 20.0
            val baseCoins = 60.0

            val (scoreMult, coinMult) = when (difficulty) {
                HoldoutDifficulty.EASY -> 1.0 to 1.0
                HoldoutDifficulty.NORMAL -> 1.5 to 1.4
                HoldoutDifficulty.HARD -> 2.2 to 1.9
                HoldoutDifficulty.EXTREME -> 3.2 to 2.6
            }

            val clearedRatio = bastion?.roundManager?.let { rm ->
                (rm.currentRound.toDouble() / difficulty.maxWaves.coerceAtLeast(1)).coerceIn(0.0, 1.0)
            } ?: 1.0
            val completionScale = if (bastion?.lives ?: 0 > 0) 1.0 else 0.35 * clearedRatio

            addScore(user, (baseScore * scoreMult * completionScale * booster).toInt())
            addCoins(user, (baseCoins * coinMult * completionScale * booster).toInt())
            return
        }

        addScore(user, (reward.score * booster).toInt())
        addCoins(user, (reward.coins * booster).toInt())
    }

    private fun addCoins(user: TNTWarsPlayer, coins: Int) {
        user.stats.coins += coins
        summaryMap.getOrPut(user.identifier) { PlayerRoundSummary(user.team) }.coins += coins
    }

    private fun addScore(user: TNTWarsPlayer, score: Int) {
        if (GameManager.instance.activeGamemode is TestRound) {
            return
        }

        user.stats.score += score
        summaryMap.getOrPut(user.identifier) { PlayerRoundSummary(user.team) }.score += score
        user.updateRank()
    }

    private fun addCoreDamage(user: TNTWarsPlayer, damage: Int) {
        user.stats.coreDamage += damage
        summaryMap.getOrPut(user.identifier) { PlayerRoundSummary(user.team) }.coreDamage += damage
    }

    private fun addFlagCaptured(user: TNTWarsPlayer) {
        user.stats.flagsCaptured += 1
        summaryMap.getOrPut(user.identifier) { PlayerRoundSummary(user.team) }.flagsCaptured += 1
    }

    private fun addRoundStats(user: TNTWarsPlayer) {
        if (GameManager.instance.activeGamemode is TestRound) {
            return
        }

        if (summaryMap[user.identifier] != null) return
        summaryMap[user.identifier] = PlayerRoundSummary(user.team)
    }

    private fun removeRoundStats(user: TNTWarsPlayer) {
        summaryMap.remove(user.identifier)
    }

    private fun handlePlayerDeath(deathContext: PlayerDeathContext) {
        if (deathContext.hasDamager) {
            if (deathContext.damager.team != deathContext.user.team) {
                addKill(deathContext.damager)

                if (deathContext.reason == DeathReason.Melee &&
                                (GameManager.instance.activeGamemode is PVPGameMode)
                ) {
                    (GameManager.instance.activeGamemode as? PVPGameMode)?.meleeReward(
                            deathContext.damager.bukkitPlayer
                    )
                }
            }
        }

        addDeath(deathContext.user)
    }

    private fun handlePlayerJoined(user: TNTWarsPlayer) {
        addRoundStats(user)
    }

    private fun handlePlayerTeamChanged(user: TNTWarsPlayer, oldTeam: Team) {
        // Always update summary.team when moving to a game team (Red/Blue), even from Spectator
        if (user.team.isGameTeam) {
            summaryMap.getOrPut(user.identifier) { PlayerRoundSummary(user.team) }.team = user.team
        }

        // Only apply team balance if switching between two actual game teams mid-match
        if (!user.team.isGameTeam || !oldTeam.isGameTeam) return
        if (GameManager.instance.activeGamemode is TestRound) return

        addTeamBalance(user)
    }

    private fun handlePlayerDamageCore(coreDamageContext: CoreDamageContext) {
        addCoreDamage(coreDamageContext.attacker, coreDamageContext.damage)
    }

    private fun handlePlayerCaptureFlag(flagCaptureContext: FlagCapturedContext) {
        addFlagCaptured(flagCaptureContext.capturer)
    }
}

class PlayerRoundSummary(var team: Team) {
    var kills = 0
    var deaths = 0
    var coins = 0
    var score = 0
    var coreDamage = 0
    var flagsCaptured = 0
}
