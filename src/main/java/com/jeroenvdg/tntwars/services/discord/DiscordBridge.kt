package com.jeroenvdg.tntwars.services.discord

import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.services.IService
import com.jeroenvdg.tntwars.services.ServiceSingleton
import github.scarsz.discordsrv.DiscordSRV
import github.scarsz.discordsrv.api.Subscribe
import github.scarsz.discordsrv.api.events.DiscordGuildMessageReceivedEvent
import github.scarsz.discordsrv.api.events.DiscordReadyEvent
import github.scarsz.discordsrv.api.events.GameChatMessagePreProcessEvent
import github.scarsz.discordsrv.dependencies.jda.api.EmbedBuilder
import github.scarsz.discordsrv.dependencies.jda.api.entities.TextChannel
import java.awt.Color
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import org.bukkit.Bukkit
import org.bukkit.entity.Player

data class DiscordChangelog(val timestamp: Instant, val rawContent: String) {
    fun formattedDate(): String =
            DateTimeFormatter.ofPattern("MMM d, yyyy")
                    .withZone(ZoneId.systemDefault())
                    .format(timestamp)
}

interface IDiscordBridge : IService {
    companion object : ServiceSingleton<IDiscordBridge>(IDiscordBridge::class.java)

    val isReady: Boolean
    val recentChangelogs: List<DiscordChangelog>

    fun refreshChangelogCache(onComplete: ((Boolean) -> Unit)? = null)

    fun announceMatchStart(
            mapName: String,
            mapCreator: String,
            gamemodeName: String,
            isTestRound: Boolean,
            teams: Map<String, List<String>>,
            testers: List<String>
    )

    fun announceMatchEnd(
            winningTeamName: String?,
            gamemodeName: String,
            mapName: String,
            mvpName: String?,
            isTestRound: Boolean = false
    )

    fun announcePlayerKill(
            victim: Player,
            deathMessage: String
    )
}

class DiscordBridge : IDiscordBridge {

    private val plugin
        get() = TNTWars.instance

    @Volatile
    override var isReady: Boolean = false
        private set

    @Volatile
    override var recentChangelogs: List<DiscordChangelog> = emptyList()
        private set

    override fun init() {
        if (!Bukkit.getPluginManager().isPluginEnabled("DiscordSRV")) {
            plugin.logger.warning("DiscordSRV not found; DiscordBridge disabled.")
            return
        }
        DiscordSRV.api.subscribe(this)
        if (DiscordSRV.isReady) {
            isReady = true
            refreshChangelogCache()
        }
    }

    override fun dispose() {
        if (Bukkit.getPluginManager().isPluginEnabled("DiscordSRV")) {
            DiscordSRV.api.unsubscribe(this)
        }
        isReady = false
        recentChangelogs = emptyList()
    }

    @Subscribe
    fun onDiscordReady(event: DiscordReadyEvent) {
        isReady = true
        refreshChangelogCache()
    }

    @Subscribe
    fun onDiscordMessage(event: DiscordGuildMessageReceivedEvent) {
        val changelogChannel = getChannel("changelogs") ?: return
        if (event.channel.id != changelogChannel.id) return
        refreshChangelogCache()
    }

    private fun getChannel(key: String): TextChannel? {
        if (!isReady) {
            plugin.logger.warning("DiscordBridge not ready when looking up '$key'.")
            return null
        }
        val channel = DiscordSRV.getPlugin().getDestinationTextChannelForGameChannelName(key)
        if (channel == null) {
            plugin.logger.warning("DiscordSRV returned null for channel '$key'.")
        }
        return channel
    }

    override fun refreshChangelogCache(onComplete: ((Boolean) -> Unit)?) {
        val channel = getChannel("changelogs")
        if (channel == null) {
            onComplete?.invoke(false)
            return
        }

        channel.history
                .retrievePast(3)
                .queue(
                        { messages ->
                            plugin.logger.info(
                                    "retrievePast returned ${messages.size} raw messages from #${channel.name} (${channel.id})."
                            )
                            recentChangelogs =
                                    messages.filter { it.contentRaw.isNotBlank() }.take(3).map {
                                        DiscordChangelog(it.timeCreated.toInstant(), it.contentRaw)
                                    }

                            onComplete?.invoke(recentChangelogs.isNotEmpty())
                        },
                        { error ->
                            plugin.logger.warning(
                                    "Failed to fetch Discord changelogs: ${error.javaClass.simpleName}: ${error.message}"
                            )
                            onComplete?.invoke(false)
                        }
                )
    }

    override fun announceMatchStart(
            mapName: String,
            mapCreator: String,
            gamemodeName: String,
            isTestRound: Boolean,
            teams: Map<String, List<String>>,
            testers: List<String>
    ) {
        val channel = getChannel("global") ?: return

        val embed = EmbedBuilder().setTimestamp(Instant.now())

        if (isTestRound) {
            embed.setTitle("Test Round")
                    .setDescription("The server is currently in the firing range")
                    .setColor(Color(0x38, 0xBD, 0xF8))
                    .addField("Testers", testers.joinToString("\n").ifEmpty { "None" }, false)
        } else {
            embed.setTitle("Match Started")
                    .setDescription("Playing **$gamemodeName** on $mapName by $mapCreator")
                    .setColor(Color(0x22, 0xC5, 0x5E))

            val entries = teams.entries.toList()
            entries.forEachIndexed { _, (teamName, players) ->
                embed.addField(teamName, players.joinToString("\n").ifEmpty { "None" }, true)
            }
        }

        channel.sendMessageEmbeds(embed.build()).queue()
    }

    override fun announceMatchEnd(
            winningTeamName: String?,
            gamemodeName: String,
            mapName: String,
            mvpName: String?,
            isTestRound: Boolean
    ) {
        val channel = getChannel("global") ?: return

        val embed =
                if (isTestRound) {
                    EmbedBuilder()
                            .setTimestamp(Instant.now())
                            .setTitle("Test Round Ended")
                            .setDescription("The server is out of the firing range")
                            .setColor(Color(0x64, 0x74, 0x8B))
                            .build()
                } else {
                    val winnerText = winningTeamName ?: "No Team"
                    val mvpText = mvpName ?: "None"

                    EmbedBuilder()
                            .setTimestamp(Instant.now())
                            .setTitle("Match End")
                            .setDescription("$winnerText Won the $gamemodeName Match on $mapName")
                            .setColor(Color(0xF5, 0x9E, 0x0B))
                            .addField("MVP", mvpText, false)
                            .build()
                }

        channel.sendMessageEmbeds(embed).queue()
    }

    override fun announcePlayerKill(
            victim: Player,
            deathMessage: String
    ) {
        val channel = getChannel("global") ?: return

        val avatarUrl = DiscordSRV.getAvatarUrl(victim)

        val embed = EmbedBuilder()
                .setColor(Color(0xFF, 0x00, 0x00))
                .setAuthor(deathMessage, null, avatarUrl)
                .build()

        channel.sendMessageEmbeds(embed).queue()
    }

    @Subscribe(priority = github.scarsz.discordsrv.api.ListenerPriority.LOWEST)
    fun onGameChatMessagePreProcess(event: GameChatMessagePreProcessEvent) {
        val user = PlayerManager.instance.get(event.player) ?: return
        if (user.teamChatEnabled && !user.team.isSpectatorTeam) {
            event.isCancelled = true
            event.message = ""
        }
    }
}