package com.danidipp.sneakynpcs.talk

import com.danidipp.sneakynpcs.content.Fields
import com.danidipp.sneakynpcs.content.Findings
import com.google.gson.JsonParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HandInTest {
    private data class Stack(val item: String, val amount: Int)

    /** Pockets as stacks, a purse of coins, and a list of what happened. */
    private inner class Pockets(vararg stacks: Stack) : HandIn.Pack<Stack> {
        val slots = stacks.toMutableList()
        var coins = 0
        var economy = true
        var unknown = emptySet<String>()
        var stolen: (() -> Unit)? = null
        val flags = mutableSetOf<String>()
        val done = mutableListOf<String>()
        val problems = mutableListOf<String>()
        var breaks = emptySet<String>()

        override fun carried(item: String) = if (isCash(item)) coins else slots.filter { it.item == item }.sumOf { it.amount }
        override fun isCash(item: String) = item == "coin"
        override fun make(item: String, amount: Int) = if (item in unknown) null else Stack(item, amount)
        override fun take(item: String, amount: Int): List<Stack> {
            stolen?.invoke()
            var left = amount
            val out = mutableListOf<Stack>()
            for (i in slots.indices.reversed()) {
                val s = slots[i]
                if (s.item != item || left == 0) continue
                val n = minOf(left, s.amount)
                left -= n
                out += Stack(item, n)
                if (n == s.amount) slots.removeAt(i) else slots[i] = Stack(item, s.amount - n)
            }
            return out
        }
        override fun size(stack: Stack) = stack.amount
        override fun putBack(stacks: List<Stack>) { slots += stacks }
        override fun taken(stacks: List<Stack>) { done += "logged" }
        override fun payCash(cost: Map<String, Int>) = economy.also { if (it) coins -= cost.values.sum() }
        override fun refundCash(cost: Map<String, Int>) { coins += cost.values.sum() }
        override fun issue(reward: Action): (() -> Unit)? =
            if (!economy || reward is Action.Money && "money" in breaks) null else ({ coins += (reward as? Action.GiveItem)?.amount ?: 1 })
        override fun finish(flags: List<Action.SetFlag>) {
            done += "finished"
            flags.forEach { this.flags += it.flag }
        }
        override fun hand(reward: Stack) {
            if (reward.item in breaks) error("no room")
            slots += reward
        }
        override fun other(action: Action) {
            if (action is Action.Reputation && "rep" in breaks) error("database is away")
            done += "$action"
        }
        override fun problem(text: String) { problems += text }
        fun count(item: String) = slots.filter { it.item == item }.sumOf { it.amount }
    }

    private val evidence = listOf(
        Action.TakeItem("dust", 3), Action.GiveItem("mead", 1), Action.Reputation(2.0), Action.SetFlag("q_lie_done", true), Action.GiveItem("writ", 25),
    )

    @Test
    fun `takes exactly what it asks, over split stacks, and pays`() {
        val p = Pockets(Stack("dust", 1), Stack("dust", 1), Stack("bread", 5), Stack("dust", 4))
        assertTrue(HandIn(p).run(evidence))
        assertEquals(3, p.count("dust"))
        assertEquals(listOf(1, 25, 5), listOf(p.count("mead"), p.count("writ"), p.count("bread")))
        assertTrue("q_lie_done" in p.flags)
    }

    @Test
    fun `takes nothing when an item is missing, short, or handed in twice`() {
        val p = Pockets(Stack("dust", 2))
        assertFalse(HandIn(p).run(evidence))
        assertEquals(2, p.count("dust"))
        assertTrue(p.done.isEmpty())

        val twice = Pockets(Stack("dust", 5))
        assertTrue(HandIn(twice).run(evidence))
        assertFalse(HandIn(twice).run(evidence))
        assertEquals(2, twice.count("dust"))
        assertEquals(1, twice.count("mead"))
    }

    @Test
    fun `two takes of one item are asked for together`() {
        val p = Pockets(Stack("lamp", 4))
        assertFalse(HandIn(p).run(listOf(Action.TakeItem("lamp", 4), Action.TakeItem("lamp", 1))))
        assertEquals(4, p.count("lamp"))
    }

    @Test
    fun `a reward that can't be made leaves the items where they are`() {
        val p = Pockets(Stack("dust", 3)).apply { unknown = setOf("writ") }
        assertFalse(HandIn(p).run(evidence))
        assertEquals(3, p.count("dust"))
        assertEquals(0, p.count("mead"))
        assertTrue(p.flags.isEmpty())
        assertEquals(1, p.problems.size)
    }

    @Test
    fun `items gone while they are being taken put the rest back`() {
        val p = Pockets(Stack("dust", 3), Stack("bread", 2))
        p.stolen = { p.slots.removeAll { it.item == "bread" }; p.stolen = null }
        assertFalse(HandIn(p).run(listOf(Action.TakeItem("dust", 3), Action.TakeItem("bread", 2), Action.SetFlag("q_done", true))))
        assertEquals(3, p.count("dust"))
        assertTrue(p.flags.isEmpty())
    }

    @Test
    fun `a reward or a reputation that breaks later doesn't undo the quest or the other rewards`() {
        val p = Pockets(Stack("dust", 3)).apply { breaks = setOf("rep", "mead") }
        assertTrue(HandIn(p).run(evidence))
        assertTrue("q_lie_done" in p.flags)
        assertEquals(25, p.count("writ"))
        assertEquals(2, p.problems.size)
    }

    @Test
    fun `an economy that says no leaves items and coins alone`() {
        val fee = listOf(Action.TakeItem("dust", 1), Action.TakeItem("coin", 5), Action.SetFlag("q_done", true))
        val p = Pockets(Stack("dust", 1)).apply { coins = 5; economy = false }
        assertFalse(HandIn(p).run(fee))
        assertEquals(1 to 5, p.count("dust") to p.coins)

        val refused = Pockets(Stack("dust", 1)).apply { coins = 5; breaks = setOf("money") }
        assertFalse(HandIn(refused).run(fee + Action.Money("coin", "gold", 1)))
        assertEquals(1 to 5, refused.count("dust") to refused.coins)
        assertTrue(refused.flags.isEmpty())
    }

    @Test
    fun `finds the hand-ins that took the items and never finished`() {
        val d = Dialogue.read("Trandon", Fields(JsonParser.parseString("""{"entries": [{"node": "hi"}], "nodes": {
            "hi": {"text": "Hi", "options": [{"id": "yes", "text": "Yes", "do": [{"type": "flag", "flag": "x_q_lie_taken"}]}]},
            "paid": {"text": "Lovely", "options": [{"id": "pay", "text": "There", "once": true,
                "if": [{"type": "has", "item": "dust", "amount": 3}],
                "do": [{"type": "take", "item": "dust", "amount": 3}, {"type": "item", "item": "mead"}, {"type": "flag", "flag": "x_q_lie_done"}]}]}}}""").asJsonObject, "dialogue", Findings()))
        fun stuck(picked: Boolean, vararg flags: String) = HandIn.stuck(d, { picked && it == "pay" }, { it in flags }).map { it.id }
        assertEquals(listOf("pay"), stuck(true, "x_q_lie_taken"))
        assertEquals(emptyList(), stuck(true, "x_q_lie_taken", "x_q_lie_done"))
        assertEquals(emptyList(), stuck(false, "x_q_lie_taken"))
        assertEquals(emptyList(), stuck(true))
    }
}
