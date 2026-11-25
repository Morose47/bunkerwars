package com.jeroenvdg.tntwars.services

import com.jeroenvdg.tntwars.TNTWars
import com.jeroenvdg.tntwars.services.discord.DiscordBridge
import com.jeroenvdg.tntwars.services.discord.IDiscordBridge
import com.jeroenvdg.tntwars.services.achievements.HikariPersistentAchievementService
import com.jeroenvdg.tntwars.services.achievements.IAchievementsService
import com.jeroenvdg.tntwars.services.achievements.SimpleAchievementService
import com.jeroenvdg.tntwars.services.boosterService.HikariBoosterService
import com.jeroenvdg.tntwars.services.boosterService.IBoosterService
import com.jeroenvdg.tntwars.services.boosterService.SimpleBoosterService
import com.jeroenvdg.tntwars.services.playerSettings.HikariPersistentSettingsService
import com.jeroenvdg.tntwars.services.playerSettings.IPlayerSettingsService
import com.jeroenvdg.tntwars.services.playerSettings.SimplePlayerSettingsService
import com.jeroenvdg.tntwars.services.playerStats.HikariPersistentPlayerStatsService
import com.jeroenvdg.tntwars.services.playerStats.IPlayerStatsService
import com.jeroenvdg.tntwars.services.playerStats.SimpleStatsService
import com.jeroenvdg.tntwars.services.userIdentifier.IUserIdentifierService
import com.jeroenvdg.tntwars.services.userIdentifier.SimpleIdService
import com.jeroenvdg.tntwars.services.vanishService.IPlayerVanishService
import com.jeroenvdg.tntwars.services.vanishService.SimplePlayerVanishService
import com.jeroenvdg.minigame_utilities.Debug
import com.jeroenvdg.tntwars.services.webhookService.DiscordWebhookService
import com.jeroenvdg.tntwars.services.webhookService.IWebhookService
import com.zaxxer.hikari.HikariDataSource
import java.io.File


class ServiceManager {

    private val services = HashMap<Class<*>, IService>()
    private val plugin = TNTWars.instance

    fun initServices() {

        setService(SimpleIdService(), IUserIdentifierService::class.java)
        setService(SimplePlayerVanishService(), IPlayerVanishService::class.java)
        setService(DiscordWebhookService(), IWebhookService::class.java)
        setService(DiscordBridge(), IDiscordBridge::class.java)

        if (plugin.config.mySQLConfig.enabled) {
            val databaseFile = File(plugin.dataFolder, "database.db")
            if (!databaseFile.exists()) {
                databaseFile.createNewFile()
                if (!databaseFile.exists()) throw Exception("File '${databaseFile.absolutePath}' could not be created")
            }

            val hikari = HikariDataSource()
            // 1. Tell Hikari to use the SQLite driver and point it to your file
            hikari.driverClassName = "org.sqlite.JDBC"
            hikari.jdbcUrl = "jdbc:sqlite:${databaseFile.absolutePath}"

            // 2. CRITICAL FOR SQLITE: Limit the pool size to 1
            // SQLite only allows one write transaction at a time.
            // A larger pool will cause frequent "database is locked" (SQLITE_BUSY) exceptions.
            hikari.maximumPoolSize = 1
            hikari.minimumIdle = 1
            hikari.poolName = "TNTWars"

            // Optional performance optimizations for SQLite file processing
            hikari.addDataSourceProperty("journal_mode", "WAL") // Write-Ahead Logging for better concurrency
            hikari.addDataSourceProperty("synchronous", "NORMAL")

            hikari.connectionTimeout = 2000
            hikari.leakDetectionThreshold = 4000

            // Assign your existing persistent services using the new SQLite data source
            setService(HikariPersistentSettingsService(hikari), IPlayerSettingsService::class.java)
            setService(HikariPersistentPlayerStatsService(hikari), IPlayerStatsService::class.java)
            setService(HikariPersistentAchievementService(hikari, plugin.config.serverId), IAchievementsService::class.java)
            setService(HikariBoosterService(hikari, "tntwars"), IBoosterService::class.java)
        } else {
            setService(SimplePlayerSettingsService(), IPlayerSettingsService::class.java)
            setService(SimpleStatsService(), IPlayerStatsService::class.java)
            setService(SimpleAchievementService(), IAchievementsService::class.java)
            setService(SimpleBoosterService(), IBoosterService::class.java)
        }
    }

    fun <T : IService> hasService(serviceType: Class<T>): Boolean {
        return services.containsKey(serviceType)
    }

    fun <T : IService> setService(service: T, serviceType: Class<T>) {
        if (services.containsKey(serviceType)) {
            Debug.warn("Overriding service ${serviceType.name}")
            disposeService(serviceType)
        }
        service.init()
        services[serviceType] = service
    }

    fun <T : IService> getService(serviceType: Class<T>) : T {
        val service = services[serviceType] ?: throw Exception("Could not find service ${serviceType.name}")
        return service as T
    }

    fun <T> getServiceOptional(serviceType: Class<T>): T? {
        val service = services[serviceType]
        return service as T?
    }

    fun dispose() {
        for (key in services.keys.toList()) {
            disposeService(key)
        }
    }

    private fun disposeService(serviceType: Class<*>) {
        val service = services[serviceType] ?: return
        service.dispose()
    }
}