package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.interfaces.BastionUpgradeInterface
import com.jeroenvdg.tntwars.managers.mapManager.BastionMapData
import de.oliver.fancynpcs.api.FancyNpcsPlugin
import de.oliver.fancynpcs.api.Npc
import de.oliver.fancynpcs.api.NpcData
import de.oliver.fancynpcs.api.events.NpcInteractEvent
import java.util.UUID
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.EntityType
import org.bukkit.event.EventHandler
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener

class FancyUpgradeNpcBridge(
    private val gamemode: Bastion
) : Listener {
    companion object {
        private const val NPC_NAME = "bastion_quartermaster"
    }

    private val activeNpcs = mutableListOf<Npc>()

    fun spawn(mapData: BastionMapData, world: World) {
        remove()
        if (!Bukkit.getPluginManager().isPluginEnabled("FancyNpcs")) return
        if (mapData.upgradeLocations.isEmpty()) return

        HandlerList.unregisterAll(this)
        Bukkit.getPluginManager().registerEvents(this, TNTWars.instance)

        val plugin = FancyNpcsPlugin.get()

        mapData.upgradeLocations.forEachIndexed { index, rawLoc ->
            val spawnLoc = Location(
                world,
                rawLoc.x,
                rawLoc.y + 1.0,
                rawLoc.z,
                rawLoc.yaw,
                rawLoc.pitch
            )

            val npcName = if (mapData.upgradeLocations.size == 1) NPC_NAME else "${NPC_NAME}_$index"
            val data = NpcData(npcName, UUID.randomUUID(), spawnLoc).apply {
                setType(EntityType.PLAYER)
                setSkin("https://i.ibb.co/LXC2WC32/Quartermaster.png")
                setDisplayName("<gold><bold>Quartermaster</bold></gold> <gray>(Right-Click)")
                setTurnToPlayer(true)
            }

            val npc = plugin.npcAdapter.apply(data)
            plugin.npcManager.registerNpc(npc)
            npc.create()
            npc.spawnForAll()
            activeNpcs.add(npc)
        }
    }

    fun remove() {
        HandlerList.unregisterAll(this)
        if (activeNpcs.isEmpty()) return

        val npcsToRemove = activeNpcs.toList()
        activeNpcs.clear()

        if (!Bukkit.getPluginManager().isPluginEnabled("FancyNpcs")) return
        val npcManager = FancyNpcsPlugin.get().npcManager
        npcsToRemove.forEach { npc ->
            npc.removeForAll()
            npcManager.removeNpc(npc)
        }
    }

    @EventHandler
    fun onNpcInteract(event: NpcInteractEvent) {
        if (!gamemode.isActive) return
        if (activeNpcs.none { it.data.name == event.npc.data.name }) return

        BastionUpgradeInterface.open(event.player)
    }
}