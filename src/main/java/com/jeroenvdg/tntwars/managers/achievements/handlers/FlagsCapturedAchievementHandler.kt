package com.jeroenvdg.tntwars.managers.achievements.handlers

import com.jeroenvdg.tntwars.EventBus
import com.jeroenvdg.tntwars.managers.achievements.AchievementHandler
import com.jeroenvdg.tntwars.managers.achievements.AchievementsManager
import com.jeroenvdg.tntwars.player.gameContexts.FlagCapturedContext
import com.jeroenvdg.tntwars.services.achievements.TNTWarsAchievementType

class FlagsCapturedAchievementHandler(achievementsManager: AchievementsManager) : AchievementHandler(TNTWarsAchievementType.FLAGS_CAPTURED, achievementsManager) {

    init {
        EventBus.onPlayerCaptureFlag += ::handlePlayerCapturedFlag
    }

    override fun dispose() {
        EventBus.onPlayerCaptureFlag -= ::handlePlayerCapturedFlag
    }

    private fun handlePlayerCapturedFlag(flagCapturedContext: FlagCapturedContext) {
        val damage = flagCapturedContext.capturer.stats.flagsCaptured

        for (achievement in achievements) {
            if (damage < achievement.requiredValue) continue
            if (flagCapturedContext.capturer.achievements[achievement.index] != null) continue
            achievementsManager.achievementCompleted(flagCapturedContext.capturer, achievement)
        }
    }
}