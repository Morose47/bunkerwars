package com.jeroenvdg.tntwars.game.gamemodes.Siege

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.minigame_utilities.intersects
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.managers.mapManager.SiegeMapData
import com.jeroenvdg.tntwars.managers.mapManager.TNTWarsMap
import com.jeroenvdg.tntwars.misc.DeathReason
import com.jeroenvdg.tntwars.misc.PlayerDeathContext
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import java.util.UUID
import org.bukkit.Location

internal data class FriendlyBlastGroup(
    val bomber: TNTWarsPlayer,
    val createdAtMs: Long,
    val nearCore: Boolean,
    val members: MutableSet<TNTWarsPlayer> = mutableSetOf()
)

class SiegeRespawnPenalty(
    private val blastGroupWindowMs: Long = 250L,
    private val corePenaltyRadiusSq: Double = 14.0 * 14.0,
    private val farFromBaseDistanceSq: Double = 20.0 * 20.0,
    private val recentCoreDamageWindowMs: Long = 10_000L,
    private val farSuicideRespawnSeconds: Int = 10,
    private val maxSharedBlastRespawnSeconds: Int = 15
) {
    private val blastGroups = mutableMapOf<UUID, FriendlyBlastGroup>()

    fun reset() {
        blastGroups.clear()
    }

    fun isNearBlueCore(core: Core?, location: Location): Boolean {
        val coreLoc = core?.location ?: return false
        return coreLoc.world == location.world &&
            coreLoc.distanceSquared(location) <= corePenaltyRadiusSq
    }

    private fun isFarFromDefenderBase(
        activeMap: TNTWarsMap?,
        core: Core?,
        location: Location
    ): Boolean {
        val blueRegion = activeMap?.modeData<SiegeMapData>()?.siegeTeams?.get(Team.Blue)?.teamRegion
        if (blueRegion != null) {
            if (blueRegion.intersects(location)) return false

            val min = blueRegion.minimumPoint
            val max = blueRegion.maximumPoint

            val dx =
                when {
                    location.x < min.x -> min.x - location.x
                    location.x > max.x -> location.x - max.x
                    else -> 0.0
                }
            val dy =
                when {
                    location.y < min.y -> min.y - location.y
                    location.y > max.y -> location.y - max.y
                    else -> 0.0
                }
            val dz =
                when {
                    location.z < min.z -> min.z - location.z
                    location.z > max.z -> location.z - max.z
                    else -> 0.0
                }
            return (dx * dx + dy * dy + dz * dz) >= farFromBaseDistanceSq
        }

        val coreLoc = core?.location ?: return false
        return coreLoc.world == location.world &&
            coreLoc.distanceSquared(location) >= farFromBaseDistanceSq
    }

    private fun isCoreRecentlyDamaged(core: Core?, nowMs: Long = System.currentTimeMillis()): Boolean {
        val activeCore = core ?: return false
        return activeCore.lastDamageTime > 0L &&
            (nowMs - activeCore.lastDamageTime) <= recentCoreDamageWindowMs
    }

    private fun applyRespawnOverride(target: TNTWarsPlayer, seconds: Int) {
        val current = target.respawnTime
        target.respawnTime = if (current != null) maxOf(current, seconds) else seconds
    }

    fun handlePlayerDeath(
        deathContext: PlayerDeathContext,
        activeMap: TNTWarsMap?,
        core: Core?,
        isGracePeriodActive: Boolean,
        baseRespawn: Int
    ) {
        val victim = deathContext.user
        victim.respawnTime = null

        if (isGracePeriodActive || victim.team != Team.Blue) {
            return
        }

        val nowMs = System.currentTimeMillis()
        val deathLoc = victim.bukkitPlayer.location
        val victimUuid = victim.bukkitPlayer.uniqueId

        // Clean up expired friendly blast groups outside the window
        blastGroups.entries.removeIf { (_, g) -> nowMs - g.createdAtMs > blastGroupWindowMs }

        val existingOwnGroup = blastGroups[victimUuid]
        val activeRecentGroup =
            existingOwnGroup
                ?: blastGroups.values.firstOrNull { group ->
                    (nowMs - group.createdAtMs) <= blastGroupWindowMs
                }

        val isSelfCause =
            deathContext.reason == DeathReason.SelfCannon ||
                (deathContext.hasDamager &&
                    deathContext.damager.bukkitPlayer.uniqueId == victimUuid)

        val isFriendlyTeammateKill =
            !isSelfCause &&
                deathContext.hasDamager &&
                deathContext.damager.team == Team.Blue &&
                (deathContext.reason == DeathReason.TeamKill ||
                    deathContext.reason == DeathReason.Fall)

        val isSelfCoreBlast = isSelfCause && isNearBlueCore(core, deathLoc)

        val isEnemyKill =
            deathContext.hasDamager &&
                deathContext.damager.team != Team.Blue &&
                !isSelfCause

        val joinsRecentBlastGroup = !isEnemyKill && activeRecentGroup != null

        // 1. Shared friendly blast penalty (suicide bomber + caught teammates)
        if (existingOwnGroup != null ||
            isFriendlyTeammateKill ||
            isSelfCoreBlast ||
            joinsRecentBlastGroup
        ) {
            val bomber =
                when {
                    activeRecentGroup != null -> activeRecentGroup.bomber
                    isFriendlyTeammateKill -> deathContext.damager
                    else -> victim
                }
            val bomberUuid = bomber.bukkitPlayer.uniqueId
            val nearCore = activeRecentGroup?.nearCore ?: isNearBlueCore(core, deathLoc)

            val group =
                activeRecentGroup
                    ?: blastGroups.getOrPut(bomberUuid) {
                        FriendlyBlastGroup(bomber, nowMs, nearCore)
                    }

            group.members.add(victim)
            group.members.add(bomber)

            // Up to bomber + 2 teammates = +9s max over 6s base -> 15s cap
            val countedCasualties = group.members.size.coerceIn(1, 3)
            val sharedSeconds =
                (baseRespawn + (countedCasualties * 3)).coerceAtMost(maxSharedBlastRespawnSeconds)

            // Force every member in the blast group to share the exact same timer
            group.members.forEach { member ->
                val existing = member.respawnTime
                member.respawnTime =
                    if (existing != null) maxOf(existing, sharedSeconds) else sharedSeconds
            }

            if (victimUuid == bomberUuid) {
                victim.bukkitPlayer.sendMessage(
                    Textial.info.format(
                        "&cSelf-blast penalty! Respawn time set to &e${sharedSeconds}s&c."
                    )
                )
            } else {
                victim.bukkitPlayer.sendMessage(
                    Textial.info.format(
                        "&cBlown up by teammate &e${bomber.bukkitPlayer.name}&c! Respawn time set to &e${sharedSeconds}s&c."
                    )
                )
            }
        }

        // 2. Far-from-base defender death while core is actively under attack
        val isSuicideDeath =
            !isEnemyKill &&
                !isFriendlyTeammateKill &&
                (isSelfCause || !deathContext.hasDamager)

        // 2. Far-from-base defender suicide while core is actively under attack
        if (isSuicideDeath &&
            isFarFromDefenderBase(activeMap, core, deathLoc) &&
            isCoreRecentlyDamaged(core, nowMs)
        ) {
            applyRespawnOverride(victim, farSuicideRespawnSeconds)
            val resolved = victim.respawnTime ?: farSuicideRespawnSeconds
            victim.bukkitPlayer.sendMessage(
                Textial.info.format(
                    "&cCore under attack far from base! Suicide respawn delayed to &e${resolved}s&c."
                )
            )
        }
    }
}