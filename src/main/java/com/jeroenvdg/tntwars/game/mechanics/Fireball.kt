package com.jeroenvdg.tntwars.game.mechanics

import com.jeroenvdg.tntwars.player.TNTWarsPlayer
import com.jeroenvdg.tntwars.player.PlayerManager
import com.jeroenvdg.tntwars.game.MapMechanic
import com.jeroenvdg.tntwars.game.Team
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.setOwner
import com.jeroenvdg.tntwars.listeners.BlockOwnershipManager.Companion.setTeam

import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.entity.Fireball
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.block.Action
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.util.Vector
import java.util.UUID

class Fireball : MapMechanic {
    override val mapName: String = "Sacred Tree"

    private val chargeTimers = HashMap<UUID, Int>()
    private val loadedFireballs = HashMap<UUID, Fireball>()

    override fun onMatchEnd() {
        chargeTimers.clear()
        loadedFireballs.values.forEach { if (it.isValid) it.remove() }
        loadedFireballs.clear()
    }

    override fun onPlayerTick(player: Player, user: TNTWarsPlayer) {
        val isAttacker = user.team == Team.Red
        if (user.team.isSpectatorTeam || !isAttacker) {
            cleanupPlayerState(player.uniqueId)
            return
        }

        val uuid = player.uniqueId

        // 1. If they already have a fireball floating out in the world, 
        // stop charging logic so they can't spam pile them up.
        if (loadedFireballs.containsKey(uuid)) return

        // STATE B: CHARGING MODE
        val blockBelow = player.location.clone().subtract(0.0, 0.5, 0.0).block
        if (blockBelow.type != Material.BEDROCK || !player.isSneaking) {
            chargeTimers.remove(uuid)
            return
        }

        val currentTicks = (chargeTimers[uuid] ?: 0) + 1
        chargeTimers[uuid] = currentTicks

        if (currentTicks < 60) {
            player.world.spawnParticle(Particle.FLAME, player.location.add(0.0, 1.0, 0.0), 2, 0.3, 0.2, 0.3, 0.02, null, true)
            if (currentTicks % 10 == 0) {
                player.playSound(player.location, Sound.BLOCK_FIRE_AMBIENT, 0.5f, currentTicks / 40f)
            }
        } else {
            chargeTimers.remove(uuid)

            // 2. Bulletproof Horizontal Vector: Uses player's horizontal rotation (Yaw) 
            // This guarantees it never collapses into a zero-vector when looking straight up/down.
            val yawRad = Math.toRadians(-player.location.yaw.toDouble())
            val horizontalDirection = Vector(Math.sin(yawRad), 0.0, Math.cos(yawRad))

            // Calculate the static point exactly 2 blocks out from their chest
            val spawnLocation = player.location.clone()
                .add(horizontalDirection.multiply(2.0))
                .add(0.0, 1.2, 0.0)

            // 3. Spawn and lock physics to 0 so it floats perfectly still where it was generated
            val fireball = player.world.spawn(spawnLocation, Fireball::class.java) { fb ->
                fb.shooter = player
                fb.yield = 5.0f
                fb.direction = Vector(0.0, 0.0, 0.0)
                fb.velocity = Vector(0.0, 0.0, 0.0)
            }

            fireball.setTeam(Team.Red)
            fireball.setOwner(player)

            loadedFireballs[uuid] = fireball
            player.playSound(player.location, Sound.ITEM_FIRECHARGE_USE, 1.0f, 0.8f)
        }
    }

    // Trigger launch when swinging arm into open space
    @EventHandler
    fun onManualShoot(event: PlayerInteractEvent) {
        if (event.action != Action.LEFT_CLICK_AIR && event.action != Action.LEFT_CLICK_BLOCK) return
        launchHeldFireball(event.player)
    }

    // Handles ALL physical interactions / impacts with Fireballs
    @EventHandler
    fun onFireballPunch(event: EntityDamageByEntityEvent) {
        val player = event.damager as? Player ?: return
        val fireball = event.entity as? Fireball ?: return
        val uuid = player.uniqueId

        // 1. Check if the player is hitting their OWN held fireball -> Launch it
        if (loadedFireballs[uuid] == fireball) {
            event.isCancelled = true
            launchHeldFireball(player)
            return
        }

        // 2. Check if the fireball is currently being held by an entirely DIFFERENT player -> Protect it
        if (loadedFireballs.values.contains(fireball)) {
            event.isCancelled = true
            return
        }

        // 3. MID-AIR DEFLECTION LFG: The fireball is flying free -> Redirect it!
        val lookDirection = player.eyeLocation.direction.normalize()
        
        // Overwrite acceleration and physics values instantly to stop the bounce back bug
        fireball.direction = lookDirection
        fireball.velocity = lookDirection.multiply(1.5) 
        fireball.shooter = player // Hand over ownership for tracking data and kills

        val tntWarsPlayer = PlayerManager.instance.get(player) ?: return
        val tntWarsTeam = tntWarsPlayer.team
        fireball.setTeam(tntWarsTeam)
        fireball.setOwner(player)

        // Visual and audio confirmation of a successful parry
        player.world.spawnParticle(Particle.EXPLOSION, fireball.location, 3, 0.1, 0.1, 0.1, 0.1)
        player.world.playSound(fireball.location, Sound.BLOCK_ANVIL_PLACE, 0.4f, 1.7f)
    }

    private fun launchHeldFireball(player: Player) {
        val uuid = player.uniqueId
        val fireball = loadedFireballs.remove(uuid) ?: return
        
        if (!fireball.isValid) return

        val lookDirection = player.eyeLocation.direction.normalize()
        fireball.direction = lookDirection
        fireball.velocity = lookDirection.multiply(1.5)

        player.world.playSound(player.location, Sound.ENTITY_GHAST_SHOOT, 1.0f, 1.0f)
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) = cleanupPlayerState(event.player.uniqueId)

    @EventHandler
    fun onDeath(event: PlayerDeathEvent) = cleanupPlayerState(event.entity.uniqueId)

    private fun cleanupPlayerState(uuid: UUID) {
        chargeTimers.remove(uuid)
        val fb = loadedFireballs.remove(uuid)
        if (fb != null && fb.isValid) {
            fb.remove()
        }
    }
}