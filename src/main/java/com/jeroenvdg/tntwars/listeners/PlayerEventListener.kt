package com.jeroenvdg.tntwars.listeners

import com.destroystokyo.paper.event.entity.EntityKnockbackByEntityEvent
import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.Textial.Companion.deserialize
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.commands.formatTeamChatMessage
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getOwner
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getTeam
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.setOwner
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import io.papermc.paper.chat.ChatRenderer
import io.papermc.paper.event.entity.EntityKnockbackEvent
import io.papermc.paper.event.entity.EntityPushedByEntityAttackEvent
import io.papermc.paper.event.player.AsyncChatEvent
import java.util.UUID
import kotlin.collections.get
import kotlin.jvm.optionals.getOrNull
import net.kyori.adventure.identity.Identity
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import org.bukkit.GameMode
import org.bukkit.entity.Player
import org.bukkit.entity.TNTPrimed
import org.bukkit.entity.WindCharge
import org.bukkit.entity.minecart.ExplosiveMinecart
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.FoodLevelChangeEvent
import org.bukkit.event.player.PlayerAttemptPickupItemEvent
import org.bukkit.event.player.PlayerGameModeChangeEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerMoveEvent
import org.bukkit.event.player.PlayerSwapHandItemsEvent
import org.bukkit.event.inventory.CraftItemEvent
import org.bukkit.event.inventory.InventoryType
import org.bukkit.event.inventory.PrepareItemCraftEvent

private const val TEAM_CHAT_BODY_COLOR = "&b"

class PlayerEventListener : Listener {

    @EventHandler
    private fun onFoodDecrease(event: FoodLevelChangeEvent) {
        event.isCancelled = true
        event.entity.foodLevel = 20
    }

    @EventHandler
    fun onWindChargePush(event: EntityKnockbackEvent) {
        when (event) {
            is EntityKnockbackByEntityEvent -> {
                val hitEntity = event.entity
                val hitBy = event.hitBy
                if (hitBy is Player && hitEntity is Player) {
                    val hitPlayer = hitEntity.let { PlayerManager.instance.get(it)!! }
                    val hitByPlayer = hitBy.let { PlayerManager.instance.get(it)!! }
                    val result = handlePlayerKnockback(hitPlayer, hitByPlayer, event)
                }
            }
            is EntityPushedByEntityAttackEvent -> {
                val hitEntity = event.entity
                val hitBy = event.pushedBy
                if (hitBy is Player && hitEntity is Player) {
                    val hitPlayer = hitEntity.let { PlayerManager.instance.get(it)!! }
                    val hitByPlayer = hitBy.let { PlayerManager.instance.get(it)!! }
                    val result = handlePlayerPushed(hitPlayer, hitByPlayer, event)
                }
            }
        }
    }

    private fun handlePlayerKnockback(
            hitEntity: TNTWarsPlayer,
            hitBy: TNTWarsPlayer,
            event: EntityKnockbackByEntityEvent
    ): Boolean {
        val result =
                hitEntity.team == hitBy.team && (hitEntity.identifier.uuid != hitBy.identifier.uuid)
        if (result) {
            hitBy.bukkitPlayer.sendMessage(
                    deserialize("&cYou cannot throw projectiles at your teammates")
            )
            event.isCancelled = true
            return true
        }
        return false
    }

    private fun handlePlayerPushed(
            hitEntity: TNTWarsPlayer,
            hitBy: TNTWarsPlayer,
            event: EntityPushedByEntityAttackEvent
    ): Boolean {
        val result =
                hitEntity.team == hitBy.team && (hitEntity.identifier.uuid != hitBy.identifier.uuid)
        if (result) {
            hitBy.bukkitPlayer.sendMessage(
                    deserialize("&cYou cannot throw projectiles at your teammates")
            )
            event.isCancelled = true
            return true
        }
        return false
    }

    @EventHandler
    fun onWindChargeSpawn(event: PlayerLaunchProjectileEvent) {
        val player = event.player
        val entity = event.projectile
        if (entity !is WindCharge) return
        val owner = entity.getOwner()
        if (owner == null) entity.setOwner(player)
    }

    @EventHandler
    private fun onPlayerDamaged(event: EntityDamageEvent) {
        if (event.entity !is Player) return
        val user = TNTWars.instance.playerManager.get(event.entity as Player) ?: return
        if (event is EntityDamageByEntityEvent && handleDamageByTNT(user, event)) return
        user.onDamaged.invoke(event)
    }

    @EventHandler
    private fun onPlayerMoved(event: PlayerMoveEvent) {
        val user = TNTWars.instance.playerManager.get(event.player) ?: return
        user.onPlayerMoved.invoke(event)
    }

    @EventHandler
    private fun onInteract(event: PlayerInteractEvent) {
        val user = TNTWars.instance.playerManager.get(event.player) ?: return
        user.onInteract.invoke(event)
    }

    @EventHandler
    private fun onItemPickup(event: PlayerAttemptPickupItemEvent) {
        event.isCancelled = true
    }

    @EventHandler
    private fun onItemSwap(event: PlayerSwapHandItemsEvent) {
        val user = PlayerManager.instance.get(event.player) ?: return
        user.onHandItemSwap.invoke(event)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    private fun onChatMessage(event: AsyncChatEvent) {
        if (event.isCancelled) return

        val user = PlayerManager.instance.get(event.player) ?: return

        if (user.teamChatEnabled && !user.team.isSpectatorTeam) {
            try {
                val playerManager = PlayerManager.instance
                event.viewers().removeIf { audience ->
                    val uuid = audience.get(Identity.UUID).getOrNull() ?: return@removeIf false
                    val receiver = playerManager[uuid] ?: return@removeIf false
                    return@removeIf receiver.team != user.team
                }

                val lpcRenderer = event.renderer()
                val senderTeam = user.team

                event.renderer(
                        ChatRenderer { player, sourceDisplay, sourceMessage, audience ->
                            val coloredMessage =
                                    Textial.msg.parse(
                                            "$TEAM_CHAT_BODY_COLOR${LegacyComponentSerializer.legacyAmpersand().serialize(sourceMessage)}"
                                    )
                            formatTeamChatMessage(
                                    sender = player,
                                    senderTeam = senderTeam,
                                    message = coloredMessage,
                                    viewer = audience,
                                    baseRenderer = lpcRenderer,
                                    sourceDisplayName = sourceDisplay
                            )
                        }
                )
            } catch (e: Exception) {
                event.isCancelled = true
                event.player.sendMessage(
                        Textial.cmd.format(
                                "Unable to send the message to all members, please disable &p/teamchat&r for now"
                        )
                )
            }
        }
    }

    private fun handleDamageByTNT(user: TNTWarsPlayer, event: EntityDamageByEntityEvent): Boolean {
        val damager = event.damager

        val isAllowedExplosive = damager is TNTPrimed || damager is ExplosiveMinecart
        if (!isAllowedExplosive) return false

        if (user.team.isSpectatorTeam) {
            event.isCancelled = true
            return true
        }

        val ownerId = damager.getOwner()
        val entityTeam = damager.getTeam()

        if (ownerId != null && ownerId == user.bukkitPlayer.uniqueId.toString()) {
            return false
        }

        if (entityTeam != null &&
                        user.team == entityTeam &&
                        GameManager.instance.activeMap.antiGrief
        ) {
            event.isCancelled = true
            return true
        }

        return false
    }

    @EventHandler
    private fun creativeBan(event: PlayerGameModeChangeEvent) {
        val squid = UUID.fromString("7576d691-a0ad-4b13-8fb3-98321a149325")
        if (!event.player.uniqueId.equals(squid)) return

        if (event.newGameMode == GameMode.CREATIVE) {
            event.cancelMessage(
                    Textial.info.format(
                            "&c&l${event.player.name} is banned from creative mode, they cannot be trusted with it."
                    )
            )
            event.isCancelled = true
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onPrepareCraft(event: PrepareItemCraftEvent) {
        val viewer = event.view.player as? Player ?: return
        if (!GameManager.instance.isGameWorld(viewer.world)) return
        if (viewer.gameMode != GameMode.SURVIVAL) return
        if (event.inventory.type == InventoryType.CRAFTING) {
            event.inventory.result = null
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onCraftItem(event: CraftItemEvent) {
        val player = event.whoClicked as? Player ?: return
        if (!GameManager.instance.isGameWorld(player.world)) return
        if (player.gameMode != GameMode.SURVIVAL) return
        if (event.inventory.type == InventoryType.CRAFTING) {
            event.isCancelled = true
        }
    }
}