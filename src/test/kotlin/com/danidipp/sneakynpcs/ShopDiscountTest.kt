package com.danidipp.sneakynpcs

import com.danidipp.sneakynpcs.shop.ShopDiscount
import com.danidipp.sneakynpcs.shop.ShopPrice
import com.danidipp.sneakynpcs.shop.applyTo
import com.danidipp.sneakynpcs.shop.discountPercentOff
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ShopDiscountTest {
    private val regular = ShopPrice(currencyId = "gold", amount = 100)

    @Test
    fun `percent discount takes that much off in the same currency`() {
        assertEquals(ShopPrice("gold", 75), ShopDiscount.PercentOff(25).applyTo(regular))
        assertEquals(ShopPrice("gold", 0), ShopDiscount.PercentOff(100).applyTo(regular))
    }

    @Test
    fun `percent discount rounds halves down but never to free`() {
        // 3 at 50% off is 1.5 -> 1
        assertEquals(1, ShopDiscount.PercentOff(50).applyTo(ShopPrice("gold", 3)).amount)
        // 7 at 30% off is 4.9 -> 5
        assertEquals(5, ShopDiscount.PercentOff(30).applyTo(ShopPrice("gold", 7)).amount)
        // 1 at 90% off would round to 0; only 100% makes it free
        assertEquals(1, ShopDiscount.PercentOff(90).applyTo(ShopPrice("gold", 1)).amount)
    }

    @Test
    fun `fixed discount price replaces the amount`() {
        assertEquals(ShopPrice("gold", 40), ShopDiscount.FixedPrice(40).applyTo(regular))
    }

    @Test
    fun `percent off tag is rounded and never shows 0`() {
        assertEquals(25, discountPercentOff(regular, ShopPrice("gold", 75)))
        assertEquals(33, discountPercentOff(ShopPrice("gold", 3), ShopPrice("gold", 2)))
        assertNull(discountPercentOff(ShopPrice("gold", 0), ShopPrice("gold", 0)))
        // 999 for 1000 is 0.1% off: no tag rather than "-0%"
        assertNull(discountPercentOff(ShopPrice("gold", 1000), ShopPrice("gold", 999)))
    }
}
