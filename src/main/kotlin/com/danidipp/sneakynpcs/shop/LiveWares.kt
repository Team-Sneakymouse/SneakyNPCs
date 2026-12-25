package com.danidipp.sneakynpcs.shop

import org.bukkit.inventory.ItemStack

/**
 * Wares no NPC document can name, because what there is changes by itself: Gossip Girl's past issues ([BackIssues]) and
 * the seeds of the day ([DailySeeds]). They have a shop page of their own, are bought one at a time, and are asked for
 * again at the click. Main thread only.
 */
interface LiveWares {
    /** How many there are now. */
    fun count(): Int

    /** [count] of them from [from] on. */
    fun page(from: Int, count: Int): List<LiveWare>

    /** One as it is this moment, or null when it isn't sold (any more). */
    fun find(id: String): LiveWare?

    /** What [ware] is called in a ShopPurchaseEvent. */
    fun itemId(ware: LiveWare): String

    /** What a player reads on one that is sold out, and when they click it. */
    val soldOutText: String get() = "Sold out today."

    /** [ware] was paid and handed over. */
    fun sold(ware: LiveWare) = Unit
}

/** One of them, with the [item] as it is sold. [soldOut]: shown, but not sold again today. */
class LiveWare(val id: String, val item: ItemStack, val price: ShopPrice, val soldOut: Boolean)
