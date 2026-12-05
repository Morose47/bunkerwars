package com.jeroenvdg.tntwars.game.gamemodes.Scavenge

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.intersects
import com.jeroenvdg.minigame_utilities.makeItem
import com.jeroenvdg.minigame_utilities.setDisplayName
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Gamemode
import com.jeroenvdg.tntwars.game.GamemodeRuleEntry
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.listeners.GenericItemListener
import com.jeroenvdg.tntwars.managers.mapManager.RegionType
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.sk89q.worldedit.math.BlockVector3
import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.datacomponent.item.Tool
import io.papermc.paper.registry.RegistryKey
import io.papermc.paper.registry.keys.BlockTypeKeys
import io.papermc.paper.registry.set.RegistrySet
import kotlin.random.Random
import net.kyori.adventure.util.TriState
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.block.BlockFace
import org.bukkit.block.ShulkerBox
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockExplodeEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.event.inventory.InventoryOpenEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

class Scavenge : Gamemode, Listener {
    companion object {
        var instance: Scavenge? = null
            private set
    }

    data class ShulkerData(
            val team: Team,
            val rarity: ShulkerRarity,
            var isPopulated: Boolean = false
    )

    override val id = "Scavenge"
    override val displayName = "§b§lScavenge"

    override val isActive: Boolean
        get() = instance == this

    var activeMap: TNTWarsMap? = null
    var matchWorld: World? = null
    var isFirstTick = true
    private var lastRestockSecond: Int = -1

    val shulkers = HashMap<BlockVector3, ShulkerData>()

    override val rules: List<GamemodeRuleEntry> =
            listOf(
                    GamemodeRuleEntry(
                            header = "&f&lTeam Objectives",
                            description =
                                    "No longer having the item selector, both teams must scavenge for items on their islands to build cannons\nWith limited resources, teams must work together to eliminate the enemy team"
                    ),
                    GamemodeRuleEntry(
                            header = "&f&lShulker Boxes",
                            description =
                                    "They are indestructible and carry loot with the color of the box representing it's rarity\n&fWhite &7shulker boxes are &fCommon&7, they have TNT, stone bricks, redstone dust, and redstone torches\n&aLime &7shulker boxes are &aUncommon&7, they have dispensers, water buckets, levers, and redstone repeaters\n&9Blue &7shulker boxes are &9Rare&7, they have fences, regular pistons, stone brick stairs, smooth stone slabs, iron chains, and ladders\n&5Purple &7shulker boxes are &5Epic&7, they have soul sand, slime blocks, sticky pistons, observers, redstone comparators, redstone block and, sponges\n&eYellow &7shulker boxes are &eLegendary&7, they have TNT Minecarts, rails, pre-filled dispensers, and knockback spear"
                    ),
                    GamemodeRuleEntry(
                            header = "&6&lRestock Periods",
                            description =
                                    "Every &e2 minutes &7the shulker boxes restock with more items"
                    ),
                    GamemodeRuleEntry(
                            header = "&e&lBlock Changes",
                            description =
                                    "&cDispensers no longer come pre-filled&7, you must manually load dispensers with TNT"
                    ),
                    GamemodeRuleEntry(
                            header = "&b&lItem Changes",
                            description =
                                    "&cWater Buckets are no longer infinite&7, the data centers are using them so we can't provide you with more water"
                    )
            )

    override fun onStart(map: TNTWarsMap, world: World) {
        println("Scavenge initiated! on ${map.worldName}")
        if (instance != null && instance != this) {
            instance?.onEnd()
        }

        instance = this

        this.activeMap = map
        this.matchWorld = world
        this.isFirstTick = true
        this.lastRestockSecond = -1

        Bukkit.getPluginManager().registerEvents(this, TNTWars.instance)

        spawn(30)
    }

    override fun onEnd() {
        BlockBreakEvent.getHandlerList().unregister(this as Listener)
        EntityExplodeEvent.getHandlerList().unregister(this as Listener)
        BlockExplodeEvent.getHandlerList().unregister(this as Listener)
        PlayerInteractEvent.getHandlerList().unregister(this as Listener)
        InventoryOpenEvent.getHandlerList().unregister(this as Listener)

        shulkers.clear()
        lastRestockSecond = -1
        matchWorld = null
        activeMap = null
        if (instance == this) {
            instance = null
        }
    }

    private fun fillInventoryRandomSlots(
            inventory: Inventory,
            rarity: ShulkerRarity,
            clearFirst: Boolean
    ) {
        if (clearFirst) {
            inventory.clear()
        }

        val itemsToInclude = generateLootItemsFor(rarity)
        val chosenSlots = mutableSetOf<Int>()

        for (item in itemsToInclude) {
            var slot = Random.nextInt(0, inventory.size)
            var attempts = 0
            while (!chosenSlots.add(slot) && attempts < 15) {
                slot = Random.nextInt(0, inventory.size)
                attempts++
            }
            inventory.setItem(slot, item)
        }
    }

    override fun onTick() {
        if (isFirstTick) {
            isFirstTick = false
            return
        }

        val timeLeft = GameManager.instance.getTimeLeft()

        // Restock every 2 minutes (120 seconds)
        if (timeLeft > 0 && timeLeft % 120 == 0 && timeLeft != lastRestockSecond) {
            lastRestockSecond = timeLeft
            val currentWorld = matchWorld ?: return
            var restockedAny = false

            for ((vec, data) in shulkers) {
                if (!currentWorld.isChunkLoaded(vec.x shr 4, vec.z shr 4)) continue

                val block = currentWorld.getBlockAt(vec.x, vec.y, vec.z)
                val shulker = block.state as? ShulkerBox ?: continue
                val inv = shulker.snapshotInventory

                val before = inv.contents.map { it?.clone() }

                // If never opened yet, generate initial loot first without clearing anything later
                if (!data.isPopulated) {
                    fillInventoryRandomSlots(inv, data.rarity, clearFirst = false)
                    data.isPopulated = true
                }

                // Add restock items onto existing stacks and open slots
                val newLoot = generateLootItemsFor(data.rarity)
                inv.addItem(*newLoot.toTypedArray())

                val changed = inv.contents.indices.any { idx -> before[idx] != inv.contents[idx] }

                if (changed) {
                    shulker.update(true, false)
                    restockedAny = true
                }
            }

            if (restockedAny) {
                Bukkit.broadcast(
                        Textial.info.format("&e&l⚡ Shulker boxes have restocked with fresh loot!")
                )
            }
        }
    }

    fun giveMultitool(player: Player) {
        val item =
                makeItem(Material.NETHERITE_PICKAXE) {
                    withPersistentData(
                            GenericItemListener.droppableKey,
                            PersistentDataType.BOOLEAN,
                            false
                    )

                    named("&fMultitool")
                    setLore {
                        line("Can be used to quickly break")
                        line(" every block in the game")
                    }
                    unbreakable()
                }

        item.setData(
                DataComponentTypes.TOOL,
                Tool.tool()
                        .addRules(
                                ItemStack(Material.NETHERITE_SHOVEL)
                                                .getData(DataComponentTypes.TOOL)!!
                                        .rules()
                        )
                        .addRules(
                                ItemStack(Material.NETHERITE_AXE).getData(DataComponentTypes.TOOL)!!
                                        .rules()
                                        .map {
                                            Tool.rule(
                                                    it.blocks(),
                                                    it.speed()?.times(2f) ?: 1f,
                                                    it.correctForDrops()
                                            )
                                        }
                        )
                        .addRules(
                                ItemStack(Material.NETHERITE_PICKAXE)
                                                .getData(DataComponentTypes.TOOL)!!
                                        .rules()
                                        .map {
                                            Tool.rule(
                                                    it.blocks(),
                                                    it.speed()?.times(3f) ?: 1f,
                                                    it.correctForDrops()
                                            )
                                        }
                        )
                        .addRules(
                                ItemStack(Material.SHEARS).getData(DataComponentTypes.TOOL)!!
                                        .rules()
                        )
                        .addRule(
                                Tool.rule(
                                        RegistrySet.keySet(RegistryKey.BLOCK, BlockTypeKeys.COBWEB),
                                        100f,
                                        TriState.FALSE
                                )
                        )
                        .defaultMiningSpeed(10f)
                        .damagePerBlock(0)
                        .build()
        )

        item.setDisplayName("&fMultitool")

        if (!player.inventory.contains(Material.NETHERITE_PICKAXE)) player.inventory.addItem(item)
    }

    @EventHandler
    fun onBlockBreak(event: BlockBreakEvent) {
        val scavenge = instance ?: return
        if (scavenge.matchWorld != event.block.world) return

        val vec = BlockVector3.at(event.block.x, event.block.y, event.block.z)
        if (scavenge.shulkers.containsKey(vec)) {
            event.isCancelled = true
        }
    }

    @EventHandler
    fun onEntityExplode(event: EntityExplodeEvent) {
        val scavenge = instance ?: return
        if (scavenge.matchWorld != event.location.world) return

        event.blockList().removeIf { block ->
            val vec = BlockVector3.at(block.x, block.y, block.z)
            scavenge.shulkers.containsKey(vec)
        }
    }

    @EventHandler
    fun onBlockExplode(event: BlockExplodeEvent) {
        val scavenge = instance ?: return
        if (scavenge.matchWorld != event.block.world) return

        event.blockList().removeIf { block ->
            val vec = BlockVector3.at(block.x, block.y, block.z)
            scavenge.shulkers.containsKey(vec)
        }
    }

    @EventHandler
    fun onPlayerInteract(event: PlayerInteractEvent) {
        if (event.action != Action.RIGHT_CLICK_BLOCK) return
        val block = event.clickedBlock ?: return
        val scavenge = instance ?: return
        if (scavenge.matchWorld != block.world) return

        val vec = BlockVector3.at(block.x, block.y, block.z)
        if (scavenge.shulkers.containsKey(vec)) {
            // Handled via InventoryOpenEvent
        }
    }

    @EventHandler
    fun onInventoryOpen(event: InventoryOpenEvent) {
        val shulkerBox = event.inventory.holder as? ShulkerBox ?: return
        val location = shulkerBox.location
        if (location.world != matchWorld) return

        val vec = BlockVector3.at(location.blockX, location.blockY, location.blockZ)
        val data = shulkers[vec] ?: return

        if (data.isPopulated) return

        // Populate directly into the opened inventory so players see items immediately
        fillInventoryRandomSlots(event.inventory, data.rarity, clearFirst = true)
        data.isPopulated = true

        val blockShulker = location.block.state as? ShulkerBox
        if (blockShulker != null) {
            blockShulker.inventory.contents =
                    event.inventory.contents.map { it?.clone() }.toTypedArray()
            blockShulker.update(true, false)
        }
    }

    enum class ShulkerRarity {
        COMMON,
        UNCOMMON,
        RARE,
        EPIC,
        LEGENDARY;

        companion object {
            fun fromMaterial(material: Material): ShulkerRarity =
                    when (material) {
                        Material.WHITE_SHULKER_BOX -> COMMON
                        Material.LIME_SHULKER_BOX -> UNCOMMON
                        Material.BLUE_SHULKER_BOX -> RARE
                        Material.PURPLE_SHULKER_BOX -> EPIC
                        Material.YELLOW_SHULKER_BOX -> LEGENDARY
                        else -> COMMON
                    }
        }
    }

    private fun generateLootItemsFor(rarity: ShulkerRarity): List<ItemStack> {
        return when (rarity) {
            ShulkerRarity.COMMON ->
                    listOf(
                            ItemStack(Material.TNT, Random.nextInt(8, 25)),
                            ItemStack(Material.STONE_BRICKS, Random.nextInt(16, 49)),
                            ItemStack(Material.REDSTONE, Random.nextInt(16, 49)),
                            ItemStack(Material.REDSTONE_TORCH, Random.nextInt(8, 25))
                    )
            ShulkerRarity.UNCOMMON -> {
                val list =
                        mutableListOf(
                                ItemStack(Material.DISPENSER, Random.nextInt(4, 13)),
                                ItemStack(Material.WATER_BUCKET, 1),
                                ItemStack(Material.LEVER, Random.nextInt(4, 13)),
                                ItemStack(Material.REPEATER, Random.nextInt(4, 13))
                        )
                list
            }
            ShulkerRarity.RARE ->
                    listOf(
                            ItemStack(Material.OAK_FENCE, Random.nextInt(8, 25)),
                            ItemStack(Material.PISTON, Random.nextInt(4, 13)),
                            ItemStack(Material.STONE_BRICK_STAIRS, Random.nextInt(8, 25)),
                            ItemStack(Material.SMOOTH_STONE_SLAB, Random.nextInt(8, 25)),
                            ItemStack(Material.IRON_CHAIN, Random.nextInt(8, 25)),
                            ItemStack(Material.LADDER, Random.nextInt(8, 25))
                    )
            ShulkerRarity.EPIC ->
                    listOf(
                            ItemStack(Material.SOUL_SAND, Random.nextInt(8, 25)),
                            ItemStack(Material.SLIME_BLOCK, Random.nextInt(4, 13)),
                            ItemStack(Material.STICKY_PISTON, Random.nextInt(4, 13)),
                            ItemStack(Material.OBSERVER, Random.nextInt(4, 13)),
                            ItemStack(Material.COMPARATOR, Random.nextInt(4, 13)),
                            ItemStack(Material.REDSTONE_BLOCK, Random.nextInt(2, 7)),
                            ItemStack(Material.SPONGE, Random.nextInt(2, 7))
                    )
            ShulkerRarity.LEGENDARY -> {
                val list =
                        mutableListOf<ItemStack>(
                                ItemStack(Material.TNT_MINECART, Random.nextInt(2, 5)),
                                ItemStack(Material.RAIL, Random.nextInt(8, 25)),
                                ItemStack(Material.POWERED_RAIL, Random.nextInt(4, 13)),
                                ItemStack(Material.ACTIVATOR_RAIL, Random.nextInt(4, 13)),
                                ItemStack(Material.DETECTOR_RAIL, Random.nextInt(4, 13))
                        )
                val dispenserCount = Random.nextInt(1, 4)
                for (i in 0 until dispenserCount) {
                    val dispItem = ItemStack(Material.DISPENSER, 1)
                    val meta = dispItem.itemMeta as? org.bukkit.inventory.meta.BlockStateMeta
                    if (meta != null) {
                        val dispState = meta.blockState as? org.bukkit.block.Dispenser
                        if (dispState != null) {
                            dispState.inventory.addItem(ItemStack(Material.TNT, 64))
                            meta.blockState = dispState
                            dispItem.setItemMeta(meta)
                        }
                    }
                    list.add(dispItem)
                }
                val spear =
                        ItemStack(Material.WOODEN_SPEAR).apply {
                            itemMeta =
                                    itemMeta?.apply {
                                        setDisplayName("§eWooden Spear")
                                        addEnchant(
                                                org.bukkit.enchantments.Enchantment.KNOCKBACK,
                                                2,
                                                true
                                        )
                                    }
                        }
                list.add(spear)
                list
            }
        }
    }

    private fun spawn(perTeam: Int) {
        if (matchWorld == null) return

        val map = GameManager.instance.activeMap
        val protected =
                map.getMapData().regions.filter {
                    it.type == RegionType.Protected || it.type == RegionType.Wall
                }
        val spawns = map.spawns.values.flatten()

        for (team in listOf(Team.Red, Team.Blue)) {
            val region = map.teamRegions[team] ?: continue
            val min = region.minimumPoint
            val max = region.maximumPoint
            val bottom = maxOf(min.blockY, matchWorld!!.minHeight + 1, map.voidHeight + 1)
            val top = minOf(max.blockY, matchWorld!!.maxHeight - 1)
            if (bottom > top) continue

            val commonCount = Math.round(perTeam * 0.45f)
            val uncommonCount = Math.round(perTeam * 0.25f)
            val rareCount = Math.round(perTeam * 0.15f)
            val epicCount = Math.round(perTeam * 0.10f)
            val legendaryCount =
                    (perTeam - (commonCount + uncommonCount + rareCount + epicCount)).coerceAtLeast(
                            0
                    ) + 1

            val teamShulkerPool =
                    mutableListOf<Material>().apply {
                        addAll(List(commonCount) { Material.WHITE_SHULKER_BOX })
                        addAll(List(uncommonCount) { Material.LIME_SHULKER_BOX })
                        addAll(List(rareCount) { Material.BLUE_SHULKER_BOX })
                        addAll(List(epicCount) { Material.PURPLE_SHULKER_BOX })
                        addAll(List(legendaryCount) { Material.YELLOW_SHULKER_BOX })
                    }

            teamShulkerPool.shuffle()

            var placed = 0
            val columns = HashSet<Pair<Int, Int>>()

            for (attempt in 0 until perTeam * 30) {
                if (placed >= perTeam || teamShulkerPool.isEmpty()) break
                val x = Random.nextInt(min.blockX, max.blockX + 1)
                val z = Random.nextInt(min.blockZ, max.blockZ + 1)
                if (!columns.add(x to z)) continue

                val startY = Random.nextInt(bottom, top + 1)

                for (y in startY downTo bottom) {
                    val block = matchWorld!!.getBlockAt(x, y, z)
                    if (!block.type.isAir || !block.getRelative(BlockFace.DOWN).type.isSolid)
                            continue
                    if (protected.any { it.region?.intersects(block.location) == true }) break
                    if (spawns.any { it.distanceSquared(block.location) < 9 }) break
                    if (map.teamRegions.any {
                                it.key != team && it.value.intersects(block.location)
                            }
                    )
                            break

                    var isFlat = true
                    for (dx in -1..1) {
                        for (dz in -1..1) {
                            val supportBelow = matchWorld!!.getBlockAt(x + dx, y - 1, z + dz)
                            val atOrAbove = matchWorld!!.getBlockAt(x + dx, y, z + dz)

                            val belowIsSolid = !supportBelow.type.isAir
                            val aboveIsClear = atOrAbove.type.isAir || !atOrAbove.type.isSolid

                            if (!belowIsSolid || !aboveIsClear) {
                                isFlat = false
                                break
                            }
                        }
                        if (!isFlat) break
                    }
                    if (isFlat) break

                    val shulkerType = teamShulkerPool.removeAt(teamShulkerPool.lastIndex)

                    block.setType(shulkerType, false)

                    val rarity = ShulkerRarity.fromMaterial(shulkerType)
                    val targetVector = BlockVector3.at(x, y, z)
                    shulkers[targetVector] = ShulkerData(team, rarity, isPopulated = false)

                    placed++
                    break
                }
            }
        }
    }
}
