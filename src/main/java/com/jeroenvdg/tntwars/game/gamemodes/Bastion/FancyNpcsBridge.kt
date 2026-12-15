package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.interfaces.ADUpgradeInterface
import com.jeroenvdg.tntwars.managers.mapManager.BastionMapData
import de.oliver.fancynpcs.api.FancyNpcsPlugin
import de.oliver.fancynpcs.api.NpcData
import de.oliver.fancynpcs.api.Npc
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
        private const val NPC_NAME = "ad_quartermaster"
    }

    private var activeNpc: Npc? = null

    fun spawn(mapData: BastionMapData, world: World) {
        remove()
        if (!Bukkit.getPluginManager().isPluginEnabled("FancyNpcs")) return

        val rawLoc = mapData.upgradeLocation ?: return
        val spawnLoc = Location(world, rawLoc.x, rawLoc.y + 1, rawLoc.z, rawLoc.yaw, rawLoc.pitch)

        Bukkit.getPluginManager().registerEvents(this, TNTWars.instance)

        val data = NpcData(NPC_NAME, UUID.randomUUID(), spawnLoc).apply {
            setType(EntityType.PLAYER)
            setSkin("https://i.ibb.co/LXC2WC32/Quartermaster.png")
            setDisplayName("<gold><bold>Quartermaster</bold></gold> <gray>(Right-Click)")
            setTurnToPlayer(true)
        }

        val npc = FancyNpcsPlugin.get().npcAdapter.apply(data)
        FancyNpcsPlugin.get().npcManager.registerNpc(npc)
        npc.create()
        npc.spawnForAll()
        activeNpc = npc
    }

    fun remove() {
        HandlerList.unregisterAll(this)
        val npc = activeNpc ?: return
        activeNpc = null

        if (!Bukkit.getPluginManager().isPluginEnabled("FancyNpcs")) return
        npc.removeForAll()
        FancyNpcsPlugin.get().npcManager.removeNpc(npc)
    }

    @EventHandler
    fun onNpcInteract(event: NpcInteractEvent) {
        if (!gamemode.isActive) return
        val currentNpc = activeNpc ?: return
        if (event.npc.data.name != currentNpc.data.name) return

        ADUpgradeInterface.open(event.player)
    }
}