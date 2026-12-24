package com.danidipp.sneakynpcs.screens3

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Npc3ListTest {
    @Test
    fun `every picture and name leads to its own thing`() {
        for (i in 0 until Npc3List.PER_PAGE) {
            val (item, words) = Npc3List.slots(i)
            (words + item).forEach { assertEquals(i, Npc3List.indexOf(it), "slot $it") }
        }
        listOf(4, Npc3List.BACK, Npc3List.PREV, Npc3List.NEXT, 53).forEach { assertNull(Npc3List.indexOf(it)) }
    }

    @Test
    fun pages() = assertEquals(listOf(1, 1, 2, 2, 3), listOf(0, 10, 11, 20, 21).map(Npc3List::pages))

    @Test
    fun `a long name takes two lines that fit`() {
        assertEquals(listOf("Red"), Npc3Text.lines("Red", 51))
        assertEquals(listOf("Unlimited", "Breadsticks"), Npc3Text.lines("Unlimited Breadsticks", 51))
        val cut = Npc3Text.lines("Extraordinarilylongword Another Endless Name", 51)
        assertTrue(cut.size == 2 && cut.all { Npc3Text.width(it) <= 51 && it.endsWith("..") }, "$cut")
    }
}
