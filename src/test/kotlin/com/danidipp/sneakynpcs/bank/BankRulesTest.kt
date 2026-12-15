package com.danidipp.sneakynpcs.bank

import com.danidipp.sneakynpcs.money.FakeEconomy
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.COIN
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.GOLD
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.gold
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BankRulesTest {
    private val eco = FakeEconomy()

    private fun read(text: String) = BankRules.readAmount(text, COIN) { eco.parse(it).orElse(null) }

    @Test
    fun `a bare whole number is gold, with or without thousands commas`() {
        assertEquals(TypedAmount.Of(gold(500)), read("500"))
        assertEquals(TypedAmount.Of(gold(1_000)), read(" 1,000 "))
        assertEquals(TypedAmount.Of(gold(1_234_567)), read("1,234,567"))
    }

    @Test
    fun `all is everything the source holds`() {
        assertEquals(TypedAmount.All, read("all"))
        assertEquals(TypedAmount.All, read(" ALL "))
    }

    @Test
    fun `mixed amounts are read by the economy`() {
        assertEquals(TypedAmount.Of(COIN.amount(2 * GOLD + 30 * 50)), read("2g 30s"))
        assertEquals(TypedAmount.Of(gold(5)), read("5 gold"))
        assertEquals(TypedAmount.Of(COIN.amount(3 * 50 + 10), BankRules.SILVER), read("3 silver, 10 pennies"))
    }

    @Test
    fun `the notes are those of the largest unit typed, and gold for a bare number`() {
        assertEquals(TypedAmount.Of(COIN.amount(1_000 * 50), BankRules.SILVER), read("1000s"))
        assertEquals(TypedAmount.Of(COIN.amount(1_000 * 50), BankRules.SILVER), read("1,000s"))
        assertEquals(TypedAmount.Of(COIN.amount(1_000 * 50), BankRules.SILVER), read("1,000 silver"))
        assertEquals(BankRules.PENNY, (read("3000 pennies") as TypedAmount.Of).notes)
        assertEquals(BankRules.SILVER, (read("1000s 20p") as TypedAmount.Of).notes)
        assertEquals(BankRules.GOLD, (read("2g 30s") as TypedAmount.Of).notes)
        assertEquals(BankRules.GOLD, (read("5000") as TypedAmount.Of).notes)
    }

    @Test
    fun `silver and penny notes come out for the whole thousands of their coin`() {
        val silver = BankRules.notesWithdrawal(COIN.amount(2_345 * 50), BankRules.SILVER, 50, { eco.faceValue(it).orElse(null) }, eco::coinsFor)!!
        assertEquals(mapOf("item-silverNote1k" to 2, "money-gold" to 6, "money-silver" to 45), silver.first)
        val penny = BankRules.notesWithdrawal(COIN.amount(10_000), BankRules.PENNY, 1, { eco.faceValue(it).orElse(null) }, eco::coinsFor)!!
        assertEquals(mapOf("item-pennyNote10k" to 1), penny.first)
        assertNull(BankRules.notesWithdrawal(COIN.amount(999 * 50), BankRules.SILVER, 50, { eco.faceValue(it).orElse(null) }, eco::coinsFor))
    }

    @Test
    fun `anything unreadable, zero, negative or another currency moves nothing`() {
        for (text in listOf("", "lots", "1.5k", "0", "0 gold", "-5", "-5 gold", "1,00", "150 dragoncoins", "99999999999999999999")) {
            assertEquals(TypedAmount.Unreadable, read(text), "'$text'")
        }
    }

    @Test
    fun `the whole thousands of gold come out as the fewest gold notes, the rest as coins`() {
        val notes = BankRules.GOLD.notes.map { it to eco.faceValue(it).get().amount() }
        val (items, rest) = BankRules.coinNotes(gold(1_234_567).plus(COIN.amount(60)), GOLD, notes)!!
        assertEquals(
            mapOf("item-goldNote1m" to 1, "item-goldNote100k" to 2, "item-goldNote10k" to 3, "item-goldNote1k" to 4),
            items,
        )
        assertEquals(gold(567).plus(COIN.amount(60)), rest)

        val (exact, none) = BankRules.coinNotes(gold(2_000), GOLD, notes)!!
        assertEquals(mapOf("item-goldNote1k" to 2), exact)
        assertEquals(COIN.zero(), none)
    }

    @Test
    fun `bank notes start at a thousand gold`() {
        val notes = BankRules.GOLD.notes.map { it to eco.faceValue(it).get().amount() }
        assertNull(BankRules.coinNotes(gold(999).plus(COIN.amount(2_499)), GOLD, notes))
    }

    @Test
    fun `a withdrawal as notes hands out the notes and the fewest coins for the rest`() {
        val (items, rest) = BankRules.notesWithdrawal(gold(3_005).plus(COIN.amount(51)), BankRules.GOLD, GOLD, { eco.faceValue(it).orElse(null) }, eco::coinsFor)!!
        assertEquals(mapOf("item-goldNote1k" to 3, "money-gold" to 5, "money-silver" to 1, "money-penny" to 1), items)
        assertEquals(gold(5).plus(COIN.amount(51)), rest)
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
    fun `deposit everything keeps main's wording`() {
        assertEquals(
            "You deposited 12 Pennies, 1,000 Gold.",
            BankRules.depositEverythingMessage(mapOf(BankRules.PENNY to 12L, BankRules.SILVER to 0L, BankRules.GOLD to 1_000L)),
        )
    }

    @Test
    fun `the bank takes every coin and note of the economy's coin currency`() {
        assertEquals(eco.cash(COIN).map { it.itemId() }.toSet(), BankRules.CASH_ITEMS.toSet())
        assertEquals(BankRules.GOLD, BankRules.coinOf("item-goldNote10k"))
        assertNull(BankRules.coinOf("item-curlyCheck"))
    }
}
