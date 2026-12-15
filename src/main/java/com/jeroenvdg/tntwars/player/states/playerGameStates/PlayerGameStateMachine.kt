package com.jeroenvdg.tntwars.player.states.playerGameStates

import com.jeroenvdg.minigame_utilities.makeItem
import com.jeroenvdg.minigame_utilities.toColor
import com.jeroenvdg.tntwars.EventBus
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.listeners.GenericItemListener
import com.jeroenvdg.tntwars.misc.PlayerDeathContext
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import com.jeroenvdg.tntwars.player.gameContexts.IPlayerGameContext
import com.jeroenvdg.tntwars.player.states.BasePlayerState
import java.util.UUID
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.title.Title
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.attribute.Attribute
import org.bukkit.attribute.AttributeModifier
import org.bukkit.enchantments.Enchantment
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.LeatherArmorMeta
import org.bukkit.persistence.PersistentDataType
import com.jeroenvdg.tntwars.game.gamemodes.Siege.Siege
import com.jeroenvdg.tntwars.game.gamemodes.CTF.CTF
import com.jeroenvdg.tntwars.game.gamemodes.PVPGameMode
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.Bastion

class PlayerGameStateMachine(user: TNTWarsPlayer) : BasePlayerState(user) {

    private val currentState
        get() = activeState as BasePlayerGameState
    lateinit var playerContext: IPlayerGameContext
        private set

    init {
        addState(PlayerGamePlayingState(user))
        addState(PlayerGameRespawningState(user))
        addState(PlayerGameSpectateState(user))
    }

    fun applyArmor() {
        if (GameManager.instance.activeGamemode is PVPGameMode) {
            (GameManager.instance.activeGamemode as? PVPGameMode)?.giveArmor(player)
            return
        }

        if (GameManager.instance.activeGamemode is Bastion) {
            Bastion.instance?.gearManager?.refreshPlayer(player)
            return
        }

        player.inventory.setChestplate(createArmorItem(Material.LEATHER_CHESTPLATE))
        player.inventory.setLeggings(createArmorItem(Material.LEATHER_LEGGINGS))
        player.inventory.setBoots(createArmorItem(Material.LEATHER_BOOTS))
    }

    override fun onActivate() {
        super.onActivate()
        val config = TNTWars.instance.config
        playerContext = GameManager.instance.playerGameContext.getPlayerGameContext(user, this)

        applyArmor()
        user.onTeamChanged += ::handleTeamChanged
        EventBus.onPlayerGameContextProviderChanged += ::handlePlayerGameContextChanged

        val mapData = GameManager.instance.activeMap.getMapData()

        // 1. Fetch dynamic game mode key (e.g., "coreDefense") and role
        val gameModeKey =
                mapData.gamemodeName // Adjust method name if your map data uses a different
        // getter
        val isRed = user.team == Team.Red

        val globalTitle =
                Title.title(config.message.matchStartTitle, config.message.matchStartSubtitle)
        val roleTitles = config.message.getRoleTitle(gameModeKey, isRed)
        val hasRoleTitle = roleTitles != null

        if (hasRoleTitle) {
            // 2. Get modular title and show it
            val (titleComp, subtitleComp) = roleTitles!!

            Audience.audience(player).showTitle(Title.title(titleComp, subtitleComp))

            // 3. Global match start title scheduled later

            Bukkit.getScheduler()
                    .runTaskLater(
                            TNTWars.instance,
                            Runnable { Audience.audience(player).showTitle(globalTitle) },
                            80L
                    )
        } else {
            Audience.audience(player).showTitle(globalTitle)
        }

        playerContext.onActivate()
        user.resetInventory()
    }

    override fun onDeactivate() {
        super.onDeactivate()
        user.onTeamChanged -= ::handleTeamChanged
        EventBus.onPlayerGameContextProviderChanged -= ::handlePlayerGameContextChanged
        gotoNoState(true)
        playerContext.onDeactivate()
    }

    override fun onDeath(deathContext: PlayerDeathContext) {
        currentState.onDeath(deathContext)
    }

    override fun onInventoryReset() {
        playerContext.onInventoryReset()

        applyArmor()
    }

    private fun createArmorItem(material: Material): ItemStack {
        return makeItem(material) {
            withPersistentData(GenericItemListener.movableKey, PersistentDataType.BOOLEAN, false)
            withPersistentData(GenericItemListener.droppableKey, PersistentDataType.BOOLEAN, false)

            meta.isUnbreakable = true

            val meta = this.meta as LeatherArmorMeta
            meta.setColor(user.team.primaryColor.color.toColor())

            if (GameManager.instance.activeMap.getMapData().isCoreDefense()) {
                meta.addEnchant(Enchantment.BLAST_PROTECTION, 2, true)
                if (material == Material.LEATHER_BOOTS) {
                    meta.addEnchant(Enchantment.DEPTH_STRIDER, 3, true)
                }
            }

            if (GameManager.instance.activeMap.name == "Boxing Ring") {
                if (user.team == Team.Red) {
                    if (material == Material.LEATHER_BOOTS) {
                        val speedModifier =
                                AttributeModifier(
                                        UUID.randomUUID(),
                                        "boxing_ring_speed",
                                        0.40, // 0.40 = +40% speed boost (Speed II)
                                        AttributeModifier.Operation.ADD_SCALAR,
                                        EquipmentSlot.FEET
                                )
                        meta.addAttributeModifier(Attribute.MOVEMENT_SPEED, speedModifier)
                    }
                }
            }

            if ((GameManager.instance.activeGamemode is Siege || GameManager.instance.activeGamemode is CTF) && material == Material.LEATHER_HELMET) {
                meta.addEnchant(Enchantment.PROJECTILE_PROTECTION, 1, true)
            }
        }
    }

    @Suppress("UNUSED_PARAMETER")
    private fun handleTeamChanged(old: Team, new: Team) {
        if (new.isSpectatorTeam) return
        gotoState(PlayerGamePlayingState::class.java)
    }

    private fun handlePlayerGameContextChanged(provider: IPlayerGameContext.IProvider) {
        playerContext.onDeactivate()
        playerContext = provider.getPlayerGameContext(user, this)
        playerContext.onActivate()
        
        if (GameManager.instance.activeGamemode !is Siege) user.resetInventory()
    }
}
