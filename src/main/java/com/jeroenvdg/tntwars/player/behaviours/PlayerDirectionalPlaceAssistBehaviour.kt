package com.jeroenvdg.tntwars.player.behaviours

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.gamemodes.Scavenge.Scavenge
import com.jeroenvdg.tntwars.player.PlayerBehaviour
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import com.jeroenvdg.tntwars.services.playerSettings.DispenserPlaceAssistLevel
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.block.BlockFace
import org.bukkit.block.Dispenser
import org.bukkit.block.data.Directional
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.inventory.ItemStack
import kotlin.math.min
import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.datacomponent.item.SulfurCubeContent

class PlayerDirectionalPlaceAssistBehaviour(user: TNTWarsPlayer) : PlayerBehaviour(user) {
    override fun onActivate() {
        user.onBlockPlaced += ::handleBlockPlaced
    }

    override fun onDeactivate() {
        user.onBlockPlaced -= ::handleBlockPlaced
    }

    private fun handleBlockPlaced(event: BlockPlaceEvent) {
        val block = event.block
        val player = event.player
        val itemInHand = event.itemInHand
        
        val specialBlocks = setOf(
            Material.YELLOW_CONCRETE, 
            Material.RED_CONCRETE, 
            Material.WHITE_CONCRETE,
            Material.SULFUR
        )
            
        val itemType = itemInHand.type
        val isConcrete = itemType in specialBlocks
        
        // 1. Exit early if it isn't a custom concrete block or a vanilla dispenser
        if (!isConcrete && itemType != Material.DISPENSER) return

        // 2. Capture custom display names safely from the item stack meta synchronously
        val itemMeta = itemInHand.itemMeta
        val itemDisplayName = itemMeta?.displayName()

        // 3. Mutate block type immediately so the server allocates the Tile Entity frame this tick
        if (isConcrete) {
            block.type = Material.DISPENSER
        }

        // 4. Cache spatial metrics before the event context tears down
        val playerFacing = player.facing
        val playerPos = player.location.clone()
        val blockAgainstFace = event.blockAgainst.getFace(event.block)

        // 5. Defer complex property and data injection to tick N+1
        Bukkit.getScheduler().runTask(TNTWars.instance, Runnable {
            // Fetch the block state once. It is guaranteed to be a Dispenser block now.
            val blockState = block.state as? Dispenser ?: return@Runnable
            val blockData = blockState.blockData
            if (blockData !is Directional) return@Runnable

            // --- PLACEMENT ASSIST ENGINE ---
            var appliedCustomRotation = false
            
            val assistLevel = user.settings.dispenserAssistLevel
            val shouldAssist = when (assistLevel) {
                DispenserPlaceAssistLevel.None -> false
                DispenserPlaceAssistLevel.ShiftOnly -> player.isSneaking
                DispenserPlaceAssistLevel.Full -> true
            }

            if (shouldAssist) {
                val blockPos = blockState.location
                val dirToPlayer = playerPos.toBlockLocation().toVector().subtract(blockPos.toVector())
                
                var verticalCheck = dirToPlayer.y
                if (verticalCheck == -1.0 && blockAgainstFace == BlockFace.UP) {
                    verticalCheck = 0.0
                }

                if (verticalCheck == 0.0 && dirToPlayer.length() == 1.0) {
                    if (dirToPlayer.x == 1.0) {
                        blockData.facing = BlockFace.EAST
                    } else if (dirToPlayer.x == -1.0) {
                        blockData.facing = BlockFace.WEST
                    } else if (dirToPlayer.z == 1.0) {
                        blockData.facing = BlockFace.SOUTH
                    } else {
                        blockData.facing = BlockFace.NORTH
                    }
                    appliedCustomRotation = true
                } else {
                    val pitch = playerPos.pitch
                    val yaw = (player.yaw + 180 + 45) % 360
                    val yDiv = blockPos.y - playerPos.y

                    if (pitch > 65 && yDiv > -.2f) {
                        blockData.facing = BlockFace.UP
                    } else if (pitch > 45 && yDiv < -.1999f) {
                        blockData.facing = BlockFace.UP
                    } else if (pitch < -45) {
                        blockData.facing = BlockFace.DOWN
                    } else if (yaw < 90) {
                        blockData.facing = BlockFace.SOUTH
                    } else if (yaw < 180) {
                        blockData.facing = BlockFace.WEST
                    } else if (yaw < 270) {
                        blockData.facing = BlockFace.NORTH
                    } else {
                        blockData.facing = BlockFace.EAST
                    }
                    appliedCustomRotation = true
                }
            }

            if (!appliedCustomRotation && isConcrete) {
                blockData.facing = playerFacing.oppositeFace
            }
            
            blockState.blockData = blockData
        
            // --- NAMING EVALUATION ---
            val isSand = itemType == Material.YELLOW_CONCRETE || itemDisplayName == Textial.deserialize("&eSand Dispenser")
            val isMinecart = itemType == Material.RED_CONCRETE || itemDisplayName == Textial.deserialize("&cTNT Minecart Dispenser")
            val isSulfur = itemType == Material.SULFUR || itemDisplayName == Textial.deserialize("&eSulfur Cube Dispenser")

            if (isSand) {
                blockState.customName(Textial.deserialize("&eSand Dispenser"))
            } else if (isMinecart) {
                blockState.customName(Textial.deserialize("&cTNT Minecart Dispenser"))
            } else {
                blockState.customName(Textial.deserialize("&7TNT Dispenser"))
            }

            // --- INVENTORY INJECTION ---
            // FIXED: Targeted snapshotInventory so items survive the upcoming state flush
            val inv = blockState.snapshotInventory
            
            var tntToAdd = TNTWars.instance.config.gameConfig.tntInDispenser
            val map = GameManager.instance.activeMap
            if (map.tntCount >= 0) {
                tntToAdd = map.tntCount
            }

            if (GameManager.instance.activeGamemode !is Scavenge) {
                if (isSand) {
                    while (tntToAdd > 0) {
                        val stackSize = min(tntToAdd, 64)
                        inv.addItem(ItemStack(Material.SAND, stackSize))
                        tntToAdd -= stackSize
                    }
                } else if (isMinecart) {
                    val item = ItemStack(Material.TNT_MINECART)
                    item.editMeta { it.setMaxStackSize(16) }
                    item.amount = 16
                    inv.addItem(item)
                } else if (isSulfur) {
                    while (tntToAdd > 0) {
                        val stackSize = min(tntToAdd, 64)
                        inv.addItem(ItemStack(Material.SULFUR_CUBE_SPAWN_EGG, stackSize))
                        tntToAdd -= stackSize
                    }
                } else {
                    while (tntToAdd > 0) {
                        val stackSize = min(tntToAdd, 64)
                        inv.addItem(ItemStack(Material.TNT, stackSize))
                        tntToAdd -= stackSize
                    }
                }
            }

            // --- UNIFIED FLUSH ---
            // Overrides the block, applying blockData, customName, and inventory items cleanly all at once.
            // applyPhysics is set to false to avoid firing redstone wire checking during mutation.
            blockState.update(true, false)
        })
    }
}