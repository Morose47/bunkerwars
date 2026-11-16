package com.jeroenvdg.tntwars.managers.mapManager

import com.jeroenvdg.minigame_utilities.*
import com.jeroenvdg.minigame_utilities.manager.Manageable
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.managers.ManagedWorld
import com.sk89q.worldedit.math.BlockVector3
import com.sk89q.worldedit.regions.CuboidRegion
import org.bukkit.Material
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.World
import java.io.File
import org.bukkit.configuration.file.YamlConfiguration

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

    // ==========================================
    // 🛡️ CORE DEFENSE GAMEMODE FIELDS
    // ==========================================
    var redCoreLocation: LocationLike? = null
    var blueCoreLocation: LocationLike? = null
    
    // Default fallbacks in case no spawns are found
    var platformMinY = 45
    var platformMaxY = 87

    var siegeCoreLocation: LocationLike? = null
    var siegeCoreHealth: Int = 18
    var siegeMatchTime: Int = 1800
    val siegeTeams = mutableMapOf<Team, MapTeamData>()

    val ctfFlagPosts = mutableMapOf<Team, MapTeamData>()
    val ctfFlags = mutableMapOf<Team, MutableList<LocationLike>>()

    init {
        loadFromConfig()
    }

    fun loadFromConfig() {
        teams.clear()
        regions.clear()
        val section = document.yaml.getConfigurationSection("map") ?: document.yaml.createSection("map")
        
        gamemodeName = section.getString("gamemodeName", "Bunker Wars")!!
        
        val validTeams = if (gamemodeName.equals("Quad Chaos")) {
            arrayOf(Team.Spectator, Team.Red, Team.Blue, Team.Green, Team.Yellow)
        } else {
            arrayOf(Team.Spectator, Team.Red, Team.Blue)
        }

        for (team in validTeams) {
            val teamSection = section.getConfigurationSection(team.name) ?: section.createSection(team.name)

            teams[team] = MapTeamData()
            teams[team]!!.loadFromConfig(teamSection)
        }

        val regionsSection = section.getConfigurationSection("regions") ?: section.createSection("regions")
        for (key in regionsSection.getKeys(false)) {
            val regionSection = regionsSection.getConfigurationSection(key)!!
            val region = MapRegion(key)
            region.loadFromConfig(regionSection)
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

        // 🛡️ Only run Core Defense dynamic calculations if active
        if (isCoreDefense()) {
            val coreSection = section.getConfigurationSection("coreDefense")
            
            // 1. Gather all Y coordinates from active playing team spawns
            val spawnYs = mutableListOf<Int>()
            for (team in arrayOf(Team.Red, Team.Blue)) {
                val teamData = teams[team] ?: continue
                for (spawn in teamData.spawnLikeList) {
                    spawnYs.add(spawn.y.toInt())
                }
            }
            
            // 2. Base platform coordinates dynamically off the lowest spawn floor
            if (spawnYs.isNotEmpty()) {
                val lowestSpawnY = spawnYs.minOrNull() ?: 45
                platformMinY = lowestSpawnY
                platformMaxY = lowestSpawnY + 42
            } else {
                platformMinY = 45
                platformMaxY = 87
            }

            // 3. Parse core coordinates if they exist
            if (coreSection != null) {
                blueCoreLocation = coreSection.getLocationLike("blueCore")
                redCoreLocation = coreSection.getLocationLike("redCore")
                
                // Allow manual overrides in the YAML config to win over the auto-calculated spawn values
                platformMinY = coreSection.getInt("platformMinY", platformMinY)
                platformMaxY = coreSection.getInt("platformMaxY", platformMaxY)
            }
        }

        if (isSiege()) {
            val siegeSection = section.getConfigurationSection("siege")
            
            if (siegeSection != null) {
                siegeCoreLocation = siegeSection.getLocationLike("siegeCore")
                siegeCoreHealth = siegeSection.getInt("siegeCoreHealth", 18)
                siegeMatchTime = siegeSection.getInt("siegeMatchTime", 900)

                for (team in validTeams) {
                    if (!team.isGameTeam) continue
                    val teamSection = siegeSection.getConfigurationSection("siege_${team.name}") ?: siegeSection.createSection("siege_${team.name}")

                    siegeTeams[team] = MapTeamData()
                    siegeTeams[team]!!.loadFromConfig(teamSection)
                }
            }
        }

        if (isCTF()) {
            val ctfSection = section.getConfigurationSection("ctf")

            if (ctfSection != null) {
                for (team in validTeams) {
                    if (!team.isGameTeam) continue
                    val teamSection = ctfSection.getConfigurationSection("ctf_${team.name}") ?: ctfSection.createSection("ctf_${team.name}")

                    // 1. Load the flag post data (teamRegion)
                    ctfFlagPosts[team] = MapTeamData()
                    ctfFlagPosts[team]!!.loadFromConfig(teamSection)

                    // 2. Load all indexed flags matching the saving format: ${team.name}_Flag_$index
                    val flagList = mutableListOf<LocationLike>()
                    var index = 0
                    while (teamSection.contains("${team.name}_Flag_$index")) {
                        val flagLoc = teamSection.getLocationLike("${team.name}_Flag_$index")
                        if (flagLoc != null) {
                            flagList.add(flagLoc)
                        }
                        index++
                    }
                    
                    ctfFlags[team] = flagList
                }
            }
        }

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

        for (kvPair in teams) {
            val teamSection = section.getConfigurationSection(kvPair.key.name) ?: section.createSection(kvPair.key.name)
            kvPair.value.saveToConfig(teamSection)
        }

        val regionSection = section.getConfigurationSection("regions") ?: section.createSection("regions")
        regionSection.clear()
        for (region in regions) {
            region.saveToConfig(regionSection.getConfigurationSection(region.name) ?: regionSection.createSection(region.name))
        }

        section.set("antiGrief", antiGrief)

        // 🛡️ Handle Core Defense saving safely
        if (isCoreDefense()) {
            if (blueCoreLocation != null || redCoreLocation != null) {
                val coreSection = section.getConfigurationSection("coreDefense") ?: section.createSection("coreDefense")
                coreSection.setLocationLike("blueCore", blueCoreLocation)
                coreSection.setLocationLike("redCore", redCoreLocation)
                coreSection.set("platformMinY", platformMinY)
                coreSection.set("platformMaxY", platformMaxY)
            }
        } else {
            // Clean up core keys if we switch this map's gamemode back to Classic
            section.set("coreDefense", null)
        }

        if (isSiege()) {
            if (siegeCoreLocation != null) {
                val siegeSection = section.getConfigurationSection("siege") ?: section.createSection("siege")
                siegeSection.setLocationLike("siegeCore", siegeCoreLocation)
                siegeSection.set("siegeCoreHealth", siegeCoreHealth)
                siegeSection.set("siegeMatchTime", siegeMatchTime)

                for (kvPair in siegeTeams) {
                    val teamSection = siegeSection.getConfigurationSection("siege_${kvPair.key.name}") ?: siegeSection.createSection("siege_${kvPair.key.name}")
                    kvPair.value.saveToConfig(teamSection)
                }
            }
        } else {
            section.set("siege", null)
        }

        if (managedWorld.world != null && (teams[Team.Spectator]?.spawnLikeList?.size ?: 0) > 0) {
            managedWorld.world!!.spawnLocation = teams[Team.Spectator]!!.spawnLikeList.first().toLocation(managedWorld.world!!)
        }

        if (isCTF()) {
            val ctfSection = section.getConfigurationSection("ctf") ?: section.createSection("ctf")
            
            for (team in listOf(Team.Blue, Team.Red)) {
                val teamSection = ctfSection.getConfigurationSection("ctf_${team.name}")
                if (teamSection != null) {
                    for (key in teamSection.getKeys(false)) {
                        if (key.contains("_Flag_")) {
                            teamSection.set(key, null)
                        }
                    }
                }
            }

            if (ctfFlags.isNotEmpty()) {
                for ((team, flagLocations) in ctfFlags) {
                    val teamName = "ctf_${team.name}"
                    val teamSection = ctfSection.getConfigurationSection(teamName) ?: ctfSection.createSection(teamName)

                    for ((index, flagLocation) in flagLocations.withIndex()) {
                        teamSection.setLocationLike("${team.name}_Flag_$index", flagLocation)
                    }
                }
            }

            if (ctfFlagPosts.isNotEmpty()) {
                for (kvPair in ctfFlagPosts) {
                    val teamSection = ctfSection.getConfigurationSection("ctf_${kvPair.key.name}") ?: ctfSection.createSection("ctf_${kvPair.key.name}")
                    kvPair.value.saveToConfig(teamSection)
                }
            }
        } else {
            section.set("ctf", null)
        }

        storage.save(document)
    }

    override fun isReady(): Boolean {
        if (itemMaterial == Material.AIR) return false

        for (pair in teams) {
            val team = pair.key
            val data = pair.value
            if (data.spawnLikeList.isEmpty()) return false
            if (team.isSpectatorTeam) continue
            if (data.teamRegion == null) return false
        }

        // 🛡️ Core Defense validation
        if (isCoreDefense()) {
            if (blueCoreLocation == null || redCoreLocation == null) {
                return false
            }
        }

        if (isSiege()) {
            if (siegeCoreLocation == null) {
                return false
            }

            for (pair in siegeTeams) {
                val team = pair.key
                val data = pair.value
                if (team.isSpectatorTeam) continue
                if (data.teamRegion == null) return false
            }
        }

        if (isCTF()) {
            if (ctfFlags.isEmpty()) {
                return false
            }

            for (pair in ctfFlagPosts) {
                val team = pair.key
                val data = pair.value
                if (team.isSpectatorTeam) continue
                if (data.teamRegion == null) return false
            }
        }

        return true
    }

    fun isCoreDefense(): Boolean {
        return gamemodeName.equals("Core Defense", ignoreCase = true)
    }

    fun isSiege(): Boolean {
        return gamemodeName.equals("Siege", ignoreCase = true)
    }

    fun isCTF(): Boolean {
        return gamemodeName.equals("Capture the Flag", ignoreCase = true)
    }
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