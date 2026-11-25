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
import org.bukkit.event.block.BlockExplodeEvent
import org.bukkit.event.entity.ProjectileHitEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.metadata.FixedMetadataValue
import org.bukkit.persistence.PersistentDataType
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import org.bukkit.scheduler.BukkitRunnable
import org.bukkit.scheduler.BukkitTask
import org.bukkit.scoreboard.Scoreboard
import org.bukkit.util.Vector
import com.jeroenvdg.tntwars.managers.mapManager.CoreDefenseMapData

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
    private var platformCleanupTask: BukkitTask? = null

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

        val coreData = map.modeData<CoreDefenseMapData>()
        if (coreData != null) {
            this.platformMinY = coreData.platformMinY
            this.platformMaxY = coreData.platformMaxY
        }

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

        val periodTicks = 2 * 60 * 20L // 2 minutes

        platformLoopTask = object : BukkitRunnable() {
            override fun run() {
                val world = parent.matchWorld
                if (!parent.isActive || world == null || Bukkit.getWorld(world.uid) == null) {
                    cancel()
                    return
                }

                spawnDualPlatforms()
            }
        }.runTaskTimer(TNTWars.instance, periodTicks, periodTicks)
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
            Bukkit.getLogger().warning("[TNTWars] Overcharge Platforms skipped: No eligible targets found.")
            return
        }

        Bukkit.getOnlinePlayers().forEach {
            it.playSound(it.location, Sound.BLOCK_ENCHANTMENT_TABLE_USE, 1f, 0.5f)
        }

        val msg = StringBuilder("&a&l⚡ &e&lOVERCHARGE PLATFORMS HAVE SPAWNED! &a&l30s to reach them!\n")
        if (redTarget != null) {
            msg.append("&c&lRED PLATFORM NEAR: ${redTarget.name}\n")
        }
        if (blueTarget != null) {
            msg.append("&9&lBLUE PLATFORM NEAR: ${blueTarget.name}")
        }

        Bukkit.broadcast(Textial.info(msg.toString().trimEnd()))

        startPlatformCountdown()

        // Scan both team platforms continuously
        platformScanTask = Bukkit.getScheduler().runTaskTimer(
            TNTWars.instance,
            Runnable {
                if (isRedPlatformActive) {
                    val redPlayer = world.players.firstOrNull { player ->
                        val user = PlayerManager.instance.get(player) ?: return@firstOrNull false
                        if (user.team != Team.Red) return@firstOrNull false

                        val locUnder = player.location.clone().subtract(0.0, 0.1, 0.0)
                        val vecUnder = Vector(locUnder.blockX, locUnder.blockY, locUnder.blockZ)
                        vecUnder in redPlatformBlocks
                    }
                    if (redPlayer != null) chargeDefender(redPlayer, Team.Red)
                }

                if (isBluePlatformActive) {
                    val bluePlayer = world.players.firstOrNull { player ->
                        val user = PlayerManager.instance.get(player) ?: return@firstOrNull false
                        if (user.team != Team.Blue) return@firstOrNull false

                        val locUnder = player.location.clone().subtract(0.0, 0.1, 0.0)
                        val vecUnder = Vector(locUnder.blockX, locUnder.blockY, locUnder.blockZ)
                        vecUnder in bluePlatformBlocks
                    }
                    if (bluePlayer != null) chargeDefender(bluePlayer, Team.Blue)
                }
            },
            0L,
            2L
        )
    }

    private fun spawnPlatformForTeam(team: Team, minX: Int, maxX: Int, minZ: Int, maxZ: Int): Player? {
        val world = parent.matchWorld ?: return null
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
            val offsetY = ThreadLocalRandom.current().nextInt(0, currentRange + 1)
            val offsetZ = ThreadLocalRandom.current().nextInt(-currentRange, currentRange + 1)

            val randomX = (playerLoc.blockX + offsetX).coerceIn(minX, maxX).toDouble()
            val randomY = (playerLoc.blockY + offsetY).coerceIn(platformMinY, platformMaxY).toDouble()
            val randomZ = (playerLoc.blockZ + offsetZ).coerceIn(minZ, maxZ).toDouble()

            val potentialLoc = Location(world, randomX, randomY, randomZ)
            val cx = potentialLoc.blockX
            val cy = potentialLoc.blockY
            val cz = potentialLoc.blockZ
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
                centerLocation = potentialLoc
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
                block.setType(Material.YELLOW_CONCRETE, false)
                targetBlocks.add(Vector(block.x, block.y, block.z))
            }
        }

        val glowLoc = Location(world, (cx - 1).toDouble(), cy.toDouble(), (cz - 1).toDouble())
        val glowEntity = world.spawn(glowLoc, BlockDisplay::class.java) { entity ->
            entity.block = Material.YELLOW_CONCRETE.createBlockData()
            entity.viewRange = 40.0f
            entity.displayWidth = 3.0f
            entity.displayHeight = 1.0f

            val transform = entity.transformation
            transform.scale.set(2.99f, 0.99f, 2.99f)
            transform.translation.set(0.005f, 0.005f, 0.005f)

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

    private fun startPlatformCountdown() {
        platformExpiryTask?.cancel()

        platformExpireTime = System.currentTimeMillis() + 30000L
        platformBar?.setColor(BarColor.YELLOW)
        Bukkit.getOnlinePlayers().forEach { platformBar?.addPlayer(it) }

        platformExpiryTask = Bukkit.getScheduler().runTaskTimer(
            TNTWars.instance,
            Runnable {
                val now = System.currentTimeMillis()
                val timeLeftMs = platformExpireTime - now

                if (timeLeftMs <= 0) {
                    stopPlatformBar()
                    platformScanTask?.cancel()
                    if (isRedPlatformActive || isBluePlatformActive) {
                        cleanupPlatforms()
                        isRedPlatformActive = false
                        isBluePlatformActive = false

                        Bukkit.getOnlinePlayers().forEach {
                            it.playSound(it.location, Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, 1f, 0.5f)
                        }
                        Bukkit.broadcast(
                            Textial.info("&c&lThe Overcharge Platforms have dissolved due to inactivity!")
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

        platformExpiryTask = Bukkit.getScheduler().runTaskTimer(
            TNTWars.instance,
            Runnable {
                val now = System.currentTimeMillis()
                val currentExpire = chargedPlayers[player.uniqueId]

                if (currentExpire == null) {
                    stopPlatformBar()
                    return@Runnable
                }

                val finalCharge = playerCharges.getOrDefault(player.uniqueId, 1.0)
                if (finalCharge <= 0.0) {
                    clearOvercharge(player, "&cYour overcharge star has been fully drained and lost all power!")
                    return@Runnable
                }

                val timeLeftMs = currentExpire - now
                if (timeLeftMs <= 0) {
                    clearOvercharge(player, "&cYour overcharge expired before you could recharge a core!")
                    return@Runnable
                }

                val progress = (timeLeftMs / 30000.0).coerceIn(0.0, 1.0)
                val secondsLeft = ceil(timeLeftMs / 1000.0).toInt()
                val pct = (finalCharge * 100).roundToInt()

                val teamColorChar = if (PlayerManager.instance.get(player)?.team == Team.Red) 'c' else '9'

                platformBar?.setProgress(progress)
                platformBar?.setTitle(
                    org.bukkit.ChatColor.translateAlternateColorCodes(
                        '&',
                        "&a&lOvercharge: &${teamColorChar}&l${player.name} &r&7» &e${secondsLeft}s left! &6($pct% Power)"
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

    private fun chargeDefender(player: Player, team: Team) {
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
        schedulePlatformsCleanup()

        val world = player.world
        world.strikeLightningEffect(player.location)
        world.playSound(player.location, Sound.ITEM_TRIDENT_THUNDER, 1.0f, 0.8f)

        playerCharges[player.uniqueId] = 1.0
        chargedPlayers[player.uniqueId] = System.currentTimeMillis() + 30000L

        val overchargeStar = ItemStack(Material.NETHER_STAR).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName(
                org.bukkit.ChatColor.translateAlternateColorCodes('&', "&b&lOvercharge Star")
            )
            meta.lore = listOf(
                org.bukkit.ChatColor.translateAlternateColorCodes('&', "&7A volatile ball of pure energy."),
                org.bukkit.ChatColor.translateAlternateColorCodes('&', "&eRight-click to throw it at any active core!"),
                "",
                org.bukkit.ChatColor.translateAlternateColorCodes('&', "&c⚡ Vaporizing TNT drains your healing potential!")
            )
            meta.persistentDataContainer.set(overchargeStarKey, PersistentDataType.BOOLEAN, true)
            itemMeta = meta
        }

        val oldItem = player.inventory.itemInMainHand.clone()
        originalItems[player.uniqueId] = oldItem
        player.inventory.setItemInMainHand(overchargeStar)

        player.addPotionEffect(PotionEffect(PotionEffectType.GLOWING, 30 * 20, 0, false, false, true))

        Bukkit.getOnlinePlayers().forEach {
            it.playSound(it.location, Sound.ENTITY_PLAYER_LEVELUP, 1f, 0.5f)
        }

        val teamColorChar = if (team == Team.Red) 'c' else '9'

        player.sendMessage(
            Textial.info("&e&l⚡ OVERCHARGED! Run back to any active core and right-click or throw the overcharge star at the core within 30 seconds to heal it!")
        )
        Bukkit.broadcast(
            Textial.info("&e&l⚡ &${teamColorChar}&l${player.name} &e&lhas been overcharged! Destroy them before they recharge a core!!")
        )

        startFlakAura(player)
        startPlayerChargeCountdown(player)
    }

    private fun startFlakAura(player: Player) {
        val uuid = player.uniqueId
        activeAuraTasks[uuid]?.cancel()

        val task = object : BukkitRunnable() {
            override fun run() {
                if (!player.isOnline || player.isDead || !chargedPlayers.containsKey(uuid)) {
                    cleanup(uuid)
                    return
                }

                val currentCharge = playerCharges.getOrDefault(uuid, 1.0)
                if (currentCharge <= 0.0) return

                val auraRadius = 5.0
                val nearby = player.world.getNearbyEntities(player.location, auraRadius, auraRadius, auraRadius)
                var zappedEntities = 0

                for (entity in nearby) {
                    if (entity is TNTPrimed || entity is org.bukkit.entity.FallingBlock) {
                        entity.remove()
                        zappedEntities++
                        player.world.spawnParticle(Particle.ELECTRIC_SPARK, entity.location, 6, 0.1, 0.1, 0.1, 0.05)
                        player.world.playSound(entity.location, Sound.BLOCK_CONDUIT_ACTIVATE, 0.8f, 1.5f)
                    }
                }

                if (zappedEntities > 0) {
                    val newCharge = (currentCharge - (zappedEntities * 0.01)).coerceAtLeast(0.0)
                    playerCharges[uuid] = newCharge
                    player.playSound(player.location, Sound.ENTITY_BLAZE_SHOOT, 0.5f, 0.5f)
                }

                val colorData = Particle.Spell(Color.WHITE, 1.0f)
                player.world.spawnParticle(Particle.INSTANT_EFFECT, player.location.add(0.0, 1.0, 0.0), 1, 0.3, 0.5, 0.3, 0.0, colorData)
            }

            private fun cleanup(id: UUID) {
                playerCharges.remove(id)
                activeAuraTasks.remove(id)?.cancel()
            }
        }.runTaskTimer(TNTWars.instance, 0L, 1L)

        activeAuraTasks[uuid] = task
    }

    private fun invalidatePlatforms() {
        if (!isRedPlatformActive && !isBluePlatformActive) return
        isRedPlatformActive = false
        isBluePlatformActive = false
        platformScanTask?.cancel()
        stopPlatformBar()
        cleanupPlatforms()
        Bukkit.getOnlinePlayers().forEach {
            it.playSound(it.location, Sound.BLOCK_GLASS_BREAK, 1f, 0.5f)
        }
        Bukkit.broadcast(
            Textial.info("&c&l💥 An Overcharge Platform was caught in a crossfire explosion and shattered!")
        )
    }

    private fun schedulePlatformsCleanup() {
        platformCleanupTask?.cancel()
        platformCleanupTask = Bukkit.getScheduler().runTaskLater(
            TNTWars.instance,
            Runnable { cleanupPlatforms() },
            100L
        )
    }

    fun hitPlatform(blockVector: Vector): Boolean {
        return (isRedPlatformActive && redPlatformBlocks.contains(blockVector)) ||
                (isBluePlatformActive && bluePlatformBlocks.contains(blockVector))
    }

    fun checkForPlatform(blockList: List<Block>): Boolean {
        if (!isRedPlatformActive && !isBluePlatformActive) return false
        val hitPlatform = blockList.any { block ->
            val vec = Vector(block.x, block.y, block.z)
            (isRedPlatformActive && vec in redPlatformBlocks) ||
            (isBluePlatformActive && vec in bluePlatformBlocks)
        }

        if (hitPlatform) {
            invalidatePlatforms()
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
                block.setType(Material.AIR, false)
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
                Textial.info("&eYou threw the Overcharge Star! If you miss, the star explodes and zaps TNT from a 12 block radius")
            )
            player.world.playSound(player.location, Sound.ENTITY_EGG_THROW, 1.0f, 0.8f)
        }
    }

    @EventHandler
    fun onProjectileHit(event: ProjectileHitEvent) {
        val projectile = event.entity

        if (projectile is Snowball && projectile.hasMetadata("overcharge_toss_value")) {
            val charge = projectile.getMetadata("overcharge_toss_value")[0].asDouble()
            val hitBlock = event.hitBlock
            val coreMgr = parent.coreManager

            val blockVector = if (hitBlock != null) Vector(hitBlock.x, hitBlock.y, hitBlock.z) else null
            val targetCore = if (blockVector != null) coreMgr.corePositions[blockVector] else null

            if (targetCore != null && !targetCore.isDestroyed) {
                if (targetCore.health >= 100) {
                    triggerOverchargeExplosion(projectile.location, charge)
                } else {
                    val maxHeal = 40.0
                    val actualHeal = ceil(maxHeal * charge).toInt()

                    targetCore.heal(actualHeal)
                    coreMgr.updateBossBarValues()

                    val coreName = targetCore.type.displayName
                    
                    val shooter = projectile.shooter as? Player
                    val shooterName = shooter?.name ?: "A player"
                    val shooterTeam = PlayerManager.instance.get(shooter)?.team
                    Bukkit.broadcast(
                        Textial.info("&${shooterTeam?.primaryColor?.char}&l$shooterName &a&lhas successfully recharged $coreName &a&land restored &e&l$actualHeal HP&a&l!")
                    )

                    val loc = hitBlock!!.location.add(0.5, 0.5, 0.5)
                    Bukkit.getOnlinePlayers().forEach {
                        it.playSound(it.location, Sound.BLOCK_BEACON_ACTIVATE, 1f, 0.5f)
                    }
                    loc.world?.spawnParticle(Particle.ELECTRIC_SPARK, loc, 60, 0.5, 0.5, 0.5, 0.3)
                    projectile.world.spawnParticle(Particle.FLASH, loc, 15, Color.WHITE)
                }
            } else {
                triggerOverchargeExplosion(projectile.location, charge)
            }

            projectile.remove()
        }
    }

    private fun triggerOverchargeExplosion(location: Location, charge: Double) {
        val world = location.world ?: return
        val radius = 12.0

        world.spawnParticle(Particle.FLASH, location, 3, Color.WHITE)
        world.spawnParticle(Particle.EXPLOSION_EMITTER, location, 1)
        world.spawnParticle(Particle.ELECTRIC_SPARK, location, 80, 2.0, 2.0, 2.0, 0.5)
        world.playSound(location, Sound.ENTITY_GENERIC_EXPLODE, 1.0f, 1.2f)
        world.playSound(location, Sound.ITEM_TRIDENT_THUNDER, 1.2f, 0.6f)

        val nearbyEntities = world.getNearbyEntities(location, radius, radius, radius)
        var tntVaporizedCount = 0

        for (entity in nearbyEntities) {
            if (entity is TNTPrimed) {
                entity.remove()
                tntVaporizedCount++
                world.spawnParticle(Particle.ELECTRIC_SPARK, entity.location, 15, 0.2, 0.2, 0.2, 0.1)
                world.spawnParticle(Particle.SMOKE, entity.location, 10, 0.2, 0.2, 0.2, 0.02)
                world.playSound(entity.location, Sound.BLOCK_FIRE_EXTINGUISH, 0.8f, 1.5f)
            }
        }

        val pct = (charge * 100).toInt()
        if (tntVaporizedCount > 0) {
            Bukkit.broadcast(
                Textial.info("&e&l⚡ SHOCKWAVE! &eAn Overcharge Star ($pct% power) detonated, vaporizing &c&l$tntVaporizedCount primed TNT &ewithin 12 blocks!")
            )
        } else {
            Bukkit.broadcast(
                Textial.info("&c&l⚡ Fizzle... &eAn Overcharge Star ($pct% power) detonated harmlessly, vaporizing no TNT.")
            )
        }
    }

    @EventHandler
    fun onPlayerQuit(event: PlayerQuitEvent) {
        clearOvercharge(event.player, "")
    }

    @EventHandler
    fun onCoreRepairInteract(event: PlayerInteractEvent) {
        if (event.action != Action.RIGHT_CLICK_BLOCK) return
        val player = event.player
        val coreMgr = parent.coreManager

        val expiration = chargedPlayers[player.uniqueId] ?: return

        if (System.currentTimeMillis() > expiration) {
            clearOvercharge(player, "&cYour overcharge expired before you could recharge a core!")
            return
        }

        val clickedBlock = event.clickedBlock ?: return
        val blockVector = Vector(clickedBlock.x, clickedBlock.y, clickedBlock.z)
        val targetCore = coreMgr.corePositions[blockVector] ?: return

        if (targetCore.isDestroyed) {
            clearOvercharge(player, "&cThis core structure has been completely destroyed! It cannot be repaired.")
            return
        }

        if (targetCore.health >= 100) {
            clearOvercharge(player, "&cThis core is already at maximum health! Overcharge is lost!")
            return
        }

        event.isCancelled = true

        val coreName = targetCore.type.displayName

        val charge = playerCharges.getOrDefault(player.uniqueId, 1.0)
        val maxHeal = 40.0
        val actualHeal = ceil(maxHeal * charge).toInt()

        Bukkit.broadcast(
            Textial.info("&9&l${player.name} &a&lhas successfully recharged $coreName &a&land restored &e&l$actualHeal HP&a&l!")
        )

        clearOvercharge(player, "")

        targetCore.heal(actualHeal)
        parent.coreManager.updateBossBarValues()

        val loc = clickedBlock.location.add(0.5, 0.5, 0.5)
        Bukkit.getOnlinePlayers().forEach {
            it.playSound(it.location, Sound.BLOCK_BEACON_ACTIVATE, 1f, 0.5f)
        }
        loc.world?.spawnParticle(Particle.ELECTRIC_SPARK, loc, 60, 0.5, 0.5, 0.5, 0.3)
    }

    @EventHandler
    fun onStarDrop(event: PlayerDropItemEvent) {
        if (isOverchargeStar(event.itemDrop.itemStack)) {
            event.isCancelled = true
            event.player.sendMessage(Textial.info("&cYou cannot drop the Overcharge Star!"))
        }
    }

    @EventHandler
    fun onStarStore(event: InventoryClickEvent) {
        val currentItem = event.currentItem ?: return
        if (isOverchargeStar(currentItem)) {
            if (event.clickedInventory != event.whoClicked.inventory) {
                event.isCancelled = true
                event.whoClicked.sendMessage(Textial.info("&cYou cannot store the Overcharge Star!"))
            }
        }
    }

    @EventHandler
    fun onPlatformBlockExplode(event: BlockExplodeEvent) {
        if (parent.matchWorld == null || (!isRedPlatformActive && !isBluePlatformActive)) return
        val hit = event.blockList().any { block ->
            val vec = Vector(block.x, block.y, block.z)
            (isRedPlatformActive && vec in redPlatformBlocks) ||
            (isBluePlatformActive && vec in bluePlatformBlocks)
        }
        if (hit) {
            invalidatePlatforms()
        }
    }
}