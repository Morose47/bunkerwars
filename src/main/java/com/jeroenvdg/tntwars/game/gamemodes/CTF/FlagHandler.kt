package com.jeroenvdg.tntwars.game.gamemodes.CTF

import com.jeroenvdg.minigame_utilities.Soundial
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.intersects
import com.jeroenvdg.tntwars.EventBus
import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.MatchEndReason
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.managers.mapManager.CTFMapData
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.player.gameContexts.FlagCapturedContext
import com.sk89q.worldedit.math.BlockVector3
import java.util.UUID
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.block.BlockFace
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockExplodeEvent
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.event.player.PlayerInteractEntityEvent
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType

class FlagHandler(
    private val ctf: CTF,
    private val visuals: FlagDisplayManager
) : Listener {

    private val homePedestals = HashMap<Int, BlockVector3>()
    private val flagOwnerTeams = HashMap<Int, Team>()
    private val flagIdByVector = HashMap<BlockVector3, Int>()

    val flagLocations = HashMap<BlockVector3, Int>()
    val flagControllingTeam = HashMap<Int, Team>()

    val flagCarriers = HashMap<UUID, Int>()
    val carrierOriginBase = HashMap<UUID, Team>()

    val teamCaptures = HashMap<Team, Int>()
    val totalFlags = HashMap<Team, Int>()

    fun register() {
        Bukkit.getPluginManager().registerEvents(this, TNTWars.instance)
    }

    fun unregister() {
        HandlerList.unregisterAll(this)
    }

    fun getControlledFlagCount(team: Team): Int =
        flagControllingTeam.values.count { it == team }

    fun getCapturedFlagsString(team: Team): String {
        val controlled = getControlledFlagCount(team)
        val total = totalFlags.values.sum().takeIf { it > 0 } ?: 4
        return "$controlled/$total"
    }

    fun setupFlags(world: World, map: TNTWarsMap) {
        resetState()

        teamCaptures[Team.Red] = 0
        teamCaptures[Team.Blue] = 0

        val ctfData = map.modeData<CTFMapData>() ?: run {
            Bukkit.getLogger().warning("[CTF] Map is missing CTFMapData!")
            return
        }

        var nextId = 1
        for ((team, locations) in ctfData.ctfFlags) {
            totalFlags[team] = locations.size
            val flagMaterial = Material.CRYING_OBSIDIAN

            for (loc in locations) {
                val configLoc = loc.toLocation(world)

                var actualBlockLoc = configLoc
                if (configLoc.block.type != flagMaterial) {
                    val radius = 2
                    var found = false
                    for (x in -radius..radius) {
                        for (y in -radius..radius) {
                            for (z in -radius..radius) {
                                val checkLoc = configLoc.clone().add(x.toDouble(), y.toDouble(), z.toDouble())
                                if (checkLoc.block.type == flagMaterial) {
                                    actualBlockLoc = checkLoc
                                    found = true
                                    break
                                }
                            }
                            if (found) break
                        }
                        if (found) break
                    }

                    if (!found) {
                        configLoc.block.setType(flagMaterial, false)
                        actualBlockLoc = configLoc
                    }
                }

                val blockLoc = Location(
                    world,
                    actualBlockLoc.blockX.toDouble(),
                    actualBlockLoc.blockY.toDouble(),
                    actualBlockLoc.blockZ.toDouble()
                )

                val vec = BlockVector3.at(blockLoc.blockX, blockLoc.blockY, blockLoc.blockZ)
                val flagId = nextId++

                homePedestals[flagId] = vec
                flagOwnerTeams[flagId] = team
                flagIdByVector[vec] = flagId
                flagLocations[vec] = flagId
                flagControllingTeam[flagId] = team

                visuals.spawnFlagDisplay(blockLoc, flagMaterial, team, vec)
            }
        }
    }

    fun carryFlag(player: Player, flagId: Int, originBase: Team, message: String) {
        val flagTeam = flagOwnerTeams[flagId] ?: return

        flagCarriers[player.uniqueId] = flagId
        carrierOriginBase[player.uniqueId] = originBase
        visuals.assignPlayerToFlagTeam(player, flagTeam)
        visuals.setFlagCarrierBossBar(player, flagTeam)

        player.addPotionEffect(
            PotionEffect(PotionEffectType.GLOWING, 999999, 0, false, false, false)
        )

        val activePlayers = Team.Blue.usersInTeam().size + Team.Red.usersInTeam().size
        if (activePlayers > 3) {
            player.addPotionEffect(
                PotionEffect(PotionEffectType.SLOWNESS, 999999, 0, false, false, false)
            )
        }

        Bukkit.broadcast(Textial.info.format(message))
        Soundial.playAll(Soundial.TookFlag, 1f)
    }

    fun clearCarrierEffects(player: Player) {
        flagCarriers.remove(player.uniqueId)
        carrierOriginBase.remove(player.uniqueId)
        visuals.removeFlagCarrierBossBar(player.uniqueId)
        player.removePotionEffect(PotionEffectType.GLOWING)
        player.removePotionEffect(PotionEffectType.SLOWNESS)
    }

    fun passFlag(fromPlayer: Player, toPlayer: Player) {
        val fromUser = PlayerManager.instance.get(fromPlayer) ?: return
        val toUser = PlayerManager.instance.get(toPlayer) ?: return
        if (toUser.team != fromUser.team) return

        if (flagCarriers.containsKey(toPlayer.uniqueId)) {
            fromPlayer.sendMessage(
                Textial.info.format("&${toUser.team.primaryColor.char}&l${toPlayer.name} &c&lis already holding a flag!")
            )
            return
        }

        val flagId = flagCarriers[fromPlayer.uniqueId] ?: return
        val flagTeam = flagOwnerTeams[flagId] ?: return
        val originBase = carrierOriginBase[fromPlayer.uniqueId] ?: flagTeam
        val message =
            "&${fromUser.team.primaryColor.char}&l${fromPlayer.name} &7passed a &${flagTeam.primaryColor.char}&l${flagTeam.name} &7flag to their teammate &${fromUser.team.primaryColor.char}&l${toPlayer.name}!"

        clearCarrierEffects(fromPlayer)
        visuals.removePlayerFromScoreboardTeams(fromPlayer)
        carryFlag(toPlayer, flagId, originBase, message)
    }

    private fun findPlacementInFrontOfRandomFlag(
        world: World,
        targetTeam: Team,
        map: TNTWarsMap?,
        carrierFacing: BlockFace = BlockFace.NORTH
    ): BlockVector3 {
        val placedVectorsInZone = flagLocations.keys.filter { vec ->
            val id = flagLocations[vec]
            flagControllingTeam[id] == targetTeam
        }

        val anchorVec = if (placedVectorsInZone.isNotEmpty()) {
            placedVectorsInZone.random()
        } else {
            val region = map?.modeData<CTFMapData>()?.ctfFlagPosts?.get(targetTeam)?.teamRegion
            if (region != null) {
                val center = region.center
                BlockVector3.at(center.x.toInt(), center.y.toInt(), center.z.toInt())
            } else {
                BlockVector3.at(0, 64, 0)
            }
        }

        val candidateFaces = listOf(
            carrierFacing,
            BlockFace.NORTH,
            BlockFace.SOUTH,
            BlockFace.EAST,
            BlockFace.WEST
        ).distinct()

        for (face in candidateFaces) {
            val candidate = anchorVec.add(face.modX * 2, face.modY * 2, face.modZ * 2)
            val block = world.getBlockAt(candidate.blockX, candidate.blockY, candidate.blockZ)
            if (block.type.isAir && !flagLocations.containsKey(candidate)) {
                return candidate
            }
        }

        for (face in candidateFaces) {
            val candidate = anchorVec.add(face.modX, face.modY, face.modZ)
            val block = world.getBlockAt(candidate.blockX, candidate.blockY, candidate.blockZ)
            if (block.type.isAir && !flagLocations.containsKey(candidate)) {
                return candidate
            }
        }

        for (dx in -2..2) {
            for (dz in -2..2) {
                val candidate = anchorVec.add(dx, 0, dz)
                val block = world.getBlockAt(candidate.blockX, candidate.blockY, candidate.blockZ)
                if (block.type.isAir && !flagLocations.containsKey(candidate)) {
                    return candidate
                }
            }
        }

        return anchorVec
    }

    private fun placeFlagAt(world: World, flagId: Int, vec: BlockVector3, controllerTeam: Team) {
        val ownerTeam = flagOwnerTeams[flagId] ?: return
        val flagMaterial = Material.CRYING_OBSIDIAN
        val blockLoc = Location(world, vec.blockX.toDouble(), vec.blockY.toDouble(), vec.blockZ.toDouble())
        world.getBlockAt(blockLoc.blockX, blockLoc.blockY, blockLoc.blockZ).setType(flagMaterial, false)

        flagLocations[vec] = flagId
        flagControllingTeam[flagId] = controllerTeam
        visuals.spawnFlagDisplay(blockLoc, flagMaterial, ownerTeam, vec)
    }

    fun flagCarrierDied(player: Player, matchWorld: World?) {
        if (matchWorld == null || matchWorld != player.world) return

        val flagId = flagCarriers.remove(player.uniqueId)
        val originBase = carrierOriginBase.remove(player.uniqueId)
        visuals.removeFlagCarrierBossBar(player.uniqueId)

        if (flagId != null && originBase != null) {
            val flagTeam = flagOwnerTeams[flagId] ?: return
            player.removePotionEffect(PotionEffectType.GLOWING)
            player.removePotionEffect(PotionEffectType.SLOWNESS)
            visuals.removePlayerFromScoreboardTeams(player)

            if (originBase == flagTeam) {
                val homeVec = homePedestals[flagId] ?: return
                placeFlagAt(matchWorld, flagId, homeVec, flagTeam)
            } else {
                val dropVec = findPlacementInFrontOfRandomFlag(matchWorld, originBase, ctf.activeMap, player.facing)
                placeFlagAt(matchWorld, flagId, dropVec, originBase)
            }

            val tntWarsPlayer = PlayerManager.instance.get(player)
            val colorChar = tntWarsPlayer?.team?.primaryColor?.char ?: 'f'
            Bukkit.broadcast(
                Textial.info.format(
                    "&${colorChar}&l${player.name} &7died, the &${flagTeam.primaryColor.char}&l${flagTeam.name} &7flag was returned!"
                )
            )

            Soundial.playAll(Soundial.DiedWithFlag, 1f)
        }
    }

    private fun checkAllFlagsWin(winningTeam: Team): Boolean {
        if (flagControllingTeam.isEmpty()) return false
        val ownsAllFlags = flagControllingTeam.values.all { it == winningTeam }
        if (!ownsAllFlags) return false

        val teamName = winningTeam.name.uppercase()
        Bukkit.broadcast(
            Textial.bc.format(
                "&${winningTeam.primaryColor.char}&l${teamName} TEAM &c&lNOW CONTROLS ALL FLAGS AND WON THE MATCH!"
            )
        )

        if (winningTeam == Team.Blue) {
            GameManager.instance.endMatch(MatchEndReason.BlueTeamWon)
        } else {
            GameManager.instance.endMatch(MatchEndReason.RedTeamWon)
        }
        return true
    }

    fun checkIfCaptured(activeMap: TNTWarsMap?, matchWorld: World?) {
        val map = activeMap ?: return
        val world = matchWorld ?: return
        val ctfData = map.modeData<CTFMapData>() ?: return

        for ((uuid, flagId) in flagCarriers.entries.toList()) {
            val player = Bukkit.getPlayer(uuid) ?: continue
            if (!player.isOnline || player.isDead) continue

            val tntUser = PlayerManager.instance.get(player) ?: continue
            val playerTeam = tntUser.team ?: continue

            val targetPost = ctfData.ctfFlagPosts[playerTeam] ?: continue
            val region = targetPost.teamRegion ?: continue

            if (region.intersects(player.location)) {
                val flagTeam = flagOwnerTeams[flagId] ?: continue
                clearCarrierEffects(player)
                visuals.removePlayerFromScoreboardTeams(player)

                if (flagTeam == playerTeam) {
                    val homeVec = homePedestals[flagId] ?: continue
                    placeFlagAt(world, flagId, homeVec, playerTeam)
                    Bukkit.broadcast(
                        Textial.info.format(
                            "&${playerTeam.primaryColor.char}&l${player.name} &7recovered their &${flagTeam.primaryColor.char}&l${flagTeam.name} &7flag!"
                        )
                    )
                } else {
                    val placeVec = findPlacementInFrontOfRandomFlag(world, playerTeam, map, player.facing)
                    placeFlagAt(world, flagId, placeVec, playerTeam)
                    teamCaptures[playerTeam] = (teamCaptures[playerTeam] ?: 0) + 1

                    Bukkit.broadcast(
                        Textial.info.format(
                            "&${playerTeam.primaryColor.char}&l${player.name} &7captured a &${flagTeam.primaryColor.char}&l${flagTeam.name} &7flag!"
                        )
                    )

                    EventBus.onPlayerCaptureFlag.invoke(
                        FlagCapturedContext(
                            capturer = tntUser,
                            team = flagTeam
                        )
                    )
                }

                Soundial.playAll(Soundial.CapturedFlag, 1f)

                if (checkAllFlagsWin(playerTeam)) {
                    break
                }
            }
        }
    }

    fun refreshCarrierGlow() {
        for ((uuid, _) in flagCarriers) {
            val player = Bukkit.getPlayer(uuid)
            if (player != null && player.isOnline && !player.isDead) {
                player.addPotionEffect(
                    PotionEffect(PotionEffectType.GLOWING, 40, 0, false, false, false)
                )
            }
        }
    }

    fun resetState() {
        homePedestals.clear()
        flagOwnerTeams.clear()
        flagIdByVector.clear()
        flagLocations.clear()
        flagControllingTeam.clear()
        flagCarriers.clear()
        carrierOriginBase.clear()
        teamCaptures.clear()
        totalFlags.clear()
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    fun onBlockBreak(event: BlockBreakEvent) {
        if (!ctf.isActive) return
        if (ctf.matchWorld != event.block.world) return

        val tntPlayer = PlayerManager.instance.get(event.player) ?: return
        val playerTeam = tntPlayer.team ?: return

        val vec = BlockVector3.at(event.block.x, event.block.y, event.block.z)
        val flagId = flagLocations[vec] ?: return
        val flagTeam = flagOwnerTeams[flagId] ?: return
        val controllerTeam = flagControllingTeam[flagId]

        event.isCancelled = true

        if (flagCarriers.containsKey(event.player.uniqueId)) {
            event.player.sendMessage(
                Textial.info.format("&cYou are already carrying a flag! Deliver it to your post first.")
            )
            return
        }

        if (controllerTeam == playerTeam) {
            event.player.sendMessage(
                Textial.info.format("&cYour team already controls this flag!")
            )
            return
        }

        event.block.type = Material.AIR
        flagLocations.remove(vec)
        visuals.removeFlagDisplay(vec)

        val originBase = controllerTeam ?: flagTeam
        val verb = if (flagTeam == playerTeam) "recovered" else "stole"
        val carryMessage =
            "&${playerTeam.primaryColor.char}&l${event.player.name} &7$verb a &${flagTeam.primaryColor.char}&l${flagTeam.name} &7flag!"
        carryFlag(event.player, flagId, originBase, carryMessage)
    }

    @EventHandler
    fun onEntityDeath(event: EntityDeathEvent) {
        if (!ctf.isActive) return
        val player = event.entity as? Player ?: return
        flagCarrierDied(player, ctf.matchWorld)
    }

    @EventHandler
    fun onEntityExplode(event: EntityExplodeEvent) {
        if (!ctf.isActive) return
        if (ctf.matchWorld != event.location.world) return

        event.blockList().removeIf { block ->
            val vec = BlockVector3.at(block.x, block.y, block.z)
            flagLocations.containsKey(vec)
        }
    }

    @EventHandler
    fun onBlockExplode(event: BlockExplodeEvent) {
        if (!ctf.isActive) return
        if (ctf.matchWorld != event.block.world) return

        event.blockList().removeIf { block ->
            val vec = BlockVector3.at(block.x, block.y, block.z)
            flagLocations.containsKey(vec)
        }
    }

    @EventHandler
    fun onFlagPass(event: PlayerInteractEntityEvent) {
        if (!ctf.isActive) return
        val player = event.player
        if (!flagCarriers.containsKey(player.uniqueId)) return

        val target = event.rightClicked as? Player ?: return
        passFlag(player, target)
    }
}