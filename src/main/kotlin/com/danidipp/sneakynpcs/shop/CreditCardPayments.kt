package com.danidipp.sneakynpcs.shop

import com.sneakymouse.sneakymobile.api.DebtApi
import org.bukkit.Bukkit
import org.bukkit.entity.Player

/**
 * Pony credit cards at NPC shops (Rob, 2026-11-27). SneakyMobile keeps the one debt ledger (Rob, 2026-12-06; the cards
 * are SneakyHorses' items, the debt is paid off in SneakyMobile's Banking app); a shop purchase priced in coin goes on a
 * carried card that takes all of it first, the way an auction bid does, and carried cash and the wallet only pay when
 * no card has room ([com.danidipp.sneakynpcs.money.NpcMoney.buy]). Debt is kept in whole gold, so a price that isn't
 * whole gold rounds up. A price that a payer of the economy pays goes on no card. Optional: without SneakyMobile nothing is charged to a card.
 */
interface CreditCardPayments {
    /** Charges [gold] to a card [player] carries; the card id, or null when none fits (nothing changed). */
    fun charge(player: Player, gold: Long): String?

    /** Takes a [charge] back. */
    fun refund(player: Player, cardId: String, gold: Long)

    /** The card's name for messages. */
    fun cardName(cardId: String): String
}

/** No cards (tests, or SneakyMobile missing). */
object NoCreditCards : CreditCardPayments {
    override fun charge(player: Player, gold: Long): String? = null
    override fun refund(player: Player, cardId: String, gold: Long) = Unit
    override fun cardName(cardId: String): String = cardId
}

/**
 * SneakyMobile's `DebtApi` (optional dependency, joined to the classpath in paper-plugin.yml). Its classes are only
 * touched while SneakyMobile is enabled, so a server without it never loads them.
 */
class SneakyMobileCreditCards : CreditCardPayments {
    private fun up(): Boolean = Bukkit.getPluginManager().isPluginEnabled("SneakyMobile")

    override fun charge(player: Player, gold: Long): String? =
        if (up()) DebtApi.charge(player, gold) else null

    override fun refund(player: Player, cardId: String, gold: Long) {
        if (up()) DebtApi.refund(player, cardId, gold)
    }

    override fun cardName(cardId: String): String =
        (if (up()) DebtApi.cardName(cardId) else null) ?: cardId
}
