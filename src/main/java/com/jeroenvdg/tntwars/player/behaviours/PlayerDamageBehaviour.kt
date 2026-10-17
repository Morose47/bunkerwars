package com.jeroenvdg.tntwars.player.behaviours

import com.jeroenvdg.minigame_utilities.Scheduler
import com.jeroenvdg.tntwars.game.GameManager
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getOwnerAsPlayer
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.getTeam
import com.jeroenvdg.tntwars.misc.PlayerDeathHelper
import com.jeroenvdg.tntwars.player.PlayerBehaviour
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import org.bukkit.Bukkit
import org.bukkit.damage.DamageType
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
    val lastDamagedPlayer = DamageValue<String>(30 * 20)
    val lastDamagedPlayerRecent = DamageValue<Boolean>(5 * 20)
    val lastDamagedSelf = DamageValue<Boolean>(5 * 20)
    var checkForDeathRoutine: Int = -1

    init {
        setToDefaults()
    }

    fun setToDefaults() {
        canTakeDamage = false
        canDieInVoid = true
        lastDamageIsFall.reset()
        lastDamageIsVoid.reset()
        lastDamagedPlayer.reset()
        lastDamagedPlayerRecent.reset()
        lastDamagedSelf.reset()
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

    private fun checkForVoidDeathRoutine() {
        if (!canDieInVoid) return
        val map = GameManager.instance.activeMap
        if (map.voidHeight > player.location.y) {
            lastDamageIsVoid.set(true)
            killPlayer()
        }
    }

    private fun handleDamaged(e: EntityDamageEvent) {
        if (!canTakeDamage) {
            e.isCancelled = true
            return
        }

        // Friendly fire protection across direct hits, projectiles, and TNT
        if (e is EntityDamageByEntityEvent) {
            val attacker = resolveAttacker(e)
            if (attacker != null && attacker != player) {
                val attackerTeam = resolvePlayerTeam(attacker)
                if (attackerTeam != null && attackerTeam == user.team && attackerTeam.isGameTeam) {
                    val antiGrief = GameManager.instance.activeMap.antiGrief
                    val isExplosion =
                            e.cause == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION ||
                                    e.cause == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION

                    // Block melee and projectile attacks regardless of antiGrief.
                    // Block TNT damage only when antiGrief is ON.
                    if (!isExplosion || antiGrief) {
                        e.isCancelled = true
                        return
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

    private fun setLastDamagedPlayer(event: EntityDamageEvent) {
        lastDamageIsFall.reset()
        if (event is EntityDamageByEntityEvent) {
            val attacker = resolveAttacker(event)
            val team = attacker?.let { resolvePlayerTeam(it) } ?: event.damager.getTeam()

            if (attacker != null) {
                if (attacker == player) {
                    lastDamagedSelf.set(true)
                } else if (team != user.team) {
                    lastDamagedPlayerRecent.set(true)
                    lastDamagedPlayer.set(attacker.uniqueId.toString())
                }
            }
        }
        if (event.damageSource.damageType == DamageType.FALL) {
            lastDamageIsFall.set(true)
        }
    }

    /**
     * Resolves the actual Player responsible for the damage across direct melee hits, ranged
     * projectiles, TNT/explosives, and block ownership.
     */
    private fun resolveAttacker(event: EntityDamageByEntityEvent): Player? {
        return when (val damager = event.damager) {
            is Player -> damager
            is Projectile -> damager.shooter as? Player
            is TNTPrimed -> (damager.source as? Player) ?: damager.getOwnerAsPlayer()
            is ExplosiveMinecart -> damager.getOwnerAsPlayer()
            else -> damager.getOwnerAsPlayer()
        }
    }

    /**
     * Helper to resolve a Player's custom Team enum from PlayerManager or block/entity metadata.
     */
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
