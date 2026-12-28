package com.danidipp.sneakynpcs.shop

import com.sneakymouse.sneakymobile.api.SneakyMobileApi
import org.bukkit.Bukkit
import org.bukkit.entity.Player

/**
 * Tells SneakyMobile's The Books (the city's income, reported once an hour) whose shop a player is about to pay or sell
 * to, so its report has a line per NPC. Only the name: the money is counted from the economy's journal either way.
 * Without SneakyMobile, or with one that can't, nothing is said.
 */
object SaleNames {
    fun say(player: Player, npcName: String) {
        if (!Bukkit.getPluginManager().isPluginEnabled("SneakyMobile")) return
        // when it fails, the sale goes on without its name
        try {
            for (accounts in ACCOUNTS) SneakyMobileApi.nameMoney(player.uniqueId, accounts, npcName)
        } catch (_: LinkageError) {
        } catch (_: RuntimeException) {
        }
    }

    /** The shops' own world accounts, and the one a credit card's sales come from. */
    private val ACCOUNTS = listOf("sneakynpcs:", "sneakymobile:card")
}
