package com.danidipp.sneakynpcs.bank

import com.danidipp.sneakynpcs.money.FakeEconomy
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.COIN
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.GOLD
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.gold
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BankRulesTest {
    private val eco = FakeEconomy()

    private fun read(text: String) = BankRules.readAmount(text, COIN) { eco.parse(it).orElse(null) }

    @Test
    fun `an amount typed is gold, all, or what the economy reads`() {
        assertEquals(TypedAmount.Of(gold(500)), read("500"))
        assertEquals(TypedAmount.Of(gold(1_234_567)), read(" 1,234,567 "))
        assertEquals(TypedAmount.All, read(" ALL "))
        assertEquals(TypedAmount.Of(COIN.amount(2 * GOLD + 30 * 50)), read("2g 30s"))
        assertEquals(TypedAmount.Of(COIN.amount(3 * 50 + 10)), read("3 silver, 10 pennies"))
    }

    @Test
    fun `a number may be in thousands or millions`() {
        for (text in listOf("100k g", "100k", "100K gold", "100 k g", "100kg", "0.1m g")) {
            assertEquals(TypedAmount.Of(gold(100_000)), read(text), "'$text'")
        }
        assertEquals(TypedAmount.Of(gold(1_000_000)), read("1M g"))
        assertEquals(TypedAmount.Of(gold(1_000_000)), read("1,000k"))
        assertEquals(TypedAmount.Of(gold(1_500)), read("1.5k"))
        assertEquals(TypedAmount.Of(COIN.amount(2_000 * GOLD + 30_000 * 50)), read("2k g 30k s"))
    }

    @Test
    fun `anything unreadable, zero, negative or another currency moves nothing`() {
        for (text in listOf("", "lots", "1.5", "1.5 gold", "1.2345k", "1.2.3k", "1,00k g", "5k3g", "k", "k g", "0k", "-5k g", "5k dragoncoins", "99999999999999999m", "0", "0 gold", "-5", "-5 gold", "1,00", "150 dragoncoins", "99999999999999999999")) {
            assertEquals(TypedAmount.Unreadable, read(text), "'$text'")
        }
    }

    @Test
    fun `a note counts in its own coin`() {
        fun words(itemId: String, units: Long) = Coins(BankRules.rowOf(itemId)!!, units).words
        assertEquals("1,000 pennies", words("item-pennyNote1k", 1_000))
        assertEquals("99,000 pennies", words("item-pennyNote1k", 99_000)) // a stack
        assertEquals("1 penny", words("money-penny", 1))
        assertEquals("10,000 silver", words("item-silverNote10k", 10_000))
        assertEquals("1,000,000 gold", words("item-goldNote1m", 1_000_000))
    }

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
    fun `a shift-click takes a stack, or what the money and the room allow`() {
        val empty = List<Stack?>(36) { null }
        fun size(funds: Long, slots: List<Stack?> = empty) = BankRules.stackSize("money-silver", funds, 50, slots, 99)
        assertEquals(99, size(1_000_000))
        assertEquals(99, size(99 * 50))
        assertEquals(98, size(99 * 50 - 1))
        assertEquals(1, size(0)) // refused for the money
        val full = List(35) { Stack(null, 1) }
        assertEquals(9, size(1_000_000, full + Stack("money-silver", 90)))
        assertEquals(1, size(1_000_000, full + Stack("money-gold", 1))) // refused for the room
        for (slots in listOf(empty, full + Stack("money-silver", 90), full + null)) {
            assertTrue(BankRules.fits(slots, mapOf("money-silver" to size(1_000_000, slots)), mapOf("money-silver" to 99)))
        }
    }

    @Test
    fun `the counter takes every coin and note of the economy's coin currency, and nothing else`() {
        assertEquals(eco.cash(COIN).map { it.itemId() }.toSet(), BankRules.CASH_ITEMS)
    }

    @Test
    fun `every picture is worth what its column says`() {
        val columns = listOf(1L, 1_000L, 10_000L, 100_000L, 1_000_000L)
        assertEquals(listOf("penny", "silver", "gold"), BankRules.ROWS.map { it.unitId })
        assertEquals(listOf("1", "1k", "10k", "100k", "1m"), BankRules.LABELS)
        for (row in BankRules.ROWS) {
            assertEquals(BankRules.LABELS, row.offers.map { it.label })
            assertEquals(columns.map { eco.price(row.unitId, it).get() }, row.offers.map { eco.faceValue(it.itemId).get() })
        }
    }
}
