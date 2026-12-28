package com.danidipp.sneakynpcs.shop

import com.sneakygossipgirl.api.GossipBackIssues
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

/** SneakyGossipGirl's [GossipBackIssues]; the plugin is optional: no issues without it. */
class SneakyGossipGirlBackIssues : BackIssues {
    private val api = OptionalApi("SneakyGossipGirl")

    override fun count() = api.call("count") { GossipBackIssues.count() } ?: 0
    override fun page(from: Int, count: Int) = api.call("offers") { GossipBackIssues.offers(from, count) }?.mapNotNull(::read).orEmpty()
    override fun find(id: String) = read(api.call("offer") { GossipBackIssues.offer(id) })

    companion object {
        /** Null for anything that isn't an issue with a price: nothing is ever sold for less than was meant. */
        internal fun read(offer: Map<String, Any>?): LiveWare? {
            val o = offer ?: return null
            val amount = (o["amount"] as? Int)?.takeIf { it > 0 } ?: return null
            return LiveWare(o["id"] as? String ?: return null, o["item"] as? ItemStack ?: return null, ShopPrice(o["unit"] as? String ?: return null, amount), o["soldOut"] != false)
        }
    }
}
