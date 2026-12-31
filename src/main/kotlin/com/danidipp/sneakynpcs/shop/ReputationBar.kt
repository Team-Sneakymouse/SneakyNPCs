package com.danidipp.sneakynpcs.shop

import java.util.Locale
import kotlin.math.ceil

/**
 * The hub's reputation bar. Up to Confidant it runs to 100. Reputation has no ceiling and an NPC may ask for more than
 * that, so from there it runs to the next offer it opens, and without one it only says how much there is. Offers that
 * hide until they're met aren't given away.
 *
 * @param offers what each of the NPC's offers requires
 */
class ReputationBar(private val reputation: Double, offers: List<List<ShopItemRequirement>>) {
    private val rank = Standing.after(reputation)
    private val goal: Double? = if (rank != null) Standing.entries.last().from.toDouble() else offers
        .filter { offer -> offer.none { it.hideOffer } }
        .mapNotNull { offer -> offer.filterIsInstance<ReputationShopRequirement>().maxOfOrNull { it.minimum } }
        .filter { it > reputation }.minOrNull()

    /** "62 / 100", "267 / 300", or "540" with nothing left to open. */
    val count = number(reputation) + (goal?.let { " / " + number(ceil(it)) } ?: "")
    val fill = goal?.let { reputation / it } ?: 1.0

    /** What more reputation brings, or null when there's nothing left. */
    val next = when {
        rank != null -> "${rank.from - reputation.toInt()} more to become ${rank.title}"
        goal != null -> "${number(ceil(goal) - reputation.toInt())} more for new wares"
        else -> null
    }

    // rounded down: never as much as is needed while it isn't
    private fun number(n: Double) = "%,d".format(Locale.US, n.toLong())
}
