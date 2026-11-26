package com.jeroenvdg.tntwars.commands

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.commands.CommandData
import com.jeroenvdg.minigame_utilities.commands.CommandError
import com.jeroenvdg.minigame_utilities.commands.CommandHandler
import com.jeroenvdg.minigame_utilities.commands.builders.SingleCommandBuilder
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.player.PlayerManager
import io.papermc.paper.chat.ChatRenderer
import java.util.regex.Pattern
import me.clip.placeholderapi.PlaceholderAPI
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextReplacementConfig
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import org.bukkit.Bukkit
import org.bukkit.entity.Player

private const val LPC_CHAT_FORMAT =
    "%tntwars_team_color%%tntwars_level%&r {prefix}%tntwars_team_color%{name} &6»&r {message}"
private const val TEAM_CHAT_BODY_COLOR = "&b"

private val TEAMCHAT_PREFIX_PATTERN: Pattern = Pattern.compile("^(\\d+|\\[[^\\]]+\\])")
private val LEGACY_AMPERSAND = LegacyComponentSerializer.legacyAmpersand()

private fun resolvePlaceholderOrFallback(
    sender: Player,
    placeholder: String,
    fallback: String
): String {
    if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
        return fallback
    }
    val parsed = PlaceholderAPI.setPlaceholders(sender, placeholder)
    return parsed.takeIf { it.isNotBlank() && it != placeholder } ?: fallback
}

private fun buildFallbackChatComponent(
    sender: Player,
    senderTeam: Team,
    message: Component,
    prefix: Component
): Component {
    val teamColorCode = resolvePlaceholderOrFallback(
        sender = sender,
        placeholder = "%tntwars_team_color%",
        fallback = "&${senderTeam.primaryColor.char}"
    )
    val levelText = resolvePlaceholderOrFallback(
        sender = sender,
        placeholder = "%tntwars_level%",
        fallback = ""
    )
    val prefixCode = LEGACY_AMPERSAND.serialize(prefix).ifEmpty {
        resolvePlaceholderOrFallback(
            sender = sender,
            placeholder = "%luckperms_prefix%",
            fallback = ""
        )
    }
    val messageLegacy = LEGACY_AMPERSAND.serialize(message)

    val resolvedTemplate = LPC_CHAT_FORMAT
        .replace("%tntwars_team_color%", teamColorCode)
        .replace("%tntwars_level%", levelText)
        .replace("{prefix}", prefixCode)
        .replace("{name}", sender.name)
        .replace("{message}", "$TEAM_CHAT_BODY_COLOR$messageLegacy")

    return Textial.msg.parse(resolvedTemplate)
}

fun formatTeamChatMessage(
    sender: Player,
    senderTeam: Team,
    message: Component,
    viewer: Audience,
    baseRenderer: ChatRenderer? = null,
    sourceDisplayName: Component = sender.displayName(),
    rankPrefix: Component? = null
): Component {
    val teamChatTag = Textial.msg.parse(" &${senderTeam.primaryColor.char}&lTEAMCHAT&r")

    val baseComponent = if (baseRenderer != null) {
        baseRenderer.render(sender, sourceDisplayName, message, viewer)
    } else {
        buildFallbackChatComponent(
            sender = sender,
            senderTeam = senderTeam,
            message = message,
            prefix = rankPrefix ?: Component.empty()
        )
    }

    return baseComponent.replaceText(
        TextReplacementConfig.builder()
            .match(TEAMCHAT_PREFIX_PATTERN)
            .once()
            .replacement { _, builder -> builder.append(teamChatTag) }
            .build()
    )
}

class TeamChatCommand : CommandHandler() {

    init {
        builder(
            SingleCommandBuilder("teamchat") {
                stringParam("message", false)
                execute(::teamChatCommand)
            }
        )
    }

    private fun teamChatCommand(data: CommandData, sender: Player) {
        val user = PlayerManager.instance.get(sender)
            ?: throw CommandError("You must be entangled in the system to use this command")

        if (data.hasParam<String>("message")) {
            if (user.team.isSpectatorTeam) {
                throw CommandError("Spectators cannot send team chat messages.")
            }
            dispatchTeamMessage(sender, user.team, data.getParam("message"))
            return
        }

        user.teamChatEnabled = !user.teamChatEnabled
        val stateLabel = if (user.teamChatEnabled) "&aEnabled" else "&cDisabled"
        sender.sendMessage(data.parse("&6Team chat $stateLabel"))
        Soundial.play(sender, Soundial.Success)
    }

    private fun dispatchTeamMessage(sender: Player, senderTeam: Team, rawMessage: String) {
        val playerManager = PlayerManager.instance
        val messageComponent = LEGACY_AMPERSAND.deserialize(rawMessage)

        Bukkit.getOnlinePlayers()
            .asSequence()
            .filter { onlinePlayer -> playerManager.get(onlinePlayer)?.team == senderTeam }
            .forEach { teammate ->
                val rendered = formatTeamChatMessage(
                    sender = sender,
                    senderTeam = senderTeam,
                    message = messageComponent,
                    viewer = teammate
                )
                teammate.sendMessage(rendered)
            }
    }
}