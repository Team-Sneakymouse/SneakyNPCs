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
    fun `dialogue commands that moved old money become economy actions, with one warning`() {
        Dialogue.isCash = isCash
        try {
            val json = """{"nodes":{"a":{"text":"hi","options":[{"id":"o","text":"Bye.","do":[
                {"type":"command","command":"ms variable modify bankGold %player% 2"},
                {"type":"command","command":"ms magicitem money-gold 3 %player%"},
                {"type":"command","command":"ms variable modify bankGold %player% *2"},
                {"type":"command","command":"say hi"}]}]}}}"""
            val d = Dialogue.parse("x", json.byteInputStream())
            assertEquals(
                listOf(Action.Money("bankGold", 2), Action.GiveItem("money-gold", 3), Action.Command("say hi", true)),
                d.nodes["a"]!!.options.single().actions,
            )
            assertEquals(1, d.warnings.count { it.startsWith("commands that moved old money") })
        } finally {
            Dialogue.isCash = { false }
        }
    }
}
