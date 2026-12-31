package com.danidipp.sneakynpcs.shop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReputationBarTest {

    private fun bar(reputation: Double, vararg needs: Double) =
        ReputationBar(reputation, needs.map { listOf(ReputationShopRequirement(it)) } + listOf(emptyList()))

    @Test
    fun `up to Confidant it runs to 100 and names the next rank`() {
        val bar = bar(62.5, 100.0, 300.0)
        assertEquals("62 / 100", bar.count)
        assertEquals("38 more to become Confidant", bar.next)
        assertEquals(0.625, bar.fill)
    }

    @Test
    fun `a Confidant sees how far the next offer is`() {
        val bar = bar(267.0, 500.0, 300.0, 200.0)
        assertEquals("267 / 300", bar.count)
        assertEquals("33 more for new wares", bar.next)
        assertEquals(0.89, bar.fill, 1e-9)
        assertEquals("300 / 500", bar(300.0, 300.0, 500.0).count)
        assertEquals("1 more for new wares", bar(299.5, 300.0).next)
    }

    @Test
    fun `with everything open it's full and only counts`() {
        val bar = bar(1540.0, 300.0, 500.0)
        assertEquals("1,540", bar.count)
        assertEquals(1.0, bar.fill)
        assertNull(bar.next)
        assertEquals("100", bar(100.0).count)
    }

    @Test
    fun `hidden offers aren't given away, and an offer opens at the higher of two amounts`() {
        val hidden = listOf(ReputationShopRequirement(300.0, hideOffer = true))
        val two = listOf(ReputationShopRequirement(150.0), ReputationShopRequirement(400.0))
        assertEquals("267 / 400", ReputationBar(267.0, listOf(hidden, two)).count)
    }
}
