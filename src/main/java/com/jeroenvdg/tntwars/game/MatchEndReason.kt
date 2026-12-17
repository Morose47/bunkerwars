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
        message = Textial.deserialize("&cRed Team &ahas won!"),
        title = deserialize("&6\uD83E\uDDE8 &c&lRed Team Won &6\uD83E\uDDE8"),
        subtitle = deserialize("&7Better luck next time, blue team")
    ),
    BlueTeamWon(
        teamThatWon = Team.Blue,
        message = Textial.deserialize("&9Blue Team &ahas won!"),
        title = deserialize("&6\uD83E\uDDE8 &9&lBlue Team Won &6\uD83E\uDDE8"),
        subtitle = deserialize("&7Better luck next time, red team")
    ),
    GreenTeamWon(
        teamThatWon = Team.Green,
        message = Textial.deserialize("&aGreen Team &ahas won!"),
        title = deserialize("&6\uD83E\uDDE8 &a&lGreen Team Won &6\uD83E\uDDE8"),
        subtitle = deserialize("&7Better luck next time, blue, red, and yellow team")
    ),
    YellowTeamWon(
        teamThatWon = Team.Yellow,
        message = Textial.deserialize("&eYellow Team &ahas won!"),
        title = deserialize("&6\uD83E\uDDE8 &e&lYellow Team Won &6\uD83E\uDDE8"),
        subtitle = deserialize("&7Better luck next time, red, blue, and green team")
    ),
    AttackersWon(
        teamThatWon = Team.Red,
        message = Textial.deserialize("&cThe Attackers &ahave won!"),
        title = deserialize("&6\uD83E\uDDE8 &c&lThe Attackers Won &6\uD83E\uDDE8"),
        subtitle = deserialize("&7Better luck next time, defenders")
    ),
    DefendersWon(
        teamThatWon = Team.Blue,
        message = Textial.deserialize("&9The Defenders &ahave won!"),
        title = deserialize("&6\uD83E\uDDE8 &9&lThe Defenders Won &6\uD83E\uDDE8"),
        subtitle = deserialize("&7Better luck next time, attackers")
    ),
    QuadRedTeamWon(
        teamThatWon = Team.Red,
        message = Textial.deserialize("&cRed Team &ahas won!"),
        title = deserialize("&6\uD83E\uDDE8 &c&lRed Team Won &6\uD83E\uDDE8"),
        subtitle = deserialize("&7Better luck next time, blue, green, and yellow team")
    ),
    QuadBlueTeamWon(
        teamThatWon = Team.Blue,
        message = Textial.deserialize("&9Blue Team &ahas won!"),
        title = deserialize("&6\uD83E\uDDE8 &9&lBlue Team Won &6\uD83E\uDDE8"),
        subtitle = deserialize("&7Better luck next time, red, green, and yellow team")
    ),
    BlueSurrendered(
        teamThatWon = Team.Red,
        message = Textial.deserialize("&cRed Team &ahas won!"),
        title = deserialize("&6\uD83E\uDDE8 &c&lRed Team Won &6\uD83E\uDDE8"),
        subtitle = deserialize("&9Blue Team &fsurrendered! \uD83C\uDFF3\uFE0F")
    ),
    RedSurrendered(
        teamThatWon = Team.Blue,
        message = Textial.deserialize("&9Blue Team &ahas won!"),
        title = deserialize("&6\uD83E\uDDE8 &9&lBlue Team Won &6\uD83E\uDDE8"),
        subtitle = deserialize("&cRed Team &fsurrendered! \uD83C\uDFF3\uFE0F")
    ),
    DefendersSurrendered(
        teamThatWon = Team.Red,
        message = Textial.deserialize("&cThe Attackers &ahave won!"),
        title = deserialize("&6\uD83E\uDDE8 &c&lThe Attackers Won &6\uD83E\uDDE8"),
        subtitle = deserialize("&9The Defenders &fsurrendered! \uD83C\uDFF3\uFE0F")
    ),
    AttackersSurrendered(
        teamThatWon = Team.Blue,
        message = Textial.deserialize("&9The Defenders &ahave won!"),
        title = deserialize("&6\uD83E\uDDE8 &9&lThe Defenders Won &6\uD83E\uDDE8"),
        subtitle = deserialize("&cThe Attackers &fsurrendered! \uD83C\uDFF3\uFE0F")
    ),
    TestRoundOver(
        teamThatWon = null,
        message = Textial.deserialize("&cThe Test Round is over!"),
        title = deserialize("&c&lThe Test Round is Over"),
        subtitle = deserialize("&7The round has been voted to end")
    ),
    BastionWin(
        teamThatWon = Team.Blue,
        message = Textial.deserialize("&9The Defenders &ahave won!"),
        title = deserialize("&6\uD83E\uDDE8 &9&lThe Defenders Won &6\uD83E\uDDE8"),
        subtitle = deserialize("&7Better luck next time, mobs")
    ),
    BastionLose(
        teamThatWon = null,
        message = Textial.deserialize("&cThe Mobs &ahave won!"),
        title = deserialize("&6\uD83E\uDDE8 &c&lThe Mobs Won &6\uD83E\uDDE8"),
        subtitle = deserialize("&9The Defenders &cfailed to stop them!")
    ),
    BastionSurrender(
        teamThatWon = null,
        message = Textial.deserialize("&cThe Mobs &ahave won!"),
        title = deserialize("&6\uD83E\uDDE8 &c&lThe Mobs Won &6\uD83E\uDDE8"),
        subtitle = deserialize("&9The Defenders &fsurrendered! \uD83C\uDFF3\uFE0F")
    ),
}