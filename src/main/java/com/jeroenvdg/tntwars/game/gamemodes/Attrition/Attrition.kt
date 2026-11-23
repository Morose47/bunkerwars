package com.jeroenvdg.tntwars.game.gamemodes.Attrition

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.game.gamemodes.DefenseGameMode
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import org.bukkit.Bukkit
import org.bukkit.World
import org.bukkit.event.EventHandler
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.GamemodeRuleEntry
import com.jeroenvdg.tntwars.player.PlayerManager
import org.bukkit.GameMode

class Attrition : DefenseGameMode() {
    companion object {
        var instance: Attrition? = null
            private set
    }

    override val id = "Attrition"
    override val displayName = "§9§lAttrition"

    override val isActive: Boolean
        get() = instance == this

    var canBuild = true

    override val rules: List<GamemodeRuleEntry> = listOf(
        GamemodeRuleEntry(
            header = "&f&lTeam Objectives",
            description = "&c&lAttackers &7have to eliminate all the &9&lDefenders &7to win\n&9&lDefenders &7have to survive 30 minutes to win\n&cDEFENDERS HAVE 5 MINUTES TO BUILD THEIR BUNKERS\n&4AFTER THE PREPARATION PERIOD IS OVER, DEFENDERS CAN NO LONGER BUILD."
        ),
        GamemodeRuleEntry(
            header = "&6&lGlow Periods",
            description = "&9&lDefenders &7glow all the time after the preparation period"
        ),
        GamemodeRuleEntry(
            header = "&e&lBlock Changes",
            description = "&eSponges &7have double the absorption radius, can unwaterlog blocks, and remove bubble columns"
        ),
        GamemodeRuleEntry(
            header = "&b&lItem Changes",
            description = "&9&lDefenders &7have access to TNT dispensers so they can shoot down incoming flying machines\nDespite having them, &c&lthey cannot shoot across the wall\n&9&lDefenders &cdo not have access to TNT, TNT Minecarts, TNT Minecart Dispensers &7to make missiles"
        )
    )

    override fun getMatchTime(): Int {
        return 600
    }

    override fun onStart(map: TNTWarsMap, world: World) {
        println("Attrition initiated! on ${map.worldName}")
        if (instance != null && instance != this) {
            instance?.onEnd()
        }

        instance = this
        super.onStart(map, world)
    }

    override fun onGracePeriodEnd() {
        PlayerManager.instance.findUsersInTeam(Team.Blue).forEach { user ->
            user.bukkitPlayer.gameMode = GameMode.ADVENTURE
            user.resetInventory()
        }

        canGlow = true
        canBuild = false

        Bukkit.broadcast(Textial.info.format("&c&lTHE PREPARATION PERIOD IS OVER, DEFENDERS CAN NO LONGER BUILD, MAY THE ODDS BE EVER IN YOUR FAVOR."))
    }

    override fun onTick() {
        if (!canBuild) {
            PlayerManager.instance.findUsersInTeam(Team.Blue).forEach { user ->
                if (user.bukkitPlayer.gameMode == GameMode.SURVIVAL) {
                    user.bukkitPlayer.gameMode = GameMode.ADVENTURE
                }
            }
        }

        if (canGlow) {
            PlayerManager.instance.findUsersInTeam(Team.Blue).forEach { user ->
                super.applyGlowEffect(user, 1)
            }
        }
    }

    override fun onEnd() {
        super.onEnd()

        // Only clear the global companion pointer if WE are the ones holding it
        if (instance == this) {
            instance = null
        }
    }
}
