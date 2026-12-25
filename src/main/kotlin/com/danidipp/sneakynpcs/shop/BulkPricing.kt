package com.danidipp.sneakynpcs.shop

import com.danidipp.sneakynpcs.menus.ShopMenuItem
import org.bukkit.entity.Player

/**
 * The Building perk Bulk Pricing (Rob, 2026-12-24): each of its ranks takes 1% off District Blocks. Those are the
 * `item-block-` items in a district's shop, which is one that sells that single district's deed next to them. A shop with
 * the deeds of several districts sells general blocks (beds, banners, redstone). A block added to a district's shop is
 * one by itself.
 */
object BulkPricing {
    private const val BLOCKS = "item-block-"
    private const val DEEDS = "item-deed-"
    /** The smallest unit of coin, and how many of it the others are: a percent of 2 Silver is less than 1 Silver. */
    private const val PENNY = "penny"
    private val PENNIES = mapOf("gold" to 2500L, "silver" to 50L, PENNY to 1L)

    /** The items of a [shop] that are District Blocks, from everything it sells, also what this player can't see. */
    fun districtBlocks(shop: Collection<ShopMenuItem>): Set<String> {
        val items = shop.mapTo(HashSet()) { it.itemId }
        return if (items.count { it.startsWith(DEEDS) } != 1) emptySet() else items.filterTo(HashSet()) { it.startsWith(BLOCKS) }
    }

    /** The [offers] of a [shop] at the prices of a player with this [rank], which is only asked for when it has District Blocks. */
    fun apply(offers: List<ShopMenuItem>, shop: Collection<ShopMenuItem>, rank: () -> Int): List<ShopMenuItem> {
        val blocks = districtBlocks(shop)
        if (offers.none { it.itemId in blocks }) return offers
        val percent = rank().coerceIn(0, 100)
        if (percent == 0) return offers
        return offers.map { offer ->
            val (price, regular) = if (offer.itemId in blocks) reduced(offer.price, offer.regularPrice, percent) else return@map offer
            offer.copy(price = price, regularPrice = regular)
        }
    }

    /**
     * What [price] comes to with [percent] off it, and the full price to show struck through: [regular], when the shop has
     * a discount of its own. Both in pennies when it's coin, so that they compare. Unchanged when nothing comes off.
     */
    internal fun reduced(price: ShopPrice, regular: ShopPrice?, percent: Int): Pair<ShopPrice, ShopPrice?> {
        val full = regular ?: price
        val before = inPennies(price)
        val shown = inPennies(full)
        val (from, struck) = if (before != null && shown != null) before to shown else price to full
        val now = ShopDiscount.PercentOff(percent).applyTo(from)
        return if (now.amount >= from.amount) price to regular else now to struck
    }

    /** Null when it isn't coin, or too much to count in pennies. */
    private fun inPennies(price: ShopPrice): ShopPrice? =
        PENNIES[price.currencyId]?.let { price.amount * it }?.takeIf { it <= Int.MAX_VALUE }?.let { ShopPrice(PENNY, it.toInt()) }
}

/** A player's rank in Bulk Pricing. */
fun interface BulkPricingRank {
    fun of(player: Player): Int
}

/** SneakyLeveling's `SneakyLevelingApi.nodeRank`, by reflection, so the plugin stays optional: 0 without it. */
class ReflectiveBulkPricingRank : BulkPricingRank {
    private val api = OptionalApi("SneakyLeveling", "com.sneakyleveling.api.SneakyLevelingApi")

    override fun of(player: Player): Int =
        api.call("nodeRank", listOf(Player::class.java, String::class.java, String::class.java), player, "building", "bulk_pricing") as? Int ?: 0
}
