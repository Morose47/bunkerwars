package com.jeroenvdg.tntwars.game.gamemodes.Siege

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.game.Team
import java.util.UUID
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.bukkit.Bukkit
import org.bukkit.Color
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.entity.BlockDisplay
import org.bukkit.entity.Entity
import org.bukkit.entity.EntityType
import org.bukkit.plugin.java.JavaPlugin

class LastStand(
    private val radiusSq: Double,
    private val triggerSeconds: Int = 10,
    private val exitGraceMs: Long = 2_000L,
    private val showVerticalBounds: Boolean = true
) {
    var isContestOvertimeActive: Boolean = false
        private set

    private var contestLastInsideMs: Long = 0L
    private val zoneMarkers = mutableListOf<Entity>()
    private var renderedForContest: Boolean? = null

    fun reset() {
        isContestOvertimeActive = false
        contestLastInsideMs = 0L
        clearZoneIndicator()
    }

    fun hasAttackerInCoreRoom(core: Core?): Boolean {
        val activeCore = core ?: return false
        if (activeCore.isDestroyed) return false
        val coreLoc = activeCore.location

        return Team.Red.usersInTeam().any { user ->
            val p = user.bukkitPlayer
            p.isOnline &&
                !p.isDead &&
                p.gameMode != GameMode.SPECTATOR &&
                p.world == coreLoc.world &&
                p.location.distanceSquared(coreLoc) <= radiusSq
        }
    }

    fun shouldHoldMatchTimerForContest(
        core: Core?,
        isGracePeriodActive: Boolean,
        timeLeft: Int,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (core == null || isGracePeriodActive || core.isDestroyed) {
            isContestOvertimeActive = false
            contestLastInsideMs = 0L
            return false
        }

        val attackerInside = hasAttackerInCoreRoom(core)

        if (attackerInside) {
            contestLastInsideMs = nowMs
            if (timeLeft <= triggerSeconds || isContestOvertimeActive) {
                if (!isContestOvertimeActive) {
                    isContestOvertimeActive = true
                    Bukkit.broadcast(
                        Textial.info.format(
                            "&6&lLAST STAND! &7An &cattacker &7is contesting the core room, the game will not end until all &cattackers &7are out of the core room!"
                            )
                        )
                    Soundial.playAll(Soundial.LastStand, 1f)
                }
                return true
            }
            return false
        }

        if (isContestOvertimeActive) {
            if (nowMs - contestLastInsideMs < exitGraceMs) {
                return true
            }
            isContestOvertimeActive = false
            contestLastInsideMs = 0L
            Bukkit.broadcast(
                Textial.info.format(
                    "&9&lThe Defenders have stopped the &c&lAttackers' &9&llast stand!"
                )
            )
        }

        return false
    }

    fun updateZoneIndicator(
        core: Core?,
        isGracePeriodActive: Boolean,
        timeLeft: Int,
        activePlayerUuids: Set<UUID>
    ) {
        val showBoundary =
            core != null &&
                !core.isDestroyed &&
                !isGracePeriodActive &&
                (isContestOvertimeActive || timeLeft <= triggerSeconds)

        if (!showBoundary) {
            if (zoneMarkers.isNotEmpty()) {
                clearZoneIndicator()
            }
            return
        }

        val coreLoc = core!!.location
        val world = coreLoc.world ?: return

        if (zoneMarkers.isEmpty() || renderedForContest != isContestOvertimeActive) {
            spawnZoneRing(world, coreLoc, isContestOvertimeActive, activePlayerUuids)
            renderedForContest = isContestOvertimeActive
        }
    }

    private fun spawnBlockMarker(
        world: World,
        x: Double,
        y: Double,
        z: Double,
        material: Material,
        glowColor: Color,
        scaleX: Float,
        scaleY: Float,
        scaleZ: Float,
        plugin: JavaPlugin,
        activePlayerUuids: Set<UUID>
    ) {
        val loc = Location(world, x, y, z)
        val display =
            (world.spawnEntity(loc, EntityType.BLOCK_DISPLAY) as? BlockDisplay)?.apply {
                block = Bukkit.createBlockData(material)
                isGlowing = true
                glowColorOverride = glowColor
                viewRange = 64.0f
                transformation =
                    transformation.apply {
                        scale.set(scaleX, scaleY, scaleZ)
                        translation.set(-scaleX * 0.5f, 0.0f, -scaleZ * 0.5f)
                    }
            } ?: return

        for (online in Bukkit.getOnlinePlayers()) {
            if (online.uniqueId !in activePlayerUuids) {
                online.hideEntity(plugin, display)
            }
        }
        zoneMarkers.add(display)
    }

    private fun spawnZoneRing(
        world: World,
        coreLoc: Location,
        contested: Boolean,
        activePlayerUuids: Set<UUID>
    ) {
        clearZoneIndicator()

        val plugin = JavaPlugin.getProvidingPlugin(LastStand::class.java)
        val radius = sqrt(radiusSq)
        val segments = 32
        val centerX = coreLoc.blockX + 0.5
        val centerY = coreLoc.blockY.toDouble()
        val centerZ = coreLoc.blockZ + 0.5

        val ringMaterial =
            if (contested) Material.ORANGE_STAINED_GLASS else Material.RED_STAINED_GLASS
        val ringGlow = if (contested) Color.ORANGE else Color.RED

        // 1. Floor ring at core Y
        for (i in 0 until segments) {
            val angle = (2.0 * Math.PI * i) / segments
            val x = centerX + radius * cos(angle)
            val z = centerZ + radius * sin(angle)
            spawnBlockMarker(
                world = world,
                x = x,
                y = centerY,
                z = z,
                material = ringMaterial,
                glowColor = ringGlow,
                scaleX = 0.25f,
                scaleY = 0.25f,
                scaleZ = 0.25f,
                plugin = plugin,
                activePlayerUuids = activePlayerUuids
            )
        }

        // 2. Big top & bottom cap plates showing exact minY and maxY at a glance
        if (showVerticalBounds) {
            val minY = centerY - radius
            val maxY = centerY + radius
            val span = (radius * 2.0).toFloat()

            // Big ceiling plate at maxY (cyan/lime contrast)
            spawnBlockMarker(
                world = world,
                x = centerX,
                y = maxY,
                z = centerZ,
                material = Material.LIME_STAINED_GLASS,
                glowColor = Color.LIME,
                scaleX = span,
                scaleY = 0.25f,
                scaleZ = span,
                plugin = plugin,
                activePlayerUuids = activePlayerUuids
            )

            // Big floor plate at minY (purple/magenta contrast)
            spawnBlockMarker(
                world = world,
                x = centerX,
                y = minY,
                z = centerZ,
                material = Material.PURPLE_STAINED_GLASS,
                glowColor = Color.PURPLE,
                scaleX = span,
                scaleY = 0.25f,
                scaleZ = span,
                plugin = plugin,
                activePlayerUuids = activePlayerUuids
            )

            // Corner/edge vertical posts connecting minY to maxY so the height box reads in 3D
            val postHeight = span
            val postOffsets =
                listOf(
                    radius to 0.0,
                    -radius to 0.0,
                    0.0 to radius,
                    0.0 to -radius
                )
            for ((dx, dz) in postOffsets) {
                spawnBlockMarker(
                    world = world,
                    x = centerX + dx,
                    y = minY,
                    z = centerZ + dz,
                    material = ringMaterial,
                    glowColor = ringGlow,
                    scaleX = 0.2f,
                    scaleY = postHeight,
                    scaleZ = 0.2f,
                    plugin = plugin,
                    activePlayerUuids = activePlayerUuids
                )
            }
        }
    }

    fun clearZoneIndicator() {
        zoneMarkers.forEach { marker ->
            if (marker.isValid) {
                marker.remove()
            }
        }
        zoneMarkers.clear()
        renderedForContest = null
    }
}