package com.danidipp.sneakynpcs.shop

import kotlin.test.Test
import kotlin.test.assertEquals

class PurchasedSlotsTest {
    @Test
    fun `items put into empty slots are reported per slot`() {
        assertEquals(mapOf(2 to 64, 3 to 36), PurchasedSlots.added(intArrayOf(5, 0, 0, 0), intArrayOf(5, 0, 64, 36)))
    }

    @Test
    fun `items merged into a partial stack report only what was added to it`() {
        assertEquals(mapOf(1 to 10), PurchasedSlots.added(intArrayOf(0, 54, 0), intArrayOf(0, 64, 0)))
    }

    @Test
    fun `a merge that overflows reports the topped-up stack and the new one`() {
        assertEquals(mapOf(0 to 4, 2 to 6), PurchasedSlots.added(intArrayOf(60, 0, 0), intArrayOf(64, 0, 6)))
    }

    @Test
    fun `an untouched inventory reports nothing`() {
        assertEquals(emptyMap(), PurchasedSlots.added(intArrayOf(1, 2, 0), intArrayOf(1, 2, 0)))
    }
}
