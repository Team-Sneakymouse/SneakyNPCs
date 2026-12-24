package com.danidipp.sneakynpcs.shop

import org.bukkit.inventory.ItemStack

/**
 * The past issues of the Gossip Girl newspaper, which Cindilyn Lotus sells (Rob, 2026-12-24). SneakyGossipGirl owns them:
 * what there is, what each costs (more with every new issue) and which are sold out for the day. They are no Shop Offers:
 * no document could name them, since players publish new ones all the time.
 */
interface BackIssues : LiveWares {
    override fun itemId(ware: LiveWare) = ITEM_ID

    companion object {
        /** The SneakyItems id of every copy. */
        const val ITEM_ID = "item-gossipgirl-paper"
    }
}

/** SneakyGossipGirl's `GossipBackIssues`, by reflection, so the plugin stays optional. */
class ReflectiveBackIssues : BackIssues {
    private val api = OptionalApi("SneakyGossipGirl", "com.sneakygossipgirl.api.GossipBackIssues")

    override fun count() = api.call("count") as? Int ?: 0
    override fun page(from: Int, count: Int) = (api.call("offers", listOf(INT, INT), from, count) as? List<*>)?.mapNotNull(::read).orEmpty()
    override fun find(id: String) = read(api.call("offer", listOf(String::class.java), id))

    companion object {
        private val INT = Int::class.javaPrimitiveType!!

        /** Null for anything that isn't an issue with a price: nothing is ever sold for less than was meant. */
        internal fun read(offer: Any?): LiveWare? {
            val o = offer as? Map<*, *> ?: return null
            val amount = (o["amount"] as? Int)?.takeIf { it > 0 } ?: return null
            return LiveWare(o["id"] as? String ?: return null, o["item"] as? ItemStack ?: return null, ShopPrice(o["unit"] as? String ?: return null, amount), o["soldOut"] != false)
        }
    }
}
