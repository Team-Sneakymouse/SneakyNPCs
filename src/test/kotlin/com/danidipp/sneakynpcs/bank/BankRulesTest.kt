package com.danidipp.sneakynpcs.bank

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BankRulesTest {
    @Test
    fun `wallet step cycles through the steps and wraps`() {
        assertEquals(10, BankRules.cycleStep(1, 1))
        assertEquals(1, BankRules.cycleStep(100_000, 1))
        assertEquals(100_000, BankRules.cycleStep(1, -1))
        assertEquals(1, BankRules.cycleStep(7, 1))
    }

    @Test
    fun `withdrawals are limited by request, balance and space`() {
        assertEquals(1, BankRules.withdrawCount(requested = 1, balance = 5_000, value = 1_000, space = 64))
        assertEquals(5, BankRules.withdrawCount(requested = 99, balance = 5_999, value = 1_000, space = 64))
        assertEquals(2, BankRules.withdrawCount(requested = 99, balance = 5_999, value = 1_000, space = 2))
        assertEquals(0, BankRules.withdrawCount(requested = 99, balance = 999, value = 1_000, space = 64))
    }

    @Test
    fun `note item ids map back to their coin`() {
        val (coin, note) = BankRules.noteByItemId("item-silverNote100k")!!
        assertEquals("silver", coin.unitId)
        assertEquals("100k", note.label)
        assertNull(BankRules.noteByItemId("item-curlyCheck"))
    }

    @Test
    fun `a coin deposit makes only the sound and a note deposit says what it was worth`() {
        assertNull(BankRules.depositMessage("money-gold", 5))
        assertEquals("You deposited 2,000 Gold into your bank account!", BankRules.depositMessage("item-goldNote1k", 2_000))
    }

    @Test
    fun `the bank's messages keep main's wording`() {
        assertEquals("You don't have any Pennies on you.", BankRules.nothingToDeposit("money-penny"))
        assertEquals("You don't have a 10k Silver note.", BankRules.nothingToDeposit("item-silverNote10k"))
        assertEquals("You don't have any Gold in the bank.", BankRules.tooLittleInBank("money-gold", 1))
        assertEquals("You need 1,000,000 Gold in the bank for that note.", BankRules.tooLittleInBank("item-goldNote1m", 1_000_000))
        assertEquals(
            "You deposited 12 Pennies, 1,000 Gold.",
            BankRules.depositEverythingMessage(mapOf(BankRules.PENNY to 12L, BankRules.SILVER to 0L, BankRules.GOLD to 1_000L)),
        )
    }

    @Test
    fun `the bank takes every coin and note of the economy's coin currency`() {
        assertEquals(15, BankRules.CASH_ITEMS.size)
        assertTrue("money-penny" in BankRules.CASH_ITEMS && "item-goldNote1m" in BankRules.CASH_ITEMS)
    }
}
