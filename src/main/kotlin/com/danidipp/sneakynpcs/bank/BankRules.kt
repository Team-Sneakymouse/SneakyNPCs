package com.danidipp.sneakynpcs.bank

import com.sneakyeconomy.api.money.Currency
import com.sneakyeconomy.api.money.Money
import java.util.Locale

/** One picture on a money screen: a click takes one of cash item [itemId] out, a shift-click a stack. [label] heads its column. */
data class Offer(val itemId: String, val label: String)

/** A coin's row on a money screen: the coin itself and its bank notes. [plural]: what several of the coin are called. */
data class MoneyRow(val unitId: String, val label: String, val plural: String, val offers: List<Offer>)

/** [units] of a row's coin, the way a bank note counts: a 1k Penny note is 1000 pennies, never 20 silver. */
data class Coins(val row: MoneyRow, val units: Long) {
    /** "1000 pennies", "1 penny", "10,000 gold": commas from ten thousand up. */
    val words: String
        get() = (if (units < 10_000) "$units" else String.format(Locale.ROOT, "%,d", units)) + " " + if (units == 1L) row.unitId else row.plural
}

/** What a player typed into the bank's dialog. */
sealed interface TypedAmount {
    /** "all": everything the source holds */
    data object All : TypedAmount
    data class Of(val money: Money) : TypedAmount
    /** anything else, zero, a negative amount or another currency than coin */
    data object Unreadable : TypedAmount
}

/** What a storage slot holds, for working out what fits: a stack of [amount] of cash item [itemId], or (null) of something else. */
data class Stack(val itemId: String?, val amount: Int)

/** The money screens' fixed rules: which coins and notes they take, and what they hand out. Their worth is the economy's. */
object BankRules {
    private val NOTES = listOf("1k", "10k", "100k", "1m")

    val ROWS = listOf(row("penny", "Penny", "pennies"), row("silver", "Silver", "silver"), row("gold", "Gold", "gold"))

    /** The columns' headings, the same for every row. */
    val LABELS: List<String> = listOf("1") + NOTES

    /** Every coin and bank note item that goes into the bank or a wallet. */
    val CASH_ITEMS: Set<String> = ROWS.flatMap { row -> row.offers.map { it.itemId } }.toSet()

    /** The row [itemId] is the coin or a note of. */
    fun rowOf(itemId: String): MoneyRow? = ROWS.firstOrNull { row -> row.offers.any { it.itemId == itemId } }

    /** The forms a typed amount may take, for the dialog's hint. Every one of them works. */
    const val HINT = "Type an amount: 500 · 2g 30s · 5 gold · all"

    /** What an amount that can't be read tells the player. */
    const val UNREADABLE = "Type an amount above zero: a number of gold (500), coins (2g 30s, 3 silver 10 pennies) or all."

    /** A bare whole number, with or without thousands commas: gold. */
    private val BARE_NUMBER = Regex("""\d+|\d{1,3}(,\d{3})+""")

    /**
     * Reads what a player typed: "all"; a bare whole number, which is gold ("500" is 500 gold); or what the economy
     * reads ([parse]: "5 gold", "2g 30s", "3 silver, 10 pennies"). Anything else, zero, a negative amount or another
     * currency than [coin] is [TypedAmount.Unreadable].
     */
    fun readAmount(text: String, coin: Currency, parse: (String) -> Money?): TypedAmount {
        val typed = text.trim()
        if (typed.equals("all", ignoreCase = true)) return TypedAmount.All
        val money = if (BARE_NUMBER.matches(typed)) {
            val gold = typed.replace(",", "").toLongOrNull() ?: return TypedAmount.Unreadable
            try {
                coin.of(gold, "gold")
            } catch (tooLarge: ArithmeticException) {
                return TypedAmount.Unreadable
            }
        } else {
            parse(typed)
        }
        if (money == null || money.currency() != coin || !money.isPositive) return TypedAmount.Unreadable
        return TypedAmount.Of(money)
    }

    private fun row(unitId: String, label: String, plural: String) = MoneyRow(
        unitId, label, plural,
        listOf(Offer("money-$unitId", "1")) + NOTES.map { Offer("item-${unitId}Note$it", it) },
    )

    /**
     * How many a shift-click takes out: a stack of [maxStack], or as many of it as [funds] pay for at [face] each and as
     * the storage slots [slots] have room for. At least one, so that a click that can't be met is refused for its reason.
     */
    fun stackSize(itemId: String, funds: Long, face: Long, slots: List<Stack?>, maxStack: Int): Int {
        val max = maxStack.coerceAtLeast(1).toLong()
        val room = slots.sumOf { if (it == null) max else if (it.itemId == itemId) (max - it.amount).coerceAtLeast(0L) else 0L }
        return minOf(max, funds / face, room).coerceAtLeast(1L).toInt()
    }

    /**
     * Whether [items] fit into storage slots that hold [slots] (null: an empty slot), topping up stacks of the same item
     * first and then taking empty slots. [maxStack]: how many of each item one slot holds.
     */
    fun fits(slots: List<Stack?>, items: Map<String, Int>, maxStack: Map<String, Int>): Boolean {
        var empty = slots.count { it == null }.toLong()
        for ((itemId, count) in items) {
            if (count <= 0) continue
            val max = (maxStack[itemId] ?: 1).coerceAtLeast(1).toLong()
            val topUp = slots.sumOf { if (it != null && it.itemId == itemId) (max - it.amount).coerceAtLeast(0L) else 0L }
            val left = count - topUp
            if (left > 0L) empty -= (left + max - 1) / max
            if (empty < 0L) return false
        }
        return true
    }
}
