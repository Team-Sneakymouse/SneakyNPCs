package com.danidipp.sneakynpcs.bank

import com.danidipp.sneakynpcs.menus.formatBankDisplayAmount
import com.sneakyeconomy.api.money.Currency
import com.sneakyeconomy.api.money.Money

/**
 * A coin players deposit at the bank, and the bank notes named after it, as SneakyEconomy cash item ids. [unitId] is
 * the coin's unit of the economy's coin currency. Their worth is the economy's.
 */
data class BankCoin(
    val unitId: String,
    val itemId: String,
    val plural: String,
    val notes: List<String>,
)

/** What a player typed into a bank dialog. */
sealed interface TypedAmount {
    /** "all": everything the source holds */
    data object All : TypedAmount
    /** [money], and its [parts] by the coin they were typed in, whose notes a withdrawal as notes hands out */
    data class Of(val money: Money, val parts: Map<BankCoin, Money> = mapOf(BankRules.GOLD to money)) : TypedAmount
    /** anything else, zero, a negative amount or another currency than coin */
    data object Unreadable : TypedAmount
}

/** What a storage slot holds, for working out what fits: a stack of [amount] of cash item [itemId], or (null) of something else. */
data class Stack(val itemId: String?, val amount: Int)

/** The bank's fixed rules: which coins and notes it takes, how a typed amount is read, and how notes are handed out. */
object BankRules {
    val PENNY = coin("penny", "Pennies", "penny")
    val SILVER = coin("silver", "Silver", "silver")
    val GOLD = coin("gold", "Gold", "gold")
    val COINS = listOf(PENNY, SILVER, GOLD)

    /** Bank notes start here: a withdrawal as notes hands out the whole thousands of the note's coin as notes. */
    const val NOTES_FROM = 1_000L

    /** The forms a typed amount may take, for the dialog's hint. Every one of them works. */
    const val HINT = "Type an amount: 500 · 2g 30s · 5 gold · all"

    /** Which notes a withdrawal as notes hands out, for the withdrawal dialog. */
    const val NOTES_HINT = "Each coin you type comes out as its own notes: 1000s is a Silver note, 5000 or 5000g Gold notes."

    /** What an amount that can't be read tells the player. */
    const val UNREADABLE = "Type an amount above zero: a number of gold (500), coins (2g 30s, 3 silver 10 pennies) or all."

    private fun coin(unitId: String, plural: String, noteName: String) = BankCoin(
        unitId = unitId,
        itemId = "money-$unitId",
        plural = plural,
        notes = listOf("1k", "10k", "100k", "1m").map { "item-${noteName}Note$it" },
    )

    /** Every coin and note item the bank takes. */
    val CASH_ITEMS: List<String> = COINS.flatMap { coin -> listOf(coin.itemId) + coin.notes }

    /** The coin [itemId] is, or is a note of. */
    fun coinOf(itemId: String): BankCoin? = COINS.firstOrNull { it.itemId == itemId || itemId in it.notes }

    /** Deposit Everything: what went in, in each coin's unit (main's wording). */
    fun depositEverythingMessage(units: Map<BankCoin, Long>): String =
        "You deposited ${units.filterValues { it > 0L }.map { (coin, n) -> "${formatBankDisplayAmount(n)} ${coin.plural}" }.joinToString(", ")}."

    /** A bare whole number, with or without thousands commas: gold. */
    private val BARE_NUMBER = Regex("""\d+|\d{1,3}(,\d{3})+""")

    /** A number and its unit word in a typed amount ("30s", "3 silver"), as the economy reads them. */
    private val PART = Regex("""\d[\d,_]*\s*([a-z]+)""")

    /**
     * Reads what a player typed: "all"; a bare whole number, which is gold ("500" is 500 gold); or what the economy
     * reads ([parse]: "5 gold", "2g 30s", "3 silver, 10 pennies"). Anything else, zero, a negative amount or another
     * currency than [coin] is [TypedAmount.Unreadable]. Its parts are what was typed of each coin ("1000g 1000s": a
     * thousand gold and a thousand silver); a bare number is all gold.
     */
    fun readAmount(text: String, coin: Currency, parse: (String) -> Money?): TypedAmount {
        val typed = text.trim()
        if (typed.equals("all", ignoreCase = true)) return TypedAmount.All
        val bare = BARE_NUMBER.matches(typed)
        val money = if (bare) {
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
        val parts = if (bare) null else partsByCoin(typed, money, parse)
        return TypedAmount.Of(money, parts ?: mapOf(GOLD to money))
    }

    /**
     * What [typed] holds of each bank coin, each part read by the economy and its unit matched to a coin by the worth
     * of one. Null unless the parts add up to [money].
     */
    private fun partsByCoin(typed: String, money: Money, parse: (String) -> Money?): Map<BankCoin, Money>? {
        val parts = LinkedHashMap<BankCoin, Money>()
        for (part in PART.findAll(typed.lowercase())) {
            val one = parse("1 ${part.groupValues[1]}") ?: return null
            val coin = COINS.firstOrNull { parse("1 ${it.unitId}") == one } ?: return null
            val worth = parse(part.value) ?: return null
            parts.merge(coin, worth, Money::plus)
        }
        val total = parts.values.reduceOrNull(Money::plus) ?: return null
        return parts.takeIf { total == money }
    }

    /**
     * A withdrawal as bank notes: the whole thousands of a coin in [amount] as the fewest of its notes ([notes]: item id
     * and worth in base units), and the rest, which comes out as coins. Null under a thousand of the coin ([unitValue]:
     * base units in one of it).
     */
    fun coinNotes(amount: Money, unitValue: Long, notes: List<Pair<String, Long>>): Pair<Map<String, Int>, Money>? {
        val thousand = unitValue * NOTES_FROM
        val inNotes = amount.amount() / thousand * thousand
        if (inNotes <= 0L) return null
        var rest = inNotes
        val out = LinkedHashMap<String, Int>()
        for ((itemId, worth) in notes.sortedByDescending { it.second }) {
            if (worth <= 0L) continue
            val count = (rest / worth).coerceAtMost(Int.MAX_VALUE.toLong())
            if (count <= 0L) continue
            out[itemId] = count.toInt()
            rest -= count * worth
        }
        return out to amount.currency().amount(amount.amount() - inNotes + rest)
    }

    /**
     * The items a withdrawal as bank notes hands out: for each of [parts] (what was typed of a coin), [coinNotes] for
     * that coin's notes, at the economy's worth ([faceValue]); and the fewest coins for what is left of all parts
     * ([coinsFor]); with that part that comes out as coins. Null if no part reaches a thousand of its coin
     * ([unitValues]: base units in one of each coin).
     */
    fun notesWithdrawal(
        parts: Map<BankCoin, Money>,
        unitValues: Map<BankCoin, Long>,
        faceValue: (String) -> Money?,
        coinsFor: (Money) -> Map<String, Int>,
    ): Pair<Map<String, Int>, Money>? {
        val items = LinkedHashMap<String, Int>()
        var rest: Money? = null
        for ((coin, part) in parts) {
            val notes = coin.notes.mapNotNull { id -> faceValue(id)?.let { id to it.amount() } }
            val unitValue = unitValues[coin] ?: throw IllegalArgumentException("no worth for ${coin.unitId}")
            val split = coinNotes(part, unitValue, notes)
            split?.first?.forEach { (id, n) -> items.merge(id, n, Int::plus) }
            val left = split?.second ?: part
            rest = rest?.plus(left) ?: left
        }
        if (items.isEmpty() || rest == null) return null
        if (rest.isPositive) coinsFor(rest).forEach { (id, n) -> items.merge(id, n, Int::plus) }
        return items to rest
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
