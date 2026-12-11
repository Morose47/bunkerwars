package com.jeroenvdg.tntwars.game.gamemodes.CTF

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Gamemode
import com.jeroenvdg.tntwars.game.GamemodeRuleEntry
import com.jeroenvdg.tntwars.game.MatchEndReason
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.PVPGameMode
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.entity.Player

class CTF : Gamemode, PVPGameMode {
    companion object {
        var instance: CTF? = null
            private set
    }

    override val id = "Capture the Flag"
    override val displayName = "§c§lCTF"

    override val isActive: Boolean
        get() = instance == this

    var activeMap: TNTWarsMap? = null
    var matchWorld: World? = null

    private val visuals = FlagDisplayManager()
    val flagHandler = FlagHandler(this, visuals)

    override val rules: List<GamemodeRuleEntry> = listOf(
        GamemodeRuleEntry(
            header = "&f&lTeam Objectives",
            description = "The team with 4 flags controlled wins"
        ),
        GamemodeRuleEntry(
            header = "&b&lMap Changes",
            description = "&c&l&nANTI-GRIEF IS TURNED OFF&7, be careful where you blow stuff up, you could kill your own teammates"
        ),
        GamemodeRuleEntry(
            header = "&e&lThe Flags",
            description = "Two flags are at the back of each team island\nStop the enemy from getting a flag and returning to their flag post\nKilling the enemy with your flag returns it to your base\nThe enemy who has your flag will be glowing your &e&lTEAM &7color\nYou can recover captured team flags, however you have to bring it back to your team."
        ),
        GamemodeRuleEntry(
            header = "&fFlag Passing",
            description = "A flag carrier can pass the flag they are carrying to another teammate who isn't carrying a flag by right clicking them\nA flag carrier in bigger games (4+ players) gets slowness I"
        ),
        GamemodeRuleEntry(
            header = "&c&lArsenal",
            description = "Both teams will have access to &fStone Swords, Punch I Bow, 16 arrows, 4 golden apples, Knockback II Wooden Spears, and Fishing Rods&7\nGolden Apples and Arrows are replenished on respawn\nArmor points are made to match &f&lIron Armor&7 for increased durability"
        ),
        GamemodeRuleEntry(
            header = "&b&lItem Changes",
            description = "Spear knockback is capped to &f&lKnockback II"
        )
    )

    override fun canAccessItem(team: Team?, item: Material): Boolean = item != Material.WOODEN_SPEAR

    fun getCapturedFlagsString(team: Team): String = flagHandler.getCapturedFlagsString(team)

    fun flagCarrierDied(player: Player) {
        flagHandler.flagCarrierDied(player, matchWorld)
    }

    override fun onStart(map: TNTWarsMap, world: World) {
        if (instance != null && instance != this) {
            instance?.onEnd()
        }

        instance = this
        this.activeMap = map
        this.matchWorld = world

        flagHandler.setupFlags(world, map)
        flagHandler.register()
    }

    override fun onTimeOut() {
        val redCaptures = flagHandler.getControlledFlagCount(Team.Red) ?: 0
        val blueCaptures = flagHandler.getControlledFlagCount(Team.Blue) ?: 0

        when {
            redCaptures > blueCaptures -> {
                Bukkit.broadcast(
                    Textial.bc.format("&c&lRED TEAM &7won on time limit with &c&l$redCaptures &7flags in their control!")
                )
                GameManager.instance.endMatch(MatchEndReason.RedTeamWon)
            }
            blueCaptures > redCaptures -> {
                Bukkit.broadcast(
                    Textial.bc.format("&9&lBLUE TEAM &7won on time limit with &9&l$blueCaptures &7flags in their control!")
                )
                GameManager.instance.endMatch(MatchEndReason.BlueTeamWon)
            }
            else -> {
                GameManager.instance.endMatch(MatchEndReason.TimeLimitReached)
            }
        }
    }

    override fun getMatchTime(): Int {
        val playerCount = Team.Blue.usersInTeam().size + Team.Red.usersInTeam().size

        return when {
            playerCount <= 6 -> 15 * 60
            playerCount <= 10 -> 20 * 60
            else -> 30 * 60
        }
    }

    override fun onTick() {
        flagHandler.checkIfCaptured(activeMap, matchWorld)
        flagHandler.refreshCarrierGlow()
    }

    override fun onEnd() {
        visuals.clearAll()
        flagHandler.resetState()
        flagHandler.unregister()
        matchWorld = null
        activeMap = null

        if (instance == this) {
            instance = null
        }
    }
}