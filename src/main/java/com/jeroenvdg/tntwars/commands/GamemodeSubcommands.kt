package com.jeroenvdg.tntwars.commands

import com.jeroenvdg.minigame_utilities.commands.CommandData
import com.jeroenvdg.minigame_utilities.commands.CommandError
import com.jeroenvdg.minigame_utilities.commands.builders.CommandBuilder
import com.jeroenvdg.tntwars.commands.parameters.teamParam
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.Bastion
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.HoldoutDifficulty
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.MobArchetype
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.RoundSchedule
import com.jeroenvdg.tntwars.game.gamemodes.CoreDefense.CoreDefense
import com.jeroenvdg.tntwars.game.gamemodes.Siege.Siege
import com.jeroenvdg.tntwars.game.gamemodes.TestRound.TestRound
import org.bukkit.entity.Player

object GamemodeSubcommands {

    fun register(builder: CommandBuilder) {
        builder.apply {
            commandGroup("siege") {
                permissions("tntwars.game.admin")
                validator { _, _ ->
                    if (GameManager.instance.activeGamemode !is Siege) {
                        throw CommandError("The current gamemode is not Siege!")
                    }
                }

                helpCommand()
                subCommand("setCoreHealth") {
                    intParam("Health", true, positiveOnly = true)
                    execute(::setSiegeCoreHealth)
                }
            }

            commandGroup("coredefense") {
                permissions("tntwars.game.admin")
                validator { _, _ ->
                    if (GameManager.instance.activeGamemode !is CoreDefense) {
                        throw CommandError("The current gamemode is not Core Defense!")
                    }
                }

                helpCommand()
                subCommand("setCoreHealth") {
                    teamParam("Team", true, includeSpectatorTeam = false)
                    intParam("Health", true, positiveOnly = true)
                    execute(::setCdCoreHealth)
                }
            }

            commandGroup("testround") {
                permissions("tntwars.game.admin")
                validator { _, _ ->
                    if (GameManager.instance.activeGamemode !is TestRound) {
                        throw CommandError("This is not a test round!")
                    }
                }

                helpCommand()
                subCommand("regenTargets") { execute(::trRegenTargets) }
                subCommand("regenWall") { execute(::trRegenWall) }
            }

            commandGroup("bastion") {
                permissions("tntwars.game.admin")
                validator { _, _ ->
                    if (GameManager.instance.activeGamemode !is Bastion) {
                        throw CommandError("The current gamemode is not Bastion!")
                    }
                }

                helpCommand()
                subCommand("addGold") {
                    intParam("Amount", true, positiveOnly = true)
                    execute(::addBastionGold)
                }
                subCommand("setGold") {
                    intParam("Amount", true, min = 0)
                    execute(::setBastionGold)
                }
                subCommand("setDifficulty") {
                    enumParam<HoldoutDifficulty>("Difficulty", true)
                    execute(::setBastionDifficulty)
                }
                subCommand("spawn") {
                    enumParam<MobArchetype>("Archetype", true)
                    intParam("Count", false, min = 1)
                    execute(::spawnBastionMob)
                }
                subCommand("clearMobs") { execute(::clearBastionMobs) }

                subCommand("setRound") {
                    intParam("Round", true, min = 1)
                    execute { data, sender ->
                        val bastion = activeBastion()
                        val roundManager = bastion.roundManager
                            ?: throw CommandError("RoundManager is not running!")
                        val target = data.getParam<Int>("Round")
                        roundManager.jumpToRound(target)
                        sender.sendMessage(
                            data.format("Jumped to Round &p${roundManager.currentRound}&r/&s${RoundSchedule.totalRounds}")
                        )
                    }
                }

                subCommand("skipRound") {
                    execute { data, sender ->
                        val bastion = activeBastion()
                        val roundManager = bastion.roundManager
                            ?: throw CommandError("RoundManager is not running!")
                        if (!roundManager.skipCurrentRound()) {
                            throw CommandError("No active round to skip!")
                        }
                        sender.sendMessage(data.format("Skipped current Bastion round"))
                    }
                }
            }
        }
    }

    // --- Siege ---
    private fun setSiegeCoreHealth(data: CommandData, sender: Player) {
        val newHealth = data.getParam<Int>("Health")
        Siege.instance?.blueCore!!.setHealth(newHealth)
        Siege.instance?.coreController?.updateBossBar()
        sender.sendMessage(data.format("The siege core health is now &p${newHealth}"))
    }

    // --- Core Defense ---
    private fun setCdCoreHealth(data: CommandData, sender: Player) {
        val team = data.getParam<Team>("Team")
        val newHealth = data.getParam<Int>("Health")
        if (team == Team.Blue) {
            CoreDefense.instance?.coreManager!!.blueCore!!.setHealth(newHealth)
        } else {
            CoreDefense.instance?.coreManager!!.redCore!!.setHealth(newHealth)
        }

        CoreDefense.instance?.coreManager!!.updateBossBarValues()
        sender.sendMessage(
                data.format(
                        "The &${team.primaryColor.char}${team.name} Core &rhealth is now &p${newHealth}"
                )
        )
    }

    // --- Test Round ---
    private fun trRegenTargets(data: CommandData, sender: Player) {
        TestRound.instance?.regenTargets()
        sender.sendMessage(data.format("Force regenerated targets"))
    }

    private fun trRegenWall(data: CommandData, sender: Player) {
        TestRound.instance?.regenWall()
        sender.sendMessage(data.format("Force regenerated wall"))
    }

    // --- Bastion ---
    private fun activeBastion(): Bastion =
            Bastion.instance ?: throw CommandError("Bastion is not currently active!")

    private fun addBastionGold(data: CommandData, sender: Player) {
        val amount = data.getParam<Int>("Amount")
        val bastion = activeBastion()
        bastion.upgradeManager.addGold(amount, "Admin grant")
        sender.sendMessage(
                data.format(
                        "Added &p${amount}g &rto team gold (Total: &s${bastion.upgradeManager.state.gold}g&r)"
                )
        )
    }

    private fun setBastionGold(data: CommandData, sender: Player) {
        val amount = data.getParam<Int>("Amount")
        val bastion = activeBastion()
        bastion.upgradeManager.state.gold = amount
        sender.sendMessage(data.format("Set Bastion team gold to &p${amount}g"))
    }

    private fun setBastionDifficulty(data: CommandData, sender: Player) {
        val difficulty = data.getParam<HoldoutDifficulty>("Difficulty")
        val bastion = activeBastion()
        bastion.setDifficulty(difficulty)
        sender.sendMessage(
                data.format(
                        "Set Bastion difficulty to &p${difficulty.displayName} &r(&s${difficulty.startingLives} &rlives)"
                )
        )
    }

    private fun spawnBastionMob(data: CommandData, sender: Player) {
        val archetype = data.getParam<MobArchetype>("Archetype")
        val count = if (data.hasParam<Int>("Count")) data.getParam<Int>("Count") else 1
        val bastion = activeBastion()

        var spawned = 0
        repeat(count) {
            if (bastion.mobHandler.spawnMob(archetype) != null) {
                spawned++
            }
        }
        sender.sendMessage(
                data.format("Spawned &p${spawned}x &s${archetype.displayName}")
        )
    }

    private fun clearBastionMobs(data: CommandData, sender: Player) {
        val bastion = activeBastion()
        val count = bastion.mobHandler.activeMobCount
        bastion.mobHandler.clearAll()
        sender.sendMessage(data.format("Cleared &p${count} &ractive Bastion mobs"))
    }
}