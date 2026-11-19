package com.jeroenvdg.tntwars.listeners

import com.jeroenvdg.minigame_utilities.intersects
import com.jeroenvdg.tntwars.EventBus
import com.jeroenvdg.tntwars.TNTSpawnEvent
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.MatchEndReason
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.Scavenge.Scavenge
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getOwner
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getOwnerAsPlayer
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getTeam
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.hasOwner
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.hasTeam
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.removeOwner
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.removeTeam
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.setOwner
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.setTeam
import com.jeroenvdg.tntwars.player.PlayerManager
import com.sk89q.worldedit.bukkit.BukkitAdapter
import io.papermc.paper.math.BlockPosition
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.block.data.Rail
import org.bukkit.block.data.type.Dispenser
import org.bukkit.entity.EntityType
import org.bukkit.entity.FallingBlock
import org.bukkit.entity.TNTPrimed
import org.bukkit.entity.SulfurCube
import org.bukkit.entity.minecart.ExplosiveMinecart
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockDispenseEvent
import org.bukkit.event.block.TNTPrimeEvent
import org.bukkit.event.entity.EntityPlaceEvent
import org.bukkit.event.entity.EntitySpawnEvent
import org.bukkit.event.entity.ItemSpawnEvent
import org.bukkit.plugin.Plugin
import org.bukkit.util.Vector
import kotlin.math.round
import org.bukkit.event.player.PlayerInteractEvent
import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.datacomponent.item.SulfurCubeContent
import org.bukkit.inventory.ItemStack
import java.util.UUID


@Suppress("UnstableApiUsage")
class TNTSpawnListener(val plugin: Plugin) : Listener {

    private val tntPrimeOwnerMap: HashMap<BlockPosition, String> = HashMap()
    private val tntPrimeTeamMap: HashMap<BlockPosition, Team> = HashMap()

    init {
        EventBus.onMatchEnded += ::handleMatchEnded
    }

    @EventHandler
    private fun onBlockDispense(event: BlockDispenseEvent) {
        val dispensedItem = event.item

        if (dispensedItem.type == Material.TNT) {
            if (event.velocity.x == round(event.velocity.x)) {
                event.isCancelled = true
                return
            }

            handleTNTDispense(event)
        }
        if (dispensedItem.type == Material.SAND) {
            handleSandDispense(event)
        }
        if (dispensedItem.type == Material.TNT_MINECART) {
            handleTNTMinecartDispense(event)
        }

        if (dispensedItem.type == Material.SULFUR_CUBE_SPAWN_EGG) {
            handleSulfurCubeDispense(event)
        }
    }

    @EventHandler
    private fun handleUnknownItems(event: ItemSpawnEvent) {
        event.entity.remove()
    }

    @EventHandler
    private fun onEntityIgnite(event: TNTPrimeEvent) {
        val block = event.block

        val owner =
                if (event.primingEntity != null && event.primingEntity!!.hasOwner()) {
                    event.primingEntity!!.getOwner()!!
                } else {
                    block.getOwner()
                }

        val team =
                if (event.primingEntity != null && event.primingEntity!!.hasTeam()) {
                    event.primingEntity!!.getTeam()!!
                } else {
                    block.getTeam() ?: tryGetTeam(block.location)
                }

        val map = GameManager.instance.activeMap
        val vector = BukkitAdapter.adapt(block.location).toBlockPoint()

        val isProtected =
                map.protectedRegions.any { mapRegion -> mapRegion.region?.contains(vector) == true }

        if (isProtected) {
            event.isCancelled = true
            block.getOwnerAsPlayer()
                    ?.sendMessage(
                            Component.text("You cannot ignite TNT during grace period!")
                                    .color(NamedTextColor.RED)
                    )
        }

        val e = TNTSpawnEvent(team, owner)
        EventBus.onTNTSpawnEvent.invoke(e)
        if (e.isCancelled) {
            event.isCancelled = true
            return
        }

        block.removeOwner()
        block.removeTeam()

        val point = event.block.location.toCenterLocation().toBlock()
        if (owner != null) tntPrimeOwnerMap[point] = owner
        if (team != null) tntPrimeTeamMap[point] = team
    }

    @EventHandler
    fun onPlayerInteract(event: PlayerInteractEvent) {
        if (!event.action.isRightClick) return
        val item = event.item ?: return
        if (item.type != Material.SULFUR_CUBE_SPAWN_EGG) return

        val player = PlayerManager.instance.get(event.player) ?: return
        val clickedBlock = event.clickedBlock ?: return
        
        // Calculate the exact target block where the bucket contents empty
        val targetBlock = clickedBlock.getRelative(event.blockFace)

        event.isCancelled = true

        val sulfurCube = targetBlock.location.world.spawn(targetBlock.location, SulfurCube::class.java)
        sulfurCube.setEquipped(ItemStack(Material.TNT, 1))

        sulfurCube.setOwner(player.bukkitPlayer.uniqueId.toString())
        sulfurCube.setTeam(player.team)
        
        // Remove only 1 from the stack in hand
        if (item.amount > 1) {
            item.amount -= 1
        } else {
            player.bukkitPlayer.inventory.setItem(event.hand ?: org.bukkit.inventory.EquipmentSlot.HAND, null)
        }
    }

    @EventHandler
    private fun onEntitySpawn(event: EntitySpawnEvent) {
        val entity = event.entity

        if (entity !is TNTPrimed) return
        val location = entity.location.toCenterLocation().toBlock()

        val map = GameManager.instance.activeMap
        if (map.fuseTicks >= 0) {
            entity.fuseTicks = map.fuseTicks
        }

        val owner = tntPrimeOwnerMap.remove(location)
        val team = tntPrimeTeamMap.remove(location)

        if (owner != null) entity.setOwner(owner)
        if (team != null) entity.setTeam(team)
    }
    
    @EventHandler
    fun onMinecartPlace(event: EntityPlaceEvent) {
        if (event.entityType == EntityType.TNT_MINECART) {
            val player = event.player?.let { PlayerManager.instance.get(it) }
            val entity = event.entity
            if (player != null) entity.setOwner(player.bukkitPlayer)
            if (player != null) entity.setTeam(player.team)
        }
    }

    private fun tryGetTeam(location: Location): Team? {
        for (teamData in GameManager.instance.activeMap.teamRegions) {
            val region = teamData.value
            if (!region.intersects(location)) continue
            return teamData.key
        }
        return null
    }

    private fun handleMatchEnded(reason: MatchEndReason) {
        tntPrimeTeamMap.clear()
        tntPrimeOwnerMap.clear()
    }

    private fun handleTNTDispense(event: BlockDispenseEvent) {
        val blockState = event.block.state.blockData
        val block = event.block.state
        if (block !is org.bukkit.block.Dispenser) return
        if (blockState !is Dispenser) return

        val isScavenge = GameManager.instance.activeGamemode is Scavenge
        val hasAtLeastTwo = block.inventory.containsAtLeast(event.item, 2)
        val hasAtLeastOne = block.inventory.containsAtLeast(event.item, 1)

        if (isScavenge && hasAtLeastOne && !hasAtLeastTwo) {
            return
        }

        if (!hasAtLeastTwo) {
            event.isCancelled = true
            return
        }

        event.isCancelled = true

        val owner = block.getOwner()
        var team = block.getTeam()

        if (team == null) {
            team = tryGetTeam(block.location)
            if (team != null) block.setTeam(team)
        }

        val e = TNTSpawnEvent(team, owner)
        EventBus.onTNTSpawnEvent.invoke(e)
        if (e.isCancelled) {
            return
        }

        block.inventory.removeItem(event.item)

        val newLoc =
                event.block.location.clone().add(0.5, 0.0, 0.5).add(blockState.facing.direction)
        val entity = newLoc.block.world.spawnEntity(newLoc, EntityType.TNT)

        if (owner != null) {
            val ownerPlayer = PlayerManager.instance.get(block.getOwnerAsPlayer())
            if (ownerPlayer!!.testRoundTimerOn) {
                ownerPlayer.stopSelfTimer()
            }
            
            entity.setOwner(owner)
        }
        if (team != null) entity.setTeam(team)
    }

    private fun handleSandDispense(event: BlockDispenseEvent) {
        val blockState = event.block.state.blockData
        val block = event.block.state
        if (block !is org.bukkit.block.Dispenser) return
        if (blockState !is Dispenser) return

        val facingBlock = block.block.getRelative(blockState.facing)

        if (facingBlock.type.isSolid && facingBlock.type.isOccluding) {
            event.isCancelled = true
            return
        }

        event.isCancelled = true
        if (!block.inventory.containsAtLeast(event.item, 2)) {
            return
        }

        block.inventory.removeItem(event.item)
        val loc = block.location.add(blockState.facing.direction)
        loc.add(Vector(.5, 0.0, .5))
        val entity = loc.world.spawn(loc, FallingBlock::class.java)
        entity.blockData = Material.SAND.createBlockData()
    }

    private fun handleTNTMinecartDispense(event: BlockDispenseEvent) {
        val blockState = event.block.state.blockData
        val block = event.block.state
        if (block !is org.bukkit.block.Dispenser) return
        if (blockState !is Dispenser) return

        event.isCancelled = true
        if (!block.inventory.containsAtLeast(event.item, 2)) {
            return
        }

        val owner = block.getOwner()
        var team = block.getTeam()

        if (team == null) {
            team = tryGetTeam(block.location)
            if (team != null) block.setTeam(team)
        }

        val loc = block.location.add(blockState.facing.direction)
        if (loc.block.blockData !is Rail) return
        block.inventory.removeItem(event.item)
        loc.add(Vector(.5, 0.0, .5))
        val entity = loc.world.spawn(loc, ExplosiveMinecart::class.java)
        if (owner != null) entity.setOwner(owner)
        if (team != null) entity.setTeam(team)
    }

    private fun handleSulfurCubeDispense(event: BlockDispenseEvent) {
        val blockState = event.block.state.blockData
        val block = event.block.state
        if (block !is org.bukkit.block.Dispenser) return
        if (blockState !is Dispenser) return

        event.isCancelled = true
        if (!block.inventory.containsAtLeast(event.item, 2)) {
            return
        }

        val owner = block.getOwner()
        var team = block.getTeam()

        if (team == null) {
            team = tryGetTeam(block.location)
            if (team != null) block.setTeam(team)
        }

        val loc = block.location.add(blockState.facing.direction)
        block.inventory.removeItem(event.item)
        loc.add(Vector(.5, 0.0, .5))
        val sulfurCube = loc.world.spawn(loc, SulfurCube::class.java)
        sulfurCube.setEquipped(ItemStack(Material.TNT, 1))

        if (owner != null) sulfurCube.setOwner(owner)
        if (team != null) sulfurCube.setTeam(team)        
    }
}