package com.jeroenvdg.tntwars.game.gamemodes.CoreDefense

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.jeroenvdg.tntwars.player.PlayerManager
import java.util.UUID
import java.util.concurrent.ThreadLocalRandom
import kotlin.math.ceil
import kotlin.math.roundToInt
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.Color
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.block.Block
import org.bukkit.boss.BarColor
import org.bukkit.boss.BarStyle
import org.bukkit.boss.BossBar
import org.bukkit.entity.BlockDisplay
import org.bukkit.entity.Player
import org.bukkit.entity.Snowball
import org.bukkit.entity.TNTPrimed
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.metadata.FixedMetadataValue
import org.bukkit.persistence.PersistentDataType
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import org.bukkit.scheduler.BukkitRunnable
import org.bukkit.scheduler.BukkitTask
import org.bukkit.scoreboard.Scoreboard
import org.bukkit.util.Vector

class OverchargeManager(val parent: CoreDefense) : Listener {
    // Red Team Territory Boundaries
    private var redMinX = -82
    private var redMaxX = 30
    private var redMinZ = -119
    private var redMaxZ = 52

    // Blue Team Territory Boundaries
    private var blueMinX = -82
    private var blueMaxX = 30
    private var blueMinZ = -119
    private var blueMaxZ = 52

    private var platformMinY = 45
    private var platformMaxY = 87

    private var platformExpireTime: Long = 0L
    private var platformLoopTask: BukkitTask? = null
    private var platformExpiryTask: BukkitTask? = null
    private var platformScanTask: BukkitTask? = null

    // Dual-Team Platform Trackers
    private val redPlatformBlocks = HashSet<Vector>()
    private val bluePlatformBlocks = HashSet<Vector>()

    private var isRedPlatformActive = false
    private var isBluePlatformActive = false

    private var redPlatformGlowEntity: BlockDisplay? = null
    private var bluePlatformGlowEntity: BlockDisplay? = null

    private val chargedPlayers = HashMap<UUID, Long>()
    private var platformBar: BossBar? = null

    private val playerCharges = HashMap<UUID, Double>()
    private val activeAuraTasks = HashMap<UUID, BukkitTask>()
    private val originalItems = HashMap<UUID, ItemStack>()

    private val overchargeStarKey: NamespacedKey
        get() = NamespacedKey(TNTWars.instance, "overcharge_star")

    fun setup(map: TNTWarsMap) {
        map.teams[Team.Red]?.teamRegion?.let { region ->
            val min = region.minimumPoint
            val max = region.maximumPoint
            this.redMinX = min.x
            this.redMaxX = max.x
            this.redMinZ = min.z
            this.redMaxZ = max.z
        }

        map.teams[Team.Blue]?.teamRegion?.let { region ->
            val min = region.minimumPoint
            val max = region.maximumPoint
            this.blueMinX = min.x
            this.blueMaxX = max.x
            this.blueMinZ = min.z
            this.blueMaxZ = max.z
        }

        this.platformMinY = map.platformMinY
        this.platformMaxY = map.platformMaxY

        platformBar = Bukkit.createBossBar("", BarColor.YELLOW, BarStyle.SOLID)
    }

    fun cleanup() {
        platformLoopTask?.cancel()
        stopPlatformBar()
        platformScanTask?.cancel()
        cleanupPlatforms()
        chargedPlayers.clear()
        platformBar = null
        isRedPlatformActive = false
        isBluePlatformActive = false

        activeAuraTasks.values.forEach { it.cancel() }
        activeAuraTasks.clear()
        playerCharges.clear()
        originalItems.clear()
    }

    fun updatePlayerVisibility(player: Player) {
        platformBar?.removePlayer(player)

        if (!parent.showBossBars) return

        if (platformExpiryTask != null) {
            platformBar?.addPlayer(player)
        }
    }

    fun startPlatformLoop() {
        platformLoopTask?.cancel()
        Bukkit.getLogger().warning("[OverchargeManager] startPlatformLoop() scheduled. Active: ${parent.isActive}, World: ${parent.matchWorld?.name}")
        
        platformLoopTask = Bukkit.getScheduler().runTaskTimer(
            TNTWars.instance,
            Runnable {
                // 🎯 FIX 2: Safeguard against stale tasks running after match end
                val world = parent.matchWorld
                if (!parent.isActive || world == null || Bukkit.getWorld(world.uid) == null) {
                    platformLoopTask?.cancel()
                    return@Runnable
                }

                spawnDualPlatforms()
            },
            2400L, // 2 minutes initial delay
            2400L  // 2 minutes repeat interval
        )
    }

    fun applyGlowTeamsToScoreboard(scoreboard: Scoreboard) {
        val yellowPlatformTeam =
                scoreboard.getTeam("platform_yellow")
                        ?: scoreboard.registerNewTeam("platform_yellow").apply {
                            color(NamedTextColor.YELLOW)
                        }

        redPlatformGlowEntity?.let { display ->
            val entry = display.uniqueId.toString()
            if (!yellowPlatformTeam.hasEntry(entry)) yellowPlatformTeam.addEntry(entry)
        }

        bluePlatformGlowEntity?.let { display ->
            val entry = display.uniqueId.toString()
            if (!yellowPlatformTeam.hasEntry(entry)) yellowPlatformTeam.addEntry(entry)
        }
    }

    private fun spawnDualPlatforms() {
        val world = parent.matchWorld ?: return
        stopPlatformBar()
        cleanupPlatforms()

        val redTarget = spawnPlatformForTeam(Team.Red, redMinX, redMaxX, redMinZ, redMaxZ)
        val blueTarget = spawnPlatformForTeam(Team.Blue, blueMinX, blueMaxX, blueMinZ, blueMaxZ)

        if (redTarget == null && blueTarget == null) {
            Bukkit.getLogger()
                    .warning(
                            "[TNTWars] Overcharge Platforms skipped: No eligible targets or air gaps found."
                    )
            return
        }

        Bukkit.getOnlinePlayers().forEach {
            it.playSound(it.location, Sound.BLOCK_ENCHANTMENT_TABLE_USE, 1f, 0.5f)
        }

        val msg =
                StringBuilder(
                        "&a&l⚡ &e&lOVERCHARGE PLATFORMS HAVE SPAWNED! &a&l30s to reach them!\n"
                )
        if (redTarget != null) {
            msg.append("&c&lRED PLATFORM NEAR: ${redTarget.name}\n")
        }
        if (blueTarget != null) {
            msg.append("&9&lBLUE PLATFORM NEAR: ${blueTarget.name}")
        }

        Bukkit.broadcast(Textial.info(msg.toString().trimEnd()))

        startPlatformCountdown()
        startPlatformScanTask()
    }

    private fun spawnPlatformForTeam(
            team: Team,
            minX: Int,
            maxX: Int,
            minZ: Int,
            maxZ: Int
    ): Player? {
        val world = parent.matchWorld ?: return null
        if (Bukkit.getWorld(world.uid) == null) return null

        val players = PlayerManager.instance.findUsersInTeam(team)
        if (players.isEmpty()) return null

        val targetUser = players.random()
        val targetPlayer = targetUser.bukkitPlayer
        val playerLoc = targetPlayer.location

        var centerLocation: Location? = null
        var attempts = 0
        val maxAttempts = 100

        while (attempts < maxAttempts) {
            attempts++
            val currentRange = if (attempts <= 50) 20 else 40

            val offsetX = ThreadLocalRandom.current().nextInt(-currentRange, currentRange + 1)
            val offsetZ = ThreadLocalRandom.current().nextInt(-currentRange, currentRange + 1)

            val targetY =
                    (playerLoc.blockY + ThreadLocalRandom.current().nextInt(-5, 10)).coerceIn(
                            platformMinY,
                            platformMaxY
                    )

            val randomX = (playerLoc.blockX + offsetX).coerceIn(minX, maxX).toDouble()
            val randomY = targetY.toDouble()
            val randomZ = (playerLoc.blockZ + offsetZ).coerceIn(minZ, maxZ).toDouble()

            val cx = randomX.toInt()
            val cy = randomY.toInt()
            val cz = randomZ.toInt()

            // Verify chunk is loaded in memory to prevent Paper syncLoad exceptions
            val chunkX = cx shr 4
            val chunkZ = cz shr 4
            if (!world.isChunkLoaded(chunkX, chunkZ)) {
                continue
            }

            var isInvalidSpace = false

            for (x in -1..1) {
                for (y in -1..1) {
                    for (z in -1..1) {
                        val checkBlock = world.getBlockAt(cx + x, cy + y, cz + z)
                        if (checkBlock.type == Material.WATER || checkBlock.type.isSolid) {
                            isInvalidSpace = true
                            break
                        }
                    }
                    if (isInvalidSpace) break
                }
                if (isInvalidSpace) break
            }

            if (!isInvalidSpace) {
                centerLocation = Location(world, randomX, randomY, randomZ)
                break
            }
        }

        if (centerLocation == null) return null

        val cx = centerLocation.blockX
        val cy = centerLocation.blockY
        val cz = centerLocation.blockZ

        val targetBlocks = if (team == Team.Red) redPlatformBlocks else bluePlatformBlocks

        for (x in -1..1) {
            for (z in -1..1) {
                val block = world.getBlockAt(cx + x, cy, cz + z)
                block.setType(Material.YELLOW_CONCRETE, true)
                targetBlocks.add(Vector(block.x, block.y, block.z))
            }
        }

        val glowLoc = Location(world, (cx - 1).toDouble(), cy.toDouble(), (cz - 1).toDouble())
        val glowEntity =
                world.spawn(glowLoc, BlockDisplay::class.java) { entity ->
                    entity.block = Material.YELLOW_CONCRETE.createBlockData()
                    entity.viewRange = 128.0f
                    entity.displayWidth = 3.0f
                    entity.displayHeight = 1.0f

                    val transform = entity.transformation
                    transform.scale.set(3.01f, 1.01f, 3.01f)
                    transform.translation.set(-0.005f, -0.005f, -0.005f)

                    entity.transformation = transform
                    entity.isGlowing = true
                    entity.isPersistent = false
                }

        if (team == Team.Red) {
            isRedPlatformActive = true
            redPlatformGlowEntity = glowEntity
        } else {
            isBluePlatformActive = true
            bluePlatformGlowEntity = glowEntity
        }

        return targetPlayer
    }
    private fun startPlatformScanTask() {
        platformScanTask?.cancel()

        platformScanTask =
                Bukkit.getScheduler()
                        .runTaskTimer(
                                TNTWars.instance,
                                Runnable {
                                    val world = parent.matchWorld ?: return@Runnable

                                    if (isRedPlatformActive) {
                                        val redPlayer =
                                                world.players.firstOrNull { player ->
                                                    val user =
                                                            PlayerManager.instance.get(player)
                                                                    ?: return@firstOrNull false
                                                    if (user.team != Team.Red)
                                                            return@firstOrNull false

                                                    val locUnder =
                                                            player.location
                                                                    .clone()
                                                                    .subtract(0.0, 0.1, 0.0)
                                                    val vecUnder =
                                                            Vector(
                                                                    locUnder.blockX,
                                                                    locUnder.blockY,
                                                                    locUnder.blockZ
                                                            )
                                                    vecUnder in redPlatformBlocks
                                                }
                                        if (redPlayer != null) chargePlayer(redPlayer, Team.Red)
                                    }

                                    if (isBluePlatformActive) {
                                        val bluePlayer =
                                                world.players.firstOrNull { player ->
                                                    val user =
                                                            PlayerManager.instance.get(player)
                                                                    ?: return@firstOrNull false
                                                    if (user.team != Team.Blue)
                                                            return@firstOrNull false

                                                    val locUnder =
                                                            player.location
                                                                    .clone()
                                                                    .subtract(0.0, 0.1, 0.0)
                                                    val vecUnder =
                                                            Vector(
                                                                    locUnder.blockX,
                                                                    locUnder.blockY,
                                                                    locUnder.blockZ
                                                            )
                                                    vecUnder in bluePlatformBlocks
                                                }
                                        if (bluePlayer != null) chargePlayer(bluePlayer, Team.Blue)
                                    }
                                },
                                0L,
                                2L
                        )
    }

    private fun startPlatformCountdown() {
        platformExpiryTask?.cancel()

        platformExpireTime = System.currentTimeMillis() + 30000L
        platformBar?.setColor(BarColor.YELLOW)
        Bukkit.getOnlinePlayers().forEach { platformBar?.addPlayer(it) }

        platformExpiryTask =
                Bukkit.getScheduler()
                        .runTaskTimer(
                                TNTWars.instance,
                                Runnable {
                                    val now = System.currentTimeMillis()
                                    val timeLeftMs = platformExpireTime - now

                                    if (timeLeftMs <= 0) {
                                        stopPlatformBar()
                                        if (isRedPlatformActive || isBluePlatformActive) {
                                            cleanupPlatforms()
                                            isRedPlatformActive = false
                                            isBluePlatformActive = false

                                            Bukkit.getOnlinePlayers().forEach {
                                                it.playSound(
                                                        it.location,
                                                        Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE,
                                                        1f,
                                                        0.5f
                                                )
                                            }
                                            Bukkit.broadcast(
                                                    Textial.info(
                                                            "&c&lThe Overcharge Platforms have dissolved!"
                                                    )
                                            )
                                        }
                                        return@Runnable
                                    }

                                    val progress = (timeLeftMs / 30000.0).coerceIn(0.0, 1.0)
                                    val secondsLeft = ceil(timeLeftMs / 1000.0).toInt()
                                    platformBar?.setProgress(progress)
                                    platformBar?.setTitle(
                                            org.bukkit.ChatColor.translateAlternateColorCodes(
                                                    '&',
                                                    "&e&lOvercharge Platforms Open &r&7» &f${secondsLeft}s remaining"
                                            )
                                    )
                                },
                                0L,
                                2L
                        )
    }

    private fun startPlayerChargeCountdown(player: Player) {
        platformExpiryTask?.cancel()

        platformBar?.setColor(BarColor.GREEN)
        Bukkit.getOnlinePlayers().forEach { platformBar?.addPlayer(it) }

        platformExpiryTask =
                Bukkit.getScheduler()
                        .runTaskTimer(
                                TNTWars.instance,
                                Runnable {
                                    val now = System.currentTimeMillis()
                                    val currentExpire = chargedPlayers[player.uniqueId]

                                    if (currentExpire == null) {
                                        stopPlatformBar()
                                        return@Runnable
                                    }

                                    val finalCharge =
                                            playerCharges.getOrDefault(player.uniqueId, 1.0)
                                    if (finalCharge <= 0.0) {
                                        clearOvercharge(
                                                player,
                                                "&cYour overcharge star has been fully drained and lost all power!"
                                        )
                                        return@Runnable
                                    }

                                    val timeLeftMs = currentExpire - now

                                    if (timeLeftMs <= 0) {
                                        clearOvercharge(
                                                player,
                                                "&cYour overcharge expired before you could recharge a core!"
                                        )
                                        return@Runnable
                                    }

                                    val progress = (timeLeftMs / 30000.0).coerceIn(0.0, 1.0)
                                    val secondsLeft = ceil(timeLeftMs / 1000.0).toInt()
                                    val pct = (finalCharge * 100).roundToInt()

                                    platformBar?.setProgress(progress)
                                    platformBar?.setTitle(
                                            org.bukkit.ChatColor.translateAlternateColorCodes(
                                                    '&',
                                                    "&a&lOvercharge: &f&l${player.name} &r&7» &e${secondsLeft}s left! &6($pct% Power)"
                                            )
                                    )
                                },
                                0L,
                                2L
                        )
    }

    private fun stopPlatformBar() {
        platformExpiryTask?.cancel()
        platformExpiryTask = null
        platformBar?.removeAll()
    }

    private fun isOverchargeStar(item: ItemStack?): Boolean {
        if (item == null || item.type != Material.NETHER_STAR) return false
        val meta = item.itemMeta ?: return false
        return meta.persistentDataContainer.has(overchargeStarKey, PersistentDataType.BOOLEAN)
    }

    /** Checks if the given block vector hits either team's active platform. */
    fun hitPlatform(blockVector: Vector): Boolean {
        return (isRedPlatformActive && redPlatformBlocks.contains(blockVector)) ||
                (isBluePlatformActive && bluePlatformBlocks.contains(blockVector))
    }

    /** Optional team-specific platform collision check. */
    fun hitPlatform(blockVector: Vector, team: Team): Boolean {
        return if (team == Team.Red) {
            isRedPlatformActive && redPlatformBlocks.contains(blockVector)
        } else {
            isBluePlatformActive && bluePlatformBlocks.contains(blockVector)
        }
    }

    private fun chargePlayer(player: Player, team: Team) {
        if (team == Team.Red) {
            isRedPlatformActive = false
            cleanupTeamPlatform(Team.Red)
        } else {
            isBluePlatformActive = false
            cleanupTeamPlatform(Team.Blue)
        }

        if (!isRedPlatformActive && !isBluePlatformActive) {
            platformScanTask?.cancel()
        }

        val world = player.world
        world.strikeLightningEffect(player.location)
        world.playSound(player.location, Sound.ITEM_TRIDENT_THUNDER, 1.0f, 0.8f)

        playerCharges[player.uniqueId] = 1.0
        chargedPlayers[player.uniqueId] = System.currentTimeMillis() + 30000L

        val overchargeStar =
                ItemStack(Material.NETHER_STAR).apply {
                    val meta = itemMeta ?: return@apply
                    meta.setDisplayName(
                            org.bukkit.ChatColor.translateAlternateColorCodes(
                                    '&',
                                    "&b&lOvercharge Star"
                            )
                    )
                    meta.lore =
                            listOf(
                                    org.bukkit.ChatColor.translateAlternateColorCodes(
                                            '&',
                                            "&7A volatile ball of pure energy."
                                    ),
                                    org.bukkit.ChatColor.translateAlternateColorCodes(
                                            '&',
                                            "&eRight-click to throw it at any active core!"
                                    ),
                                    "",
                                    org.bukkit.ChatColor.translateAlternateColorCodes(
                                            '&',
                                            "&c⚡ Vaporizing TNT drains your healing potential!"
                                    )
                            )
                    meta.persistentDataContainer.set(
                            overchargeStarKey,
                            PersistentDataType.BOOLEAN,
                            true
                    )
                    itemMeta = meta
                }

        val oldItem = player.inventory.itemInMainHand.clone()
        originalItems[player.uniqueId] = oldItem
        player.inventory.setItemInMainHand(overchargeStar)

        player.addPotionEffect(
                PotionEffect(PotionEffectType.GLOWING, 30 * 20, 0, false, false, true)
        )

        Bukkit.getOnlinePlayers().forEach {
            it.playSound(it.location, Sound.ENTITY_PLAYER_LEVELUP, 1f, 0.5f)
        }
        player.sendMessage(
                Textial.info(
                        "&e&l⚡ OVERCHARGED! Throw or right-click the Overcharge Star at an active core within 30 seconds to heal it!"
                )
        )

        Bukkit.broadcast(
                Textial.info(
                        "&e&l⚡ &${team.primaryColor.char}&l${player.name} &e&lhas been overcharged! Destroy them before they recharge a core!!"
                )
        )

        startFlakAura(player)
        startPlayerChargeCountdown(player)
    }

    private fun startFlakAura(player: Player) {
        val uuid = player.uniqueId
        activeAuraTasks[uuid]?.cancel()

        val task =
                object : BukkitRunnable() {
                            override fun run() {
                                if (!player.isOnline ||
                                                player.isDead ||
                                                !chargedPlayers.containsKey(uuid)
                                ) {
                                    cleanup(uuid)
                                    return
                                }

                                val currentCharge = playerCharges.getOrDefault(uuid, 1.0)
                                if (currentCharge <= 0.0) return

                                val auraRadius = 5.0
                                val nearby =
                                        player.world.getNearbyEntities(
                                                player.location,
                                                auraRadius,
                                                auraRadius,
                                                auraRadius
                                        )
                                var zappedEntities = 0

                                for (entity in nearby) {
                                    if (entity is TNTPrimed ||
                                                    entity is org.bukkit.entity.FallingBlock
                                    ) {
                                        entity.remove()
                                        zappedEntities++
                                        player.world.spawnParticle(
                                                Particle.ELECTRIC_SPARK,
                                                entity.location,
                                                6,
                                                0.1,
                                                0.1,
                                                0.1,
                                                0.05
                                        )
                                        player.world.playSound(
                                                entity.location,
                                                Sound.BLOCK_CONDUIT_ACTIVATE,
                                                0.8f,
                                                1.5f
                                        )
                                    }
                                }

                                if (zappedEntities > 0) {
                                    val newCharge =
                                            (currentCharge - (zappedEntities * 0.01)).coerceAtLeast(
                                                    0.0
                                            )
                                    playerCharges[uuid] = newCharge
                                    player.playSound(
                                            player.location,
                                            Sound.ENTITY_BLAZE_SHOOT,
                                            0.5f,
                                            0.5f
                                    )
                                }

                                val colorData = Particle.Spell(Color.WHITE, 1.0f)
                                player.world.spawnParticle(
                                        Particle.INSTANT_EFFECT,
                                        player.location.add(0.0, 1.0, 0.0),
                                        1,
                                        0.3,
                                        0.5,
                                        0.3,
                                        0.0,
                                        colorData
                                )
                            }

                            private fun cleanup(id: UUID) {
                                playerCharges.remove(id)
                                activeAuraTasks.remove(id)?.cancel()
                            }
                        }
                        .runTaskTimer(TNTWars.instance, 0L, 1L)

        activeAuraTasks[uuid] = task
    }

    fun checkForPlatform(blockList: List<Block>): Boolean {
        var hitAny = false

        if (isRedPlatformActive && blockList.any { Vector(it.x, it.y, it.z) in redPlatformBlocks }
        ) {
            isRedPlatformActive = false
            cleanupTeamPlatform(Team.Red)
            hitAny = true
        }

        if (isBluePlatformActive && blockList.any { Vector(it.x, it.y, it.z) in bluePlatformBlocks }
        ) {
            isBluePlatformActive = false
            cleanupTeamPlatform(Team.Blue)
            hitAny = true
        }

        if (hitAny) {
            if (!isRedPlatformActive && !isBluePlatformActive) {
                platformScanTask?.cancel()
                stopPlatformBar()
            }
            Bukkit.getOnlinePlayers().forEach {
                it.playSound(it.location, Sound.BLOCK_GLASS_BREAK, 1f, 0.5f)
            }
            Bukkit.broadcast(
                    Textial.info(
                            "&c&l💥 An Overcharge Platform was caught in explosion fire and shattered!"
                    )
            )
            return true
        }

        return false
    }

    private fun cleanupPlatforms() {
        cleanupTeamPlatform(Team.Red)
        cleanupTeamPlatform(Team.Blue)
    }

    private fun cleanupTeamPlatform(team: Team) {
        val world = parent.matchWorld ?: return

        val targetBlocks = if (team == Team.Red) redPlatformBlocks else bluePlatformBlocks
        val glowEntity = if (team == Team.Red) redPlatformGlowEntity else bluePlatformGlowEntity

        glowEntity?.remove()
        if (team == Team.Red) redPlatformGlowEntity = null else bluePlatformGlowEntity = null

        for (vec in targetBlocks) {
            val block = world.getBlockAt(vec.blockX, vec.blockY, vec.blockZ)
            if (block.type == Material.YELLOW_CONCRETE) {
                block.setType(Material.AIR, true) // Send packet to clear block visually
            }
        }
        targetBlocks.clear()
    }

    private fun restoreOriginalItem(player: Player) {
        val uuid = player.uniqueId
        val originalItem = originalItems.remove(uuid) ?: return

        val inventory = player.inventory
        var starSlot = -1

        for (i in 0 until inventory.size) {
            val item = inventory.getItem(i) ?: continue
            if (isOverchargeStar(item)) {
                starSlot = i
                break
            }
        }

        if (starSlot != -1) {
            inventory.setItem(
                    starSlot,
                    if (originalItem.type == Material.AIR) null else originalItem
            )
        } else {
            if (originalItem.type != Material.AIR) {
                val leftovers = inventory.addItem(originalItem)
                leftovers.values.forEach { item ->
                    player.world.dropItemNaturally(player.location, item)
                }
            }
        }
    }

    fun clearOvercharge(player: Player, msg: String) {
        if (chargedPlayers.containsKey(player.uniqueId)) {
            chargedPlayers.remove(player.uniqueId)
            playerCharges.remove(player.uniqueId)
            activeAuraTasks.remove(player.uniqueId)?.cancel()
            player.removePotionEffect(PotionEffectType.GLOWING)

            restoreOriginalItem(player)

            if (msg.isNotEmpty()) {
                player.sendMessage(Textial.info(msg))
            }
            stopPlatformBar()
        }
    }

    @EventHandler
    fun onThrow(event: PlayerInteractEvent) {
        val player = event.player
        val item = event.item ?: return

        if (isOverchargeStar(item) && chargedPlayers.containsKey(player.uniqueId)) {
            if (event.action == Action.PHYSICAL) return
            event.isCancelled = true

            val currentCharge = playerCharges.getOrDefault(player.uniqueId, 1.0)

            val projectile = player.launchProjectile(Snowball::class.java)
            projectile.velocity = player.location.direction.multiply(1.5)

            projectile.setMetadata(
                    "overcharge_toss_value",
                    FixedMetadataValue(TNTWars.instance, currentCharge)
            )

            clearOvercharge(player, "")

            player.sendMessage(
                    Textial.info(
                            "&eYou threw the Overcharge Star! If you miss, the star explodes and zaps TNT from a 12 block radius."
                    )
            )
        }
    }
}
