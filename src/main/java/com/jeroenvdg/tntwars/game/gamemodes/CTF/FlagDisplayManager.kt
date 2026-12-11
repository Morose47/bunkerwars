package com.jeroenvdg.tntwars.game.gamemodes.CTF

import com.jeroenvdg.tntwars.game.Team
import com.sk89q.worldedit.math.BlockVector3
import java.util.UUID
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.ChatColor
import org.bukkit.Color
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.boss.BarColor
import org.bukkit.boss.BarStyle
import org.bukkit.boss.BossBar
import org.bukkit.entity.BlockDisplay
import org.bukkit.entity.Entity
import org.bukkit.entity.EntityType
import org.bukkit.entity.Player
import org.bukkit.scoreboard.Scoreboard
import org.bukkit.scoreboard.Team as BukkitTeam

class FlagDisplayManager {

    val flagDisplays = HashMap<BlockVector3, BlockDisplay>()
    val flagBossBars = HashMap<UUID, BossBar>()

    private fun getFlagBarColor(flagTeam: Team): BarColor = when (flagTeam) {
        Team.Red -> BarColor.RED
        Team.Blue -> BarColor.BLUE
        else -> BarColor.WHITE
    }

    fun setFlagCarrierBossBar(carrier: Player, flagTeam: Team) {
        removeFlagCarrierBossBar(carrier.uniqueId)

        val title = ChatColor.translateAlternateColorCodes(
            '&',
            "&${flagTeam.primaryColor.char}&l${flagTeam.name} Flag Carrier: &f${carrier.name}"
        )

        val bossBar = Bukkit.createBossBar(title, getFlagBarColor(flagTeam), BarStyle.SOLID).apply {
            progress = 1.0
            isVisible = true
        }

        val viewers = Team.Blue.usersInTeam() + Team.Red.usersInTeam()
        viewers.forEach { bossBar.addPlayer(it.bukkitPlayer) }

        flagBossBars[carrier.uniqueId] = bossBar
    }

    fun removeFlagCarrierBossBar(carrierUuid: UUID) {
        flagBossBars.remove(carrierUuid)?.let { bar ->
            bar.isVisible = false
            bar.removeAll()
        }
    }

    fun clearFlagBossBars() {
        flagBossBars.values.forEach { bar ->
            bar.isVisible = false
            bar.removeAll()
        }
        flagBossBars.clear()
    }

    private fun getOrCreateScoreboardTeam(sb: Scoreboard, team: Team): BukkitTeam {
        val teamName = "CTF_${team.name}"
        val teamColor =
            if (team == Team.Blue) NamedTextColor.BLUE
            else NamedTextColor.RED
        return sb.getTeam(teamName)
            ?: sb.registerNewTeam(teamName).apply {
                setAllowFriendlyFire(true)
                setOption(
                    BukkitTeam.Option.COLLISION_RULE,
                    BukkitTeam.OptionStatus.FOR_OWN_TEAM
                )
                color(teamColor)
            }
    }

    fun assignPlayerToFlagTeam(player: Player, flagTeam: Team) {
        for (onlinePlayer in Bukkit.getOnlinePlayers()) {
            val sb = onlinePlayer.scoreboard
            val targetTeam = getOrCreateScoreboardTeam(sb, flagTeam)

            for (team in listOf(Team.Red, Team.Blue)) {
                sb.getTeam("CTF_${team.name}")?.removeEntry(player.name)
            }

            if (!targetTeam.hasEntry(player.name)) {
                targetTeam.addEntry(player.name)
            }
        }
    }

    fun assignEntityToFlagTeam(entity: Entity, flagTeam: Team) {
        for (onlinePlayer in Bukkit.getOnlinePlayers()) {
            val sb = onlinePlayer.scoreboard
            val targetTeam = getOrCreateScoreboardTeam(sb, flagTeam)
            if (!targetTeam.hasEntry(entity.uniqueId.toString())) {
                targetTeam.addEntry(entity.uniqueId.toString())
            }
        }
    }

    fun removePlayerFromScoreboardTeams(player: Player) {
        for (onlinePlayer in Bukkit.getOnlinePlayers()) {
            val sb = onlinePlayer.scoreboard
            for (team in listOf(Team.Red, Team.Blue)) {
                sb.getTeam("CTF_${team.name}")?.removeEntry(player.name)
            }
        }
    }

    fun cleanupScoreboardTeams() {
        val gameTeams = listOf(Team.Red, Team.Blue)
        for (onlinePlayer in Bukkit.getOnlinePlayers()) {
            val sb = onlinePlayer.scoreboard
            for (team in gameTeams) {
                sb.getTeam("CTF_${team.name}")?.unregister()
            }
        }
    }

    fun spawnFlagDisplay(loc: Location, material: Material, team: Team, vec: BlockVector3) {
        val world = loc.world ?: return
        val blockDisplay = world.spawnEntity(loc, EntityType.BLOCK_DISPLAY) as BlockDisplay
        blockDisplay.block = Bukkit.createBlockData(material)
        blockDisplay.isGlowing = true
        blockDisplay.glowColorOverride = if (team == Team.Blue) Color.BLUE else Color.RED
        blockDisplay.viewRange = 32.0f

        blockDisplay.transformation = blockDisplay.transformation.apply {
            scale.set(1.02f, 1.02f, 1.02f)
            translation.set(-0.01f, -0.01f, -0.01f)
        }

        assignEntityToFlagTeam(blockDisplay, team)
        flagDisplays[vec] = blockDisplay
    }

    fun removeFlagDisplay(vec: BlockVector3) {
        flagDisplays.remove(vec)?.let { display ->
            if (display.isValid) display.remove()
        }
    }

    fun clearFlagDisplays() {
        for (display in flagDisplays.values) {
            if (display.isValid) {
                display.remove()
            }
        }
        flagDisplays.clear()
    }

    fun clearAll() {
        cleanupScoreboardTeams()
        clearFlagDisplays()
        clearFlagBossBars()
    }
}