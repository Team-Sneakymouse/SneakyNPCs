package com.danidipp.sneakynpcs.talk

/**
 * An answer that takes items ("here are your four lamps"): it takes exactly what it asks and pays, or it takes nothing.
 *
 * Everything that can go wrong comes before the items leave: they are counted, the rewards are made, and the economy
 * says yes to its part. Only then are the items taken, and the quest counts as handed in ([Pack.finish]) before the first
 * reward is handed over, so nothing that goes wrong later can leave a character without items and without a finished quest.
 */
class HandIn<T>(private val pack: Pack<T>) {
    /** What the talk screen does for a hand-in; tests have their own. [T] is a stack of items. */
    interface Pack<T> {
        fun carried(item: String): Int
        fun isCash(item: String): Boolean
        /** Makes [amount] of [item] without giving it to anyone; null when there is no such item. */
        fun make(item: String, amount: Int): T?
        /** Takes up to [amount] of [item] out of the inventory and returns the stacks taken. */
        fun take(item: String, amount: Int): List<T>
        fun size(stack: T): Int
        /** Puts taken stacks back, or drops them at the player's feet when they don't fit. */
        fun putBack(stacks: List<T>)
        /** The items are gone for good: for the transaction log. */
        fun taken(stacks: List<T>)
        /** The economy takes these carried coins, notes and bars: false when it refuses, with nothing taken. */
        fun payCash(cost: Map<String, Int>): Boolean
        fun refundCash(cost: Map<String, Int>)
        /** A cash item or a money action: the economy issues it. Returns how to hand it over, or null when it refuses. */
        fun issue(reward: Action): (() -> Unit)?
        /** The answer counts as picked, and [flags] (the quest's done flag) are set. */
        fun finish(flags: List<Action.SetFlag>)
        fun hand(reward: T)
        /** Any other action: reputation, a command, a sound. */
        fun other(action: Action)
        fun problem(text: String)
    }

    /** Hands in and pays. False when it didn't happen; then the player still has everything. */
    fun run(actions: List<Action>): Boolean {
        val takes = actions.filterIsInstance<Action.TakeItem>().filter { it.amount > 0 }.groupBy { it.item }.mapValues { (_, t) -> t.sumOf { it.amount } }
        if (takes.any { (item, amount) -> pack.carried(item) < amount }) return false
        val (cash, items) = takes.entries.partition { pack.isCash(it.key) }.let { (a, b) -> a.associate { it.toPair() } to b.associate { it.toPair() } }

        val gifts = ArrayList<T>()
        for (a in actions) if (a is Action.GiveItem && !pack.isCash(a.item)) {
            gifts += attempt("making ${a.amount}x ${a.item}") { pack.make(a.item, a.amount) } ?: run {
                pack.problem("the reward ${a.amount}x ${a.item} can't be made, so nothing was taken")
                return false
            }
        }
        val removed = ArrayList<T>()
        for ((item, amount) in items) {
            val got = attempt("taking ${amount}x $item") { pack.take(item, amount) }.orEmpty()
            removed += got
            if (got.sumOf(pack::size) == amount) continue
            pack.putBack(removed)
            pack.problem("could not take exactly ${amount}x $item, so everything was put back")
            return false
        }
        if (cash.isNotEmpty() && attempt("taking $cash") { pack.payCash(cash) } != true) {
            pack.putBack(removed)
            return false
        }
        val payouts = ArrayList<() -> Unit>()
        for (a in actions) if (a is Action.Money || a is Action.GiveItem && pack.isCash(a.item)) {
            val payout = attempt("paying $a") { pack.issue(a) }
            if (payout != null) {
                payouts += payout
                continue
            }
            // what was issued before can't be taken back, so then the hand-in goes on without this one
            pack.problem(if (payouts.isEmpty()) "the economy refused $a, so everything was put back" else "the economy refused $a; the player is owed it")
            if (payouts.isNotEmpty()) continue
            pack.putBack(removed)
            if (cash.isNotEmpty()) attempt("giving back $cash") { pack.refundCash(cash) }
            return false
        }

        pack.finish(actions.filterIsInstance<Action.SetFlag>())
        attempt("logging what was taken") { pack.taken(removed) }
        payouts.forEach { attempt("handing over money") { it() } }
        gifts.forEach { attempt("handing over $it") { pack.hand(it) } }
        for (a in actions) if (a !is Action.TakeItem && a !is Action.GiveItem && a !is Action.Money && a !is Action.SetFlag) attempt("$a") { pack.other(a) }
        return true
    }

    /** One step going wrong never stops the others; it is logged. */
    private fun <R> attempt(what: String, step: () -> R): R? = try {
        step()
    } catch (e: Exception) {
        pack.problem("$what failed: $e")
        null
    }

    companion object {
        fun takes(option: DialogueOption) = option.actions.any { it is Action.TakeItem }

        /**
         * The hand-ins of [dialogue] that took the items and then stopped: the answer is spent ([picked]), the quest was
         * taken, and its done flag never came. Before 2026-12-31 a reward that failed halfway left a character like that.
         */
        fun stuck(dialogue: Dialogue, picked: (String) -> Boolean, flag: (String) -> Boolean): List<DialogueOption> =
            dialogue.nodes.values.flatMap { it.options }.filter { o ->
                o.once && takes(o) && picked(o.id) && dialogue.quests.any { q ->
                    q.takenFlags.all(flag) && q.doneFlags.none(flag) && o.actions.any { it is Action.SetFlag && it.set && it.flag in q.doneFlags }
                }
            }
    }
}
