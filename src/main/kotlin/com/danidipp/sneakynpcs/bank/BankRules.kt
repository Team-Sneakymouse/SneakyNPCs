package com.danidipp.sneakynpcs.bank

/** One picture on a money screen: a click takes [count] of cash item [itemId] out. [label] heads its column. */
data class Offer(val itemId: String, val count: Int, val label: String)

/** A coin's row on a money screen: the coins and bank notes it comes out as. */
data class MoneyRow(val unitId: String, val label: String, val offers: List<Offer>)

/** What a storage slot holds, for working out what fits: a stack of [amount] of cash item [itemId], or (null) of something else. */
data class Stack(val itemId: String?, val amount: Int)

/** The money screens' fixed rules: which coins and notes they take, and what they hand out. Their worth is the economy's. */
object BankRules {
    private val COINS = listOf(1, 10, 100)
    private val NOTES = listOf("1k", "10k", "100k", "1m")

    val ROWS = listOf(row("gold", "Gold"), row("silver", "Silver"), row("penny", "Penny"))

    /** The columns' headings, the same for every row. */
    val LABELS: List<String> = COINS.map { it.toString() } + NOTES

    /** Every coin and bank note item that goes into the bank or a wallet. */
    val CASH_ITEMS: Set<String> = ROWS.flatMap { row -> row.offers.map { it.itemId } }.toSet()

    private fun row(unitId: String, label: String) = MoneyRow(
        unitId, label,
        COINS.map { Offer("money-$unitId", it, it.toString()) } + NOTES.map { Offer("item-${unitId}Note$it", 1, it) },
    )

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
