package com.jeroenvdg.tntwars.game.gamemodes.Bastion

import com.jeroenvdg.minigame_utilities.Textial
import com.jeroenvdg.tntwars.TNTWars
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.World
import org.bukkit.attribute.Attribute
import org.bukkit.entity.EntityType
import org.bukkit.entity.IronGolem
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerInteractEntityEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import org.bukkit.util.Vector

class GolemDefenderController(
    private val worldProvider: () -> World?,
    private val maxEntityHealth: Double,
    private val targetRadiusSq: Double,
    private val anchorLeashSq: Double = 6.5 * 6.5
) : Listener {
    private val batches = ConcurrentHashMap<UUID, Int>()
    private val anchors = ConcurrentHashMap<UUID, Location>()

    fun register() {
        Bukkit.getPluginManager().registerEvents(this, TNTWars.instance)
    }

    fun unregister() {
        HandlerList.unregisterAll(this)
    }

    fun isDefender(id: UUID): Boolean = batches.containsKey(id)

    fun remove(id: UUID) {
        batches.remove(id)
        anchors.remove(id)
    }

    fun clearAll() {
        batches.keys.forEach { id -> Bukkit.getEntity(id)?.takeIf { it.isValid }?.remove() }
        batches.clear()
        anchors.clear()
    }

    fun hasActiveBatch(batch: Int): Boolean {
        if (batch <= 0) return false
        pruneDead()
        return batches.any { (id, b) ->
            b == batch && Bukkit.getEntity(id)?.let { it.isValid && !it.isDead } == true
        }
    }

    fun spawnBatchAtPlayers(players: List<Player>, batch: Int): Int {
        val world = worldProvider() ?: return 0
        val clampedBatch = batch.coerceAtLeast(1)
        val hp = UpgradePrices.ironGolemHealth(clampedBatch).coerceAtMost(maxEntityHealth)
        val dmg = UpgradePrices.ironGolemDamage(clampedBatch)

        var spawned = 0
        for (player in players) {
            if (!player.isOnline || player.isDead || player.world != world) continue
            if (player.gameMode == GameMode.SPECTATOR || player.gameMode == GameMode.CREATIVE) continue

            val loc = player.location.clone().apply { y += 0.1 }
            val golem = world.spawnEntity(loc, EntityType.IRON_GOLEM) as? IronGolem ?: continue
            golem.isCustomNameVisible = true
            golem.removeWhenFarAway = false
            golem.isPersistent = true
            golem.isPlayerCreated = true

            golem.getAttribute(Attribute.MAX_HEALTH)?.let { attr ->
                attr.baseValue = hp
                golem.health = hp.coerceAtMost(attr.value)
            } ?: run { golem.health = hp.coerceAtMost(maxEntityHealth) }

            golem.getAttribute(Attribute.ATTACK_DAMAGE)?.baseValue = dmg

            batches[golem.uniqueId] = clampedBatch
            anchors[golem.uniqueId] = loc.clone()
            updateNameplate(golem)
            spawned++
        }
        return spawned
    }

    fun findNearestInRange(loc: Location, maxDistSq: Double): IronGolem? =
        batches.keys
            .mapNotNull { Bukkit.getEntity(it) as? IronGolem }
            .filter { it.isValid && !it.isDead && it.world == loc.world }
            .minByOrNull { it.location.distanceSquared(loc) }
            ?.takeIf { it.location.distanceSquared(loc) <= maxDistSq }

    fun tick(activeMobIds: Set<UUID>) {
        val world = worldProvider() ?: return
        pruneDead()

        for (golem in world.getEntitiesByClass(IronGolem::class.java)) {
            if (!golem.isValid || golem.isDead || !isDefender(golem.uniqueId)) continue

            updateNameplate(golem)

            val anchor = anchors[golem.uniqueId]
            if (anchor != null && golem.location.distanceSquared(anchor) > anchorLeashSq) {
                golem.target = null
                val horiz = anchor.toVector().subtract(golem.location.toVector()).setY(0.0)
                if (horiz.lengthSquared() > 1e-4) {
                    golem.velocity = horiz.normalize()
                        .multiply(0.28)
                        .setY(golem.velocity.y.coerceAtMost(0.0))
                }
                continue
            }

            val current = golem.target as? LivingEntity
            val valid = current != null &&
                current.isValid &&
                !current.isDead &&
                activeMobIds.contains(current.uniqueId) &&
                current.location.distanceSquared(golem.location) <= targetRadiusSq
            if (!valid && golem.target != null) {
                golem.target = null
            }
        }
    }

    fun updateNameplate(golem: IronGolem, overrideHp: Double? = null) {
        if (!golem.isValid || golem.isDead) return
        val batch = batches[golem.uniqueId] ?: 1
        val maxHp = (golem.getAttribute(Attribute.MAX_HEALTH)?.value ?: maxEntityHealth)
            .coerceAtLeast(1.0)
        val hp = (overrideHp ?: golem.health).coerceIn(0.0, maxHp)
        val hpColor = when {
            hp / maxHp > 0.5 -> "&a"
            hp / maxHp > 0.25 -> "&e"
            else -> "&c"
        }

        golem.customName(
            Textial.msg.format(
                "&b&lBastion Golem &7(Batch $batch) &7[$hpColor${ceil(hp).toInt()}&7/&f${ceil(maxHp).toInt()}&c❤&7]"
            )
        )
        golem.isCustomNameVisible = true
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onPlayerFeedGolem(event: PlayerInteractEntityEvent) {
        if (event.hand != EquipmentSlot.HAND) return
        val golem = event.rightClicked as? IronGolem ?: return
        if (!isDefender(golem.uniqueId) || !golem.isValid || golem.isDead) return

        val player = event.player
        val item = player.inventory.itemInMainHand
        val isGoldenApple = item.type == Material.GOLDEN_APPLE
        val isEnchantedApple = item.type == Material.ENCHANTED_GOLDEN_APPLE
        if (!isGoldenApple && !isEnchantedApple) return

        val maxHp = (golem.getAttribute(Attribute.MAX_HEALTH)?.value ?: maxEntityHealth)
            .coerceAtLeast(1.0)
        if (golem.health >= maxHp - 0.01) {
            event.isCancelled = true
            player.sendMessage(Textial.msg.parse("&aThis Bastion Golem is already at full health!"))
            return
        }

        event.isCancelled = true
        val healAmount = if (isEnchantedApple) {
            (maxHp * 0.60).coerceAtLeast(40.0)
        } else {
            (maxHp * 0.25).coerceAtLeast(20.0)
        }
        val newHp = (golem.health + healAmount).coerceAtMost(maxHp)
        golem.health = newHp

        if (isEnchantedApple) {
            golem.addPotionEffect(PotionEffect(PotionEffectType.REGENERATION, 200, 2, false, true, true))
            golem.addPotionEffect(PotionEffect(PotionEffectType.ABSORPTION, 400, 1, false, true, true))
        } else {
            golem.addPotionEffect(PotionEffect(PotionEffectType.REGENERATION, 100, 1, false, true, true))
        }

        if (player.gameMode != GameMode.CREATIVE) {
            item.amount = (item.amount - 1).coerceAtLeast(0)
        }

        val loc = golem.location.clone().add(0.0, 1.5, 0.0)
        loc.world?.spawnParticle(Particle.HEART, loc, 10, 0.6, 0.6, 0.6, 0.05)
        loc.world?.playSound(loc, Sound.ENTITY_IRON_GOLEM_REPAIR, 1.0f, 1.2f)
        updateNameplate(golem, newHp)
    }

    fun absorbExplosion(golem: IronGolem) {
        golem.velocity = Vector(0.0, golem.velocity.y.coerceAtMost(0.0), 0.0)
    }

    private fun pruneDead() {
        val iter = batches.entries.iterator()
        while (iter.hasNext()) {
            val (id, _) = iter.next()
            val ent = Bukkit.getEntity(id)
            if (ent == null || !ent.isValid || ent.isDead) {
                iter.remove()
                anchors.remove(id)
            }
        }
    }
}