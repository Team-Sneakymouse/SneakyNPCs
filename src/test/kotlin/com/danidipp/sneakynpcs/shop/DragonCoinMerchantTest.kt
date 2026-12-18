package com.danidipp.sneakynpcs.shop

import com.danidipp.sneakynpcs.shop.DragonCoinMerchant.Plan
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DragonCoinMerchantTest {
    @Test
    fun `the first one is bought, and only one`() {
        assertEquals(Plan.Buy, DragonCoinMerchant.plan(unlocked = false, leftToday = 5, requested = 64))
    }

    @Test
    fun `once unlocked they are free up to what is left today`() {
        assertEquals(Plan.Free(1), DragonCoinMerchant.plan(unlocked = true, leftToday = 4, requested = 1))
        assertEquals(Plan.Free(4), DragonCoinMerchant.plan(unlocked = true, leftToday = 4, requested = 64))
    }

    @Test
    fun `the sixth of the day is refused with come back tomorrow`() {
        assertEquals(Plan.Capped, DragonCoinMerchant.plan(unlocked = true, leftToday = 0, requested = 1))
        assert("come back tomorrow" in DragonCoinMerchant.CAP_LINE)
    }
}
