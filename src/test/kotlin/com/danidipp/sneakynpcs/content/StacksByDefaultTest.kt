package com.danidipp.sneakynpcs.content

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StacksByDefaultTest {
    @Test
    fun signsFencesGatesAndTrapdoorsSellByTheStack() {
        for (block in listOf("cherry_sign", "cherry_hanging_sign", "spruce_fence_gate", "nether_brick_fence", "jungle_fence", "mangrove_trapdoor"))
            assertTrue(stacksByDefault("item-block-$block"), block)
    }

    @Test
    fun otherThingsStayOneAtATime() {
        for (item in listOf("item-block-cherry_door", "item-block-purpur_block", "item-deed-sticky", "item-stop_sign"))
            assertFalse(stacksByDefault(item), item)
    }
}
