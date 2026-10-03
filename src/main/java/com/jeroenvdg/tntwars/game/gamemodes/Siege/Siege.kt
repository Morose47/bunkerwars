package com.jeroenvdg.tntwars.game.gamemodes.Siege

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.makeItem
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.DefenseGameMode
import com.jeroenvdg.tntwars.listeners.GenericItemListener
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.jeroenvdg.tntwars.player.PlayerManager
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.event.entity.EntitySpawnEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.bukkit.scoreboard.Scoreboard
import org.bukkit.scoreboard.Team as BukkitTeam

class Siege : DefenseGameMode() {
    companion object {
        var instance: Siege? = null
            private set
    }

    override val id = "Siege"
    override val displayName = "§c§lSiege"

    override val isActive: Boolean
        get() = instance == this

    override val glowingDuration = 15

    private fun broadcastMatchRules() {
        val lines =
                listOf(
                        "&b&m===================================================",
                        "                  &c&l✦ SIEGE OBJECTIVES ✦",
                        "",
                        " &f&l 🏴 TEAM OBJECTIVES",
                        " &7 - &c&lAttackers &7have to eliminate all the &9&lDefenders &7to win",
                        " &7 - &9&lDefenders &7have to survive 30 minutes or eliminate the &c&lAttackers to win",
                        "",
                        " &b&l MAP CHANGES",
                        " &7 - &c&lANTI-GRIEF IS TURNED OFF&7, be careful where you blow stuff up",
                        "",
                        " &c&l ⚔️ WEAPONS",
                        " &7 - Both teams will have access to Iron Swords, &f&lPunch I, Flame I Bow&7, 16 arrows, 4 golden apples, and &f&lKnockback II Wooden Spears",
                        " &7 - Enemies don't drop weapons",
                        "",
                        " &6&l GLOW PERIODS",
                        " &7 - Every &e2 minutes&7 everybody glows for 15 seconds, exposing their location through walls across the map",
                        "",
                        " &e&l ✍️ BLOCK CHANGES",
                        " &7 - &eSponges &7have double the absorption radius, can unwaterlog blocks, and remove bubble columns",
                        "",
                        " &b&l ✍️ ITEM CHANGES",
                        " &7 - Spear knockback is capped to &f&lKnockback II",
                        " &7 - You regenerate golden apples and arrows when you respawn",
                        "&b&m==================================================="
                )

        lines.forEach { Bukkit.broadcast(Textial.bc.format(it)) }
    }

    override fun canAccessItem(team: Team?, item: Material): Boolean = item != Material.WOODEN_SPEAR

    fun giveWeapons(player: Player) {
        val sword =
                makeItem(Material.IRON_SWORD) {
                    withPersistentData(
                            GenericItemListener.droppableKey,
                            PersistentDataType.BOOLEAN,
                            false
                    )

                    meta.isUnbreakable = true
                }

        val bow =
                makeItem(Material.BOW) {
                    withPersistentData(
                            GenericItemListener.droppableKey,
                            PersistentDataType.BOOLEAN,
                            false
                    )

                    enchant(Enchantment.PUNCH, 1)

                    enchant(Enchantment.FLAME, 1)

                    meta.isUnbreakable = true
                }

        val spear =
                makeItem(Material.WOODEN_SPEAR) {
                    withPersistentData(
                            GenericItemListener.droppableKey,
                            PersistentDataType.BOOLEAN,
                            false
                    )

                    enchant(Enchantment.KNOCKBACK, 2)

                    meta.isUnbreakable = true
                }

        if (!player.inventory.contains(Material.IRON_SWORD)) player.inventory.addItem(sword)

        if (!player.inventory.contains(Material.BOW)) player.inventory.addItem(bow)

        if (!player.inventory.contains(Material.WOODEN_SPEAR)) player.inventory.addItem(spear)

        if (player.inventory.itemInOffHand.type == Material.GOLDEN_APPLE) {
            player.inventory.setItemInOffHand(ItemStack(Material.GOLDEN_APPLE, 4))
        } else {
            player.inventory.remove(Material.GOLDEN_APPLE)
            player.inventory.addItem(ItemStack(Material.GOLDEN_APPLE, 4))
        }

        if (player.inventory.itemInOffHand.type == Material.ARROW) {
            player.inventory.setItemInOffHand(ItemStack(Material.ARROW, 16))
        } else {
            player.inventory.remove(Material.ARROW)
            player.inventory.addItem(ItemStack(Material.ARROW, 16))
        }
    }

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

    override fun onStart(map: TNTWarsMap, world: World) {
        println("Siege initiated! on ${map.worldName}")
        if (instance != null && instance != this) {
            instance?.onEnd()
        }

        instance = this
        super.onStart(map, world)

        setupScoreboardTeams()
        broadcastMatchRules()

        canGlow = true
    }

    override fun onTick() {
        val timeLeft = GameManager.instance.getTimeLeft()
        val activePlayers =
                PlayerManager.instance.findUsersInTeam(Team.Blue) +
                        PlayerManager.instance.findUsersInTeam(Team.Red)

        activePlayers.forEach { user -> addPlayerToScoreboardTeam(user.bukkitPlayer, user.team) }

        if ((isFirstTick || (timeLeft >= 0 && timeLeft % glowingInterval == 0)) && canGlow) {
            isFirstTick = false

            activePlayers.forEach { user -> applyGlowEffect(user, glowingDuration) }

            isGlowing = true
            glowingUntil = timeLeft - glowingDuration

            Bukkit.broadcast(
                    Textial.info.format("&bEverybody is glowing for $glowingDuration seconds!")
            )
            Soundial.playAll(Soundial.Bit)
        }

        if (timeLeft <= glowingUntil) {
            isGlowing = false
        }
    }

    override fun onEnd() {
        cleanupScoreboardTeams()
        super.onEnd()

        if (instance == this) {
            instance = null
        }
    }

    @EventHandler(priority = EventPriority.HIGH) override fun onTntSpawn(event: EntitySpawnEvent) {}

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    override fun onEntityExplode(event: EntityExplodeEvent) {}

    @EventHandler override fun onInventoryClick(event: InventoryClickEvent) {}
}
