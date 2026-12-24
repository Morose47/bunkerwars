package com.jeroenvdg.tntwars.commands

import com.jeroenvdg.minigame_utilities.LocationLike
import com.jeroenvdg.minigame_utilities.commands.*
import com.jeroenvdg.minigame_utilities.commands.builders.CommandBuilder
import com.jeroenvdg.minigame_utilities.round
import com.jeroenvdg.tntwars.commands.parameters.teamParam
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.managers.mapManager.BastionMapData
import com.jeroenvdg.tntwars.managers.mapManager.BastionRouteConfig
import com.jeroenvdg.tntwars.managers.mapManager.BWMapData
import com.jeroenvdg.tntwars.managers.mapManager.CTFMapData
import com.jeroenvdg.tntwars.managers.mapManager.CoreDefenseMapData
import com.jeroenvdg.tntwars.managers.mapManager.MapRegion
import com.jeroenvdg.tntwars.managers.mapManager.MapTeamData
import com.jeroenvdg.tntwars.managers.mapManager.RegionType
import com.jeroenvdg.tntwars.managers.mapManager.SiegeMapData
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.sk89q.worldedit.WorldEdit
import com.sk89q.worldedit.bukkit.BukkitAdapter
import com.sk89q.worldedit.math.BlockVector3
import com.sk89q.worldedit.regions.CuboidRegion
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.entity.Player

object GamemodeMapSubcommands {

    fun register(builder: CommandBuilder) {
        builder.apply {
            commandGroup("coredefense") {
                hasMapValidator()
                validator { data, _ ->
                    val map = data.getParam<TNTWarsMap>("Map")
                    if (map.modeData<CoreDefenseMapData>() == null) {
                        throw CommandError(
                                "This map is not configured for the &pCore Defense&r gamemode!"
                        )
                    }
                }
                helpCommand()

                subCommand("setBlueCore") { execute(::setBlueCore) }
                subCommand("setRedCore") { execute(::setRedCore) }
                subCommand("setMinY") {
                    intParam("MinY", true)
                    execute(::setPlatformMinY)
                }
            }

            commandGroup("siege") {
                hasMapValidator()
                validator { data, _ ->
                    val map = data.getParam<TNTWarsMap>("Map")
                    if (map.modeData<SiegeMapData>() == null) {
                        throw CommandError("This map is not configured for the &pSiege&r gamemode!")
                    }
                }
                helpCommand()

                subCommand("setMatchTime") {
                    intParam("Minutes", true)
                    execute(::setSiegeMatchTime)
                }
                subCommand("setCoreHealth") {
                    intParam("Health", true)
                    execute(::setSiegeCoreHealth)
                }
                subCommand("setSiegeCore") { execute(::setSiegeCore) }
                subCommand("setTeamBase") {
                    teamParam("Team", true, includeSpectatorTeam = false)
                    execute(::setSiegeTeamRegion)
                }
            }

            commandGroup("ctf") {
                hasMapValidator()
                validator { data, _ ->
                    val map = data.getParam<TNTWarsMap>("Map")
                    if (map.modeData<CTFMapData>() == null) {
                        throw CommandError(
                                "This map is not configured for the &pCapture the Flag&r gamemode!"
                        )
                    }
                }
                helpCommand()

                subCommand("addTeamFlag") {
                    teamParam("Team", true, includeSpectatorTeam = false)
                    execute(::addCtfFlag)
                }
                subCommand("setTeamPost") {
                    teamParam("Team", true, includeSpectatorTeam = false)
                    execute(::setCtfPost)
                }
            }

            commandGroup("defense") {
                hasMapValidator()
                validator { data, _ ->
                    val map = data.getParam<TNTWarsMap>("Map")
                    val defenseModes: List<String> = listOf("Bunker Wars", "Siege", "Attrition")
                    if (map.gamemodeName !in defenseModes) {
                        throw CommandError(
                                "This map's gamemode is not a defense gamemode! (${defenseModes.joinToString()})"
                        )
                    }
                }

                subCommand("spongeRadius") {
                    intParam("Radius", true)
                    execute(::changeSpongeRadius)
                }
            }

            commandGroup("bunkerwars") {
                hasMapValidator()
                validator { data, _ ->
                    val map = data.getParam<TNTWarsMap>("Map")
                    if (map.modeData<BWMapData>() == null) {
                        throw CommandError(
                                "This map is not configured for the &pBunker Wars&r gamemode!"
                        )
                    }
                }

                subCommand("setMapSurface") { execute(::setMapSurface) }
            }

            commandGroup("bastion") {
                hasMapValidator()
                validator { data, _ ->
                    val map = data.getParam<TNTWarsMap>("Map")
                    if (!map.gamemodeName.equals("Bastion")) {
                        throw CommandError(
                                "This map's gamemode is not a &pBastion &rgamemode!"
                        )
                    }
                }

                subCommand("setEntrance") { execute(::setBastionEntrance) }
                subCommand("setExit") { execute(::setBastionExit) }
                subCommand("setWarpEntrance") { execute(::setBastionWarpEntrance) }
                subCommand("setWarpExit") { execute(::setBastionWarpExit) }
                subCommand("setWarpMiddle") { execute(::setBastionWarpMiddle) }
                subCommand("addUpgradeLocation") { execute(::addBastionUpgradeLoc) }
                subCommand("addWaypoint") { execute(::addBastionWaypoint) }
                subCommand("clearWaypoints") { execute(::clearBasWaypoints) }
                subCommand("addTrackProtection") {
                    enumParam<Material>("Material", true)
                    stringParam("Name", true)
                    execute(::addTrack)
                }

                subCommand("addRouteWaypoint") {
                    stringParam("RouteId", true)
                    floatParam("Weight", false)
                    execute(::addBastionRouteWaypoint)
                }
                subCommand("setRouteEndpoints") {
                    stringParam("RouteId", true)
                    stringParam("Role", true) // ENTRANCE or EXIT
                    execute(::setBastionRouteEndpoint)
                }
                subCommand("setRouteWeight") {
                    stringParam("RouteId", true)
                    floatParam("Weight", true)
                    execute(::setBastionRouteWeight)
                }
                subCommand("clearRoute") {
                    stringParam("RouteId", true)
                    execute(::clearBastionRoute)
                }
                subCommand("listRoutes") {
                    execute(::listBastionRoutes)
                }
            }
        }
    }

    private fun getTargetOrStandingBlock(player: Player): Location {
        val targetBlock = player.getTargetBlockExact(6)
        return if (targetBlock != null) {
            targetBlock.location.round()
        } else {
            player.location.clone().subtract(0.0, 1.0, 0.0).round()
        }
    }

    private fun getSelectionRegion(player: Player): CuboidRegion {
        val wePlayer = BukkitAdapter.adapt(player)
        return (WorldEdit.getInstance()
                        .sessionManager
                        .get(wePlayer)
                        .getRegionSelector(wePlayer.world)
                        .region as
                        CuboidRegion)
                .clone()
    }

    // =========================================================================
    // 🛡️ CORE DEFENSE EXECUTORS
    // =========================================================================

    private fun setBlueCore(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val core =
                map.modeData<CoreDefenseMapData>()
                        ?: throw CommandError("This map is not configured for &pCore Defense&r!")
        val location = getTargetOrStandingBlock(sender)

        if (location.world != map.managedWorld.world) {
            throw CommandError("You must be in the same world as the map")
        }

        core.blueCoreLocation = LocationLike(location)
        map.saveToConfig()
        val coordinates =
                "${core.blueCoreLocation?.x}, ${core.blueCoreLocation?.y}, ${core.blueCoreLocation?.z}"
        sender.sendMessage(
                data.format("Set blue core location to current coordinates &8(&7${coordinates}&8)")
        )
    }

    private fun setRedCore(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val core =
                map.modeData<CoreDefenseMapData>()
                        ?: throw CommandError("This map is not configured for &pCore Defense&r!")
        val location = getTargetOrStandingBlock(sender)

        if (location.world != map.managedWorld.world) {
            throw CommandError("You must be in the same world as the map")
        }

        core.redCoreLocation = LocationLike(location)
        map.saveToConfig()
        val coordinates =
                "${core.redCoreLocation?.x}, ${core.redCoreLocation?.y}, ${core.redCoreLocation?.z}"
        sender.sendMessage(
                data.format("Set red core location to current coordinates &8(&7${coordinates}&8)")
        )
    }

    private fun setPlatformMinY(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val core =
                map.modeData<CoreDefenseMapData>()
                        ?: throw CommandError("This map is not configured for &pCore Defense&r!")
        val minY = data.getParam<Int>("MinY")

        val blueRegion =
                map.teams[Team.Blue]?.teamRegion
                        ?: throw CommandError(
                                "Blue team region must be set in the config before configuring platform boundaries!"
                        )

        val calculatedMaxY = (blueRegion.maximumPoint.y - 2).toInt()

        if (minY >= calculatedMaxY) {
            throw CommandError(
                    "Min Y ($minY) cannot be greater than or equal to the calculated Max Y ($calculatedMaxY)!"
            )
        }

        core.platformMinY = minY
        core.platformMaxY = calculatedMaxY
        map.saveToConfig()

        sender.sendMessage(
                data.format(
                        "Successfully set platform min Y to &p$minY&r &8(Max Y dynamically capped at &s${core.platformMaxY}&8 based on Blue team region ceiling)"
                )
        )
    }

    // =========================================================================
    // ⚔️ SIEGE EXECUTORS
    // =========================================================================

    private fun setSiegeCore(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val siege =
                map.modeData<SiegeMapData>()
                        ?: throw CommandError("This map is not configured for &pSiege&r!")
        val location = getTargetOrStandingBlock(sender)

        if (location.world != map.managedWorld.world) {
            throw CommandError("You must be in the same world as the map")
        }

        siege.siegeCoreLocation = LocationLike(location)
        map.saveToConfig()
        val coordinates =
                "${siege.siegeCoreLocation?.x}, ${siege.siegeCoreLocation?.y}, ${siege.siegeCoreLocation?.z}"
        sender.sendMessage(
                data.format("Set siege core location to current coordinates &8(&7${coordinates}&8)")
        )
    }

    private fun setSiegeMatchTime(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val siege =
                map.modeData<SiegeMapData>()
                        ?: throw CommandError("This map is not configured for &pSiege&r!")
        val minutes = data.getParam<Int>("Minutes")

        siege.siegeMatchTime = minutes * 60
        map.saveToConfig()
        sender.sendMessage(data.format("Set siege map match time to &p$minutes&r minutes"))
    }

    private fun setSiegeCoreHealth(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val siege =
                map.modeData<SiegeMapData>()
                        ?: throw CommandError("This map is not configured for &pSiege&r!")
        val health = data.getParam<Int>("Health")

        siege.siegeCoreHealth = health
        map.saveToConfig()
        sender.sendMessage(data.format("Set siege core health to &p$health"))
    }

    private fun setSiegeTeamRegion(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val siege =
                map.modeData<SiegeMapData>()
                        ?: throw CommandError("This map is not configured for &pSiege&r!")
        val team = data.getParam<Team>("Team")
        val region = getSelectionRegion(sender)

        siege.siegeTeams.getOrPut(team) { MapTeamData() }.teamRegion = region
        map.saveToConfig()
        sender.sendMessage(
                data.format("Set team region for team &${team.primaryColor.char}${team.name}")
        )
    }

    // =========================================================================
    // 🚩 CTF EXECUTORS
    // =========================================================================

    private fun setCtfPost(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val ctf =
                map.modeData<CTFMapData>()
                        ?: throw CommandError(
                                "This map is not configured for &pCapture the Flag&r!"
                        )
        val team = data.getParam<Team>("Team")
        val region = getSelectionRegion(sender)

        ctf.ctfFlagPosts.getOrPut(team) { MapTeamData() }.teamRegion = region
        map.saveToConfig()
        sender.sendMessage(
                data.format("Set flag post for team &${team.primaryColor.char}${team.name}")
        )
    }

    private fun addCtfFlag(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val ctf =
                map.modeData<CTFMapData>()
                        ?: throw CommandError(
                                "This map is not configured for &pCapture the Flag&r!"
                        )
        val team = data.getParam<Team>("Team")
        val location = getTargetOrStandingBlock(sender)

        if (location.world != map.managedWorld.world) {
            throw CommandError("You must be in the same world as the map")
        }

        ctf.ctfFlags.getOrPut(team) { mutableListOf() }.add(LocationLike(location))
        map.saveToConfig()

        val coordinates = "${location.blockX}, ${location.blockY}, ${location.blockZ}"
        sender.sendMessage(
                data.format(
                        "Added a CTF flag for &e${team.name} &7at coordinates &8(&7${coordinates}&8)"
                )
        )
    }

    private fun changeSpongeRadius(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val radius = data.getParam<Int>("Radius")
        map.spongeRadius = radius
        map.saveToConfig()
        sender.sendMessage(data.format("Changed sponge radius to &e$radius blocks"))
    }

    private fun setMapSurface(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val bw =
                map.modeData<BWMapData>()
                        ?: throw CommandError("This map is not configured for &pBunker Wars&r!")

        bw.mapSurface = (sender.location.y - 1).toInt()
        map.saveToConfig()
        sender.sendMessage(data.format("Map surface is now &py = ${bw.mapSurface}"))
    }

    private fun addTrackRegions(
            world: com.sk89q.worldedit.world.World,
            bukkitWorld: org.bukkit.World,
            min: BlockVector3,
            max: BlockVector3,
            trackMaterial: org.bukkit.Material
    ): List<CuboidRegion> {
        val regions = mutableListOf<CuboidRegion>()
        val minY = min.y
        val maxY = max.y

        for (bx in min.x..max.x) {
            for (bz in min.z..max.z) {
                for (by in minY..maxY) {
                    if (bukkitWorld.getBlockAt(bx, by, bz).type == trackMaterial) {
                        regions +=
                                CuboidRegion(
                                        world,
                                        BlockVector3.at(bx, minY, bz),
                                        BlockVector3.at(bx, maxY, bz)
                                )
                    }
                }
            }
        }

        return regions
    }

    private fun addTrack(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val name = data.getParam<String>("Name")
        val material = data.getParam<Material>("Material")

        val wePlayer = BukkitAdapter.adapt(sender)
        val selection =
                WorldEdit.getInstance()
                        .sessionManager
                        .get(wePlayer)
                        .getRegionSelector(wePlayer.world)
                        .region

        val cuboids =
                addTrackRegions(
                        world = wePlayer.world,
                        bukkitWorld = sender.world,
                        min = selection.minimumPoint,
                        max = selection.maximumPoint,
                        trackMaterial = material
                )

        if (cuboids.isEmpty()) {
            sender.sendMessage(data.format("No &p${material.name}&7 blocks found in selection."))
            return
        }

        cuboids.forEachIndexed { idx, cuboid ->
            val region =
                    MapRegion("${name}_$idx").apply {
                        this.type = RegionType.Protected
                        this.region = CuboidRegion.makeCuboid(cuboid)
                    }
            map.regions.add(region)
        }

        map.saveToConfig()
        sender.sendMessage(
                data.format("Added &p${cuboids.size}&7 protected track cuboids for &p$name&7.")
        )
    }

    private fun setBastionEntrance(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val bastion =
                map.modeData<BastionMapData>()
                        ?: throw CommandError("This map is not configured for &pBastion&r!")
        val location = getTargetOrStandingBlock(sender)

        if (location.world != map.managedWorld.world) {
            throw CommandError("You must be in the same world as the map")
        }

        bastion.entrance = LocationLike(location)
        map.saveToConfig()
        val coordinates = "${bastion.entrance?.x}, ${bastion.entrance?.y}, ${bastion.entrance?.z}"
        sender.sendMessage(
                data.format("Set entrance location to &8(&7${coordinates}&8)")
        )
    }

    private fun setBastionExit(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val bastion =
                map.modeData<BastionMapData>()
                        ?: throw CommandError("This map is not configured for &pBastion&r!")
        val location = getTargetOrStandingBlock(sender)

        if (location.world != map.managedWorld.world) {
            throw CommandError("You must be in the same world as the map")
        }

        bastion.exit = LocationLike(location)
        map.saveToConfig()
        val coordinates = "${bastion.exit?.x}, ${bastion.exit?.y}, ${bastion.exit?.z}"
        sender.sendMessage(
                data.format("Set exit location to &8(&7${coordinates}&8)")
        )
    }

    private fun setBastionWarpEntrance(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val bastion =
                map.modeData<BastionMapData>()
                        ?: throw CommandError("This map is not configured for &pBastion&r!")
        val location = sender.location

        if (location.world != map.managedWorld.world) {
            throw CommandError("You must be in the same world as the map")
        }

        bastion.warpEntrance = LocationLike(location)
        map.saveToConfig()
        val coordinates = "${bastion.warpEntrance?.x}, ${bastion.warpEntrance?.y}, ${bastion.warpEntrance?.z}"
        sender.sendMessage(
                data.format("Set warp entrance location to &8(&7${coordinates}&8)")
        )
    }

    private fun setBastionWarpExit(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val bastion =
                map.modeData<BastionMapData>()
                        ?: throw CommandError("This map is not configured for &pBastion&r!")
        val location = sender.location

        if (location.world != map.managedWorld.world) {
            throw CommandError("You must be in the same world as the map")
        }

        bastion.warpExit = LocationLike(location)
        map.saveToConfig()
        val coordinates = "${bastion.warpExit?.x}, ${bastion.warpExit?.y}, ${bastion.warpExit?.z}"
        sender.sendMessage(
                data.format("Set warp exit location to &8(&7${coordinates}&8)")
        )
    }

    private fun setBastionWarpMiddle(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val bastion =
                map.modeData<BastionMapData>()
                        ?: throw CommandError("This map is not configured for &pBastion&r!")
        val location = sender.location

        if (location.world != map.managedWorld.world) {
            throw CommandError("You must be in the same world as the map")
        }

        bastion.warpMiddle = LocationLike(location)
        map.saveToConfig()
        val coordinates = "${bastion.warpMiddle?.x}, ${bastion.warpMiddle?.y}, ${bastion.warpMiddle?.z}"
        sender.sendMessage(
                data.format("Set warp middle location to &8(&7${coordinates}&8)")
        )
    }

    private fun addBastionUpgradeLoc(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val bastion =
                map.modeData<BastionMapData>()
                        ?: throw CommandError("This map is not configured for &pBastion&r!")
        val location = getTargetOrStandingBlock(sender)

        if (location.world != map.managedWorld.world) {
            throw CommandError("You must be in the same world as the map")
        }

        val point = LocationLike(location)
        bastion.upgradeLocations.add(point)
        map.saveToConfig()

        val coordinates = "${point.x}, ${point.y}, ${point.z}"
        sender.sendMessage(
                data.format(
                        "Added upgrade location &p#${bastion.upgradeLocations.size}&7 at &8(&7${coordinates}&8)"
                )
        )
    }

    private fun addBastionWaypoint(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val bastion =
                map.modeData<BastionMapData>()
                        ?: throw CommandError("This map is not configured for &pBastion&r!")
        val location = getTargetOrStandingBlock(sender)

        if (location.world != map.managedWorld.world) {
            throw CommandError("You must be in the same world as the map")
        }

        val point = LocationLike(location)
        bastion.trackWaypoints.add(point)
        map.saveToConfig()

        val coordinates = "${point.x}, ${point.y}, ${point.z}"
        sender.sendMessage(
                data.format(
                        "Added track waypoint &p#${bastion.trackWaypoints.size}&7 at &8(&7${coordinates}&8)"
                )
        )
    }

    private fun clearBasWaypoints(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val bastion =
                map.modeData<BastionMapData>()
                        ?: throw CommandError("This map is not configured for &pBastion&r!")

        bastion.trackWaypoints.clear()
        map.saveToConfig()
        sender.sendMessage(data.format("Cleared all track waypoints for &p${map.name}&7."))
    }

    private fun getOrCreateRoute(bastion: BastionMapData, routeId: String, defaultWeight: Double = 1.0): BastionRouteConfig {
        val normalized = routeId.trim()
        return bastion.routes.firstOrNull { it.id.equals(normalized, ignoreCase = true) }
            ?: BastionRouteConfig(id = normalized, weight = defaultWeight.coerceAtLeast(0.01)).also {
                bastion.routes.add(it)
            }
    }

    private fun addBastionRouteWaypoint(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val routeId = data.getParam<String>("RouteId")
        val weight = runCatching { data.getParam<Double>("Weight") }.getOrDefault(1.0)
        val bastion = map.modeData<BastionMapData>()
            ?: throw CommandError("This map is not configured for &pBastion&r!")

        val location = getTargetOrStandingBlock(sender)
        if (location.world != map.managedWorld.world) {
            throw CommandError("You must be in the same world as the map")
        }

        val route = getOrCreateRoute(bastion, routeId, weight)
        val point = LocationLike(location)
        route.waypoints.add(point)
        map.saveToConfig()

        sender.sendMessage(
            data.format(
                "Added waypoint &p#${route.waypoints.size}&7 to route &p${route.id}&7 at &8(&7${point.x}, ${point.y}, ${point.z}&8)"
            )
        )
    }

    private fun setBastionRouteEndpoint(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val routeId = data.getParam<String>("RouteId")
        val role = data.getParam<String>("Role").uppercase()
        val bastion = map.modeData<BastionMapData>()
            ?: throw CommandError("This map is not configured for &pBastion&r!")

        val location = getTargetOrStandingBlock(sender)
        if (location.world != map.managedWorld.world) {
            throw CommandError("You must be in the same world as the map")
        }

        val route = getOrCreateRoute(bastion, routeId)
        val point = LocationLike(location)
        when (role) {
            "ENTRANCE" -> route.entrance = point
            "EXIT" -> route.exit = point
            else -> throw CommandError("Role must be &pENTRANCE&r or &pEXIT&r.")
        }

        map.saveToConfig()
        sender.sendMessage(
            data.format("Set &p${route.id}&7 $role to &8(&7${point.x}, ${point.y}, ${point.z}&8)")
        )
    }

    private fun setBastionRouteWeight(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val routeId = data.getParam<String>("RouteId")
        val weight = data.getParam<Float>("Weight").coerceAtLeast(0.01f).toDouble()
        val bastion = map.modeData<BastionMapData>()
            ?: throw CommandError("This map is not configured for &pBastion&r!")

        val route = bastion.routes.firstOrNull { it.id.equals(routeId, ignoreCase = true) }
            ?: throw CommandError("Unknown route &p$routeId&r.")

        route.weight = weight
        map.saveToConfig()
        sender.sendMessage(data.format("Set weight of route &p${route.id}&7 to &p$weight&7."))
    }

    private fun clearBastionRoute(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val routeId = data.getParam<String>("RouteId")
        val bastion = map.modeData<BastionMapData>()
            ?: throw CommandError("This map is not configured for &pBastion&r!")

        val removed = bastion.routes.removeIf { it.id.equals(routeId, ignoreCase = true) }
        if (!removed) throw CommandError("Unknown route &p$routeId&r.")

        map.saveToConfig()
        sender.sendMessage(data.format("Removed route &p$routeId&7 from &p${map.name}&7."))
    }

    private fun listBastionRoutes(data: CommandData, sender: Player) {
        val map = data.getParam<TNTWarsMap>("Map")
        val bastion = map.modeData<BastionMapData>()
            ?: throw CommandError("This map is not configured for &pBastion&r!")

        if (bastion.routes.isEmpty()) {
            sender.sendMessage(data.format("No custom routes on &p${map.name}&7 (using legacy trackWaypoints: ${bastion.trackWaypoints.size})."))
            return
        }

        val summary = bastion.routes.joinToString(", ") { r ->
            "${r.id} [w=${r.weight}, pts=${r.waypoints.size}]"
        }
        sender.sendMessage(data.format("Routes (&p${bastion.routes.size}&7): &8(&7$summary&8)"))
    }
}
