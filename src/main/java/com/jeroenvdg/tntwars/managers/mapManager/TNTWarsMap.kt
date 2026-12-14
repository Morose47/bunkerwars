package com.jeroenvdg.tntwars.managers.mapManager

import com.jeroenvdg.minigame_utilities.*
import com.jeroenvdg.minigame_utilities.manager.Manageable
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.managers.ManagedWorld
import com.sk89q.worldedit.regions.CuboidRegion
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.configuration.ConfigurationSection

class TNTWarsMap(
    val managedWorld: ManagedWorld,
    var document: MapDocument,
    private val storage: MapStorage,
) : Manageable(document.id, document.name) {
    var voidHeight = 0
    var tntStrength = -1f
    var tntCount = -1
    var fuseTicks = -1
    var gracePeriodTicks = -1
    var isExperimental = false
    var gamemodeName = "Classic"
    val teams = mutableMapOf<Team, MapTeamData>()
    val regions = mutableListOf<MapRegion>()
    var itemMaterial = Material.AIR
    var creator = "CubedCraft"
    var dimension: World.Environment = document.environment
    var spongeRadius = 14
    var worldName = managedWorld.worldName
    var antiGrief = true

    var gamemodeData: GamemodeMapData? = null
        private set

    internal val validTeams: Array<Team>
        get() = if (gamemodeName.equals("Quad Chaos")) {
            arrayOf(Team.Spectator, Team.Red, Team.Blue, Team.Green, Team.Yellow)
        } else {
            arrayOf(Team.Spectator, Team.Red, Team.Blue)
        }

    inline fun <reified T : GamemodeMapData> modeData(): T? = gamemodeData as? T

    private fun createModeData(modeName: String): GamemodeMapData? = when {
        modeName.equals("Core Defense") -> CoreDefenseMapData()
        modeName.equals("Siege") -> SiegeMapData()
        modeName.equals("Capture the Flag") -> CTFMapData()
        modeName.equals("Bunker Wars") -> BWMapData()
        modeName.equals("Artillery Defense") -> ADMapData()
        else -> null
    }

    fun refreshGamemodeData() {
        val section = document.yaml.getConfigurationSection("map") ?: document.yaml.createSection("map")
        val mode = createModeData(gamemodeName)
        gamemodeData = mode
        mode?.load(section, this)
    }

    init {
        loadFromConfig()
    }

    fun loadFromConfig() {
        teams.clear()
        regions.clear()
        val section = document.yaml.getConfigurationSection("map") ?: document.yaml.createSection("map")

        gamemodeName = section.getString("gamemodeName", "Bunker Wars")!!

        for (team in validTeams) {
            val teamSection = section.getConfigurationSection(team.name) ?: section.createSection(team.name)
            teams[team] = MapTeamData().apply { loadFromConfig(teamSection) }
        }

        val regionsSection = section.getConfigurationSection("regions") ?: section.createSection("regions")
        for (key in regionsSection.getKeys(false)) {
            val regionSection = regionsSection.getConfigurationSection(key)!!
            val region = MapRegion(key).apply { loadFromConfig(regionSection) }
            regions.add(region)
        }

        isExperimental = section.getBoolean("isExperimental")
        voidHeight = section.getInt("voidHeight", 0)
        tntStrength = section.getDouble("tntStrength", -1.0).toFloat()
        tntCount = section.getInt("tntCount", -1)
        fuseTicks = section.getInt("fuseLength", -1)
        gracePeriodTicks = section.getInt("gracePeriodTicks", -1)
        itemMaterial = Material.getMaterial(section.getString("material", "AIR")!!) ?: Material.AIR
        creator = section.getString("creator", "CubedCraft")!!
        dimension = document.environment
        spongeRadius = section.getInt("spongeRadius", 14)
        antiGrief = section.getBoolean("antiGrief", true)

        refreshGamemodeData()
        // Must be last step!!
        enabled = section.getBoolean("enabled")
    }

    fun saveToConfig() {
        val section = document.yaml.getConfigurationSection("map") ?: document.yaml.createSection("map")
        section.set("enabled", enabled)
        section.set("isExperimental", isExperimental)
        section.set("gamemodeName", gamemodeName)
        section.set("voidHeight", voidHeight)
        section.set("tntStrength", tntStrength)
        section.set("tntCount", tntCount)
        section.set("fuseLength", fuseTicks)
        section.set("gracePeriodTicks", gracePeriodTicks)
        section.set("material", itemMaterial.toString())
        section.set("creator", creator)
        section.set("spongeRadius", spongeRadius)

        for ((team, teamData) in teams) {
            val teamSection = section.getConfigurationSection(team.name) ?: section.createSection(team.name)
            teamData.saveToConfig(teamSection)
        }

        val regionSection = section.getConfigurationSection("regions") ?: section.createSection("regions")
        regionSection.clear()
        for (region in regions) {
            region.saveToConfig(regionSection.getConfigurationSection(region.name) ?: regionSection.createSection(region.name))
        }

        section.set("antiGrief", antiGrief)

        val activeMode = gamemodeData
        activeMode?.save(section, this)

        // Clear stale YAML sections from modes that aren't currently active
        val knownModeKeys = listOf("coreDefense", "siege", "ctf", "bw")
        for (key in knownModeKeys) {
            if (key != activeMode?.configKey) {
                section.set(key, null)
            }
        }

        if (managedWorld.world != null && (teams[Team.Spectator]?.spawnLikeList?.size ?: 0) > 0) {
            managedWorld.world!!.spawnLocation = teams[Team.Spectator]!!.spawnLikeList.first().toLocation(managedWorld.world!!)
        }

        storage.save(document)
    }

    override fun isReady(): Boolean {
        if (itemMaterial == Material.AIR) return false

        for ((team, data) in teams) {
            if (data.spawnLikeList.isEmpty()) return false
            if (team.isSpectatorTeam) continue
            if (data.teamRegion == null) return false
        }

        return gamemodeData?.isReady(this) ?: true
    }

    fun isCoreDefense(): Boolean = gamemodeData is CoreDefenseMapData
    fun isSiege(): Boolean = gamemodeData is SiegeMapData
    fun isCTF(): Boolean = gamemodeData is CTFMapData
    fun isArtilleryDefense(): Boolean = gamemodeData is ADMapData
}

class MapTeamData {

    val spawnLikeList = mutableListOf<LocationLike>()
    var teamRegion: CuboidRegion? = null
        set(value) {
            if (value == field) return
            if (value == null) {
                field = null
                return
            }

            val minPos = value.minimumPoint
            val maxPoint = value.maximumPoint

            val adjustedRegion = CuboidRegion(minPos, maxPoint)
            field = adjustedRegion
        }

    fun loadFromConfig(section: ConfigurationSection) {
        spawnLikeList.clear()
        teamRegion = section.getCuboidRegion("teamRegion")

        val spawnSection = section.getConfigurationSection("spawns") ?: section.createSection("spawns")
        for (key in spawnSection.getKeys(false)) {
            spawnLikeList.add(spawnSection.getLocationLike(key)!!)
        }
    }

    fun saveToConfig(section: ConfigurationSection) {
        section.setCuboidRegion("teamRegion", teamRegion)

        val spawns = section.getConfigurationSection("spawns") ?: section.createSection("spawns")
        for (key in spawns.getKeys(false)) {
            spawns.set(key, null)
        }
        for (i in spawnLikeList.indices) {
            spawns.setLocationLike("$i", spawnLikeList[i])
        }
    }
}

class MapRegion(var name: String) {

    var type = RegionType.Protected
    var region: CuboidRegion? = null

    fun loadFromConfig(section: ConfigurationSection) {
        type = parseEnum<RegionType>(section.getString("type") ?: "Protected") ?: RegionType.Protected
        region = section.getCuboidRegion("region")
    }

    fun saveToConfig(section: ConfigurationSection) {
        section.set("type", type.name)
        section.setCuboidRegion("region", region)
    }

}

enum class RegionType {
    Protected,
    Wall
}