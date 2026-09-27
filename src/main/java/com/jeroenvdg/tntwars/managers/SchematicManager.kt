package com.jeroenvdg.tntwars.managers

import com.jeroenvdg.tntwars.Schematic
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.setOwner
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.setTeam
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.intersects
import com.jeroenvdg.minigame_utilities.isInsideIgnoreBottom
import com.sk89q.worldedit.bukkit.BukkitAdapter
import com.sk89q.worldedit.extent.clipboard.Clipboard
import com.sk89q.worldedit.math.transform.AffineTransform
import com.sk89q.worldedit.regions.CuboidRegion
import org.bukkit.Material
import org.bukkit.block.BlockFace
import org.bukkit.plugin.java.JavaPlugin
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.TypeDescription
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.Constructor
import com.sk89q.worldedit.math.BlockVector3
import kotlin.math.floor
import java.io.File

class SchematicManager(val plugin: JavaPlugin) {
    private val yaml: Yaml

    var groups = emptyArray<SchematicGroup>(); private set

    companion object {
        val instance get() = TNTWars.instance.schematicManager
    }

    init {
        val constructor = Constructor(SchematicConfig::class.java, LoaderOptions())
        val description = TypeDescription(SchematicConfig::class.java)
        description.addPropertyParameters("groups", SchematicGroup::class.java)
        description.addPropertyParameters("groups.schematics", TNTWarsSchematic::class.java)

        constructor.addTypeDescription(description)
        yaml = Yaml(constructor)
        load()
    }

    fun save() {
        val file = File(plugin.dataFolder, "shop.yml")
        val config = SchematicConfig()
        config.groups = groups
        yaml.dump(config, file.writer())
    }

    fun load() {
        val file = File(plugin.dataFolder, "shop.yml")
        if (!file.exists()) {
            file.createNewFile()
            if (!file.exists()) throw Exception("File '${file.absolutePath}' could not be created")
            save()
        }

        val config = yaml.loadAs(file.reader(), SchematicConfig::class.java)
        groups = config.groups
    }

    fun pasteSchematic(user: TNTWarsPlayer, schematic: TNTWarsSchematic, sendFeedback: Boolean = true): Boolean {
        val player = user.bukkitPlayer
        if (user.team.isSpectatorTeam) {
            if (sendFeedback) player.sendMessage(Textial.msg.parse("&cYou must join the game to paste schematics"))
            return false
        }

        val clipboard = schematic.clipboard
        if (clipboard == null) {
            player.sendMessage(Textial.msg.parse("&cSchematic &lWAS NOT FOUND"))
            return false
        }

        var transform = AffineTransform()
        val spawnPoint = BukkitAdapter.adapt(player.location).toBlockPoint()
        var finalSpawnPoint = spawnPoint 

        // --- EXACT AXIS ROTATION & CENTERING FOR EAST/WEST MAPS ---
        if (schematic.name.contains("wall", ignoreCase = true) || schematic.name.contains("sponge", ignoreCase = true)) {
            val facing = player.facing
            
            // 1. Direct alignment mapping matching your East/West team layout
            val degrees = when (facing) {
                BlockFace.EAST  -> 0.0   // Matches native file orientation perfectly
                BlockFace.SOUTH -> 90.0  // Turns to run East/West
                BlockFace.WEST  -> 180.0 // Flips front/back orientation for the opposite team
                BlockFace.NORTH -> 270.0 // Turns to run East/West
                else -> 0.0
            }
            transform = transform.rotateY(degrees)

            // 2. Calculate the exact structural center of the schematic
            val region = clipboard.region
            val origin = clipboard.origin
            val minRel = region.minimumPoint.subtract(origin).toVector3()
            val maxRel = region.maximumPoint.subtract(origin).toVector3()
            
            // Adjust for full block bounds volume (+1.0)
            val centerRel = minRel.add(maxRel).add(1.0, 1.0, 1.0).multiply(0.5)
            val rotatedCenter = transform.apply(centerRel)

            // 3. Set our target grid center (3 blocks directly ahead of the player)
            val forwardBuffer = 1
            val targetCenterX = spawnPoint.x + (facing.modX * forwardBuffer) + 0.5
            val targetCenterZ = spawnPoint.z + (facing.modZ * forwardBuffer) + 0.5

            // 4. Offset the final paste point so the wall's center snaps onto our target coordinates
            val adjX = floor(targetCenterX - rotatedCenter.x).toInt()
            val adjZ = floor(targetCenterZ - rotatedCenter.z).toInt()
            
            finalSpawnPoint = BlockVector3.at(adjX, spawnPoint.y, adjZ)
            
        } else {
            // Default cannon behavior: Flip 180 degrees if on Red Team
            if (user.team == Team.Red) transform = transform.rotateY(180.0)
        }

        // --- WORLDEDIT BOUNDS VALIDATION & PASTING ---
        val region = clipboard.region
        val origin = clipboard.origin

        val a = transform.apply(region.minimumPoint.subtract(origin).toVector3()).add(finalSpawnPoint.toVector3())
        val b = transform.apply(region.maximumPoint.subtract(origin).toVector3()).add(finalSpawnPoint.toVector3())

        val bounds = CuboidRegion(a.toBlockPoint(), b.toBlockPoint())
        val map = GameManager.instance.activeMap
        if (!bounds.isInsideIgnoreBottom(map.teamRegions[user.team]!!)) {
            if (sendFeedback) player.sendMessage(Textial.msg.parse("&cThe structure must be fully on your side"))
            return false
        }
        if (map.protectedRegions.any { it.region!!.intersects(bounds) }) {
            if (sendFeedback) player.sendMessage(Textial.msg.parse("&cThe structure overlaps with protected areas"))
            return false
        }

        val weWorld = BukkitAdapter.adapt(player.world)
        val bannedMaterials = arrayOf(BukkitAdapter.asBlockType(Material.DISPENSER), BukkitAdapter.asBlockType(Material.REDSTONE_WIRE))
        if (bounds.any { val blockType = weWorld.getBlock(it).blockType; bannedMaterials.any { it == blockType } }) {
            if (sendFeedback) player.sendMessage(Textial.msg.parse("&cThe structure is overlapping an existing structure"))
            return false
        }

        // Paste at the freshly re-centered coordinates
        clipboard.paste(weWorld, finalSpawnPoint, false, true, transform)

        val world = player.world
        for (blockPoint in bounds) {
            val block = world.getBlockAt(blockPoint.x, blockPoint.y, blockPoint.z)
            val type = block.type
            if (type != Material.TNT && type != Material.DISPENSER) continue
            block.setOwner(player)
            block.setTeam(user.team)
        }
        return true
        }
}

class SchematicConfig {
    var groups = emptyArray<SchematicGroup>()
}

class SchematicGroup() {

    var name = ""
    var description = ""
    var schematics = emptyArray<TNTWarsSchematic>()

    fun isReady(): Boolean {
        return name.isNotBlank() && schematics.any { it.isReady() }
    }
}

class TNTWarsSchematic() {

    var name: String = ""
    var description = ""
    var schematic: String = ""
    var price: Int = -1
    var material = Material.TNT
    var enchanted = false

    val clipboard: Clipboard?
        get() {
            return Schematic.get(schematic)
        }

    fun isReady(): Boolean {
        return name.isNotBlank() && clipboard != null && price > 0
    }
}