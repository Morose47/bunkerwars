package com.jeroenvdg.tntwars.interfaces

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.gui.guibuilders.ChestMenu
import com.jeroenvdg.minigame_utilities.gui.guibuilders.IMenu
import com.jeroenvdg.minigame_utilities.gui.player
import com.jeroenvdg.minigame_utilities.gui.slots.addButton
import com.jeroenvdg.minigame_utilities.gui.slots.addItem
import com.jeroenvdg.minigame_utilities.makeItem
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.HoldoutDifficulty
import com.jeroenvdg.tntwars.listeners.GenericItemListener
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

class BastionDifficultyInterface : IPlayerGUI {

    companion object : GUISingleton<BastionDifficultyInterface>("BastionDifficultyInterface") {
        private lateinit var voteItemStack: ItemStack

        val difficultyVoteItem: ItemStack
            get() = if (instance.isVisible && ::voteItemStack.isInitialized) {
                voteItemStack
            } else {
                ItemStack(Material.AIR)
            }

        private val OPTION_SLOTS = listOf(10, 12, 14, 16)
    }

    enum class DifficultyOption(
        val difficulty: HoldoutDifficulty,
        val colorCode: String,
        val icon: Material,
        val tagline: String
    ) {
        EASY(
            difficulty = HoldoutDifficulty.EASY,
            colorCode = "&a",
            icon = Material.LIME_DYE,
            tagline = "Slightly slower mobs and relaxed spawn pacing."
        ),
        NORMAL(
            difficulty = HoldoutDifficulty.NORMAL,
            colorCode = "&e",
            icon = Material.YELLOW_DYE,
            tagline = "Standard Bastion holdout balance and pacing."
        ),
        HARD(
            difficulty = HoldoutDifficulty.HARD,
            colorCode = "&6",
            icon = Material.ORANGE_DYE,
            tagline = "Faster mobs and quicker wave spawns."
        ),
        EXTREME(
            difficulty = HoldoutDifficulty.EXTREME,
            colorCode = "&c",
            icon = Material.RED_DYE,
            tagline = "Sudden-death pressure with boss encores."
        );

        val label: String
            get() = difficulty.displayName

        val goldMultiplierLabel: String
            get() {
                val trimmed = BigDecimal.valueOf(difficulty.bountyMultiplier)
                    .setScale(2, RoundingMode.HALF_UP)
                    .stripTrailingZeros()
                    .toPlainString()
                return "${trimmed}x"
            }

        val description: List<String>
            get() = listOf(
                "&7${difficulty.startingLives} lives · ${difficulty.maxWaves} waves · $goldMultiplierLabel gold bounty",
                "&7$tagline"
            )
    }

    data class DifficultyVote(val option: DifficultyOption, val amount: Int)

    override val name: String
        get() = guiName

    var isVisible: Boolean = true
        private set

    private val votes = ConcurrentHashMap<UUID, DifficultyVote>()

    override fun create() {
        voteItemStack = makeItem(Material.KNOWLEDGE_BOOK) {
            named("&eBastion Difficulty Vote")
            setLore {
                line("&7Vote on the difficulty for Bastion")
                line("")
                defaultLine("&x&F&C&D&0&5&C▶ ${Textial.toSmallText("click to open")}")
            }
            withPersistentData(GenericItemListener.guiKey, name)
            withPersistentData(GenericItemListener.movableKey, PersistentDataType.BOOLEAN, false)
            withPersistentData(GenericItemListener.droppableKey, PersistentDataType.BOOLEAN, false)
        }
        isVisible = true
        votes.clear()
    }

    fun setVisible(visible: Boolean) {
        isVisible = visible
    }

    fun resetVotes() {
        votes.clear()
    }

    override fun open(player: Player) {
        if (!isVisible) {
            Soundial.play(player, Soundial.Fail)
            player.sendMessage(Textial.deserialize("&cDifficulty voting has already closed!"))
            return
        }

        val totalVotes = votes.values.sumOf { it.amount }
        val currentVote = votes[player.uniqueId]

        val menu: IMenu = ChestMenu("Vote for Bastion Difficulty", 3) {
            val filler = makeItem(Material.GRAY_STAINED_GLASS_PANE) { named(" ") }
            for (slot in 0 until 27) {
                addItem(slot, filler)
            }

            addItem(
                4,
                makeItem(Material.BOOK) {
                    named("&e&lDifficulty Voting")
                    setLore {
                        line("&7Total Votes: &f$totalVotes")
                        line(
                            "&7Your Vote: &f${currentVote?.option?.let { "${it.colorCode}${it.label}" } ?: "&7None"}"
                        )
                        line("")
                        line("&7Winning difficulty applies at match start.")
                    }
                }
            )

            DifficultyOption.entries.forEachIndexed { idx, option ->
                val slot = OPTION_SLOTS.getOrNull(idx) ?: return@forEachIndexed
                val optionVotes = votes.values.filter { it.option == option }.sumOf { it.amount }
                val isSelected = currentVote?.option == option

                val optionItem = makeItem(option.icon) {
                    named("${option.colorCode}&l${option.label} &7[$optionVotes]")
                    setLore {
                        line("")
                        for (descLine in option.description) {
                            line(descLine)
                        }
                        line("")
                        if (isSelected) {
                            line("&a✔ You voted for this difficulty")
                        } else {
                            defaultLine("&x&F&C&D&0&5&C▶ ${Textial.toSmallText("click to vote")}")
                        }
                    }
                    flag(ItemFlag.HIDE_ATTRIBUTES)
                }

                addButton(slot) {
                    displayItem = optionItem
                    onClick { event ->
                        castVote(event.player, option)
                    }
                }
            }
        }

        menu.open(player)
        Soundial.play(player, Soundial.UIOpen)
    }

    private fun castVote(player: Player, chosen: DifficultyOption) {
        if (!isVisible) {
            Soundial.play(player, Soundial.Fail)
            return
        }

        val previous = votes[player.uniqueId]
        if (previous?.option == chosen) {
            Soundial.play(player, Soundial.Fail)
            player.sendMessage(
                Textial.deserialize("&cYou have already voted for ${chosen.colorCode}${chosen.label}&c.")
            )
            return
        }

        val count = getVoteCount(player)
        votes[player.uniqueId] = DifficultyVote(chosen, count)
        Soundial.play(player, Soundial.Success)
        player.sendMessage(
            Textial.deserialize(
                "&7ℹ &aYou voted for ${chosen.colorCode}&l${chosen.label}&a. &7($count votes)"
            )
        )
        open(player)
    }

    private fun getVoteCount(player: Player): Int {
        var value = 1
        for (perm in player.effectivePermissions.filter { it.permission.startsWith("cubedcraft.mapvotes.") }) {
            val raw = perm.permission.removePrefix("cubedcraft.mapvotes.")
            raw.toIntOrNull()?.let { value = it }
        }
        return value.coerceAtLeast(1)
    }

    fun resolveWinningOption(): DifficultyOption {
        if (votes.isEmpty()) return DifficultyOption.NORMAL

        val totals = DifficultyOption.entries.associateWith { opt ->
            votes.values.filter { it.option == opt }.sumOf { it.amount }
        }
        val maxVotes = totals.values.maxOrNull() ?: 0
        if (maxVotes <= 0) return DifficultyOption.NORMAL

        // Ties favor the higher difficulty option
        return DifficultyOption.entries.lastOrNull { totals[it] == maxVotes }
            ?: DifficultyOption.NORMAL
    }

    fun resolveWinningDifficulty(): HoldoutDifficulty =
        resolveWinningOption().difficulty
}