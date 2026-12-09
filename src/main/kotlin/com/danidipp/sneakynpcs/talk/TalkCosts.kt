package com.danidipp.sneakynpcs.talk

/**
 * The cash (coins, notes, gold bars) a dialogue step takes. An answer's cash goes to the economy before anything else of
 * the answer happens; refused, the answer doesn't happen, as when its items are missing. A node's `take` of cash runs in
 * its place among the node's actions, like any other `take`.
 */
object TalkCosts {
    /**
     * The cash items the [actions] that run now take, summed per item. A `once` action that already ran ([done]) costs
     * nothing.
     */
    fun cash(actions: List<Action>, isCash: (String) -> Boolean, done: (Action.Once) -> Boolean): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        for (a in actions) {
            val take = when (a) {
                is Action.TakeItem -> a
                is Action.Once -> if (done(a)) null else a.action as? Action.TakeItem
                else -> null
            } ?: continue
            if (isCash(take.item)) out.merge(take.item, take.amount, Int::plus)
        }
        return out
    }

    /** Pays [cost] with [pay] first, then runs [rest]; false (and [rest] not run) when the payment was refused. */
    fun step(cost: Map<String, Int>, pay: (Map<String, Int>) -> Boolean, rest: () -> Unit): Boolean {
        if (cost.isNotEmpty() && !pay(cost)) return false
        rest()
        return true
    }

    /**
     * A node's `take` of [amount] of cash item [item] from [who], who [carried] that many: [take] (count -> null when
     * taken, otherwise why not) is asked for what is carried, up to [amount]. Returns the lines for the server log: a
     * shortfall and a refusal. It never stops the node; the caller logs the lines and goes on.
     */
    fun takeCarried(who: String, item: String, amount: Int, carried: Int, take: (Int) -> String?): List<String> {
        val n = minOf(amount, carried.coerceAtLeast(0))
        val lines = mutableListOf<String>()
        val refused = if (n > 0) take(n) else null
        if (refused != null) lines += "taking ${n}x $item from $who was refused: $refused"
        val short = amount - (if (refused == null) n else 0)
        if (short > 0) lines += "$who was $short short of $item"
        return lines
    }
}
