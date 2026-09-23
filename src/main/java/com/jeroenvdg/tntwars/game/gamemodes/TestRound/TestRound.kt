import com.jeroenvdg.tntwars.game.Gamemode
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.game.Team

class TestRound : Gamemode {
    companion object {
        var instance: TestRound? = null
            private set
    }

    override val id = "Test Round"
    override val displayName = "§a§lTest Round"

    override val isActive: Boolean
        get() = instance == this

    var activeMap: TNTWarsMap? = null
    var matchWorld: World? = null
    
    private fun broadcastMatchRules() {
        val lines =
                arrayOf(
                        "&b&m===================================================",
                        "                  &c&l✦ TEST ROUND RULES ✦",
                        "",
                        " &f&l 🏴 TEAMS",
                        " &7 - Everybody will be on &c&lRed Team &7and share an island to build cannons on, team griefing is still not allowed"
                        "",
                        " &6&l STATS",
                        " &7 - Your stats during this round will not be tracked",
                        "",
                        " &e&l ✍️ SHOP CHANGES",
                        " &7 - All platforms are free",
                        "",
                        " &b&l ✍️ MAP CHANGES",
                        " &7 - Every 10 minutes the blue side of the map will regenerate",
                        "&b&m==================================================="
                )

        for (line in lines) {
            Bukkit.broadcast(Textial.bc.format(line))
        }
    }

    override fun onStart(map: TNTWarsMap, world: World) {
        this.activeMap = map
        this.matchWorld = world

        PlayerManager.instance.findUsersInTeam(Team.Blue).forEach { user ->
            user.team = Team.Red
        }
    }

    override fun onTick() {
        val timeLeft = GameManager.instance.getTimeLeft()

        if (timeLeft % 600) {
            Textial.info("&aTargets are regenerating")

        }
    }
}