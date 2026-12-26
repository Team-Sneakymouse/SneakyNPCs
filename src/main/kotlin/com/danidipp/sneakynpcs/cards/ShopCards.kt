package com.danidipp.sneakynpcs.cards

import com.sneakyeconomy.api.money.Money
import org.bukkit.entity.Player

/** What cards do to a purchase or a sale; [NoShopCards] without any. */
interface ShopCards {
    /** The reputation [player] counts as having with [npcId], who has [real]. */
    fun reputation(player: Player, npcId: String, real: Double): Double = real

    /** What comes off this [price], or null. Only [bought] takes it, once the purchase went through. */
    fun cut(player: Player, price: Money): Money? = null

    fun bought(player: Player, cut: Money) = Unit

    /** Whether [player] can put [price] on the tab now. Only [onTab] writes it down, once the purchase was handed over. */
    fun tabTakes(player: Player, price: Money): Boolean = false

    fun onTab(player: Player, price: Money) = Unit

    /** How many percent more a sale pays [player]. */
    fun salePercent(player: Player): Int = 0

    /** Whether this sale pays nothing at all; [paidNothing] once it went through. */
    fun paysNothing(player: Player): Boolean = false

    fun paidNothing(player: Player) = Unit
}

object NoShopCards : ShopCards
