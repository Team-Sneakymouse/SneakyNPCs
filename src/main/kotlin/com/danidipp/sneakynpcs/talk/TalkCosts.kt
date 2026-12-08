package com.danidipp.sneakynpcs.talk

/**
 * The cash a dialogue step costs, and the rule that it is paid first: coins, notes and gold bars a step's `take` actions
 * name go to the economy before anything else of the step happens. If the economy refuses, nothing else of the step
 * runs: no items, flags, reputation or commands.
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
}
