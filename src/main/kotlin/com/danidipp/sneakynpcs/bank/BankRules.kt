package com.danidipp.sneakynpcs.bank

import com.danidipp.sneakynpcs.menus.formatBankDisplayAmount

/** A bank note: a cash item of SneakyEconomy, drawn in menus by item model [model]. Its worth is the economy's. */
data class BankNote(
    val itemId: String,
    val label: String,
    val model: String,
)

/**
 * A coin players deposit and withdraw at the bank as items, and the bank notes named after it. [itemId] is the coin's
 * cash item; [unitId] its unit of the economy's coin currency.
 */
data class BankCoin(
    val unitId: String,
    val itemId: String,
    val name: String,
    val plural: String,
    val model: String,
    val notes: List<BankNote>,
)

/** The bank's fixed layout: which coins and notes it handles, and the steps of a wallet transfer. */
object BankRules {
    const val STACK = 99L

    /** How much gold one click moves between wallet and bank; Shift+click steps through these. */
    val WALLET_STEPS = listOf(1L, 10L, 100L, 1_000L, 10_000L, 100_000L)

    val PENNY = coin("penny", "Penny", "Pennies", "copper", "penny")
    val SILVER = coin("silver", "Silver", "Silver", "silver", "silver")
    val GOLD = coin("gold", "Gold", "Gold", "gold", "gold")
    val COINS = listOf(PENNY, SILVER, GOLD)

    private fun coin(unitId: String, name: String, plural: String, coinModel: String, noteName: String) = BankCoin(
        unitId = unitId,
        itemId = "money-$unitId",
        name = name,
        plural = plural,
        model = "lom:coin_$coinModel",
        notes = listOf(
            BankNote("item-${noteName}Note1k", "1k", "lom:monica_note_engraved_${noteName}_1k"),
            BankNote("item-${noteName}Note10k", "10k", "lom:monica_note_engraved_${noteName}_10k"),
            BankNote("item-${noteName}Note100k", "100k", "lom:monica_note_engraved_${noteName}_100k"),
            BankNote("item-${noteName}Note1m", "1M", "lom:monica_note_engraved_${noteName}_1m"),
        ),
    )

    /** Every coin and note item the bank takes. */
    val CASH_ITEMS: List<String> = COINS.flatMap { coin -> listOf(coin.itemId) + coin.notes.map { it.itemId } }

    fun noteByItemId(itemId: String): Pair<BankCoin, BankNote>? {
        for (coin in COINS) {
            val note = coin.notes.firstOrNull { it.itemId == itemId } ?: continue
            return coin to note
        }
        return null
    }

    /** The coin [itemId] is, or is a note of. */
    fun coinOf(itemId: String): BankCoin? = COINS.firstOrNull { it.itemId == itemId } ?: noteByItemId(itemId)?.first

    // The player's messages below are main's wording.

    /** Depositing [itemId] when the player carries none. */
    fun nothingToDeposit(itemId: String): String =
        noteByItemId(itemId)?.let { (coin, note) -> "You don't have a ${note.label} ${coin.name} note." }
            ?: "You don't have any ${coinOf(itemId)?.plural ?: itemId} on you."

    /** What depositing [itemId], worth [units] of its coin, tells the player: a coin gives only the sound; a note says what went in. */
    fun depositMessage(itemId: String, units: Long): String? =
        noteByItemId(itemId)?.let { (coin, _) -> "You deposited ${formatBankDisplayAmount(units)} ${coin.plural} into your bank account!" }

    /** Deposit Everything: what went in, in each coin's unit. */
    fun depositEverythingMessage(units: Map<BankCoin, Long>): String =
        "You deposited ${units.filterValues { it > 0L }.map { (coin, n) -> "${formatBankDisplayAmount(n)} ${coin.plural}" }.joinToString(", ")}."

    /** Withdrawing one [itemId], worth [units] of its coin, with less than that in the bank. */
    fun tooLittleInBank(itemId: String, units: Long): String =
        noteByItemId(itemId)?.let { (coin, _) -> "You need ${formatBankDisplayAmount(units)} ${coin.plural} in the bank for that note." }
            ?: "You don't have any ${coinOf(itemId)?.plural ?: itemId} in the bank."

    /** The next (or, with [step] -1, previous) wallet step, wrapping around at the ends. */
    fun cycleStep(current: Long, step: Int): Long {
        val list = WALLET_STEPS
        val index = list.indexOf(current).takeIf { it >= 0 } ?: return list.first()
        return list[Math.floorMod(index + step, list.size)]
    }

    /** How many items worth [value] each can be withdrawn: at most [requested], paid from [balance], fitting in [space]. */
    fun withdrawCount(requested: Long, balance: Long, value: Long, space: Long): Long {
        if (value <= 0L) return 0L
        return minOf(requested, balance.coerceAtLeast(0L) / value, space.coerceAtLeast(0L)).coerceAtLeast(0L)
    }
}
