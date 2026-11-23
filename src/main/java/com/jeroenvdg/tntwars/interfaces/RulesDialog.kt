package com.jeroenvdg.tntwars.interfaces

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Gamemode
import io.papermc.paper.dialog.Dialog
import io.papermc.paper.registry.data.dialog.ActionButton
import io.papermc.paper.registry.data.dialog.DialogBase
import io.papermc.paper.registry.data.dialog.action.DialogAction
import io.papermc.paper.registry.data.dialog.body.DialogBody
import io.papermc.paper.registry.data.dialog.type.DialogType
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.text.event.ClickCallback
import org.bukkit.entity.Player

object RulesDialog {
    private const val BODY_WIDTH = 360

    fun open(
        player: Player,
        activeGamemode: Gamemode? = GameManager.instance.activeGamemode,
        targetGamemode: Gamemode? = activeGamemode,
        includeGamemodeRules: Boolean = true
    ) {
        val serverRules: TextComponent = TNTWars.instance.config.message.serverRules
        val modeToShow = if (includeGamemodeRules) targetGamemode else null

        val bodyEntries = buildList<DialogBody> {
            add(DialogBody.plainMessage(Textial.msg.parse("&c&lServer Rules"), BODY_WIDTH))
            add(DialogBody.plainMessage(serverRules, BODY_WIDTH))

            if (modeToShow != null && modeToShow.hasCustomRules) {
                add(DialogBody.plainMessage(Component.empty(), BODY_WIDTH))
                add(DialogBody.plainMessage(Textial.msg.parse("&6&l${modeToShow.displayName} Rules"), BODY_WIDTH))

                for (rule in modeToShow.rules) {
                    add(
                        DialogBody.plainMessage(
                            Textial.msg.parse("${rule.header}\n&7${rule.description}"),
                            BODY_WIDTH
                        )
                    )
                }
            }

            add(DialogBody.plainMessage(Component.empty(), BODY_WIDTH))
            add(
                DialogBody.plainMessage(
                    Textial.msg.parse(
                        "&7If you see anybody breaking the server rules, report it on the &9Discord &7or to staff in game."
                    ),
                    BODY_WIDTH
                )
            )
        }

        val closeButton = ActionButton.create(
            Textial.msg.parse("&fClose"),
            Textial.msg.parse("&7Close this window."),
            180,
            DialogAction.customClick(
                { _, _ -> },
                ClickCallback.Options.builder().uses(1).build()
            )
        )

        val dialogTitle = if (modeToShow != null && modeToShow.hasCustomRules) {
            Textial.msg.parse("&6&lServer & ${modeToShow.displayName} Rules")
        } else {
            Textial.msg.parse("&c&lServer Rules")
        }

        val dialog = Dialog.create { builder ->
            builder.empty()
                .base(
                    DialogBase.builder(dialogTitle)
                        .canCloseWithEscape(true)
                        .pause(false)
                        .body(bodyEntries)
                        .build()
                )
                .type(DialogType.notice(closeButton))
        }

        player.showDialog(dialog)
    }
}