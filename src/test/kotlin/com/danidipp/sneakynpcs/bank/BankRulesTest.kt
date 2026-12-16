package com.danidipp.sneakynpcs.bank

import com.danidipp.sneakynpcs.money.FakeEconomy
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.COIN
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BankRulesTest {
    private val eco = FakeEconomy()

    @Test
    fun `items fit by topping up their stacks first, then taking empty slots`() {
        val max = mapOf("money-gold" to 99, "item-goldNote1k" to 64)
        val full = List(36) { Stack(null, 1) }
        assertFalse(BankRules.fits(full, mapOf("money-gold" to 1), max))
        assertTrue(BankRules.fits(full, emptyMap(), max))

        val oneGap = List(35) { Stack(null, 1) } + listOf<Stack?>(null)
        assertTrue(BankRules.fits(oneGap, mapOf("money-gold" to 99), max))
        assertFalse(BankRules.fits(oneGap, mapOf("money-gold" to 100), max))
        // the two items can't share the one empty slot
        assertFalse(BankRules.fits(oneGap, mapOf("money-gold" to 1, "item-goldNote1k" to 1), max))

        val topUp = List(35) { Stack(null, 1) } + listOf(Stack("money-gold", 90))
        assertTrue(BankRules.fits(topUp, mapOf("money-gold" to 9), max))
        assertFalse(BankRules.fits(topUp, mapOf("money-gold" to 10), max))
    }

    @Test
    fun `the counter takes every coin and note of the economy's coin currency, and nothing else`() {
        assertEquals(eco.cash(COIN).map { it.itemId() }.toSet(), BankRules.CASH_ITEMS)
    }

    @Test
    fun `every picture is worth what its column says`() {
        val columns = listOf(1L, 10L, 100L, 1_000L, 10_000L, 100_000L, 1_000_000L)
        assertEquals(listOf("1", "10", "100", "1k", "10k", "100k", "1m"), BankRules.LABELS)
        for (row in BankRules.ROWS) {
            assertEquals(BankRules.LABELS, row.offers.map { it.label })
            assertEquals(columns.map { eco.price(row.unitId, it).get() }, row.offers.map { eco.faceValue(it.itemId).get().times(it.count.toLong()) })
        }
    }
}
