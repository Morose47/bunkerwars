package com.jeroenvdg.tntwars.game

import com.jeroenvdg.tntwars.player.TNTWarsPlayer

import org.bukkit.entity.Player
import org.bukkit.event.Listener

interface MapMechanic : Listener {
    val mapName: String

    fun onMatchStart() {}
    fun onMatchEnd() {}

    fun onPlayerTick(player: Player, user: TNTWarsPlayer) {}
}