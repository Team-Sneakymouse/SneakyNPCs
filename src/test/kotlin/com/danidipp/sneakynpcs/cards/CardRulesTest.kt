package com.danidipp.sneakynpcs.cards

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CardRulesTest {
    private val gold = 2500L

    @Test
    fun `a big purchase is 5 percent cheaper, from 1,000 up to 50,000 gold`() {
        assertEquals(0, CardRules.bigBuyCut(999 * gold, gold))
        assertEquals(50 * gold, CardRules.bigBuyCut(1_000 * gold, gold))
        assertEquals(2_500 * gold, CardRules.bigBuyCut(50_000 * gold, gold))
        assertEquals(0, CardRules.bigBuyCut(50_001 * gold, gold))
        assertEquals(50 * gold, CardRules.bigBuyCut(1_019 * gold, gold), "whole gold only")
    }

    @Test
    fun `what a sale pays on top comes out of the same till`() {
        assertEquals(20, CardRules.saleExtra(100, 20, 1_000))
        assertEquals(5, CardRules.saleExtra(100, 20, 105))
        assertEquals(0, CardRules.saleExtra(100, 20, 100))
        assertEquals(0, CardRules.saleExtra(100, 20, 50))
        assertEquals(0, CardRules.saleExtra(100, 0, 1_000))
    }

    @Test
    fun `a tab costs from 1 gold to the whole price`() {
        assertEquals(1, CardRules.payback(500, 0.0))
        assertEquals(500, CardRules.payback(500, 0.999999))
        assertEquals(1, CardRules.payback(1, 0.999999))
    }

    @Test
    fun `reputation counts one level higher, and not above the top`() {
        assertEquals(10.0, CardRules.oneHigher(3.0))
        assertEquals(50.0, CardRules.oneHigher(10.0))
        assertEquals(100.0, CardRules.oneHigher(99.0))
        assertEquals(120.0, CardRules.oneHigher(120.0))
    }

    @Test
    fun `dues are read back as they were written`() {
        val dues = listOf(Due(true, 12, 99), Due(true, 12, 99, "c0ffee-1"), Due(false, 350, 1_000))
        assertEquals(dues, Due.read(Due.write(dues)))
        assertEquals(emptyList(), Due.read(null))
        assertNull(Due.of("owed:-5:1"))
    }

    @Test
    fun `midnight is the next one of the Duel Disks' day`() {
        val now = 1_798_217_769_820L
        val midnight = CardRules.midnight(now)
        assertEquals(CardRules.today(now) + 1, CardRules.today(midnight))
        assertEquals(CardRules.today(now), CardRules.today(midnight - 1))
    }
}
