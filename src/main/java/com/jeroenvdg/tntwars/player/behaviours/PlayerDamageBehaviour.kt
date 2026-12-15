package com.jeroenvdg.tntwars.player.behaviours

import com.jeroenvdg.minigame_utilities.Scheduler
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.Bastion
import com.jeroenvdg.tntwars.game.gamemodes.Bastion.MobArchetype
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getOwnerAsPlayer
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getTeam
import com.jeroenvdg.tntwars.misc.PlayerDeathHelper
import com.jeroenvdg.tntwars.player.PlayerBehaviour
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.damage.DamageType
import org.bukkit.entity.AbstractArrow
import org.bukkit.entity.FallingBlock
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.entity.Projectile
import org.bukkit.entity.TNTPrimed
import org.bukkit.entity.minecart.ExplosiveMinecart
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntityDamageEvent

class PlayerDamageBehaviour(user: TNTWarsPlayer) : PlayerBehaviour(user) {

    var canTakeDamage = false
    var canDieInVoid = true

    val lastDamageIsFall = DamageValue<Boolean>(5)
    val lastDamageIsVoid = DamageValue<Boolean>(5)
    val lastDamageIsPointedDripstone = DamageValue<Boolean>(5)
    val lastDamageIsMelee = DamageValue<Boolean>(5)
    val lastDamageIsBow = DamageValue<Boolean>(5)
    val lastDamageIsTNT = DamageValue<Boolean>(5)

    val lastDamagedPlayer = DamageValue<String>(30 * 20)
    val lastDamagedPlayerRecent = DamageValue<Boolean>(5 * 20)
    val lastDamagedSelf = DamageValue<Boolean>(5 * 20)
    val lastDamagingMobArchetype = DamageValue<MobArchetype>(5 * 20)
    var checkForDeathRoutine: Int = -1

    init {
        setToDefaults()
    }

    fun setToDefaults() {
        canTakeDamage = false
        canDieInVoid = true
        lastDamageIsFall.reset()
        lastDamageIsVoid.reset()
        lastDamageIsPointedDripstone.reset()
        lastDamageIsMelee.reset()
        lastDamageIsBow.reset()
        lastDamageIsTNT.reset()
        lastDamagedPlayer.reset()
        lastDamagedPlayerRecent.reset()
        lastDamagedSelf.reset()
        lastDamagingMobArchetype.reset()
    }

    override fun onActivate() {
        user.onDamaged += ::handleDamaged
        checkForDeathRoutine = Scheduler.delayRepeating(0L, 5L, ::checkForVoidDeathRoutine)
    }

    override fun onDeactivate() {
        Scheduler.stop(checkForDeathRoutine)
        checkForDeathRoutine = -1
        user.onDamaged -= ::handleDamaged
    }

    fun endRespawnInvulnerability() {
        if (!canTakeDamage) {
            canTakeDamage = true
        }
    }

    private fun checkForVoidDeathRoutine() {
        if (!canDieInVoid) return
        val map = GameManager.instance.activeMap
        if (map.voidHeight > player.location.y) {
            lastDamageIsVoid.set(true)
            killPlayer()
        }
    }

    private fun handleDamaged(e: EntityDamageEvent) {
        if (e is EntityDamageByEntityEvent) {
            val attacker = resolveAttacker(e)
            val attackerUser = PlayerManager.instance.get(attacker)
            if (attackerUser != null && !attackerUser.team.isGameTeam) {
                e.isCancelled = true
            }
        }

        // If THIS player is the attacker dealing damage to someone else, remove their own invulnerability!
        if (e is EntityDamageByEntityEvent) {
            val attacker = resolveAttacker(e)
            if (attacker != null && attacker != player) {
                // Get the attacker's TNTWarsPlayer and their DamageBehaviour
                val attackerUser = PlayerManager.instance.get(attacker)
                val attackerDamageBehaviour = attackerUser?.behaviourCollection?.getBehaviour(PlayerDamageBehaviour::class.java)

                // If the attacker is currently invulnerable (spawn protection active), remove it!
                if (attackerDamageBehaviour != null && !attackerDamageBehaviour.canTakeDamage) {
                    attackerDamageBehaviour.endRespawnInvulnerability()
                }
            }
        }

        if (!canTakeDamage) {
            e.isCancelled = true
            return
        }

        if (e is EntityDamageByEntityEvent) {
            val damager = e.damager
            // Let falling blocks deal damage if antiGrief is turned OFF (or if it's not a team member)
            val isFallingBlock = damager is FallingBlock
            val antiGrief = GameManager.instance.activeMap.antiGrief

            if (!isFallingBlock || antiGrief) {
                val attacker = resolveAttacker(e)
                if (attacker != null && attacker != player) {
                    val attackerTeam = resolvePlayerTeam(attacker)
                    if (attackerTeam != null && attackerTeam == user.team && attackerTeam.isGameTeam) {
                        val isExplosion =
                            e.cause == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION ||
                                e.cause == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION

                        if (!isExplosion || antiGrief) {
                            e.isCancelled = true
                            return
                        }
                    }
                }
            }
        }

        setLastDamagedPlayer(e)

        if (player.health - e.finalDamage <= 0) {
            e.isCancelled = true
            killPlayer()
            return
        }
    }

    private fun findDripstoneUnder(player: Player): Block? {
        val box = player.boundingBox
        val world = player.world

        val minX = kotlin.math.floor(box.minX).toInt()
        val maxX = kotlin.math.floor(box.maxX - 0.001).toInt()
        val minZ = kotlin.math.floor(box.minZ).toInt()
        val maxZ = kotlin.math.floor(box.maxZ - 0.001).toInt()
        val feetY = kotlin.math.floor(box.minY).toInt()

        for (y in feetY downTo feetY - 2) {
            for (x in minX..maxX) {
                for (z in minZ..maxZ) {
                    val block = world.getBlockAt(x, y, z)
                    if (block.type == Material.POINTED_DRIPSTONE) return block
                }
            }
        }
        return null
    }

    private fun setLastDamagedPlayer(event: EntityDamageEvent) {
        lastDamageIsFall.reset()
        lastDamageIsPointedDripstone.reset()
        lastDamageIsMelee.reset()
        lastDamageIsBow.reset()
        lastDamageIsTNT.reset()

        if (event is EntityDamageByEntityEvent) {
            val damager = event.damager
            val resolved = resolveAttacker(event)
            val mobArchetype = resolveBastionMobArchetype(event)
            if (mobArchetype != null) {
                lastDamagingMobArchetype.set(mobArchetype)
            }

            when {
                damager is FallingBlock && damager.blockData.material == Material.POINTED_DRIPSTONE -> {
                    lastDamageIsPointedDripstone.set(true)
                }
                damager is AbstractArrow -> {
                    lastDamageIsBow.set(true)
                }
                damager is TNTPrimed ||
                    damager is ExplosiveMinecart ||
                    event.cause == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION ||
                    event.cause == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION -> {
                    lastDamageIsTNT.set(true)
                }
                damager is Player && event.cause == EntityDamageEvent.DamageCause.ENTITY_ATTACK -> {
                    lastDamageIsMelee.set(true)
                }
            }

            if (resolved != null) {
                if (resolved == player) {
                    lastDamagedSelf.set(true)
                } else {
                    lastDamagedPlayerRecent.set(true)
                    lastDamagedPlayer.set(resolved.uniqueId.toString())
                }
            }
        } else if (event.cause == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION) {
            lastDamageIsTNT.set(true)
        }

        val damageType = event.damageSource.damageType

        if (damageType == DamageType.FALLING_STALACTITE) {
            lastDamageIsPointedDripstone.set(true)
        }

        if (damageType == DamageType.STALAGMITE) {
            lastDamageIsPointedDripstone.set(true)

            val dripstone = findDripstoneUnder(player)
            if (dripstone != null) {
                val owner = dripstone.getOwnerAsPlayer()
                if (owner != null) {
                    if (owner == player) {
                        lastDamagedSelf.set(true)
                    } else {
                        lastDamagedPlayerRecent.set(true)
                        lastDamagedPlayer.set(owner.uniqueId.toString())
                    }
                }
            }
            return
        }

        if (damageType == DamageType.FALL) {
            lastDamageIsFall.set(true)
        }
    }

    private fun resolveBastionMobArchetype(event: EntityDamageByEntityEvent): MobArchetype? {
        val bastion = Bastion.instance
        if (bastion == null || !bastion.isActive) return null

        val activeMobs = bastion.mobHandler?.activeMobs ?: return null
        val damager = event.damager
        activeMobs[damager.uniqueId]?.let { return it.archetype }

        if (damager is Projectile) {
            val shooterUuid = (damager.shooter as? LivingEntity)?.uniqueId
            if (shooterUuid != null) {
                activeMobs[shooterUuid]?.let { return it.archetype }
            }
        }

        return null
    }

    private fun resolveAttacker(event: EntityDamageByEntityEvent): Player? {
        return when (val damager = event.damager) {
            is Player -> damager
            is Projectile -> damager.shooter as? Player
            is TNTPrimed -> (damager.source as? Player) ?: damager.getOwnerAsPlayer()
            is ExplosiveMinecart -> damager.getOwnerAsPlayer()
            else -> damager.getOwnerAsPlayer()
        }
    }

    private fun resolvePlayerTeam(p: Player): Team? {
        return PlayerManager.instance.get(p)?.team ?: p.getTeam()
    }

    private fun killPlayer() {
        user.heal()
        user.onPlayerDeath.invoke(PlayerDeathHelper.instance.getDeathContext(this))
    }

    class DamageValue<T>(timeoutTicks: Int) {
        var created = 0
            private set
        var value: T? = null
            get() {
                if (!isValid()) field = null
                return field
            }
            private set

        private var timeout = timeoutTicks

        fun reset() {
            created = 0
            value = null
        }

        fun set(value: T) {
            this.value = value
            this.created = Bukkit.getCurrentTick()
        }

        fun isValid() = (created + timeout) > Bukkit.getCurrentTick()
    }
}