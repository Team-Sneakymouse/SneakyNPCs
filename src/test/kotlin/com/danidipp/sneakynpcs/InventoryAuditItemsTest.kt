package com.danidipp.sneakynpcs

import kotlin.test.Test
import kotlin.test.assertEquals

class InventoryAuditItemsTest {
    @Test
    fun `the log gets every item taken, in stacks`() {
        assertEquals(listOf(64, 64, 64, 8), InventoryAuditItems.sizes(200, 64))
        assertEquals(emptyList(), InventoryAuditItems.sizes(0, 64))
    }
}
