package com.danidipp.sneakynpcs

import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

class FriendlyPeasantTest {
    @Test
    fun `a gain is 1 percent bigger per rank`() {
        assertEquals(10.0, FriendlyPeasant.gain(10.0) { 0 })
        assertEquals(0.119, FriendlyPeasant.gain(0.119) { 0 })  // exactly: dialogue compares it
        assertEquals(10.1, FriendlyPeasant.gain(10.0) { 1 }, 1e-9)
        assertEquals(12.5, FriendlyPeasant.gain(10.0) { 25 }, 1e-9)
    }

    @Test
    fun `a loss stays as it is`() {
        assertEquals(-10.0, FriendlyPeasant.gain(-10.0) { fail("nobody asks for the rank") })
        assertEquals(0.0, FriendlyPeasant.gain(0.0) { fail("nobody asks for the rank") })
    }

    @Test
    fun `small gains add up instead of rounding away`() {
        val data = PlayerData(UUID.randomUUID(), mutableSetOf(), mutableMapOf(), mutableMapOf(), mutableMapOf())
        repeat(100) { data.addReputation("jacktimbers", FriendlyPeasant.gain(1.0) { 1 }) }
        assertEquals(101.0, data.getReputation("jacktimbers"), 1e-9)
    }
}
