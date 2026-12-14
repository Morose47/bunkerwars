package com.jeroenvdg.tntwars.game.gamemodes.ArtilleryDefense

import org.bukkit.entity.EntityType

enum class MobArchetype(
    val displayName: String,
    val entityType: EntityType,
    val baseHp: Double,
    val baseSpeed: Double,       // blocks per tick (e.g., 0.12 = ~2.4 blocks/sec)
    val leakCost: Int,
    val baseBounty: Int,
    val knockbackResistance: Double = 0.0,
    val breaksCannons: Boolean = false,
    val isChargedCreeper: Boolean = false,
    val hoverHeight: Double = 0.0,           // > 0.0 for flying units hovering above track Y
    val rangedCollateralIntervalTicks: Int = 0, // > 0 if mob fires ranged attacks at players/cannons
    val dodgesExplosions: Boolean = false,   // true for mid/late-game TNT blinkers
    val splitInto: MobArchetype? = null,
    val splitCount: Int = 0,
    val introDescription: String? = null
) {
    GRUNT(
        displayName = "Grunt",
        entityType = EntityType.HUSK,
        baseHp = 20.0,
        baseSpeed = 0.11,
        leakCost = 1,
        baseBounty = 5
    ),
    SWARMER(
        displayName = "Swarmer",
        entityType = EntityType.SILVERFISH,
        baseHp = 8.0,
        baseSpeed = 0.15,
        leakCost = 1,
        baseBounty = 3,
        introDescription = "Fast, fragile swarms that rush the track in tight packs."
    ),
    SPRINTER(
        displayName = "Sprinter",
        entityType = EntityType.STRAY,
        baseHp = 16.0,
        baseSpeed = 0.19,
        leakCost = 2,
        baseBounty = 8,
        introDescription = "High-speed runners that slip past slow cannon volleys."
    ),
    BRUTE(
        displayName = "Brute",
        entityType = EntityType.RAVAGER,
        baseHp = 120.0,
        baseSpeed = 0.075,
        leakCost = 5,
        baseBounty = 25,
        knockbackResistance = 0.85,
        introDescription = "Heavily armored tanks that shrug off knockback and hit hard up close."
    ),
    BOOMER(
        displayName = "Boomer",
        entityType = EntityType.CREEPER,
        baseHp = 45.0,
        baseSpeed = 0.125,
        leakCost = 3,
        baseBounty = 15,
        breaksCannons = true,
        isChargedCreeper = true,
        introDescription = "Charged creepers that rush your cannons and detonate on contact!"
    ),
    SCORCHER(
        displayName = "Scorcher",
        entityType = EntityType.BLAZE,
        baseHp = 50.0,
        baseSpeed = 0.11,
        leakCost = 4,
        baseBounty = 18,
        hoverHeight = 3.5,
        rangedCollateralIntervalTicks = 70, // fires every 3.5s
        introDescription = "Hovering blazes that rain fireballs onto nearby players and platforms!"
    ),
    BOMBARDIER(
        displayName = "Bombardier",
        entityType = EntityType.GHAST,
        baseHp = 110.0,
        baseSpeed = 0.07,
        leakCost = 8,
        baseBounty = 35,
        knockbackResistance = 0.6,
        breaksCannons = true,
        hoverHeight = 6.0,
        rangedCollateralIntervalTicks = 100, // fires every 5s
        introDescription = "High-altitude ghasts that bombard player cannons with explosive fireballs!"
    ),
    SHIFTER(
        displayName = "Shifter",
        entityType = EntityType.ENDERMAN,
        baseHp = 85.0,
        baseSpeed = 0.145,
        leakCost = 5,
        baseBounty = 28,
        dodgesExplosions = true,
        introDescription = "Phase-shifting stalkers that blink away from incoming TNT blasts!"
    ),
    CARRIER(
        displayName = "Carrier",
        entityType = EntityType.IRON_GOLEM,
        baseHp = 250.0,
        baseSpeed = 0.065,
        leakCost = 12,
        baseBounty = 50,
        knockbackResistance = 1.0,
        splitInto = SPRINTER,
        splitCount = 4,
        introDescription = "Massive juggernaut that releases 4 Sprinters when destroyed."
    )
}