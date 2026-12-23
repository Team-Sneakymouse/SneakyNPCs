package com.danidipp.sneakynpcs.shop

import org.bukkit.Bukkit
import org.bukkit.entity.Player
import java.lang.reflect.Method

/**
 * Tells SneakyMobile's The Books (the city's income, reported once an hour) whose shop a player is about to pay or sell
 * to, so its report has a line per NPC. Only the name: the money is counted from the economy's journal either way.
 * By reflection, as it is newer than the SneakyMobile this compiles against: without it nothing is said.
 */
object SaleNames {
    private var loader: ClassLoader? = null
    private var method: Method? = null

    fun say(player: Player, npcName: String) {
        val phone = Bukkit.getPluginManager().getPlugin("SneakyMobile")?.takeIf { it.isEnabled } ?: return
        val from = phone.javaClass.classLoader
        if (from !== loader) {
            loader = from
            method = try {
                Class.forName("com.sneakymouse.sneakymobile.api.SneakyMobileApi", true, from)
                    .getMethod("nameMoney", java.util.UUID::class.java, String::class.java, String::class.java)
            } catch (_: ReflectiveOperationException) {
                null
            } catch (_: LinkageError) {
                null
            }
        }
        val m = method ?: return
        try {
            for (accounts in ACCOUNTS) m.invoke(null, player.uniqueId, accounts, npcName)
        } catch (_: ReflectiveOperationException) {
            // the sale goes on without its name
        }
    }

    /** The shops' own world accounts, and the one a credit card's sales come from. */
    private val ACCOUNTS = listOf("sneakynpcs:", "sneakymobile:card")
}
