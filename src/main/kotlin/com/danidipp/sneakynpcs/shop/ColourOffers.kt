package com.danidipp.sneakynpcs.shop

import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.lang.reflect.Method

/**
 * Colourable items get SneakyColours' colour picker right after they're bought (Rob, 2026-12-21): the stack about to be
 * handed over is passed to `SneakyColoursAPI.offerAfterPurchase`, which marks it if its plugin registered it as
 * colourable and opens the picker once it's in the inventory (nothing if the sale falls through). SneakyColours is
 * optional and reached by reflection, like the Dragon Coin items.
 */
object ColourOffers {
    private var method: Method? = null
    private var loader: ClassLoader? = null

    fun offer(player: Player, stack: ItemStack) {
        val plugin = Bukkit.getPluginManager().getPlugin("SneakyColours")?.takeIf { it.isEnabled } ?: return
        try {
            val cl = plugin.javaClass.classLoader
            if (method == null || loader !== cl) {
                method = Class.forName("com.sneakycolours.api.SneakyColoursAPI", true, cl)
                    .getMethod("offerAfterPurchase", Player::class.java, ItemStack::class.java)
                loader = cl
            }
            method!!.invoke(null, player, stack)
        } catch (e: Exception) {
            Bukkit.getLogger().warning("[SneakyNPCs] SneakyColours' picker couldn't be offered ($e)")
        }
    }
}
