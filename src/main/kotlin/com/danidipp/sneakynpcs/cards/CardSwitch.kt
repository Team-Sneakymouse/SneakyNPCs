package com.danidipp.sneakynpcs.cards

import com.sneakycardgames.api.CardComboSwitchEvent
import org.bukkit.Bukkit
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.plugin.Plugin

/** Hears when staff switch combos off for the whole server. The only class that names SneakyCardGames' event. */
internal class CardSwitch private constructor(private val ended: () -> Unit) : Listener {

    @EventHandler
    fun onSwitch(e: CardComboSwitchEvent) {
        if (!e.on()) ended()
    }

    companion object {
        /** A tick later, when SneakyCardGames is on as well. */
        fun listen(plugin: Plugin, ended: () -> Unit) {
            Bukkit.getScheduler().runTask(plugin, Runnable {
                if (Bukkit.getPluginManager().isPluginEnabled("SneakyCardGames")) try {
                    Bukkit.getPluginManager().registerEvents(CardSwitch(ended), plugin)
                } catch (_: LinkageError) {
                    // an older one without the switch
                }
            })
        }
    }
}
