package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.game.Team
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.random.Random
import org.bukkit.Location
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.attribute.Attribute
import org.bukkit.entity.EntityType
import org.bukkit.entity.Fireball
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Phantom
import org.bukkit.entity.Player
import org.bukkit.entity.TNTPrimed
import org.bukkit.entity.Vex
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import org.bukkit.util.Vector

class BossHandler {

    companion object {
        private const val SHIELD_BREAK_TICKS = 260
        private const val SWORD_CRACK_DELTA = 1.0
        private const val BOW_CRACK_DELTA = 0.35
        private const val VULN_TNT_MULT = 1.4
        private const val BOSS_DPS_MULT = 1.35
        private const val CAMPAIGN_MAX_HP = 1024.0
        private const val FREEPLAY_MAX_HP = 20480.0
    }

    private data class BossShield(
        var requiredCharges: Double = 2.0,
        var progress: Double = 0.0,
        var vulnTicks: Int = 0,
        var lastHintMs: Long = 0L
    ) {
        val remainingHits: Int
            get() = ceil((requiredCharges - progress).coerceAtLeast(0.0)).toInt()
    }

    private data class BossRuntimeState(
        val boss: BossArchetype,
        val shield: BossShield,
        var smallFireballTicks: Int = 10,
        var bigOrbCooldownTicks: Int = 200,
        var retreatingForOrb: Boolean = false,
        var retreatTicksRemaining: Int = 0,
        var matronThresholdsTriggered: Int = 0, // 0..3 for 75%, 50%, 25% HP
        var diveCooldownTicks: Int = 140,
        var diveTelegraphTicks: Int = 0,
        var diveTargetLoc: Location? = null,
        var hookCooldownTicks: Int = 160,
        var hookTelegraphTicks: Int = 0,
        var hookTargetId: UUID? = null,
        val activeVexIds: MutableSet<UUID> = mutableSetOf()
    )

    private val states = ConcurrentHashMap<UUID, BossRuntimeState>()
    private val bigOrbEntities = ConcurrentHashMap<UUID, UUID>() // projectileId -> bossMobId
    private val matronSwarmerTiers = ConcurrentHashMap<UUID, Int>() // swarmerEntityId -> tier (1..3)
    private val activeDiveExplosions = ConcurrentHashMap.newKeySet<UUID>()

    fun isBoss(tdMob: TDMob): Boolean = tdMob.archetype.isFinalBoss || states.containsKey(tdMob.id)

    fun isDiveExplosionActive(entityId: UUID): Boolean = activeDiveExplosions.contains(entityId)

    fun onBossSpawn(
    tdMob: TDMob,
    activeBlueCount: Int,
    round: Int = 1,
    difficulty: HoldoutDifficulty = HoldoutDifficulty.EXTREME
): BossArchetype? {
    val entity = tdMob.entity
    applyBossScale(entity, tdMob.archetype)

    val requiredCharges = when {
        activeBlueCount <= 1 -> 1.0
        activeBlueCount <= 3 -> 2.0
        else -> 3.0
    }
    val shield = BossShield(requiredCharges = requiredCharges)

    val boss = BossArchetype.fromArchetype(tdMob.archetype) ?: return null
    boss.configureBaseStats(entity)
    applyBossHealth(entity, boss, round, difficulty)

    val state = BossRuntimeState(boss = boss, shield = shield)
    states[tdMob.id] = state
    syncBossCoopRegen(tdMob, state, activeBlueCount, allowDuringVuln = false)
    return boss
}

private fun applyBossHealth(
    entity: LivingEntity,
    boss: BossArchetype,
    round: Int,
    difficulty: HoldoutDifficulty
) {
    val maxHpAttr = entity.getAttribute(Attribute.MAX_HEALTH) ?: return
    val isFreeplay = round > RoundSchedule.totalRounds

    val targetHp = if (!isFreeplay) {
        val power = RoundSchedule.getPowerMultiplier(
            archetype = boss.archetype,
            round = round,
            maxRound = difficulty.maxWaves,
            difficulty = difficulty
        )
        val mods = RoundSchedule.modifiersFor(difficulty)
        val raw = boss.baseHp * power * mods.healthMult

        // Keep Astral Dreadwing at 1024.0 on Extreme R50; keep earlier bosses below it
        if (boss == BossArchetype.ASTRAL_DREADWING && difficulty == HoldoutDifficulty.EXTREME && round == RoundSchedule.totalRounds) {
            CAMPAIGN_MAX_HP
        } else if (boss == BossArchetype.ASTRAL_DREADWING) {
            raw.coerceAtMost(CAMPAIGN_MAX_HP)
        } else {
            raw.coerceAtMost(CAMPAIGN_MAX_HP - 1.0)
        }
    } else {
        // Linear-style freeplay ramp from campaign end up to boss-specific cap (max 20480.0)
        val span = (RoundSchedule.MAX_FREEPLAY_ROUND - RoundSchedule.totalRounds).coerceAtLeast(1)
        val t = ((round - RoundSchedule.totalRounds).toDouble() / span).coerceIn(0.0, 1.0)
        val bossCap = when (boss) {
            BossArchetype.COVEN_MATRON -> FREEPLAY_MAX_HP * 0.55
            BossArchetype.GRAND_WARLOCK -> FREEPLAY_MAX_HP * 0.70
            BossArchetype.DREAD_EXECUTIONER -> FREEPLAY_MAX_HP * 0.85
            BossArchetype.ASTRAL_DREADWING -> FREEPLAY_MAX_HP
        }
        val campaignEndHp = if (boss == BossArchetype.ASTRAL_DREADWING) CAMPAIGN_MAX_HP else boss.baseHp * RoundSchedule.modifiersFor(difficulty).healthMult
        val power = RoundSchedule.getPowerMultiplier(
            archetype = boss.archetype,
            round = round,
            maxRound = difficulty.maxWaves,
            difficulty = difficulty
        )
        val ramped = campaignEndHp + (bossCap - campaignEndHp) * t
        (ramped * (power / RoundSchedule.freeplayHealthMultiplier(round, RoundSchedule.totalRounds).coerceAtLeast(1.0)))
            .coerceIn(campaignEndHp, bossCap)
    }

    maxHpAttr.baseValue = targetHp
    entity.health = targetHp.coerceAtMost(maxHpAttr.value)
}

    fun onBossRemove(mobId: UUID) {
        val state = states.remove(mobId) ?: return
        state.activeVexIds.clear()
        bigOrbEntities.entries.removeIf { it.value == mobId }
        activeDiveExplosions.remove(mobId)
    }

    fun wardTag(mobId: UUID): String {
        val s = states[mobId]?.shield ?: return ""
        return when {
            s.vulnTicks > 0 -> " &e⚡VULN"
            s.progress < s.requiredCharges -> " &b🛡${s.remainingHits}"
            else -> ""
        }
    }

    fun isMatronSwarmer(entityId: UUID): Boolean = matronSwarmerTiers.containsKey(entityId)

    fun onSwarmerHitPlayer(swarmerId: UUID, target: Player) {
        val tier = matronSwarmerTiers[swarmerId] ?: return
        target.addPotionEffect(
            PotionEffect(PotionEffectType.SLOWNESS, 50 + tier * 20, (tier - 1).coerceAtMost(2), false, true, true)
        )
    }

    fun onSwarmerDeath(entityId: UUID) {
        matronSwarmerTiers.remove(entityId)
    }

    fun onPlayerMeleeHit(
        tdMob: TDMob,
        attacker: Player,
        mods: DifficultyModifiers,
        currentDamage: Double,
        route: List<Location>,
        spawnChild: (MobArchetype, Location, Int) -> TDMob?
    ): Double {
        val state = states[tdMob.id] ?: return currentDamage
        var damage = currentDamage
        if (!attacker.isOnGround && attacker.fallDistance > 0f && !attacker.isSprinting) {
            damage *= mods.bossCritDamageMult
        }
        crackShield(tdMob, state, SWORD_CRACK_DELTA)
        retaliate(tdMob, attacker, mods, route, spawnChild)
        return damage
    }

    fun onArrowHit(tdMob: TDMob, arrowCrit: Boolean, velocitySq: Double) {
        val state = states[tdMob.id] ?: return
        if (arrowCrit || velocitySq >= 1.5) {
            crackShield(tdMob, state, BOW_CRACK_DELTA)
        }
    }

    /**
     * Returns null if TNT should be blocked by an active ward, or the damage multiplier to apply.
     */
    fun evaluateTntDamage(tdMob: TDMob, damager: TNTPrimed?): Double? {
        val state = states[tdMob.id] ?: return 1.0
        val s = state.shield
        if (s.progress < s.requiredCharges && s.vulnTicks <= 0) {
            val loc = tdMob.entity.location.add(0.0, 1.1, 0.0)
            loc.world?.spawnParticle(Particle.ENCHANTED_HIT, loc, 14, 0.5, 0.6, 0.5, 0.06)
            loc.world?.playSound(loc, Sound.ITEM_SHIELD_BLOCK, 1.0f, 0.9f)
            val owner = damager?.source as? Player
            val now = System.currentTimeMillis()
            if (owner != null && now - s.lastHintMs > 3000L) {
                s.lastHintMs = now
                owner.sendMessage(
                    Textial.msg.parse(
                        "&bBoss Ward active! &7Land &e${s.remainingHits} &7more melee/bow hits to crack it."
                    )
                )
            }
            return null
        }
        return if (s.vulnTicks > 0) VULN_TNT_MULT else 1.0
    }

    fun tickBoss(
        tdMob: TDMob,
        route: List<Location>,
        nearbyPlayers: List<Player>,
        spawnChild: (MobArchetype, Location, Int) -> TDMob?
    ): Boolean {
        val state = states[tdMob.id] ?: return false
        val entity = tdMob.entity
        if (!entity.isValid || entity.isDead) {
            onBossRemove(tdMob.id)
            return false
        }

        val activeBlueCount = nearbyPlayers.size
        val s = state.shield
        if (s.vulnTicks > 0) {
            entity.removePotionEffect(PotionEffectType.REGENERATION)
            if (--s.vulnTicks == 0 && s.progress >= s.requiredCharges) {
                s.progress = 0.0
                syncBossCoopRegen(tdMob, state, activeBlueCount, allowDuringVuln = false)
                broadcastBossShieldRestored(state)
            }
        } else {
            syncBossCoopRegen(tdMob, state, activeBlueCount, allowDuringVuln = false)
        }

        if (entity.fireTicks > 0) entity.fireTicks = 0
        runCatching { entity.isVisualFire = false }

        val nearest = nearbyPlayers.minByOrNull { it.location.distanceSquared(entity.location) }

        when (state.boss) {
            BossArchetype.COVEN_MATRON -> tickMatronThresholds(tdMob, state, route, spawnChild)
            BossArchetype.GRAND_WARLOCK -> tickGrandWarlock(tdMob, state, nearest)
            BossArchetype.ASTRAL_DREADWING -> tickDreadwingDive(tdMob, state, nearbyPlayers)
            BossArchetype.DREAD_EXECUTIONER -> tickDreadExecutionerHook(tdMob, state, nearbyPlayers)
        }

        if (state.smallFireballTicks > 0) {
            state.smallFireballTicks--
        } else if (nearest != null && nearest.location.distanceSquared(entity.location) <= 28.0 * 28.0) {
            state.smallFireballTicks = (state.boss.smallFireballIntervalTicks * 0.8).toInt().coerceAtLeast(4)
            val speed = if (state.boss == BossArchetype.GRAND_WARLOCK) 1.65 else 1.45
            state.boss.launchSmallFireball(entity, nearest, speed)
            if (state.boss == BossArchetype.COVEN_MATRON && nearest.location.distanceSquared(entity.location) <= 14.0 * 14.0) {
                nearest.addPotionEffect(PotionEffect(PotionEffectType.POISON, 90, 1, false, true, true))
                nearest.addPotionEffect(PotionEffect(PotionEffectType.SLOWNESS, 60, 1, false, true, true))
            }
        }

        return state.retreatingForOrb || state.diveTelegraphTicks > 0 || state.hookTelegraphTicks > 0
    }

    private fun tickDreadExecutionerHook(
        tdMob: TDMob,
        state: BossRuntimeState,
        players: List<Player>
    ) {
        val boss = tdMob.entity
        val world = boss.world

        if (state.hookTelegraphTicks > 0) {
            state.hookTelegraphTicks--
            val target = players.firstOrNull { it.uniqueId == state.hookTargetId && it.isOnline && it.world == world }
            if (target == null) {
                state.hookTelegraphTicks = 0
                state.hookTargetId = null
                return
            }

            drawHookBeam(boss.eyeLocation, target.location.clone().add(0.0, 1.0, 0.0))

            if (state.hookTelegraphTicks == 0) {
                val toBoss = boss.location.toVector().subtract(target.location.toVector())
                if (toBoss.lengthSquared() > 0.01) {
                    val pull = toBoss.normalize().multiply(1.55).setY(0.45)
                    target.velocity = pull
                    target.addPotionEffect(PotionEffect(PotionEffectType.SLOWNESS, 40, 1, false, true, true))
                    target.sendActionBar(Textial.msg.format("&4&lHOOKED &7by Dread Executioner!"))
                }
                world.playSound(target.location, Sound.ENTITY_FISHING_BOBBER_RETRIEVE, 1.5f, 0.7f)
                world.playSound(boss.location, Sound.ENTITY_IRON_GOLEM_ATTACK, 1.2f, 0.8f)
                state.hookCooldownTicks = 175
                state.hookTargetId = null
            }
            return
        }

        if (state.hookCooldownTicks > 0) {
            state.hookCooldownTicks--
            return
        }

        val candidate = players
            .filter { it.world == world && it.location.distanceSquared(boss.location) in (6.0 * 6.0)..(24.0 * 24.0) }
            .maxByOrNull { it.location.distanceSquared(boss.location) }
            ?: return

        state.hookTargetId = candidate.uniqueId
        state.hookTelegraphTicks = 16
        world.playSound(boss.location, Sound.ENTITY_FISHING_BOBBER_THROW, 1.6f, 0.75f)
        candidate.sendActionBar(Textial.msg.format("&c&lEXECUTIONER HOOK! &7Brace or break line of sight!"))
    }

    private fun drawHookBeam(start: Location, end: Location) {
        val world = start.world ?: return
        val delta = end.toVector().subtract(start.toVector())
        val length = delta.length()
        if (length < 0.25) return
        val step = delta.normalize().multiply(0.6)
        val steps = (length / 0.6).toInt().coerceAtMost(45)
        val cursor = start.clone()
        repeat(steps) {
            cursor.add(step)
            world.spawnParticle(Particle.CRIT, cursor, 1, 0.0, 0.0, 0.0, 0.0)
        }
    }

    private fun crackShield(tdMob: TDMob, state: BossRuntimeState, delta: Double) {
        val s = state.shield
        if (s.vulnTicks > 0) {
            s.vulnTicks = maxOf(s.vulnTicks, 120)
        } else {
            s.progress = (s.progress + delta).coerceAtMost(s.requiredCharges)
            if (s.progress >= s.requiredCharges) {
                s.vulnTicks = SHIELD_BREAK_TICKS
                tdMob.entity.removePotionEffect(PotionEffectType.REGENERATION)
                val loc = tdMob.entity.location.add(0.0, 1.0, 0.0)
                loc.world?.playSound(loc, Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, 1.2f, 0.7f)
                loc.world?.spawnParticle(Particle.CRIT, loc, 25, 0.7, 0.7, 0.7, 0.15)
                broadcastBossVulnerability(state, ceil(SHIELD_BREAK_TICKS / 20.0).toInt())
            }
        }
    }

    private fun broadcastBossVulnerability(
        state: BossRuntimeState,
        secondsLeft: Int
    ) {
        val message = Textial.msg.parse(
            "&e&l⚡ ${state.boss.displayName} &fis now &e&lVULNERABLE TO TNT &7(${VULN_TNT_MULT}x damage for ${secondsLeft}s)!"
        )
        broadcastToBlueTeam(message)
    }

    private fun broadcastBossShieldRestored(state: BossRuntimeState) {
        val message = Textial.msg.parse(
            "&b&l🛡 ${state.boss.displayName}'s &fshields are back up!"
        )
        broadcastToBlueTeam(message)
    }

    private fun broadcastToBlueTeam(message: Any) {
        Team.Blue.usersInTeam()
            .forEach { it.bukkitPlayer.sendMessage(message as net.kyori.adventure.text.Component) }
    }

    private fun syncBossCoopRegen(
        tdMob: TDMob,
        state: BossRuntimeState,
        activeBlueCount: Int,
        allowDuringVuln: Boolean
    ) {
        val configuredAmp = tdMob.archetype.regenAmplifier
        val pausedForVuln = !allowDuringVuln && state.shield.vulnTicks > 0
        if (activeBlueCount < 2 || configuredAmp < 0 || pausedForVuln) {
            tdMob.entity.removePotionEffect(PotionEffectType.REGENERATION)
            return
        }
        val targetAmp = if (activeBlueCount >= 4) configuredAmp else 0
        val current = tdMob.entity.getPotionEffect(PotionEffectType.REGENERATION)
        if (current == null || current.amplifier != targetAmp) {
            tdMob.entity.removePotionEffect(PotionEffectType.REGENERATION)
            tdMob.entity.addPotionEffect(
                PotionEffect(
                    PotionEffectType.REGENERATION,
                    PotionEffect.INFINITE_DURATION,
                    targetAmp,
                    false,
                    false,
                    false
                )
            )
        }
    }

    private fun applyBossScale(entity: LivingEntity, archetype: MobArchetype) {
        if (!archetype.isFinalBoss) return
        if (archetype == MobArchetype.BOSS_PHANTOM && entity is Phantom) entity.size = 6
        val scale = when (archetype) {
            MobArchetype.BOSS_PHANTOM -> 4.5
            MobArchetype.BOSS_VINDICATOR -> 2.4
            MobArchetype.BOSS_EVOKER -> 2.3
            else -> 2.2
        }
        val attr = runCatching { Attribute.valueOf("GENERIC_SCALE") }
            .recoverCatching { Attribute.valueOf("SCALE") }
            .getOrNull()
        attr?.let { entity.getAttribute(it)?.baseValue = scale }
    }

    /**
     * Applies boss damage and enforces a post-mitigation floor + brief Wither sustain tax
     * so maxed-out players cannot outheal consecutive boss hits via crit-spam.
     */
    private fun applyBossDamage(
        target: Player,
        source: LivingEntity?,
        rawDamage: Double,
        minFloorHp: Double,
        witherTicks: Int = 60,
        witherAmplifier: Int = 0
    ) {
        val hpBefore = target.health
        target.damage(rawDamage, source)
        val actualLoss = (hpBefore - target.health).coerceAtLeast(0.0)

        if (actualLoss < minFloorHp && target.isOnline && !target.isDead) {
            val topUp = (minFloorHp - actualLoss).coerceAtMost((target.health - 0.5).coerceAtLeast(0.0))
            if (topUp > 0.0) {
                target.health = (target.health - topUp).coerceAtLeast(0.5)
            }
        }

        if (witherTicks > 0) {
            val existing = target.getPotionEffect(PotionEffectType.WITHER)
            val nextAmp = maxOf(witherAmplifier, existing?.amplifier ?: -1)
            val nextDuration = maxOf(witherTicks, existing?.duration ?: 0)
            target.addPotionEffect(PotionEffect(PotionEffectType.WITHER, nextDuration, nextAmp, false, true, true))
        }
    }

    private fun retaliate(
        tdMob: TDMob,
        attacker: Player,
        mods: DifficultyModifiers,
        route: List<Location>,
        spawnChild: (MobArchetype, Location, Int) -> TDMob?
    ) {
        val state = states[tdMob.id] ?: return
        val boss = tdMob.entity
        val loc = boss.location.clone().add(0.0, 0.5, 0.0)

        val push = attacker.location.toVector()
            .subtract(boss.location.toVector())
            .setY(0.5)
            .normalize()
            .multiply(1.2)
        attacker.velocity = push

        val mult = mods.damageMult * BOSS_DPS_MULT
        when (state.boss) {
            BossArchetype.COVEN_MATRON -> {
                applyBossDamage(attacker, boss, (6.5 * mult).coerceAtLeast(4.7), minFloorHp = 3.0, witherTicks = 60, witherAmplifier = 0)
                attacker.addPotionEffect(PotionEffect(PotionEffectType.POISON, 100, 1, false, true, true))
                boss.world.playSound(loc, Sound.ENTITY_WITCH_HURT, 1.1f, 0.9f)
                boss.world.spawnParticle(Particle.WITCH, loc, 24, 0.8, 0.6, 0.8, 0.1)
            }
            BossArchetype.GRAND_WARLOCK -> {
                applyBossDamage(attacker, boss, (7.5 * mult).coerceAtLeast(5.4), minFloorHp = 3.5, witherTicks = 85, witherAmplifier = 1)
                attacker.addPotionEffect(PotionEffect(PotionEffectType.POISON, 100, 2, false, true, true))
                state.boss.spawnFangsRing(boss.world, boss, attacker.location, count = 6)
                summonCappedVexSwarm(tdMob, attacker, count = 3)
                boss.world.playSound(loc, Sound.ENTITY_EVOKER_PREPARE_SUMMON, 1.4f, 0.85f)
                boss.world.spawnParticle(Particle.SOUL_FIRE_FLAME, loc, 26, 0.8, 0.6, 0.8, 0.08)
            }
            BossArchetype.DREAD_EXECUTIONER -> {
                applyBossDamage(attacker, boss, (9.5 * mult).coerceAtLeast(6.75), minFloorHp = 4.0, witherTicks = 95, witherAmplifier = 1)
                boss.world.playSound(loc, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1.4f, 0.75f)
                boss.world.spawnParticle(Particle.SWEEP_ATTACK, loc, 6, 0.7, 0.4, 0.7, 0.0)
            }
            BossArchetype.ASTRAL_DREADWING -> {
                applyBossDamage(attacker, boss, (10.0 * mult).coerceAtLeast(7.4), minFloorHp = 4.5, witherTicks = 105, witherAmplifier = 1)
                attacker.addPotionEffect(PotionEffect(PotionEffectType.BLINDNESS, 50, 0, false, true, true))
            }
        }
    }

    private fun tickMatronThresholds(
        tdMob: TDMob,
        state: BossRuntimeState,
        route: List<Location>,
        spawnChild: (MobArchetype, Location, Int) -> TDMob?
    ) {
        val entity = tdMob.entity
        val maxHp = entity.getAttribute(Attribute.MAX_HEALTH)?.value ?: state.boss.baseHp
        val hpRatio = (entity.health / maxHp).coerceIn(0.0, 1.0)
        val expectedWaves = ((1.0 - hpRatio) / 0.25).toInt().coerceAtMost(3)

        while (state.matronThresholdsTriggered < expectedWaves) {
            state.matronThresholdsTriggered++
            val tier = state.matronThresholdsTriggered
            val loc = entity.location.clone()
            val nearestIdx = Pathfinding.findNearestWaypointIndex(loc, route)

            repeat(4) {
                val offset = loc.clone().add(Random.nextDouble(-2.0, 2.0), 0.1, Random.nextDouble(-2.0, 2.0))
                val child = spawnChild(MobArchetype.SWARMER, offset, nearestIdx) ?: return@repeat
                child.isSummoned = true
                matronSwarmerTiers[child.entity.uniqueId] = tier

                val childEntity = child.entity
                childEntity.getAttribute(Attribute.MAX_HEALTH)?.let { hpAttr ->
                    val scaledHp = (hpAttr.baseValue * (1.0 + tier * 0.45)).coerceAtMost(100240.0)
                    hpAttr.baseValue = scaledHp
                    childEntity.health = scaledHp
                }
                childEntity.getAttribute(Attribute.ATTACK_DAMAGE)?.let { it.baseValue *= (1.0 + tier * 0.35) }
                childEntity.addPotionEffect(
                    PotionEffect(PotionEffectType.SPEED, PotionEffect.INFINITE_DURATION, tier, false, false, false)
                )
            }

            entity.world.playSound(loc, Sound.ENTITY_WITCH_CELEBRATE, 1.5f, 0.65f + tier * 0.1f)
            entity.world.spawnParticle(Particle.WITCH, loc.add(0.0, 1.0, 0.0), 32, 0.9, 0.7, 0.9, 0.1)
            entity.world.players.filter { it.world == entity.world && it.location.distanceSquared(loc) <= 45.0 * 45.0 }
                .forEach { it.sendActionBar(Textial.msg.format("&a&lCoven Matron &7summoned empowered Swarmers (Tier $tier)!")) }
        }
    }

    private fun tickGrandWarlock(
        tdMob: TDMob,
        state: BossRuntimeState,
        nearest: Player?
    ) {
        val entity = tdMob.entity
        val world = entity.world

        state.activeVexIds.removeIf { uuid ->
            val vex = world.getEntity(uuid) as? Vex
            if (vex == null || !vex.isValid || vex.isDead) {
                true
            } else {
                if (nearest != null) {
                    vex.target = nearest
                    vex.isCharging = true
                    val dir = nearest.eyeLocation.toVector().subtract(vex.location.toVector())
                    if (dir.lengthSquared() > 0.01) {
                        vex.velocity = vex.velocity.multiply(0.55).add(dir.normalize().multiply(0.32))
                    }
                }
                false
            }
        }

        if (state.retreatingForOrb) {
            state.retreatTicksRemaining--
            if (nearest != null) {
                val away = entity.location.toVector().subtract(nearest.location.toVector()).setY(0.0)
                if (away.lengthSquared() > 1e-4) {
                    entity.velocity = away.normalize().multiply(0.42).setY(entity.velocity.y.coerceAtLeast(0.0))
                }
            }
            world.spawnParticle(Particle.PORTAL, entity.location.add(0.0, 1.0, 0.0), 10, 0.4, 0.6, 0.4, 0.05)

            val safeDistance = nearest == null || nearest.location.distanceSquared(entity.location) >= 10.0 * 10.0
            if (safeDistance || state.retreatTicksRemaining <= 0) {
                state.retreatingForOrb = false
                state.bigOrbCooldownTicks = 280
                val hpCost = (entity.health * 0.10).coerceAtLeast(1.0)
                entity.health = (entity.health - hpCost).coerceAtLeast(1.0)
                if (nearest != null) {
                    val beforeIds = world.getEntitiesByClass(Fireball::class.java).map { it.uniqueId }.toSet()
                    state.boss.launchBigAoEFireball(entity, nearest)
                    world.getEntitiesByClass(Fireball::class.java)
                        .filter { it.uniqueId !in beforeIds }
                        .forEach { bigOrbEntities[it.uniqueId] = tdMob.id }
                }
            }
            return
        }

        if (state.bigOrbCooldownTicks > 0) {
            state.bigOrbCooldownTicks--
        } else if (nearest != null && nearest.location.distanceSquared(entity.location) <= 26.0 * 26.0) {
            state.retreatingForOrb = true
            state.retreatTicksRemaining = 45
            world.playSound(entity.location, Sound.ENTITY_EVOKER_PREPARE_ATTACK, 1.5f, 0.7f)
            nearest.sendActionBar(Textial.msg.format("&e&lGrand Warlock &7is retreating to summon a Cataclysmic Orb!"))
        }
    }

    fun summonCappedVexSwarm(tdMob: TDMob, attacker: Player, count: Int = 3) {
        val state = states[tdMob.id] ?: return
        val availableSlots = (6 - state.activeVexIds.size).coerceAtLeast(0)
        val toSpawn = count.coerceAtMost(availableSlots)
        val world = tdMob.entity.world
        val origin = tdMob.entity.location.clone().add(0.0, 0.5, 0.0)

        repeat(toSpawn) {
            val loc = origin.clone().add(Random.nextDouble(-1.5, 1.5), 0.2, Random.nextDouble(-1.5, 1.5))
            val vex = world.spawnEntity(loc, EntityType.VEX) as? Vex ?: return@repeat
            vex.target = attacker
            vex.isCharging = true
            vex.addPotionEffect(PotionEffect(PotionEffectType.SPEED, 220, 1, false, false, false))
            vex.addPotionEffect(PotionEffect(PotionEffectType.STRENGTH, 220, 0, false, false, false))
            state.activeVexIds += vex.uniqueId
        }
        attacker.addPotionEffect(PotionEffect(PotionEffectType.POISON, 100, 2, false, true, true))
    }

    fun onProjectileExplode(event: EntityExplodeEvent) {
        val proj = event.entity as? Fireball ?: return
        val bossMobId = bigOrbEntities.remove(proj.uniqueId) ?: return
        event.isCancelled = true

        val loc = proj.location
        val world = proj.world
        val owner = states[bossMobId]?.let { world.getEntity(bossMobId) as? LivingEntity } ?: (proj.shooter as? LivingEntity)
        world.spawnParticle(Particle.EXPLOSION_EMITTER, loc, 1)
        world.spawnParticle(Particle.SOUL_FIRE_FLAME, loc, 45, 3.0, 1.5, 3.0, 0.12)
        world.playSound(loc, Sound.ENTITY_GENERIC_EXPLODE, 1.6f, 0.75f)

        val radiusSq = 6.5 * 6.5
        world.players.filter { it.location.distanceSquared(loc) <= radiusSq }.forEach { player ->
            val maxHp = player.getAttribute(Attribute.MAX_HEALTH)?.value ?: 20.0
            applyBossDamage(
                target = player,
                source = owner,
                rawDamage = 16.5,
                minFloorHp = maxHp * 0.18,
                witherTicks = 100,
                witherAmplifier = 1
            )
            player.addPotionEffect(PotionEffect(PotionEffectType.LEVITATION, 55, 1, false, true, true))
            player.addPotionEffect(PotionEffect(PotionEffectType.WEAKNESS, 140, 1, false, true, true))
            player.sendActionBar(Textial.msg.format("&6&lHit by Cataclysmic Orb: &fLevitation & Weakness!"))
        }
    }

    private fun tickDreadwingDive(tdMob: TDMob, state: BossRuntimeState, players: List<Player>) {
        val entity = tdMob.entity
        val world = entity.world

        if (state.diveTelegraphTicks > 0) {
            state.diveTelegraphTicks--
            val target = state.diveTargetLoc ?: return
            world.spawnParticle(Particle.CRIT, target.clone().add(0.0, 0.2, 0.0), 18, 1.8, 0.2, 1.8, 0.05)

            val toTarget = target.toVector().subtract(entity.location.toVector())
            if (toTarget.lengthSquared() > 0.25) {
                entity.velocity = toTarget.normalize().multiply(1.45)
            }

            if (state.diveTelegraphTicks == 0) {
                activeDiveExplosions += tdMob.id
                try {
                    world.createExplosion(target, 7.5f, false, false, entity)
                } finally {
                    activeDiveExplosions.remove(tdMob.id)
                }
                world.playSound(target, Sound.ENTITY_GENERIC_EXPLODE, 2.0f, 0.65f)
                world.spawnParticle(Particle.EXPLOSION_EMITTER, target, 3, 1.2, 0.6, 1.2, 0.0)
                world.spawnParticle(Particle.SWEEP_ATTACK, target.clone().add(0.0, 0.6, 0.0), 14, 2.8, 0.6, 2.8, 0.0)

                val slamRadiusSq = 6.5 * 6.5
                players.filter { it.world == world && it.location.distanceSquared(target) <= slamRadiusSq }.forEach { player ->
                    val lift = Vector(
                        (player.location.x - target.x) * 0.25,
                        1.25,
                        (player.location.z - target.z) * 0.25
                    )
                    player.velocity = lift
                    val maxHp = player.getAttribute(Attribute.MAX_HEALTH)?.value ?: 20.0

                    if (player.isBlocking) {
                        applyBossDamage(player, entity, 6.0, minFloorHp = maxHp * 0.10, witherTicks = 40, witherAmplifier = 0)
                        world.playSound(player.location, Sound.ITEM_SHIELD_BLOCK, 1.4f, 0.85f)
                        player.sendActionBar(Textial.msg.format("&a&lBlocked Dive Slam! &7(Avoided Concussion)"))
                    } else {
                        applyBossDamage(player, entity, 12.5, minFloorHp = maxHp * 0.22, witherTicks = 120, witherAmplifier = 1)
                        player.addPotionEffect(PotionEffect(PotionEffectType.NAUSEA, 140, 0, false, true, true))
                        player.addPotionEffect(PotionEffect(PotionEffectType.BLINDNESS, 60, 0, false, true, true))
                        player.addPotionEffect(PotionEffect(PotionEffectType.SLOWNESS, 90, 1, false, true, true))
                        player.addPotionEffect(PotionEffect(PotionEffectType.MINING_FATIGUE, 120, 1, false, true, true))
                        player.sendActionBar(Textial.msg.format("&4&lCONCUSSED &7by Astral Dreadwing dive!"))
                    }
                }
                state.diveCooldownTicks = 145
                state.diveTargetLoc = null
            }
            return
        }

        if (state.diveCooldownTicks > 0) {
            state.diveCooldownTicks--
            return
        }

        val targetPlayer = players.filter { it.world == world && it.location.distanceSquared(entity.location) <= 26.0 * 26.0 }
            .minByOrNull { it.location.distanceSquared(entity.location) } ?: return

        state.diveTargetLoc = targetPlayer.location.clone()
        state.diveTelegraphTicks = 18
        world.playSound(entity.location, Sound.ENTITY_PHANTOM_BITE, 1.8f, 0.6f)
        targetPlayer.sendActionBar(Textial.msg.format("&4&lDREADWING DIVE! &fRaise your shield to avoid concussion!"))
    }
}