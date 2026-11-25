package com.jeroenvdg.tntwars.commands

import com.jeroenvdg.minigame_utilities.commands.CommandHandler
import com.jeroenvdg.minigame_utilities.commands.builders.SingleCommandBuilder
import com.jeroenvdg.tntwars.services.discord.ChangelogDialog
import com.jeroenvdg.tntwars.services.discord.IDiscordBridge
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.entity.Player

class ChangelogsCommand : CommandHandler() {
    init {
        builder(SingleCommandBuilder("changelogs") {
            execute { _, sender ->
                if (sender !is Player) {
                    sender.sendMessage(Component.text("Only players can view changelogs.", NamedTextColor.RED))
                    return@execute
                }

                val logs = IDiscordBridge.current().recentChangelogs
                if (logs.isEmpty()) {
                    sender.sendMessage(Component.text("No changelogs available right now.", NamedTextColor.RED))
                    return@execute
                }

                ChangelogDialog.open(sender, logs)
            }
        })
    }
}