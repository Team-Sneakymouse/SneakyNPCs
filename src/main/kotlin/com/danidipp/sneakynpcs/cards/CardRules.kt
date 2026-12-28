package com.danidipp.sneakynpcs.cards

import com.danidipp.sneakynpcs.menus.ShopMenuItem
import com.danidipp.sneakynpcs.shop.BulkPricing
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The numbers of the card bonuses at NPCs. */
internal object CardRules {
    /** The day the Duel Disks' daily limits change on. */
    val ZONE: ZoneId = ZoneId.of("Etc/GMT+7")
    /** However many discounts come together, this is the most they take off. */
    const val MOST_OFF = 40
    private val COIN = setOf("penny", "silver", "gold")
    private val STANDINGS = listOf(10.0, 50.0, 100.0)

    fun today(now: Long): Long = LocalDate.ofInstant(Instant.ofEpochMilli(now), ZONE).toEpochDay()

    fun midnight(now: Long): Long = LocalDate.ofEpochDay(today(now) + 1).atStartOfDay(ZONE).toInstant().toEpochMilli()

    /** [offers] at [percent] off. Only what costs coin gets cheaper: never Dragon Coins, Holy Writ or gems. */
    fun cheaper(offers: List<ShopMenuItem>, percent: Int): List<ShopMenuItem> {
        val off = percent.coerceIn(0, MOST_OFF)
        if (off == 0) return offers
        return offers.map { offer ->
            if (offer.price.currencyId !in COIN) return@map offer
            val (price, regular) = BulkPricing.reduced(offer.price, offer.regularPrice, off)
            offer.copy(price = price, regularPrice = regular)
        }
    }

    /** What comes off a big purchase, in whole gold: 5%, for a price from 1,000 up to 50,000 gold. All in base units. */
    fun bigBuyCut(price: Long, gold: Long): Long =
        if (price < 1_000 * gold || price > 50_000 * gold) 0 else price / 20 / gold * gold

    /** What a sale worth [base] pays on top at [percent] more. It comes out of the same [till], so never more than is in it. */
    fun saleExtra(base: Long, percent: Int, till: Long): Long =
        if (percent <= 0) 0 else (base * percent / 100).coerceAtMost(till - base).coerceAtLeast(0)

    /** Reputation [rep] counted as one level higher; the same at the top. */
    fun oneHigher(rep: Double): Double = STANDINGS.firstOrNull { it > rep } ?: rep

    /** What of a tab over [gold] gold is paid back, given a [roll] of 0 until 1: from 1 gold to all of it. */
    fun payback(gold: Long, roll: Double): Long = 1 + (roll * gold).toLong().coerceIn(0, gold - 1)
}

/**
 * Money that still has to move for a player: [gold] at [due] (millis), found by them or [owed] by them. What is owed is
 * paid by the character [who] took the thing (Rob, 2026-12-28) and waits while another is played; without one, by whoever is.
 */
internal data class Due(val owed: Boolean, val gold: Long, val due: Long, val who: String? = null) {
    override fun toString() = "${if (owed) "owed" else "found"}:$gold:$due${who?.let { ":$it" }.orEmpty()}"

    /** Whether it moves [now] that the player wears [worn], whose wallet is there. */
    fun isReady(now: Long, worn: String?): Boolean = due <= now && (!owed || worn != null && (who == null || who == worn))

    companion object {
        fun of(text: String): Due? {
            val parts = text.split(':')
            if (parts.size !in 3..4 || parts[0] != "owed" && parts[0] != "found") return null
            return Due(parts[0] == "owed", parts[1].toLongOrNull()?.takeIf { it > 0 } ?: return null, parts[2].toLongOrNull() ?: return null, parts.getOrNull(3))
        }

        fun read(text: String?): List<Due> = text.orEmpty().split(',').mapNotNull(::of)

        fun write(dues: List<Due>): String = dues.joinToString(",")
    }
}
