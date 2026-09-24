package com.jeroenvdg.tntwars.interfaces

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.Textial.Companion.deserialize
import com.jeroenvdg.minigame_utilities.gui.guibuilders.ChestMenu
import com.jeroenvdg.minigame_utilities.gui.guibuilders.IMenu
import com.jeroenvdg.minigame_utilities.gui.player
import com.jeroenvdg.minigame_utilities.gui.slots.addButton
import com.jeroenvdg.minigame_utilities.gui.slots.addItem
import com.jeroenvdg.minigame_utilities.makeItem
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.gamemodes.TestRound.TestRound
import com.jeroenvdg.tntwars.managers.PlayerStatsManager
import com.jeroenvdg.tntwars.managers.SchematicManager
import com.jeroenvdg.tntwars.managers.TNTWarsSchematic
import com.jeroenvdg.tntwars.player.PlayerManager
import kotlin.math.max
import org.bukkit.Material
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag
import org.bukkit.Bukkit

class ShopInterface : IPlayerGUI {
    companion object : GUISingleton<ShopInterface>("ShopInterface")

    override val name
        get() = guiName

    private val buyCooldowns = HashMap<java.util.UUID, Long>()

    lateinit var menu: IMenu

    fun makeSchematicItem(player: Player, schematic: TNTWarsSchematic) {
        val item = makeItem(schematic.material) {}
    }

    override fun create() {

        val schematicManager = SchematicManager.instance
        schematicManager.load()
        val schematicGroups = schematicManager.groups.filter { it.isReady() }

        val rows = max(schematicGroups.size + 2, 3)
        menu =
                ChestMenu("Shop", rows) {
                    val grayPane = makeItem(Material.GRAY_STAINED_GLASS_PANE) { named(" ") }
                    val whitePane = makeItem(Material.WHITE_STAINED_GLASS_PANE) { named(" ") }
                    for (i in (rows * 9 - 9) until (rows * 9)) {
                        addItem(i, grayPane)
                    }
                    for (i in 0 until 9) {
                        addItem(i, grayPane)
                    }
                    for (i in 1 until (rows - 1)) {
                        addItem(i * 9, whitePane)
                        addItem(i * 9 + 8, whitePane)
                    }

                    for (groupIndex in schematicGroups.indices) {
                        val row = (groupIndex + 1) * 9 + 1
                        val schematicGroup = schematicGroups[groupIndex]

                        addItem(
                                row,
                                makeItem(Material.MAP) {
                                    named("&e&l${schematicGroup.name}")
                                    setLore(deserialize(schematicGroup.description))
                                    enchant(Enchantment.LUCK_OF_THE_SEA, 1)
                                    flag(ItemFlag.HIDE_ENCHANTS)
                                    flag(ItemFlag.HIDE_ATTRIBUTES)
                                }
                        )

                        for (index in schematicGroup.schematics.indices) {
                            val schematic = schematicGroup.schematics[index]
                            if (GameManager.instance.activeGamemode is TestRound) {
                                Bukkit.broadcast(Textial.info.format("This triggered me boy!"))
                                Bukkit.broadcast(Textial.msg.parse(schematicGroup.name))
                                if (schematicGroup.name == "Platforms") {
                                    schematic.price = 0
                                }
                            }
                            addButton(row + index + 1) {
                                playSound = false
                                displayItem =
                                        makeItem(schematic.material) {
                                            named("&9${schematic.name}")
                                            setLore {
                                                line("&6Price: &e\u26C3${schematic.price}")
                                                empty()
                                                line(schematic.description)
                                            }
                                            if (schematic.enchanted) {
                                                enchant(Enchantment.LUCK_OF_THE_SEA, 1)
                                                flag(ItemFlag.HIDE_ENCHANTS)
                                            }
                                        }

                                onClick { event ->
                                    val player = event.player
                                    val playerID = player.uniqueId
                                    val currentTime = System.currentTimeMillis()

                                    val lastBuy = buyCooldowns[playerID] ?: 0L

                                    val timeSince = currentTime - lastBuy
                                    val cooldown = 15000L

                                    if (timeSince < cooldown) {
                                        val secondsLeft = ((cooldown - timeSince) / 1000L) + 1
                                        Soundial.play(player, Soundial.Fail)
                                        player.sendMessage(
                                                Textial.msg.parse(
                                                        "&cYou must wait &l${secondsLeft}s&c before pasting another structure!"
                                                )
                                        )
                                        player.closeInventory()
                                        return@onClick
                                    }

                                    player.closeInventory()
                                    val user = PlayerManager.instance.get(player) ?: return@onClick
                                    if (user.stats.coins < schematic.price) {
                                        Soundial.play(user.bukkitPlayer, Soundial.Fail)
                                        event.player.sendMessage(
                                                Textial.msg.parse(
                                                        "&cYou don't have enough coins to buy this"
                                                )
                                        )
                                        return@onClick
                                    }

                                    val result =
                                            SchematicManager.instance.pasteSchematic(
                                                    user,
                                                    schematic
                                            )
                                    if (result) {
                                        Soundial.play(user.bukkitPlayer, Soundial.Success)
                                        PlayerStatsManager.instance.removeCoins(
                                                user,
                                                schematic.price
                                        )

                                        buyCooldowns[playerID] = currentTime
                                    }
                                }
                            }
                        }
                    }
                }
    }

    override fun open(player: Player) {
        menu.open(player)
        Soundial.play(player, Soundial.UIOpen)
    }
}
