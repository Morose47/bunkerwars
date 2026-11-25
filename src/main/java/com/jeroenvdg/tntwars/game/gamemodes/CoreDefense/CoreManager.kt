package com.jeroenvdg.tntwars.game.gamemodes.CoreDefense

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.EventBus
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.MatchEndReason
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getOwner
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getOwnerAsPlayer
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getTeam
import com.jeroenvdg.tntwars.managers.mapManager.CoreDefenseMapData
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.jeroenvdg.tntwars.managers.mapManager.GamemodeMapData
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.player.gameContexts.CoreDamageContext
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.FluidCollisionMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.World
import org.bukkit.boss.BarColor
import org.bukkit.boss.BarStyle
import org.bukkit.boss.BossBar
import org.bukkit.entity.BlockDisplay
import org.bukkit.entity.Player
import org.bukkit.entity.TNTPrimed
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockPistonExtendEvent
import org.bukkit.event.block.BlockPistonRetractEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.scheduler.BukkitTask
import org.bukkit.scoreboard.Scoreboard
import org.bukkit.util.Vector

enum class CoreType(val material: Material, val displayName: String) {
    RED_CORE(Material.RED_STAINED_GLASS, "&c&lRed Core"),
    BLUE_CORE(Material.BLUE_STAINED_GLASS, "&9&lBlue Core")
}

class Core(val type: CoreType, val team: Team, val location: Location) {
    var health: Int = 100
        private set

    var maxHealth: Int = 100

    var glowEntity: BlockDisplay? = null
    var lastDamageTime: Long = 0L
    var lastDirectHitTime: Long = 0L

    val isDestroyed: Boolean
        get() = health <= 0

    fun takeDamage(amount: Int): Boolean {
        if (isDestroyed) return false
        health = (health - amount).coerceAtLeast(0)

        if (isDestroyed) {
            glowEntity?.remove()
        }
        return true
    }

    fun getStatus(): String {
        return when {
            isDestroyed -> "&4&lDESTROYED"
            health < 40 -> "&c&lCRITICAL"
            health < 75 -> "&e&lDAMAGED"
            health < 100 -> "&2&lSECURE"
            else -> "&a&lINTACT"
        }
    }

    fun heal(amount: Int) {
        if (isDestroyed) return
        health = (health + amount).coerceAtMost(100)
    }

    fun setHealth(amount: Int) {
        if (amount > maxHealth) {
            maxHealth = amount
        }

        health = amount
    }
}

class CoreManager(val parent: CoreDefense) : Listener {
    var redCore: Core? = null
    var blueCore: Core? = null

    private var redBar: BossBar? = null
    private var blueBar: BossBar? = null

    val corePositions = HashMap<Vector, Core>()
    private val DAMAGE_COOLDOWN_MS = 5000L
    private val DIRECT_HIT_COOLDOWN_MS = 1000L
    private var trackingTask: BukkitTask? = null

    fun setup(map: TNTWarsMap, world: World) {
        val coreData = map.modeData<CoreDefenseMapData>()
            ?: throw IllegalArgumentException("Map is missing CoreDefenseMapData!")
        val redLoc = coreData.redCoreLocation?.toLocation(world)
            ?: throw IllegalArgumentException("Red Core location is missing from map config!")
        val blueLoc = coreData.blueCoreLocation?.toLocation(world)
            ?: throw IllegalArgumentException("Blue Core location is missing from map config!")

        // Force core locations to align to block boundaries so there is no decimal drift
        val red = Core(CoreType.RED_CORE, Team.Red, redLoc.toBlockLocation())
        val blue = Core(CoreType.BLUE_CORE, Team.Blue, blueLoc.toBlockLocation())

        this.redCore = red
        this.blueCore = blue

        corePositions.clear()
        corePositions[Vector(red.location.blockX, red.location.blockY, red.location.blockZ)] = red
        corePositions[Vector(blue.location.blockX, blue.location.blockY, blue.location.blockZ)] = blue

        redBar = Bukkit.createBossBar("", BarColor.RED, BarStyle.SOLID)
        blueBar = Bukkit.createBossBar("", BarColor.BLUE, BarStyle.SOLID)

        updateBossBarValues()
        setupCoreGlowOutlines(world)
        startDirectImpactTracker(world)
    }

    fun cleanup() {
        redBar?.removeAll()
        blueBar?.removeAll()

        redBar = null
        blueBar = null

        trackingTask?.cancel()
        trackingTask = null

        redCore?.glowEntity?.remove()
        blueCore?.glowEntity?.remove()
    }

    fun updatePlayerVisibility(player: Player) {
        redBar?.removePlayer(player)
        blueBar?.removePlayer(player)

        if (!parent.showBossBars) return

        if (redCore?.isDestroyed == false) redBar?.addPlayer(player)
        if (blueCore?.isDestroyed == false) blueBar?.addPlayer(player)
    }

    private fun calculateExplosionDamage(distance: Double): Int {
        val maxRadius = 8.0
        val maxDamage = 21.0
        val minDamage = 6.0

        val calculatedDamage = maxDamage - (distance / maxRadius) * (maxDamage - minDamage)
        return calculatedDamage.toInt().coerceIn(5, 20)
    }

    private fun isCoreWaterProtected(coreLocation: Location): Boolean {
        val block = coreLocation.block
        val adjacentFaces = arrayOf(
            org.bukkit.block.BlockFace.UP,
            org.bukkit.block.BlockFace.NORTH,
            org.bukkit.block.BlockFace.SOUTH,
            org.bukkit.block.BlockFace.EAST,
            org.bukkit.block.BlockFace.WEST
        )
        return adjacentFaces.any { block.getRelative(it).type == Material.WATER }
    }

    fun updateBossBarValues() {
        redCore?.let {
            redBar?.setProgress((it.health / 100.0).coerceIn(0.0, 1.0))
            redBar?.setTitle(
                org.bukkit.ChatColor.translateAlternateColorCodes(
                    '&',
                    "&c&lRed Core &r&7» &e${it.health}/${it.maxHealth} HP"
                )
            )
        }
        blueCore?.let {
            blueBar?.setProgress((it.health / 100.0).coerceIn(0.0, 1.0))
            blueBar?.setTitle(
                org.bukkit.ChatColor.translateAlternateColorCodes(
                    '&',
                    "&9&lBlue Core &r&7» &e${it.health}/${it.maxHealth} HP"
                )
            )
        }
    }

    private fun startDirectImpactTracker(matchWorld: World) {
        trackingTask = Bukkit.getScheduler().runTaskTimer(
            TNTWars.instance,
            Runnable {
                val world = matchWorld ?: return@Runnable

                for (tnt in world.getEntitiesByClass(TNTPrimed::class.java)) {
                    val velocity = tnt.velocity
                    val speed = velocity.length()

                    if (speed < 0.1) continue

                    val start = tnt.location
                    val direction = velocity.clone().normalize()

                    val result = world.rayTraceBlocks(
                        start,
                        direction,
                        speed,
                        FluidCollisionMode.NEVER,
                        true
                    )

                    if (result != null && result.hitBlock != null) {
                        val block = result.hitBlock!!
                        val blockVector = Vector(block.x, block.y, block.z)
                        val targetCore = corePositions[blockVector]

                        if (targetCore != null && !targetCore.isDestroyed) {
                            val player: Player? = tnt.getOwnerAsPlayer() ?: continue
                            val tntTeam: Team? = tnt.getTeam()

                            if (tntTeam == targetCore.team) {
                                tnt.remove()
                                continue
                            }

                            val directHitDamage = 40
                            val now = System.currentTimeMillis()

                            if (now - targetCore.lastDirectHitTime < DIRECT_HIT_COOLDOWN_MS) {
                                tnt.remove()
                                continue
                            }

                            val hitLoc = result.hitPosition.toLocation(world)

                            world.spawnParticle(
                                Particle.LARGE_SMOKE,
                                hitLoc,
                                45,
                                0.3,
                                0.3,
                                0.3,
                                0.5
                            )

                            Bukkit.getOnlinePlayers().forEach {
                                it.playSound(
                                    it.location,
                                    Sound.ENTITY_WARDEN_SONIC_BOOM,
                                    1f,
                                    0.5f
                                )
                            }

                            if (isCoreWaterProtected(targetCore.location)) {
                                drainCoreWater(targetCore.location)

                                Bukkit.getScheduler().runTaskLater(
                                    TNTWars.instance,
                                    Runnable {
                                        if (world == matchWorld) {
                                            world.spawnParticle(
                                                Particle.SMOKE,
                                                hitLoc,
                                                40,
                                                0.3,
                                                0.5,
                                                0.3,
                                                0.05
                                            )
                                            world.playSound(
                                                hitLoc,
                                                Sound.BLOCK_FIRE_EXTINGUISH,
                                                1.8f,
                                                0.7f
                                            )
                                        }
                                    },
                                    4L
                                )
                            }

                            Bukkit.broadcast(
                                Textial.info(
                                    "&c&lDIRECT HIT! &eA payload smashed into ${targetCore.type.displayName} &efor &c&l$directHitDamage &ecritical damage!"
                                )
                            )

                            damageCore(
                                targetCore,
                                directHitDamage,
                                player,
                                bypassCooldown = true,
                                isDirectHit = true
                            )

                            tnt.remove()
                        }
                    }
                }
            },
            0L,
            1L
        )
    }

    fun damageCore(
        core: Core,
        rawDamage: Int,
        player: Player?,
        bypassCooldown: Boolean = false,
        isDirectHit: Boolean = false
    ) {
        if (core.isDestroyed) return

        val now = System.currentTimeMillis()
        if (isDirectHit) {
            core.lastDirectHitTime = now
        } else {
            if (!bypassCooldown && (now - core.lastDamageTime < DAMAGE_COOLDOWN_MS)) return
            core.lastDamageTime = now
        }

        if (core.takeDamage(rawDamage)) {
            updateBossBarValues()

            if (!isDirectHit) {
                Bukkit.broadcast(Textial.info("${core.type.displayName} &6took &c$rawDamage &6damage!"))
            }

            Bukkit.getOnlinePlayers().forEach {
                it.playSound(it.location, Sound.ENTITY_ZOMBIE_ATTACK_IRON_DOOR, 1f, 0.5f)
            }

            val tntPlayer = PlayerManager.instance.get(player)

            EventBus.onPlayerDamageCore.invoke(
                CoreDamageContext(
                    attacker = tntPlayer!!,
                    damage = rawDamage
                )
            )

            if (core.isDestroyed) {
                core.location.block.type = Material.BEDROCK
                Bukkit.broadcast(Textial.info("${core.type.displayName} &4&lhas been completely destroyed!"))

                val winningTeam = if (core.team == Team.Red) Team.Blue else Team.Red
                val matchEndReason = if (winningTeam == Team.Red) MatchEndReason.RedTeamWon else MatchEndReason.BlueTeamWon

                GameManager.instance.endMatch(matchEndReason)
            }
        }
    }

    @EventHandler
    fun onCoreDamage(event: EntityExplodeEvent) {
        if (parent.matchWorld == null || event.location.world != parent.matchWorld) return
        val tnt = event.entity
        val tntTeam = tnt.getTeam()
        if (tnt.getOwner() == null) return

        // Protect core blocks from physical deletion by removing them from blockList
        event.blockList().removeIf { block -> hitCore(Vector(block.x, block.y, block.z)) }

        if (!parent.overchargeManager.checkForPlatform(event.blockList())) {
            val player = tnt.getOwnerAsPlayer()

            corePositions.values.forEach { targetCore ->
                if (targetCore.isDestroyed) return@forEach
                if (tntTeam != null && tntTeam == targetCore.team) return@forEach

                val distance = event.location.distance(targetCore.location)
                if (distance > 5.5) return@forEach

                var rawDamage = calculateExplosionDamage(distance)
                if (isCoreWaterProtected(targetCore.location)) {
                    rawDamage = (rawDamage * 0.5).toInt()
                }
                if (rawDamage <= 0) return@forEach

                damageCore(targetCore, rawDamage, player, false)
            }
        }
    }

    private fun drainCoreWater(coreLocation: Location) {
        val world = coreLocation.world ?: return
        val cx = coreLocation.blockX
        val cy = coreLocation.blockY
        val cz = coreLocation.blockZ

        for (x in -2..2) {
            for (y in -2..2) {
                for (z in -2..2) {
                    if (x == 0 && y == 0 && z == 0) continue

                    val relativeBlock = world.getBlockAt(cx + x, cy + y, cz + z)
                    if (relativeBlock.type == Material.WATER) {
                        relativeBlock.type = Material.AIR
                    }
                }
            }
        }
    }

    fun applyGlowTeamsToScoreboard(scoreboard: Scoreboard) {
        val redCoreTeam = scoreboard.getTeam("core_red")
            ?: scoreboard.registerNewTeam("core_red").apply {
                color(NamedTextColor.RED)
            }

        val blueCoreTeam = scoreboard.getTeam("core_blue")
            ?: scoreboard.registerNewTeam("core_blue").apply {
                color(NamedTextColor.BLUE)
            }

        redCore?.glowEntity?.let { display ->
            val entry = display.uniqueId.toString()
            if (!redCoreTeam.hasEntry(entry)) redCoreTeam.addEntry(entry)
        }

        blueCore?.glowEntity?.let { display ->
            val entry = display.uniqueId.toString()
            if (!blueCoreTeam.hasEntry(entry)) blueCoreTeam.addEntry(entry)
        }
    }

    private fun setupCoreGlowOutlines(world: World) {
        corePositions.values.forEach { core ->
            // Force integer block alignment and completely wipe out rotation
            val spawnLoc = Location(
                world,
                core.location.blockX.toDouble(),
                core.location.blockY.toDouble(),
                core.location.blockZ.toDouble(),
                0f,
                0f
            )

            val display = world.spawn(spawnLoc, BlockDisplay::class.java) { entity ->
                entity.block = core.type.material.createBlockData()
                entity.viewRange = 40.0f
                entity.displayWidth = 1.0f
                entity.displayHeight = 1.0f

                val transform = entity.transformation
                transform.scale.set(0.99f, 0.99f, 0.99f)
                transform.translation.set(0.005f, 0.005f, 0.005f)

                entity.transformation = transform
                entity.isGlowing = true
                entity.isPersistent = false
            }
            core.glowEntity = display
        }
    }

    fun hitCore(blockVector: Vector): Boolean {
        return corePositions.containsKey(blockVector)
    }

    @EventHandler
    fun onPistonExtend(event: BlockPistonExtendEvent) {
        if (parent.matchWorld == null || event.block.world != parent.matchWorld) return
        for (block in event.blocks) {
            val blockVector = Vector(block.x, block.y, block.z)
            if (hitCore(blockVector)) {
                event.isCancelled = true
                return
            }
        }
    }

    @EventHandler
    fun onPistonRetract(event: BlockPistonRetractEvent) {
        if (parent.matchWorld == null || event.block.world != parent.matchWorld) return
        for (block in event.blocks) {
            val blockVector = Vector(block.x, block.y, block.z)
            if (hitCore(blockVector)) {
                event.isCancelled = true
                return
            }
        }
    }
}