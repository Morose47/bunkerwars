package com.jeroenvdg.tntwars.game.gamemodes.CoreDefense

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.MatchEndReason
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getOwnerAsPlayer
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getTeam
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import kotlin.math.ceil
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
    MAIN(Material.DIAMOND_BLOCK, "&6&lMain Core"),
    SHIELD(Material.GOLD_BLOCK, "&e&lShield Generator")
}

class Core(val type: CoreType, val location: Location) {
    var health: Int = 100
        private set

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

    fun heal(amount: Int) {
        if (isDestroyed) return
        health = (health + amount).coerceAtMost(100)
    }
}

class CoreManager(val parent: CoreDefense) : Listener {
    var mainCore: Core? = null
    var shieldCore1: Core? = null
    var shieldCore2: Core? = null
    private var mainBar: BossBar? = null
    private var shield1Bar: BossBar? = null
    private var shield2Bar: BossBar? = null

    val corePositions = HashMap<Vector, Core>()
    private val DAMAGE_COOLDOWN_MS = 5000L
    private var lastShieldNotificationTime = 0L
    private val NOTIFICATION_COOLDOWN_MS = 5000L

    private val DIRECT_HIT_COOLDOWN_MS = 1000L
    private var trackingTask: BukkitTask? = null

    fun setup(map: TNTWarsMap, world: World) {
        val mainLoc =
                map.mainCoreLocation?.toLocation(world)
                        ?: throw IllegalArgumentException(
                                "Main Core location is missing from map config!"
                        )
        val s1Loc =
                map.shieldCore1Location?.toLocation(world)
                        ?: throw IllegalArgumentException(
                                "Shield Core 1 location is missing from map config!"
                        )
        val s2Loc =
                map.shieldCore2Location?.toLocation(world)
                        ?: throw IllegalArgumentException(
                                "Shield Core 2 location is missing from map config!"
                        )

        // 🎯 FIX: Force core locations to align to block boundaries so there is no decimal drift
        val main = Core(CoreType.MAIN, mainLoc.toBlockLocation())
        val s1 = Core(CoreType.SHIELD, s1Loc.toBlockLocation())
        val s2 = Core(CoreType.SHIELD, s2Loc.toBlockLocation())

        this.mainCore = main
        this.shieldCore1 = s1
        this.shieldCore2 = s2

        corePositions[Vector(main.location.blockX, main.location.blockY, main.location.blockZ)] =
                main
        corePositions[Vector(s1.location.blockX, s1.location.blockY, s1.location.blockZ)] = s1
        corePositions[Vector(s2.location.blockX, s2.location.blockY, s2.location.blockZ)] = s2

        mainBar = Bukkit.createBossBar("", BarColor.RED, BarStyle.SOLID)
        shield1Bar = Bukkit.createBossBar("", BarColor.BLUE, BarStyle.SOLID)
        shield2Bar = Bukkit.createBossBar("", BarColor.BLUE, BarStyle.SOLID)

        setupCoreGlowOutlines(world)
        startDirectImpactTracker(world)
    }

    fun cleanup() {
        mainBar?.removeAll()
        shield1Bar?.removeAll()
        shield2Bar?.removeAll()

        mainBar = null
        shield1Bar = null
        shield2Bar = null

        trackingTask?.cancel()
        trackingTask = null

        mainCore?.glowEntity?.remove()
        shieldCore1?.glowEntity?.remove()
        shieldCore2?.glowEntity?.remove()
    }

    fun updatePlayerVisibility(player: Player) {
        mainBar?.removePlayer(player)
        shield1Bar?.removePlayer(player)
        shield2Bar?.removePlayer(player)

        if (!parent.showBossBars) return

        val s1Destroyed = shieldCore1?.isDestroyed ?: true
        val s2Destroyed = shieldCore2?.isDestroyed ?: true
        val mainDestroyed = mainCore?.isDestroyed ?: true

        if ((s1Destroyed || s2Destroyed) && !mainDestroyed) {
            mainBar?.addPlayer(player)
        }
        if (!s1Destroyed) {
            shield1Bar?.addPlayer(player)
        }
        if (!s2Destroyed) {
            shield2Bar?.addPlayer(player)
        }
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
        val adjacentFaces =
                arrayOf(
                        org.bukkit.block.BlockFace.UP,
                        org.bukkit.block.BlockFace.NORTH,
                        org.bukkit.block.BlockFace.SOUTH,
                        org.bukkit.block.BlockFace.EAST,
                        org.bukkit.block.BlockFace.WEST
                )
        return adjacentFaces.any { block.getRelative(it).type == Material.WATER }
    }

    fun getMainCoreStatus(): String {
        if (shieldCore1?.isDestroyed == false && shieldCore2?.isDestroyed == false) {
            return "&c&lFULLY SHIELDED"
        }
        if (shieldCore1?.isDestroyed == false || shieldCore2?.isDestroyed == false) {
            return "&e&lHALF-SHIELDED"
        }
        return "&b&lNO SHIELDS"
    }

    fun getShield1Status(): String {
        return if (shieldCore1?.isDestroyed == false) "&b&lACTIVE" else "&c&lDESTROYED"
    }

    fun getShield2Status(): String {
        return if (shieldCore2?.isDestroyed == false) "&b&lACTIVE" else "&c&lDESTROYED"
    }

    fun updateBossBarValues() {
        mainCore?.let {
            mainBar?.setProgress((it.health / 100.0).coerceIn(0.0, 1.0))
            mainBar?.setTitle(
                    org.bukkit.ChatColor.translateAlternateColorCodes(
                            '&',
                            "&c&lMain Core &r&7» &e${it.health}/100 HP"
                    )
            )
        }
        shieldCore1?.let {
            shield1Bar?.setProgress((it.health / 100.0).coerceIn(0.0, 1.0))
            shield1Bar?.setTitle(
                    org.bukkit.ChatColor.translateAlternateColorCodes(
                            '&',
                            "&b&lShield Generator #1 &r&7» &e${it.health}/100 HP"
                    )
            )
        }
        shieldCore2?.let {
            shield2Bar?.setProgress((it.health / 100.0).coerceIn(0.0, 1.0))
            shield2Bar?.setTitle(
                    org.bukkit.ChatColor.translateAlternateColorCodes(
                            '&',
                            "&b&lShield Generator #2 &r&7» &e${it.health}/100 HP"
                    )
            )
        }
    }

    private fun startDirectImpactTracker(matchWorld: World) {
        trackingTask =
                Bukkit.getScheduler()
                        .runTaskTimer(
                                TNTWars.instance,
                                Runnable {
                                    val world = matchWorld ?: return@Runnable

                                    for (tnt in world.getEntitiesByClass(TNTPrimed::class.java)) {
                                        val velocity = tnt.velocity
                                        val speed = velocity.length()

                                        if (speed < 0.1) continue

                                        val start = tnt.location
                                        val direction = velocity.clone().normalize()

                                        val result =
                                                world.rayTraceBlocks(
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
                                                val player: Player? = tnt.getOwnerAsPlayer()

                                                if (parent.isDefender(player)) {
                                                    tnt.remove()
                                                    continue
                                                }

                                                var directHitDamage = 40
                                                if (targetCore.type == CoreType.MAIN) {
                                                    val shield1Active =
                                                            shieldCore1?.isDestroyed == false
                                                    val shield2Active =
                                                            shieldCore2?.isDestroyed == false

                                                    if (shield1Active && shield2Active) {
                                                        continue
                                                    } else if (shield1Active || shield2Active) {
                                                        directHitDamage = 20
                                                    }
                                                }

                                                val now = System.currentTimeMillis()
                                                if (now - targetCore.lastDirectHitTime <
                                                                DIRECT_HIT_COOLDOWN_MS
                                                ) {
                                                    tnt.remove()
                                                    continue
                                                }

                                                val coreName =
                                                        if (targetCore.type == CoreType.SHIELD) {
                                                            val coreNum =
                                                                    if (targetCore == shieldCore1) 1
                                                                    else 2
                                                            "${targetCore.type.displayName} #$coreNum"
                                                        } else {
                                                            targetCore.type.displayName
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

                                                    Bukkit.getScheduler()
                                                            .runTaskLater(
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
                                                                "&c&lDIRECT HIT! &eA payload smashed into $coreName &efor &c&l$directHitDamage &ecritical damage!"
                                                        )
                                                )

                                                when (targetCore.type) {
                                                    CoreType.MAIN ->
                                                            damageMainCore(
                                                                    directHitDamage,
                                                                    player,
                                                                    bypassCooldown = true,
                                                                    isDirectHit = true
                                                            )
                                                    CoreType.SHIELD ->
                                                            damageShieldCore(
                                                                    targetCore,
                                                                    directHitDamage,
                                                                    bypassCooldown = true,
                                                                    isDirectHit = true
                                                            )
                                                }

                                                tnt.remove()
                                            }
                                        }
                                    }
                                },
                                0L,
                                1L
                        )
    }

    fun damageMainCore(
            rawDamage: Int,
            player: Player?,
            bypassCooldown: Boolean = false,
            isDirectHit: Boolean = false
    ) {
        val main = mainCore ?: return
        if (main.isDestroyed) return

        if (shieldCore1?.isDestroyed == false && shieldCore2?.isDestroyed == false) {
            val now = System.currentTimeMillis()
            if (now - lastShieldNotificationTime >= NOTIFICATION_COOLDOWN_MS) {
                lastShieldNotificationTime = now
                val fullyShieldedMsg =
                        Textial.info(
                                "&c&lThe Main Core is fully shielded! Both Shield Generators are still intact!"
                        )
                if (player != null) {
                    player.sendMessage(fullyShieldedMsg)
                    Soundial.play(player, Soundial.Fail)
                } else {
                    Bukkit.broadcast(fullyShieldedMsg)
                    Soundial.playAll(Soundial.Fail)
                }
            }
            return
        }

        val now = System.currentTimeMillis()
        if (isDirectHit) {
            main.lastDirectHitTime = now
        } else {
            if (!bypassCooldown && (now - main.lastDamageTime < DAMAGE_COOLDOWN_MS)) return
            main.lastDamageTime = now
        }

        var damage = rawDamage
        if (!isDirectHit && (shieldCore1?.isDestroyed == false || shieldCore2?.isDestroyed == false)
        ) {
            damage = ceil(damage * 0.5).toInt()
        }

        if (main.takeDamage(damage)) {
            updateBossBarValues()

            if (!isDirectHit) {
                Bukkit.broadcast(Textial.info("&6The Main Core took &c$damage &6damage!"))
            }

            Bukkit.getOnlinePlayers().forEach {
                it.playSound(it.location, Sound.ENTITY_ZOMBIE_ATTACK_IRON_DOOR, 1f, 0.5f)
            }

            if (main.isDestroyed) {
                parent.showBossBars = false
                parent.updateAllPlayersVisibility()
                main.location.block.type = Material.BEDROCK
                Bukkit.broadcast(Textial.info("&4&lThe Main Core has been completely destroyed!"))
                GameManager.instance.endMatch(MatchEndReason.AttackersWon)
            }
        }
    }

    fun damageShieldCore(
            core: Core,
            rawDamage: Int,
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
            val coreNum = if (core == shieldCore1) 1 else 2

            if (!isDirectHit) {
                Bukkit.broadcast(
                        Textial.info("&bShield Generator #$coreNum took &c$rawDamage &bdamage!")
                )
            }

            Bukkit.getOnlinePlayers().forEach {
                it.playSound(it.location, Sound.BLOCK_ANVIL_LAND, 0.6f, 1.2f)
            }

            if (core.isDestroyed) {
                parent.updateAllPlayersVisibility()
                core.location.block.type = Material.BLACK_CONCRETE

                val bothShieldsGone =
                        shieldCore1?.isDestroyed == true && shieldCore2?.isDestroyed == true
                if (bothShieldsGone) {
                    parent.revealBossBars()
                }

                val remainingCoreNum = if (core == shieldCore1) 2 else 1
                val activeShieldsLeft =
                        if (bothShieldsGone) "&4&lThe Main Core is now completely vulnerable!"
                        else
                                "&c&lThe Main Core is &e&lhalf-shielded. &b&lShield Generator #$remainingCoreNum remains!"

                Bukkit.broadcast(
                        Textial.info(
                                "&b&lShield Generator #$coreNum has been destroyed! $activeShieldsLeft"
                        )
                )

                Bukkit.getOnlinePlayers().forEach {
                    it.playSound(it.location, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.8f, 0.8f)
                }
            }
        }
    }

    @EventHandler
    fun onCoreDamage(event: EntityExplodeEvent) {
        if (parent.matchWorld == null || event.location.world != parent.matchWorld) return

        event.blockList().removeIf { block -> hitCore(Vector(block.x, block.y, block.z)) }

        if (!parent.overchargeManager.checkForPlatform(event.blockList())) {
            val tnt = event.entity
            val player = (tnt as? TNTPrimed)?.source as? Player

            if (player == null || !parent.isDefender(player)) {
                // Process Core Damage logic
                corePositions.values.forEach { targetCore ->
                    if (targetCore.isDestroyed) return@forEach
                    val distance = event.location.distance(targetCore.location)
                    if (distance > 4.5) return@forEach

                    var rawDamage = calculateExplosionDamage(distance)
                    if (isCoreWaterProtected(targetCore.location))
                            rawDamage = (rawDamage * 0.5).toInt()
                    if (rawDamage <= 0) return@forEach

                    when (targetCore.type) {
                        CoreType.MAIN -> damageMainCore(rawDamage, player, false)
                        CoreType.SHIELD -> damageShieldCore(targetCore, rawDamage, false)
                    }
                }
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
        val redCoreTeam =
                scoreboard.getTeam("core_red")
                        ?: scoreboard.registerNewTeam("core_red").apply {
                            color(NamedTextColor.RED)
                        }

        val blueCoreTeam =
                scoreboard.getTeam("core_blue")
                        ?: scoreboard.registerNewTeam("core_blue").apply {
                            color(NamedTextColor.AQUA)
                        }

        mainCore?.glowEntity?.let { display ->
            val entry = display.uniqueId.toString()
            if (!redCoreTeam.hasEntry(entry)) redCoreTeam.addEntry(entry)
        }

        shieldCore1?.glowEntity?.let { display ->
            val entry = display.uniqueId.toString()
            if (!blueCoreTeam.hasEntry(entry)) blueCoreTeam.addEntry(entry)
        }

        shieldCore2?.glowEntity?.let { display ->
            val entry = display.uniqueId.toString()
            if (!blueCoreTeam.hasEntry(entry)) blueCoreTeam.addEntry(entry)
        }
    }

    private fun setupCoreGlowOutlines(world: World) {
        corePositions.values.forEach { core ->
            // 🎯 FIX: Force integer block alignment and completely wipe out rotation
            val spawnLoc =
                    Location(
                            world,
                            core.location.blockX.toDouble(),
                            core.location.blockY.toDouble(),
                            core.location.blockZ.toDouble(),
                            0f,
                            0f
                    )

            val display =
                    world.spawn(spawnLoc, BlockDisplay::class.java) { entity ->
                        entity.block = core.type.material.createBlockData()
                        entity.viewRange = 20.0f
                        entity.displayWidth = 1.0f
                        entity.displayHeight = 1.0f

                        val transform = entity.transformation
                        // Scale slightly smaller to sit nicely inside, or set to 1.01f to wrap
                        // outside
                        transform.scale.set(0.99f, 0.99f, 0.99f)
                        // 🎯 FIX: Center the scaled outline block so it doesn't align to the corner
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
