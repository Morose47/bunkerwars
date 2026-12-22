package com.jeroenvdg.tntwars

import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.DefenseGameMode
import com.jeroenvdg.tntwars.game.gamemodes.CoreDefense.CoreDefense
import com.jeroenvdg.tntwars.game.gamemodes.Siege.Siege
import com.jeroenvdg.tntwars.game.gamemodes.CTF.CTF
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.Bastion
import com.jeroenvdg.tntwars.player.PlayerManager
import me.clip.placeholderapi.expansion.PlaceholderExpansion
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin

class PlaceholderAPI(val plugin: Plugin) : PlaceholderExpansion() {

    private val placeholders = HashMap<String, (Player) -> String?>()

    init {
        val playerManager = PlayerManager.instance
        val gameManager = GameManager.instance
        val config = TNTWars.instance.config

        placeholders["level"] = { playerManager.get(it)?.getRank() ?: "&e[SANDBOX]" }

        placeholders["wins"] = { playerManager.get(it)?.stats?.wins?.toString() ?: "0" }
        placeholders["kills"] = { playerManager.get(it)?.stats?.kills?.toString() ?: "0" }
        placeholders["deaths"] = { playerManager.get(it)?.stats?.deaths?.toString() ?: "0" }
        placeholders["killstreak"] = { playerManager.get(it)?.stats?.killSteak?.toString() ?: "0" }
        placeholders["coins"] = { playerManager.get(it)?.stats?.coins?.toString() ?: "0" }
        placeholders["exp"] = { playerManager.get(it)?.stats?.score?.toString() ?: "0" }
        placeholders["map"] = { gameManager.activeMap.name }
        placeholders["lives_red"] = { gameManager.getTeamLives(Team.Red).toString() }
        placeholders["lives_blue"] = { gameManager.getTeamLives(Team.Blue).toString() }
        placeholders["lives_green"] = { gameManager.getTeamLives(Team.Green).toString() }
        placeholders["lives_yellow"] = { gameManager.getTeamLives(Team.Yellow).toString() }
        placeholders["time"] = { formatTime(gameManager.getTimeLeft()) }
        placeholders["is_tournament"] = { config.gameConfig.tournamentMode.enabled.toString() }

        placeholders["team_color"] = {
            when (playerManager.get(it)?.team) {
                Team.Blue -> "&9"
                Team.Red -> "&c"
                Team.Green -> "&a"
                Team.Yellow -> "&e"
                Team.Spectator -> "&7"
                Team.Queue -> "&f"
                else -> "&e"
            }
        }

        placeholders["current_role"] = {
            if (gameManager.activeGamemode is DefenseGameMode) {
                when (playerManager.get(it)?.team) {
                    Team.Blue -> "&9&lDefender &r"
                    Team.Red -> "&c&lAttacker &r"
                    Team.Spectator -> "&7&lSpectator &r"
                    Team.Queue -> "&f&lQueued &r"
                    else -> ""
                }
            } else {
                when (playerManager.get(it)?.team) {
                    Team.Spectator -> "&7&lSpectator &r"
                    Team.Queue -> "&f&lQueued &r"
                    else -> ""
                }
            }
        }

        placeholders["gamemode"] = { gameManager.activeMap.getMapData().gamemodeName }
        placeholders["blue_core_status"] = { CoreDefense.instance?.coreManager?.blueCore?.getStatus() ?: "&4&lDESTROYED" }
        placeholders["red_core_status"] = { CoreDefense.instance?.coreManager?.redCore?.getStatus() ?: "&4&lDESTROYED" }
        placeholders["siege_core_status"] = { Siege.instance?.blueCore?.getStatus() ?: "&4&lDESTROYED"}
        placeholders["ctf_blue_flags"] = { CTF.instance?.getCapturedFlagsString(Team.Blue) ?: "0/0"}
        placeholders["ctf_red_flags"] = { CTF.instance?.getCapturedFlagsString(Team.Red) ?: "0/0"}
        placeholders["bas_current_round"] = { Bastion.instance?.roundManager?.currentRound.toString()}
        placeholders["bas_max_rounds"] = { Bastion.instance?.difficulty?.maxWaves.toString()}
        placeholders["bas_difficulty"] = { Bastion.instance?.getCurrentDifficulty() ?: "&cTBD" }
        placeholders["bas_team_gold"] = { Bastion.instance?.getTeamGold() ?: "0"}
        placeholders["bas_current_lives"] = { Bastion.instance?.lives.toString()}
        placeholders["bas_time"] = { formatTime(Bastion.instance?.elapsedSeconds ?: 0)}
    }

    private fun formatTime(seconds: Int): String {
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

    override fun getIdentifier(): String {
        return "tntwars"
    }

    override fun getAuthor(): String {
        return "Jeroeno_Boy"
    }

    override fun getVersion(): String {
        return plugin.pluginMeta.version
    }

    override fun onPlaceholderRequest(player: Player?, params: String): String? {
        if (player == null) return null
        val fn = placeholders[params.lowercase()]
        return if (fn == null) null else fn(player)
    }
}