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
    fun `a node shown again after a refused answer pays and runs nothing`() {
        var paid = false
        var ran = false
        assertTrue(TalkCosts.enter(TalkCosts.Entry.SHOW, mapOf("money-gold" to 1), { paid = true; true }) { ran = true })
        assertFalse(paid)
        assertFalse(ran)
    }

    @Test
    fun `a node whose own cost is refused can't be shown`() {
        var ran = false
        assertFalse(TalkCosts.enter(TalkCosts.Entry.RUN, mapOf("money-gold" to 1), { false }) { ran = true })
        assertFalse(ran)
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
