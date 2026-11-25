package com.jeroenvdg.tntwars.services.discord

import io.papermc.paper.dialog.Dialog
import io.papermc.paper.registry.data.dialog.DialogBase
import io.papermc.paper.registry.data.dialog.body.DialogBody
import io.papermc.paper.registry.data.dialog.type.DialogType
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.entity.Player

object ChangelogDialog {

    private val MENTION_REGEX = Regex("<@[!&]?\\d+>|@\\w+")
    private val HEADING_REGEX = Regex("^#{1,3}\\s+(.+)$")
    private val BULLET_REGEX = Regex("^[-*]\\s+(.+)$")
    private val INLINE_TOKEN_REGEX = Regex("(\\*\\*.+?\\*\\*|`[^`]+`|\\*[^*]+\\*)")

    fun open(player: Player, changelogs: List<DiscordChangelog>) {
        val bodies = mutableListOf<DialogBody>()

        changelogs.forEachIndexed { index, entry ->
            val headerComponent = Component.text("Update — ${entry.formattedDate()}", NamedTextColor.GOLD)
                .decoration(TextDecoration.BOLD, true)
                .decoration(TextDecoration.ITALIC, false)

            var component: Component = Component.empty()
                .decoration(TextDecoration.BOLD, false)
                .decoration(TextDecoration.ITALIC, false)
                .append(headerComponent)

            var hasContentLine = false

            for (rawLine in entry.rawContent.lines()) {
                val cleaned = rawLine.replace(MENTION_REGEX, "").trim()
                if (cleaned.isEmpty()) continue

                val headingMatch = HEADING_REGEX.matchEntire(cleaned)
                val bulletMatch = BULLET_REGEX.matchEntire(cleaned)

                component = when {
                    headingMatch != null -> {
                        val prefix = if (!hasContentLine) "\n" else "\n\n"
                        hasContentLine = true
                        component
                            .append(Component.text(prefix))
                            .append(
                                parseInlineMarkdown(
                                    headingMatch.groupValues[1],
                                    NamedTextColor.AQUA,
                                    italic = false,
                                    bold = true
                                )
                            )
                    }

                    bulletMatch != null -> {
                        hasContentLine = true
                        component
                            .appendNewline()
                            .append(Component.text(" • ", NamedTextColor.GOLD))
                            .append(
                                parseInlineMarkdown(
                                    bulletMatch.groupValues[1],
                                    NamedTextColor.GRAY,
                                    italic = false,
                                    bold = false
                                )
                            )
                    }

                    looksLikeSectionHeader(cleaned) -> {
                        val prefix = if (!hasContentLine) "\n" else "\n\n"
                        hasContentLine = true
                        component
                            .append(Component.text(prefix))
                            .append(
                                parseInlineMarkdown(
                                    cleaned,
                                    NamedTextColor.AQUA,
                                    italic = false,
                                    bold = true
                                )
                            )
                    }

                    else -> {
                        hasContentLine = true
                        component
                            .appendNewline()
                            .append(parseInlineMarkdown(cleaned, NamedTextColor.GRAY, italic = true, bold = false))
                    }
                }
            }

            if (index < changelogs.lastIndex) {
                component = component
                    .append(Component.text("\n\n────────────────────────\n", NamedTextColor.DARK_GRAY))
            }

            bodies += DialogBody.plainMessage(component, 360)
        }

        val dialog = Dialog.create { builder ->
            builder.empty()
                .base(
                    DialogBase.builder(
                        Component.text("Server Changelogs", NamedTextColor.GOLD)
                            .decoration(TextDecoration.BOLD, true)
                            .decoration(TextDecoration.ITALIC, false)
                    )
                        .body(bodies)
                        .build()
                )
                .type(DialogType.notice())
        }

        player.showDialog(dialog)
    }

    private fun looksLikeSectionHeader(line: String): Boolean {
        val stripped = line.replace("*", "").replace("`", "").trim()
        if (stripped.isEmpty() || stripped.length > 32) return false
        if (stripped.endsWith(".") || stripped.endsWith("!") || stripped.endsWith("?")) return false
        val wordCount = stripped.split(Regex("\\s+")).size
        return wordCount in 1..4 && !stripped.contains(",")
    }

    private fun parseInlineMarkdown(
        text: String,
        baseColor: NamedTextColor,
        italic: Boolean,
        bold: Boolean = false
    ): Component {
        var result: Component = Component.empty()
        var lastIndex = 0

        for (match in INLINE_TOKEN_REGEX.findAll(text)) {
            if (match.range.first > lastIndex) {
                val plain = text.substring(lastIndex, match.range.first)
                result = result.append(plainComponent(plain, baseColor, italic, bold))
            }

            val token = match.value
            val styled = when {
                token.startsWith("**") && token.endsWith("**") -> Component.text(
                    token.substring(2, token.length - 2),
                    baseColor
                )
                    .decoration(TextDecoration.BOLD, true)
                    .decoration(TextDecoration.ITALIC, italic)

                token.startsWith("`") && token.endsWith("`") -> Component.text(
                    token.substring(1, token.length - 1),
                    NamedTextColor.AQUA
                )
                    .decoration(TextDecoration.BOLD, bold)
                    .decoration(TextDecoration.ITALIC, false)

                token.startsWith("*") && token.endsWith("*") -> Component.text(
                    token.substring(1, token.length - 1),
                    baseColor
                )
                    .decoration(TextDecoration.BOLD, bold)
                    .decoration(TextDecoration.ITALIC, true)

                else -> plainComponent(token, baseColor, italic, bold)
            }

            result = result.append(styled)
            lastIndex = match.range.last + 1
        }

        if (lastIndex < text.length) {
            result = result.append(plainComponent(text.substring(lastIndex), baseColor, italic, bold))
        }

        return result
    }

    private fun plainComponent(
        text: String,
        color: NamedTextColor,
        italic: Boolean,
        bold: Boolean
    ): Component = Component.text(text, color)
        .decoration(TextDecoration.BOLD, bold)
        .decoration(TextDecoration.ITALIC, italic)
}