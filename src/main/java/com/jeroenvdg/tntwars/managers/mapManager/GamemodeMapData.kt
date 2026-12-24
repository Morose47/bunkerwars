package com.jeroenvdg.tntwars.managers.mapManager

import com.jeroenvdg.minigame_utilities.LocationLike
import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.commands.CommandData
import com.jeroenvdg.minigame_utilities.getLocationLike
import com.jeroenvdg.minigame_utilities.setLocationLike
import com.jeroenvdg.tntwars.game.Team
import kotlin.collections.MutableList
import net.kyori.adventure.text.TextComponent
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.World
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.RouteSet
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.RouteLane

sealed interface GamemodeMapData {
    val configKey: String
    fun load(section: ConfigurationSection, map: TNTWarsMap)
    fun save(section: ConfigurationSection, map: TNTWarsMap)
    fun isReady(map: TNTWarsMap): Boolean = true
    fun appendInfo(builder: TextComponent.Builder, data: CommandData) {}
}

class CoreDefenseMapData : GamemodeMapData {
    override val configKey = "coreDefense"

    var redCoreLocation: LocationLike? = null
    var blueCoreLocation: LocationLike? = null
    var platformMinY = 45
    var platformMaxY = 87

    override fun load(section: ConfigurationSection, map: TNTWarsMap) {
        val coreSection = section.getConfigurationSection(configKey)

        // Base platform Y dynamically on lowest active spawn floor
        val spawnYs =
                listOf(Team.Red, Team.Blue)
                        .mapNotNull { map.teams[it]?.spawnLikeList }
                        .flatten()
                        .map { it.y.toInt() }

        if (spawnYs.isNotEmpty()) {
            val lowestSpawnY = spawnYs.minOrNull() ?: 45
            platformMinY = lowestSpawnY
            platformMaxY = lowestSpawnY + 42
        } else {
            platformMinY = 45
            platformMaxY = 87
        }

        if (coreSection != null) {
            blueCoreLocation = coreSection.getLocationLike("blueCore")
            redCoreLocation = coreSection.getLocationLike("redCore")
            platformMinY = coreSection.getInt("platformMinY", platformMinY)
            platformMaxY = coreSection.getInt("platformMaxY", platformMaxY)
        }
    }

    override fun save(section: ConfigurationSection, map: TNTWarsMap) {
        if (blueCoreLocation == null && redCoreLocation == null) {
            section.set(configKey, null)
            return
        }

        val coreSection =
                section.getConfigurationSection(configKey) ?: section.createSection(configKey)
        coreSection.setLocationLike("blueCore", blueCoreLocation)
        coreSection.setLocationLike("redCore", redCoreLocation)
        coreSection.set("platformMinY", platformMinY)
        coreSection.set("platformMaxY", platformMaxY)
    }

    override fun isReady(map: TNTWarsMap): Boolean {
        return blueCoreLocation != null && redCoreLocation != null
    }

    override fun appendInfo(builder: TextComponent.Builder, data: CommandData) {
        val blueCoreCoords = blueCoreLocation?.let { "${it.x}, ${it.y}, ${it.z}" }
        val redCoreCoords = redCoreLocation?.let { "${it.x}, ${it.y}, ${it.z}" }

        builder.append(Textial.line).appendNewline()
        builder.append(data.format("&6&lCore Defense Details:")).appendNewline()
        builder.append(
                        data.format(
                                "blue core: ${if (blueCoreCoords == null) "&cUnset" else "&aSet &8(&7$blueCoreCoords&8)"}"
                        )
                )
                .appendNewline()
        builder.append(
                        data.format(
                                "red core: ${if (redCoreCoords == null) "&cUnset" else "&aSet &8(&7$redCoreCoords&8)"}"
                        )
                )
                .appendNewline()
        builder.append(
                        data.format(
                                "platform boundaries: &bY ${platformMinY} &rto &bY ${platformMaxY}"
                        )
                )
                .appendNewline()
    }
}

class SiegeMapData : GamemodeMapData {
    override val configKey = "siege"

    var siegeCoreLocation: LocationLike? = null
    var siegeCoreHealth: Int = 18
    var siegeMatchTime: Int = 1800
    val siegeTeams = mutableMapOf<Team, MapTeamData>()

    override fun load(section: ConfigurationSection, map: TNTWarsMap) {
        siegeTeams.clear()
        val siegeSection = section.getConfigurationSection(configKey) ?: return

        siegeCoreLocation = siegeSection.getLocationLike("siegeCore")
        siegeCoreHealth = siegeSection.getInt("siegeCoreHealth", 18)
        siegeMatchTime = siegeSection.getInt("siegeMatchTime", siegeMatchTime)

        for (team in map.validTeams) {
            if (!team.isGameTeam) continue
            val teamKey = "siege_${team.name}"
            val teamSection =
                    siegeSection.getConfigurationSection(teamKey)
                            ?: siegeSection.createSection(teamKey)
            siegeTeams[team] = MapTeamData().apply { loadFromConfig(teamSection) }
        }
    }

    override fun save(section: ConfigurationSection, map: TNTWarsMap) {
        if (siegeCoreLocation == null) {
            section.set(configKey, null)
            return
        }

        val siegeSection =
                section.getConfigurationSection(configKey) ?: section.createSection(configKey)
        siegeSection.setLocationLike("siegeCore", siegeCoreLocation)
        siegeSection.set("siegeCoreHealth", siegeCoreHealth)
        siegeSection.set("siegeMatchTime", siegeMatchTime)

        for ((team, teamData) in siegeTeams) {
            val teamKey = "siege_${team.name}"
            val teamSection =
                    siegeSection.getConfigurationSection(teamKey)
                            ?: siegeSection.createSection(teamKey)
            teamData.saveToConfig(teamSection)
        }
    }

    override fun isReady(map: TNTWarsMap): Boolean {
        if (siegeCoreLocation == null) return false

        for ((team, data) in siegeTeams) {
            if (team.isSpectatorTeam) continue
            if (data.teamRegion == null) return false
        }
        return true
    }

    override fun appendInfo(builder: TextComponent.Builder, data: CommandData) {
        val siegeCoreCoords = siegeCoreLocation?.let { "${it.x}, ${it.y}, ${it.z}" }
        val blueBase = siegeTeams[Team.Blue]?.teamRegion
        val redBase = siegeTeams[Team.Red]?.teamRegion

        builder.append(Textial.line).appendNewline()
        builder.append(data.format("&6&lSiege Details:")).appendNewline()
        builder.append(data.format("map match time: ${siegeMatchTime}")).appendNewline()
        builder.append(data.format("defender core health: ${siegeCoreHealth}")).appendNewline()
        builder.append(
                        data.format(
                                "defender core location: ${if (siegeCoreCoords == null) "&cUnset" else "&a Set &8(&7$siegeCoreCoords&8)"}"
                        )
                )
                .appendNewline()
        builder.append(
                        data.format(
                                "defender base: ${if (blueBase == null) "&cUnset" else "&a Set"}"
                        )
                )
                .appendNewline()
        builder.append(
                        data.format(
                                "attacker base: ${if (redBase == null) "&cUnset" else "&a Set"}"
                        )
                )
                .appendNewline()
    }
}

class CTFMapData : GamemodeMapData {
    override val configKey = "ctf"

    val ctfFlagPosts = mutableMapOf<Team, MapTeamData>()
    val ctfFlags = mutableMapOf<Team, MutableList<LocationLike>>()

    override fun load(section: ConfigurationSection, map: TNTWarsMap) {
        ctfFlagPosts.clear()
        ctfFlags.clear()
        val ctfSection = section.getConfigurationSection(configKey) ?: return

        for (team in map.validTeams) {
            if (!team.isGameTeam) continue
            val teamKey = "ctf_${team.name}"
            val teamSection =
                    ctfSection.getConfigurationSection(teamKey) ?: ctfSection.createSection(teamKey)

            ctfFlagPosts[team] = MapTeamData().apply { loadFromConfig(teamSection) }

            val flagList = mutableListOf<LocationLike>()
            var index = 0
            while (teamSection.contains("${team.name}_Flag_$index")) {
                teamSection.getLocationLike("${team.name}_Flag_$index")?.let { flagList.add(it) }
                index++
            }
            ctfFlags[team] = flagList
        }
    }

    override fun save(section: ConfigurationSection, map: TNTWarsMap) {
        val ctfSection =
                section.getConfigurationSection(configKey) ?: section.createSection(configKey)

        // Clear stale _Flag_ entries across all teams in ctfSection
        for (key in ctfSection.getKeys(false)) {
            val teamSection = ctfSection.getConfigurationSection(key) ?: continue
            for (subKey in teamSection.getKeys(false)) {
                if (subKey.contains("_Flag_")) {
                    teamSection.set(subKey, null)
                }
            }
        }

        for ((team, flagLocations) in ctfFlags) {
            val teamSection =
                    ctfSection.getConfigurationSection("ctf_${team.name}")
                            ?: ctfSection.createSection("ctf_${team.name}")
            for ((index, flagLocation) in flagLocations.withIndex()) {
                teamSection.setLocationLike("${team.name}_Flag_$index", flagLocation)
            }
        }

        for ((team, postData) in ctfFlagPosts) {
            val teamSection =
                    ctfSection.getConfigurationSection("ctf_${team.name}")
                            ?: ctfSection.createSection("ctf_${team.name}")
            postData.saveToConfig(teamSection)
        }
    }

    override fun isReady(map: TNTWarsMap): Boolean {
        if (ctfFlags.isEmpty()) return false

        for ((team, data) in ctfFlagPosts) {
            if (team.isSpectatorTeam) continue
            if (data.teamRegion == null) return false
        }
        return true
    }

    override fun appendInfo(builder: TextComponent.Builder, data: CommandData) {
        val bluePost = ctfFlagPosts[Team.Blue]?.teamRegion
        val redPost = ctfFlagPosts[Team.Red]?.teamRegion

        builder.append(Textial.line).appendNewline()
        builder.append(data.format("&6&lCTF Details:")).appendNewline()
        builder.append(data.format("blue flags: ${ctfFlags[Team.Blue]?.size ?: 0}")).appendNewline()
        builder.append(data.format("red flags: ${ctfFlags[Team.Red]?.size ?: 0}")).appendNewline()
        builder.append(data.format("blue post: ${if (bluePost == null) "&cUnset" else "&a Set"}"))
                .appendNewline()
        builder.append(data.format("red post: ${if (redPost == null) "&cUnset" else "&a Set"}"))
                .appendNewline()
    }
}

class BWMapData : GamemodeMapData {
    override val configKey = "bw"

    var mapSurface = 0

    override fun load(section: ConfigurationSection, map: TNTWarsMap) {
        val bwSection = section.getConfigurationSection(configKey)

        val spawnYs =
                listOf(Team.Blue).mapNotNull { map.teams[it]?.spawnLikeList }.flatten().map {
                    it.y.toInt()
                }

        if (spawnYs.isNotEmpty()) {
            val lowestSpawnY = spawnYs.minOrNull() ?: 0
            mapSurface = lowestSpawnY
        } else {
            mapSurface = 0
        }

        if (bwSection != null) {
            mapSurface = bwSection.getInt("mapSurface", mapSurface)
        }
    }

    override fun save(section: ConfigurationSection, map: TNTWarsMap) {
        val bwSection =
                section.getConfigurationSection(configKey) ?: section.createSection(configKey)

        bwSection.set("mapSurface", mapSurface)
    }

    override fun appendInfo(builder: TextComponent.Builder, data: CommandData) {
        builder.append(Textial.line).appendNewline()
        builder.append(data.format("&6&lBunker Wars Details:")).appendNewline()
        builder.append(data.format("map surface: $mapSurface")).appendNewline()
    }
}

data class BastionRouteConfig(
    var id: String = "lane",
    var weight: Double = 1.0,
    var entrance: LocationLike? = null,
    var exit: LocationLike? = null,
    var waypoints: MutableList<LocationLike> = mutableListOf()
)

class BastionMapData : GamemodeMapData {
    override val configKey = "bastion"

    var trackWaypoints = mutableListOf<LocationLike>()
    var entrance: LocationLike? = null
    var exit: LocationLike? = null
    var routes = mutableListOf<BastionRouteConfig>()
    var upgradeLocations = mutableListOf<LocationLike>()
    var warpEntrance: LocationLike? = null
    var warpExit: LocationLike? = null
    var warpMiddle: LocationLike? = null

    override fun load(section: ConfigurationSection, map: TNTWarsMap) {
        val bastionSection = section.getConfigurationSection(configKey) ?: return

        entrance = bastionSection.getLocationLike("entrance")
        exit = bastionSection.getLocationLike("exit")
        warpEntrance = bastionSection.getLocationLike("warpEntrance")
        warpExit = bastionSection.getLocationLike("warpExit")
        warpMiddle = bastionSection.getLocationLike("warpMiddle")

        upgradeLocations.clear()
        val upgradesSection = bastionSection.getConfigurationSection("upgradeLocations")
        if (upgradesSection != null) {
            upgradesSection
                .getKeys(false)
                .mapNotNull { key ->
                    key.toIntOrNull()?.let { idx ->
                        idx to upgradesSection.getLocationLike(key)
                    }
                }
                .sortedBy { (idx, _) -> idx }
                .mapNotNull { (_, loc) -> loc }
                .let { upgradeLocations.addAll(it) }
        }

        trackWaypoints.clear()
        val waypointsSection = bastionSection.getConfigurationSection("trackWaypoints")
        if (waypointsSection != null) {
            waypointsSection
                .getKeys(false)
                .mapNotNull { key ->
                    key.toIntOrNull()?.let { idx ->
                        idx to waypointsSection.getLocationLike(key)
                    }
                }
                .sortedBy { (idx, _) -> idx }
                .mapNotNull { (_, loc) -> loc }
                .let { trackWaypoints.addAll(it) }
        }

        routes.clear()
        val routesSection = bastionSection.getConfigurationSection("routes")
        if (routesSection != null) {
            routesSection
                .getKeys(false)
                .mapNotNull { key -> key.toIntOrNull()?.let { idx -> idx to routesSection.getConfigurationSection(key) } }
                .sortedBy { (idx, _) -> idx }
                .forEach { (idx, routeSec) ->
                    if (routeSec == null) return@forEach
                    val pts = mutableListOf<LocationLike>()
                    routeSec.getConfigurationSection("waypoints")?.let { wpSec ->
                        wpSec.getKeys(false)
                            .mapNotNull { k -> k.toIntOrNull()?.let { i -> i to wpSec.getLocationLike(k) } }
                            .sortedBy { (i, _) -> i }
                            .mapNotNull { (_, loc) -> loc }
                            .let(pts::addAll)
                    }
                    routes += BastionRouteConfig(
                        id = routeSec.getString("id")?.takeIf { it.isNotBlank() } ?: "lane_$idx",
                        weight = routeSec.getDouble("weight", 1.0).coerceAtLeast(0.01),
                        entrance = routeSec.getLocationLike("entrance"),
                        exit = routeSec.getLocationLike("exit"),
                        waypoints = pts
                    )
                }
        }
    }

    override fun save(section: ConfigurationSection, map: TNTWarsMap) {
        val bastionSection =
            section.getConfigurationSection(configKey) ?: section.createSection(configKey)

        bastionSection.setLocationLike("entrance", entrance)
        bastionSection.setLocationLike("exit", exit)
        bastionSection.setLocationLike("warpEntrance", warpEntrance)
        bastionSection.setLocationLike("warpExit", warpExit)
        bastionSection.setLocationLike("warpMiddle", warpMiddle)

        bastionSection.set("upgradeLocations", null)
        val upgradesSection = bastionSection.createSection("upgradeLocations")
        upgradeLocations.forEachIndexed { index, point ->
            upgradesSection.setLocationLike(index.toString(), point)
        }

        bastionSection.set("trackWaypoints", null) // clear stale entries if waypoints were removed/reordered
        val waypointsSection = bastionSection.createSection("trackWaypoints")
        trackWaypoints.forEachIndexed { index, point ->
            waypointsSection.setLocationLike(index.toString(), point)
        }

        bastionSection.set("routes", null)
        if (routes.isNotEmpty()) {
            val routesSection = bastionSection.createSection("routes")
            routes.forEachIndexed { index, route ->
                val routeSec = routesSection.createSection(index.toString())
                routeSec.set("id", route.id)
                routeSec.set("weight", route.weight)
                routeSec.setLocationLike("entrance", route.entrance)
                routeSec.setLocationLike("exit", route.exit)
                val wpSec = routeSec.createSection("waypoints")
                route.waypoints.forEachIndexed { wpIdx, point ->
                    wpSec.setLocationLike(wpIdx.toString(), point)
                }
            }
        }
    }

    override fun isReady(map: TNTWarsMap): Boolean {
        if (upgradeLocations.isEmpty()) return false
        if (warpEntrance == null) return false
        if (warpExit == null) return false
        if (warpMiddle == null) return false

        val hasConfiguredRoutes = routes.any { it.waypoints.isNotEmpty() }
        if (hasConfiguredRoutes) return true

        if (entrance == null) return false
        if (exit == null) return false
        if (trackWaypoints.isEmpty()) return false
        return true
    }

    fun toRouteSet(world: World): RouteSet {
        val validRoutes = routes.filter { it.waypoints.isNotEmpty() }
        if (validRoutes.isNotEmpty()) {
            val lanes = validRoutes.map { cfg ->
                val pts = buildList {
                    cfg.entrance?.let { add(it.toLocation(world)) }
                    cfg.waypoints.forEach { add(it.toLocation(world)) }
                    cfg.exit?.let { add(it.toLocation(world)) }
                }
                RouteLane(
                    id = cfg.id,
                    waypoints = pts,
                    weight = cfg.weight
                )
            }
            return RouteSet(lanes)
        }

        val fallbackPts = buildList {
            entrance?.let { add(it.toLocation(world)) }
            trackWaypoints.forEach { add(it.toLocation(world)) }
            exit?.let { add(it.toLocation(world)) }
        }
        return RouteSet(listOf(RouteLane(id = "default", waypoints = fallbackPts)))
    }

    override fun appendInfo(builder: TextComponent.Builder, data: CommandData) {
        val entranceCoords = entrance?.let { "${it.x}, ${it.y}, ${it.z}" }
        val exitCoords = exit?.let { "${it.x}, ${it.y}, ${it.z}" }
        val warpEntranceCoords = warpEntrance?.let { "${it.x}, ${it.y}, ${it.z}" }
        val warpExitCoords = warpExit?.let { "${it.x}, ${it.y}, ${it.z}" }
        val warpMiddleCoords = warpMiddle?.let { "${it.x}, ${it.y}, ${it.z}" }

        builder.append(Textial.line).appendNewline()
        builder.append(data.format("&6&lBastion Details:")).appendNewline()
        builder.append(data.format("entrance: ${if (entranceCoords == null) "&cUnset" else "&a Set &8(&7$entranceCoords&8)"}")).appendNewline()
        builder.append(data.format("exit: ${if (exitCoords == null) "&cUnset" else "&a Set &8(&7$exitCoords&8)"}")).appendNewline()
        builder.append(data.format("warp entrance: ${if (warpEntranceCoords == null) "&cUnset" else "&a Set &8(&7$warpEntranceCoords&8)"}")).appendNewline()
        builder.append(data.format("warp exit: ${if (warpExitCoords == null) "&cUnset" else "&a Set &8(&7$warpExitCoords&8)"}")).appendNewline()
        builder.append(data.format("warp middle: ${if (warpMiddleCoords == null) "&cUnset" else "&a Set &8(&7$warpMiddleCoords&8)"}")).appendNewline()
        builder.append(data.format("upgrade locations: ${upgradeLocations.size}")).appendNewline()
        builder.append(data.format("track waypoints: ${trackWaypoints.size}")).appendNewline()
        if (routes.isNotEmpty()) {
            val summary = routes.joinToString(", ") { "${it.id}(${it.waypoints.size}pt)" }
            builder.append(data.format("routes: &a${routes.size} &8(&7$summary&8)")).appendNewline()
        } else {
            builder.append(data.format("routes: &7fallback (trackWaypoints)")).appendNewline()
        }
    }
}