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
        val lastDamagedIsPointedDripstone =
            behaviour.lastDamageIsPointedDripstone.value == true
        val lastDamageIsSelf = behaviour.lastDamagedSelf.value == true

        val isMeleeKill = behaviour.lastDamageIsMelee.value == true
        val isBowKill = behaviour.lastDamageIsBow.value == true
        val isTNTKill = behaviour.lastDamageIsTNT.value == true

        val lastDamagedPlayer =
            if (behaviour.lastDamagedPlayer.value == null) null
            else Bukkit.getPlayer(UUID.fromString(behaviour.lastDamagedPlayer.value))
        val lastDamagedUser =
            if (lastDamagedPlayer != null) PlayerManager.instance.get(lastDamagedPlayer)
            else null

        val lastDamageByEnemyWasRecent = behaviour.lastDamagedPlayerRecent.value == true
        val lastDamagedIsByEnemy = lastDamagedUser != null
        val lastDamagedIsByTeam =
            lastDamagedUser != null && lastDamagedUser.team == user.team

        val lastDamagingMob = behaviour.lastDamagingMobArchetype.value

        fun mobLead(prefix: String): Component {
            val mob = lastDamagingMob ?: return Component.empty()
            val article = if (mob.isFinalBoss) "" else "a "
            return Component.text("$prefix$article").color(Textial.Gray.color)
        }
        
        val myName = Textial.msg.parse("&${user.team.primaryColor.char}${player.name}")
        val enemyName: TextComponent =
            if (lastDamagedUser != null)
                Textial.msg.parse(
                    "&${lastDamagedUser.team.primaryColor.char}${lastDamagedPlayer!!.name}"
                )
            else Component.text("")
        val mobName: Component =
            if (lastDamagingMob != null)
                Textial.msg.parse(lastDamagingMob.displayName)
            else Component.empty()

        when {
            // --- POINTED DRIPSTONE DEATHS ---
            lastDamagedIsPointedDripstone &&
                lastDamagedIsByTeam &&
                lastDamageByEnemyWasRecent -> {
                val msg =
                    Component.text()
                        .append(myName)
                        .append(
                            Component.text(
                                " was impaled by dripstone thanks to their teammate "
                            )
                                .color(Textial.Gray.color)
                        )
                        .append(enemyName)
                        .build()
                return PlayerDeathContext(
                    DeathReason.PointedDripstone,
                    user,
                    msg,
                    lastDamagedUser
                )
            }
            lastDamagedIsPointedDripstone &&
                lastDamagedIsByEnemy &&
                lastDamageByEnemyWasRecent -> {
                val msg =
                    Component.text()
                        .append(myName)
                        .append(
                            Component.text(
                                " was impaled by dripstone thanks to "
                            )
                                .color(Textial.Gray.color)
                        )
                        .append(enemyName)
                        .build()
                return PlayerDeathContext(
                    DeathReason.PointedDripstone,
                    user,
                    msg,
                    lastDamagedUser
                )
            }
            lastDamagedIsPointedDripstone && lastDamagedIsByEnemy -> {
                val msg =
                    Component.text()
                        .append(myName)
                        .append(
                            Component.text(
                                " was impaled by dripstone while trying to escape "
                            )
                                .color(Textial.Gray.color)
                        )
                        .append(enemyName)
                        .build()
                return PlayerDeathContext(
                    DeathReason.PointedDripstone,
                    user,
                    msg,
                    lastDamagedUser
                )
            }
            lastDamagedIsPointedDripstone && lastDamagingMob != null -> {
                val msg =
                    Component.text()
                        .append(myName)
                        .append(
                            Component.text(
                                " was impaled by dripstone while fighting a "
                            )
                                .color(Textial.Gray.color)
                        )
                        .append(mobName)
                        .build()
                return PlayerDeathContext(
                    DeathReason.PointedDripstone,
                    user,
                    msg,
                    null
                )
            }
            lastDamagedIsPointedDripstone && lastDamageIsSelf -> {
                val msg =
                    Component.text()
                        .append(myName)
                        .append(
                            Component.text(
                                " impaled themselves on dripstone"
                            )
                                .color(Textial.Gray.color)
                        )
                        .build()
                return PlayerDeathContext(
                    DeathReason.PointedDripstone,
                    user,
                    msg,
                    null
                )
            }
            lastDamagedIsPointedDripstone -> {
                val msg =
                    Component.text()
                        .append(myName)
                        .append(
                            Component.text(
                                " was impaled by dripstone"
                            )
                                .color(Textial.Gray.color)
                        )
                        .build()
                return PlayerDeathContext(
                    DeathReason.PointedDripstone,
                    user,
                    msg,
                    null
                )
            }

            // --- VOID DEATHS ---
            lastDamagedIsVoid && lastDamagedIsByTeam && lastDamageByEnemyWasRecent -> {
                val msg =
                    Component.text()
                        .append(myName)
                        .append(
                            Component.text(
                                " was knocked into the void by their teammate "
                            )
                                .color(Textial.Gray.color)
                        )
                        .append(enemyName)
                        .build()
                return PlayerDeathContext(
                    DeathReason.Void,
                    user,
                    msg,
                    lastDamagedUser
                )
            }
            lastDamagedIsVoid && lastDamagedIsByEnemy && lastDamageByEnemyWasRecent -> {
                val msg =
                    Component.text()
                        .append(myName)
                        .append(
                            Component.text(
                                " was knocked into the void by "
                            )
                                .color(Textial.Gray.color)
                        )
                        .append(enemyName)
                        .build()
                return PlayerDeathContext(
                    DeathReason.Void,
                    user,
                    msg,
                    lastDamagedUser
                )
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
                return PlayerDeathContext(
                    DeathReason.Void,
                    user,
                    msg,
                    lastDamagedUser
                )
            }
            lastDamagedIsVoid && lastDamagingMob != null -> {
                val msg =
                    Component.text()
                        .append(myName)
                        .append(
                            Component.text(
                                " was knocked into the void by a "
                            )
                                .color(Textial.Gray.color)
                        )
                        .append(mobName)
                        .build()
                return PlayerDeathContext(DeathReason.Void, user, msg, null)
            }
            lastDamagedIsVoid && lastDamageIsSelf -> {
                val msg =
                    Component.text()
                        .append(myName)
                        .append(
                            Component.text(
                                " knocked themselves into the void"
                            )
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

            // --- FALL DAMAGE DEATHS ---
            lastDamagedIsFall && lastDamagedIsByTeam && lastDamageByEnemyWasRecent -> {
                val msg =
                    Component.text()
                        .append(myName)
                        .append(
                            Component.text(
                                " hit the ground hard thanks to their teammate "
                            )
                                .color(Textial.Gray.color)
                        )
                        .append(enemyName)
                        .build()
                return PlayerDeathContext(
                    DeathReason.Fall,
                    user,
                    msg,
                    lastDamagedUser
                )
            }
            lastDamagedIsFall && lastDamagedIsByEnemy && lastDamageByEnemyWasRecent -> {
                val msg =
                    Component.text()
                        .append(myName)
                        .append(
                            Component.text(
                                " hit the ground hard thanks to "
                            )
                                .color(Textial.Gray.color)
                        )
                        .append(enemyName)
                        .build()
                return PlayerDeathContext(
                    DeathReason.Fall,
                    user,
                    msg,
                    lastDamagedUser
                )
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
                return PlayerDeathContext(
                    DeathReason.Fall,
                    user,
                    msg,
                    lastDamagedUser
                )
            }
            lastDamagedIsFall && lastDamagingMob != null -> {
                val msg =
                    Component.text()
                        .append(myName)
                        .append(
                            Component.text(
                                " hit the ground hard thanks to a "
                            )
                                .color(Textial.Gray.color)
                        )
                        .append(mobName)
                        .build()
                return PlayerDeathContext(DeathReason.Fall, user, msg, null)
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

            // --- TEAM KILL DEATHS (TNT CANNON / EXPLOSION ONLY) ---
            lastDamagedUser != null && lastDamagedIsByTeam && isTNTKill -> {
                val msg =
                    Component.text()
                        .append(myName)
                        .append(
                            Component.text(
                                " was blown up by their teammate "
                            )
                                .color(Textial.Gray.color)
                        )
                        .append(enemyName)
                        .build()
                return PlayerDeathContext(
                    DeathReason.TeamKill,
                    user,
                    msg,
                    lastDamagedUser
                )
            }

            // --- BOW KILLS ---
            isBowKill && lastDamagedIsByEnemy && !lastDamagedIsByTeam && lastDamageByEnemyWasRecent -> {
                val msg =
                    Component.text()
                        .append(myName)
                        .append(
                            Component.text(" was shot by ")
                                .color(Textial.Gray.color)
                        )
                        .append(enemyName)
                        .build()
                return PlayerDeathContext(
                    DeathReason.Bow,
                    user,
                    msg,
                    lastDamagedUser
                )
            }

            // --- MELEE KILLS ---
            isMeleeKill && lastDamagedIsByEnemy && !lastDamagedIsByTeam && lastDamageByEnemyWasRecent -> {
                val msg =
                    Component.text()
                        .append(myName)
                        .append(
                            Component.text(" was slain by ")
                                .color(Textial.Gray.color)
                        )
                        .append(enemyName)
                        .build()
                return PlayerDeathContext(
                    DeathReason.Melee,
                    user,
                    msg,
                    lastDamagedUser
                )
            }

            // --- TNT CANNON KILLS ---
            isTNTKill && lastDamagedIsByEnemy && !lastDamagedIsByTeam && lastDamageByEnemyWasRecent -> {
                val msg =
                    Component.text()
                        .append(myName)
                        .append(
                            Component.text(" was killed by ")
                                .color(Textial.Gray.color)
                        )
                        .append(enemyName)
                        .build()
                return PlayerDeathContext(
                    DeathReason.Killed,
                    user,
                    msg,
                    lastDamagedUser
                )
            }

            // --- FALLBACK RECENT ENEMY KILL ---
            lastDamagedIsByEnemy && !lastDamagedIsByTeam && lastDamageByEnemyWasRecent -> {
                val msg =
                    Component.text()
                        .append(myName)
                        .append(
                            Component.text(" was killed by ")
                                .color(Textial.Gray.color)
                        )
                        .append(enemyName)
                        .build()
                return PlayerDeathContext(
                    DeathReason.Killed,
                    user,
                    msg,
                    lastDamagedUser
                )
            }

            // --- ESCAPING ENEMY DEATH ---
            lastDamagedIsByEnemy && !lastDamagedIsByTeam -> {
                val msg =
                    Component.text()
                        .append(myName)
                        .append(
                            Component.text(
                                " died while trying to escape "
                            )
                                .color(Textial.Gray.color)
                        )
                        .append(enemyName)
                        .build()
                return PlayerDeathContext(
                    DeathReason.Killed,
                    user,
                    msg,
                    lastDamagedUser
                )
            }

            // --- BASTION MOB KILLS ---
            lastDamagingMob != null -> {
                val actionText =
                    if (isTNTKill) " was blown up by a "
                    else " was slain by a "
                val msg =
                    Component.text()
                        .append(myName)
                        .append(
                            Component.text(actionText)
                                .color(Textial.Gray.color)
                        )
                        .append(mobName)
                        .build()
                return PlayerDeathContext(DeathReason.Mob, user, msg, null)
            }

            // --- SELF / CANNON DEATHS ---
            lastDamageIsSelf -> {
                val msg =
                    Component.text()
                        .append(myName)
                        .append(
                            Component.text(
                                " was blown up by their own cannon"
                            )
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
                        .append(
                            Component.text(" died")
                                .color(Textial.Gray.color)
                        )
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
    Bow,
    Mob,
    Void,
    Fall,
    PointedDripstone,
    SelfCannon,
    TeamKill,
    Unknown
}