package com.danidipp.sneakynpcs.talk

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TalkCostsTest {
    private val isCash: (String) -> Boolean = { it.startsWith("money-") || it == "item-goldbar" }

    @Test
    fun `a step's cash cost is its cash takes, summed, without once takes already done`() {
        val actions = listOf(
            Action.TakeItem("money-gold", 2),
            Action.TakeItem("item-goo", 3),
            Action.Once("a", Action.TakeItem("money-gold", 1)),
            Action.Once("b", Action.TakeItem("item-goldbar", 5)),
            Action.GiveItem("money-silver", 4),
        )
        assertEquals(mapOf("money-gold" to 3), TalkCosts.cash(actions, isCash) { it.key == "b" })
    }

    @Test
    fun `a refused cash cost runs nothing else of the step`() {
        var ran = false
        assertFalse(TalkCosts.step(mapOf("money-gold" to 1), { false }) { ran = true })
        assertFalse(ran)
        assertTrue(TalkCosts.step(mapOf("money-gold" to 1), { true }) { ran = true })
        assertTrue(ran)
    }

    @Test
    fun `a node's cash take asks for what is carried, up to the amount, and logs the shortfall`() {
        val asked = mutableListOf<Int>()
        assertEquals(listOf("Alex was 3 short of money-gold"), TalkCosts.takeCarried("Alex", "money-gold", 5, 2) { asked += it; null })
        assertEquals(emptyList(), TalkCosts.takeCarried("Alex", "money-gold", 2, 9) { asked += it; null })
        assertEquals(listOf(2, 2), asked)
        assertEquals(listOf("Alex was 1 short of money-gold"), TalkCosts.takeCarried("Alex", "money-gold", 1, 0) { error("nothing to take") })
    }

    @Test
    fun `a node's cash take the economy refuses is only logged, with who and how much`() {
        // lines for the log, not a refusal the node stops on: its other actions run after it as on main
        assertEquals(
            listOf("taking 4x money-gold from Alex was refused: You're short 1 gold.", "Alex was 4 short of money-gold"),
            TalkCosts.takeCarried("Alex", "money-gold", 4, 4) { "You're short 1 gold." },
        )
    }

    @Test
    fun `the typed money action loads without a warning and is what the warnings suggest`() {
        Dialogue.knowsUnit = { currency, unit -> (currency == "coin" && unit in setOf("penny", "silver", "gold")) || (currency != "coin" && currency == unit) }
        try {
            val json = """{"nodes":{"a":{"text":"hi","options":[{"id":"o","text":"Bye.","do":[
                {"type":"money","currency":"coin","unit":"gold","amount":5},
                {"type":"money","currency":"dragoncoins","amount":300}]}]}}}"""
            val d = Dialogue.parse("x", json.byteInputStream())
            assertEquals(listOf(Action.Money("gold", 5), Action.Money("dragoncoins", 300)), d.nodes["a"]!!.options.single().actions)
            assertEquals(emptyList(), d.warnings)

            val bad = """{"nodes":{"a":{"text":"hi","options":[{"id":"o","text":"Bye.","do":[
                {"type":"money","currency":"coin","amount":5}]}]}}}"""
            val warning = Dialogue.parse("x", bad.byteInputStream()).warnings.single()
            assertTrue("{\"type\": \"money\", \"currency\": \"coin\", \"unit\": \"gold\", \"amount\": 1}" in warning, warning)
        } finally {
            Dialogue.knowsUnit = { _, _ -> true }
        }
    }
}
