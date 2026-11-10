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
        println(event.entity)
        if (event.entityType == EntityType.TNT_MINECART) {
            val player = event.player?.let { PlayerManager.instance.get(it) }
            val entity = event.entity
            if (player != null) entity.setOwner(player.bukkitPlayer)
            if (player != null) entity.setTeam(player.team)
            println("minecart placed!")
        }

        if (event.entityType == EntityType.SULFUR_CUBE) {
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

        // For Scavenge, if there's only 1 item left, let Minecraft handle the dispense natively
        // so it clears the slot completely without desyncing or duplicating.
        if (isScavenge && hasAtLeastOne && !hasAtLeastTwo) {
            // Allow vanilla to consume the last item naturally, but we still grab team/owner info
            // to tag the entity on the next tick or via tracking, OR we can let it pass through.
            return
        }

        // Standard custom multi-item safeguard for other modes or when > 1 item exists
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

        if (owner != null) entity.setOwner(owner)
        if (team != null) entity.setTeam(team)
    }

    private fun handleSandDispense(event: BlockDispenseEvent) {
        val blockState = event.block.state.blockData
        val block = event.block.state
        if (block !is org.bukkit.block.Dispenser) return
        if (blockState !is Dispenser) return

        // 🎯 1. Find the block directly in front of the dispenser's face
        val facingBlock = block.block.getRelative(blockState.facing)

        // 🎯 2. Check if it's a full solid block (e.g., Obsidian, Cobblestone, Wood Planks,
        // Concrete)
        // Slabs, Fence Gates, Walls, Trapdoors, Water, and Air will bypass this check completely!
        if (facingBlock.type.isSolid && facingBlock.type.isOccluding) {
            // Cancel the dispense so it doesn't shoot the sand as a vanilla item drop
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
}
