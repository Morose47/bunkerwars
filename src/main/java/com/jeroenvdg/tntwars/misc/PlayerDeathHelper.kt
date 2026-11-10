package com.jeroenvdg.tntwars.misc

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import com.jeroenvdg.tntwars.player.behaviours.PlayerDamageBehaviour
import java.util.*
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import org.bukkit.Bukkit

class PlayerDeathHelper {

    companion object {
        val instance
            get() = TNTWars.instance.playerDeathHelper
    }

    fun getDeathContext(behaviour: PlayerDamageBehaviour): PlayerDeathContext {
        val user = behaviour.user
        val player = behaviour.player

        val lastDamagedIsVoid = behaviour.lastDamageIsVoid.value == true
        val lastDamagedIsFall = behaviour.lastDamageIsFall.value == true
        val lastDamageIsSelf = behaviour.lastDamagedSelf.value == true

        val lastDamagedPlayer =
                if (behaviour.lastDamagedPlayer.value == null) null
                else Bukkit.getPlayer(UUID.fromString(behaviour.lastDamagedPlayer.value))
        val lastDamagedUser =
                if (lastDamagedPlayer != null) PlayerManager.instance.get(lastDamagedPlayer)
                else null

        val lastDamageByEnemyWasRecent = behaviour.lastDamagedPlayerRecent.value == true
        val lastDamagedIsByEnemy = lastDamagedUser != null

        val myName = Textial.msg.parse("&${user.team.primaryColor.char}${player.name}")
        val enemyName: TextComponent =
                if (lastDamagedUser != null)
                        Textial.msg.parse(
                                "&${lastDamagedUser.team.primaryColor.char}${lastDamagedPlayer!!.name}"
                        )
                else Component.text("")

        when {
            // --- TEAM KILL DEATHS ---
            lastDamagedUser != null && lastDamagedUser.team == user.team -> {
                val msg =
                        Component.text()
                                .append(myName)
                                .append(
                                        Component.text(" was blown up by their teammate ")
                                                .color(Textial.Gray.color)
                                )
                                .append(enemyName)
                                .build()
                return PlayerDeathContext(DeathReason.TeamKill, user, msg, lastDamagedUser)
            }

            // --- VOID DEATHS ---
            lastDamagedIsVoid && lastDamagedIsByEnemy && lastDamageByEnemyWasRecent -> {
                val msg =
                        Component.text()
                                .append(myName)
                                .append(
                                        Component.text(" was knocked into the void by ")
                                                .color(Textial.Gray.color)
                                )
                                .append(enemyName)
                                .build()
                return PlayerDeathContext(DeathReason.Void, user, msg, lastDamagedUser)
            }
            lastDamagedIsVoid && lastDamagedIsByEnemy -> {
                val msg =
                        Component.text()
                                .append(myName)
                                .append(
                                        Component.text(
                                                        " fell into the void while trying to escape "
                                                )
                                                .color(Textial.Gray.color)
                                )
                                .append(enemyName)
                                .build()
                return PlayerDeathContext(DeathReason.Void, user, msg, lastDamagedUser)
            }
            lastDamagedIsVoid && lastDamageIsSelf -> {
                val msg =
                        Component.text()
                                .append(myName)
                                .append(
                                        Component.text(" knocked themselves into the void")
                                                .color(Textial.Gray.color)
                                )
                                .build()
                return PlayerDeathContext(DeathReason.Void, user, msg, null)
            }
            lastDamagedIsVoid -> {
                val msg =
                        Component.text()
                                .append(myName)
                                .append(
                                        Component.text(" fell into the void")
                                                .color(Textial.Gray.color)
                                )
                                .build()
                return PlayerDeathContext(DeathReason.Void, user, msg, null)
            }

            lastDamagedIsVoid && lastDamagedUser?.team == user.team && lastDamageByEnemyWasRecent -> {
                val msg =
                        Component.text()
                                .append(myName)
                                .append(
                                        Component.text(" was knocked into the void by their teammate ")
                                                .color(Textial.Gray.color)
                                )
                                .append(enemyName)
                                .build()
                return PlayerDeathContext(DeathReason.Void, user, msg, lastDamagedUser)
            }
            // --- FALL DAMAGE DEATHS ---
            lastDamagedIsFall && lastDamagedIsByEnemy && lastDamageByEnemyWasRecent -> {
                val msg =
                        Component.text()
                                .append(myName)
                                .append(
                                        Component.text(" hit the ground hard thanks to ")
                                                .color(Textial.Gray.color)
                                )
                                .append(enemyName)
                                .build()
                return PlayerDeathContext(DeathReason.Fall, user, msg, lastDamagedUser)
            }
            lastDamagedIsFall && lastDamagedIsByEnemy -> {
                val msg =
                        Component.text()
                                .append(myName)
                                .append(
                                        Component.text(
                                                        " fell to their death while trying to escape "
                                                )
                                                .color(Textial.Gray.color)
                                )
                                .append(enemyName)
                                .build()
                return PlayerDeathContext(DeathReason.Fall, user, msg, lastDamagedUser)
            }
            lastDamagedIsFall && lastDamageIsSelf -> {
                val msg =
                        Component.text()
                                .append(myName)
                                .append(
                                        Component.text(
                                                        " hit the ground hard thanks to their own cannon"
                                                )
                                                .color(Textial.Gray.color)
                                )
                                .build()
                return PlayerDeathContext(DeathReason.Fall, user, msg, null)
            }
            lastDamagedIsFall -> {
                val msg =
                        Component.text()
                                .append(myName)
                                .append(
                                        Component.text(" fell to their death")
                                                .color(Textial.Gray.color)
                                )
                                .build()
                return PlayerDeathContext(DeathReason.Fall, user, msg, null)
            }

            // --- DIRECT COMBAT / MELEE KILLS ---
            lastDamagedIsByEnemy && lastDamageByEnemyWasRecent -> {
                val msg =
                        Component.text()
                                .append(myName)
                                .append(Component.text(" was killed by ").color(Textial.Gray.color))
                                .append(enemyName)
                                .build()
                return PlayerDeathContext(DeathReason.Melee, user, msg, lastDamagedUser)
            }
            lastDamagedIsByEnemy -> {
                val msg =
                        Component.text()
                                .append(myName)
                                .append(
                                        Component.text(" died while trying to escape ")
                                                .color(Textial.Gray.color)
                                )
                                .append(enemyName)
                                .build()
                return PlayerDeathContext(DeathReason.Killed, user, msg, lastDamagedUser)
            }

            // --- SELF / CANNON DEATHS ---
            lastDamageIsSelf -> {
                val msg =
                        Component.text()
                                .append(myName)
                                .append(
                                        Component.text(" was blown up by their own cannon")
                                                .color(Textial.Gray.color)
                                )
                                .build()
                return PlayerDeathContext(DeathReason.SelfCannon, user, msg, null)
            }

            // --- UNKNOWN / FALLBACK ---
            else -> {
                val msg =
                        Component.text()
                                .append(myName)
                                .append(Component.text(" died").color(Textial.Gray.color))
                                .build()
                return PlayerDeathContext(DeathReason.Unknown, user, msg, null)
            }
        }
    }
}

class PlayerDeathContext(
        val reason: DeathReason,
        val user: TNTWarsPlayer,
        val message: TextComponent,
        private val enemy: TNTWarsPlayer?
) {
    val hasDamager: Boolean = enemy != null
    val damager
        get() = enemy!!
}

enum class DeathReason {
    Killed,
    Melee,
    Void,
    Fall,
    SelfCannon,
    TeamKill,
    Unknown
}