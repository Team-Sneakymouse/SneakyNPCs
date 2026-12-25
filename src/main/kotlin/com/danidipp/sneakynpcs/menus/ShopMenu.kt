package com.danidipp.sneakynpcs.menus

import com.danidipp.sneakynpcs.ShopItemLimitConfig
import com.danidipp.sneakynpcs.shop.DailyLimit
import com.danidipp.sneakynpcs.shop.ShopPrice
import com.danidipp.sneakynpcs.shop.ShopItemRequirement
import com.sneakyitems.util.magicitems.MagicItem
import java.util.Locale

data class ShopMenuItem(
    val itemId: String,
    val magicItem: MagicItem,
    /** The offer's id: a player's remaining stock is saved under it. */
    val stockEntryId: String,
    val buyStacks: Boolean,
    val requirements: List<ShopItemRequirement>,
    /** What the shop charges for one: the reduced price when the offer has a discount. */
    val price: ShopPrice,
    /** The price before the discount, shown struck through; null when the offer has no discount. */
    val regularPrice: ShopPrice? = null,
    val limits: ShopItemLimitConfig?,
    /** What an account may buy a day, together with the NPC's other offers of its kind. */
    val daily: DailyLimit? = null,
)

internal fun formatBankDisplayAmount(amount: Long): String = "%,d".format(Locale.US, amount)

internal data class ShopOfferPage<T>(
    val index: Int,
    val offers: List<T>,
)

internal fun <T> shopOfferPage(offers: List<T>, requestedPage: Int, pageSize: Int): ShopOfferPage<T> {
    require(pageSize > 0) { "pageSize must be positive" }
    val maxPage = if (offers.isEmpty()) 0 else (offers.size - 1) / pageSize
    val page = requestedPage.coerceIn(0, maxPage)
    return ShopOfferPage(page, offers.drop(page * pageSize).take(pageSize))
}

/** A shop's offers as they are for sale today. [id] is unique in the NPC. */
class ShopMenu(val id: String, internal val items: List<ShopMenuItem>)
