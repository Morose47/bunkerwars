package com.jeroenvdg.tntwars.managers.achievements.handlers

import com.jeroenvdg.tntwars.EventBus
import com.jeroenvdg.tntwars.managers.achievements.AchievementHandler
import com.jeroenvdg.tntwars.managers.achievements.AchievementsManager
import com.jeroenvdg.tntwars.player.gameContexts.CoreDamageContext
import com.jeroenvdg.tntwars.services.achievements.TNTWarsAchievementType

class CoreDamageAchievementHandler(achievementsManager: AchievementsManager) : AchievementHandler(TNTWarsAchievementType.CORE_DAMAGE, achievementsManager) {

    init {
        EventBus.onPlayerDamageCore += ::handlePlayerDamageCore
    }

    override fun dispose() {
        EventBus.onPlayerDamageCore -= ::handlePlayerDamageCore
    }

    private fun handlePlayerDamageCore(coreDamageContext: CoreDamageContext) {
        val damage = coreDamageContext.attacker.stats.coreDamage

        for (achievement in achievements) {
            if (damage < achievement.requiredValue) continue
            if (coreDamageContext.attacker.achievements[achievement.index] != null) continue
            achievementsManager.achievementCompleted(coreDamageContext.attacker, achievement)
        }
    }
}