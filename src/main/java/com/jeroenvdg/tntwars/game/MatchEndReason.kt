package com.jeroenvdg.tntwars.game

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.Textial.Companion.deserialize
import net.kyori.adventure.text.Component

private val tieComponent = Component.text("The game ended in a tie").color(Textial.Gold.color)

enum class MatchEndReason(val teamThatWon: Team?, val message: Component, val title: Component, val subtitle: Component) {
    TimeLimitReached(
        teamThatWon = null,
        message = tieComponent.append(Component.text(" - The time limit has been reached").color(Textial.Gray.color)),
        title = tieComponent,
        subtitle = Component.text("The time limit has been reached").color(Textial.Gray.color)
    ),
    StaffInterference(
        teamThatWon = null,
        message = tieComponent.append(Component.text(" - A staff member ended the match").color(Textial.Gray.color)),
        title = tieComponent,
        subtitle = Component.text("A staff member ended the match").color(Textial.Gray.color)
    ),
    NotEnoughPlayers(
        teamThatWon = null,
        message = tieComponent.append(Component.text(" - Not enough players to continue the match").color(Textial.Gray.color)),
        title = tieComponent,
        subtitle = Component.text("Not enough players").color(Textial.Red.color)
    ),
    RedTeamWon(
        teamThatWon = Team.Red,
        message = Textial.deserialize("&cThe Attackers &ahave won!"),
        title = deserialize("&6\uD83E\uDDE8 &c&lThe Attackers Won &6\uD83E\uDDE8"),
        subtitle = deserialize("&7Better luck next time, defenders")
    ),
    BlueTeamWon(
        teamThatWon = Team.Blue,
        message = Textial.deserialize("&9The Defenders &ahave won!"),
        title = deserialize("&6\uD83E\uDDE8 &9&lThe Defenders Won &6\uD83E\uDDE8"),
        subtitle = deserialize("&7Better luck next time, attackers")
    ),
}