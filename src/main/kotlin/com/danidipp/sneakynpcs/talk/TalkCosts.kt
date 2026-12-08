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

    /** What showing a node does with its actions. */
    enum class Entry {
        /** Pay the node's cash cost and run its actions (the player arrives at it). */
        RUN,
        /** Show the node again without paying or running anything (an answer from it was refused). */
        SHOW,
    }

    /**
     * Whether the node can be shown: with [Entry.SHOW] nothing is paid or run; with [Entry.RUN] its cost is paid first
     * and its actions run. False when its cost was refused: the player doesn't get past an unpaid node.
     */
    fun enter(entry: Entry, cost: Map<String, Int>, pay: (Map<String, Int>) -> Boolean, run: () -> Unit): Boolean =
        entry == Entry.SHOW || step(cost, pay, run)

    /** Pays [cost] with [pay] first, then runs [rest]; false (and [rest] not run) when the payment was refused. */
    fun step(cost: Map<String, Int>, pay: (Map<String, Int>) -> Boolean, rest: () -> Unit): Boolean {
        if (cost.isNotEmpty() && !pay(cost)) return false
        rest()
        return true
    }
}
