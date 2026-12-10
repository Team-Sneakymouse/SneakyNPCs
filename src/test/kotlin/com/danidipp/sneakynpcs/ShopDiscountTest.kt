package com.danidipp.sneakynpcs

import com.danidipp.sneakynpcs.shop.ShopDiscount
import com.danidipp.sneakynpcs.shop.ShopPrice
import com.danidipp.sneakynpcs.shop.applyTo
import com.danidipp.sneakynpcs.shop.discountPercentOff
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ShopDiscountTest {
    private val serializer = PlainTextComponentSerializer.plainText()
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

    @Test
    fun `discount config parses percent and price`() {
        assertEquals(ShopDiscount.PercentOff(25), parseShopDiscountConfig(mapOf("percent" to 25), "s", regular).first)
        assertEquals(ShopDiscount.FixedPrice(40), parseShopDiscountConfig(mapOf("price" to 40), "s", regular).first)
        assertEquals(ShopDiscount.FixedPrice(0), parseShopDiscountConfig(mapOf("price" to 0), "s", regular).first)
    }

    @Test
    fun `discount config rejects bad values`() {
        fun errors(raw: Any?, price: ShopPrice = regular) = parseShopDiscountConfig(raw, "s", price).let { (discount, errs) ->
            assertNull(discount)
            errs.map(serializer::serialize)
        }
        assertEquals(listOf(" - s: Must be an object with percent or price"), errors(25))
        assertEquals(listOf(" - s: Missing percent or price"), errors(emptyMap<String, Any>()))
        assertEquals(listOf(" - s: Set percent or price, not both"), errors(mapOf("percent" to 10, "price" to 5)))
        assertEquals(listOf(" - s.percent: Must be between 1 and 100 (got 0)"), errors(mapOf("percent" to 0)))
        assertEquals(listOf(" - s.percent: Must be between 1 and 100 (got 150)"), errors(mapOf("percent" to 150)))
        assertEquals(listOf(" - s.percent: Must be a whole number"), errors(mapOf("percent" to "25%")))
        assertEquals(
            listOf(" - s.percent: The regular price is 0, so there is nothing to take off"),
            errors(mapOf("percent" to 25), ShopPrice("gold", 0)),
        )
        assertEquals(
            listOf(" - s.price: Must be >= 0 and below the regular price 100 (got 100)"),
            errors(mapOf("price" to 100)),
        )
        assertEquals(
            listOf(" - s: Unknown discount keys amount", " - s: Missing percent or price"),
            errors(mapOf("amount" to 5)),
        )
    }

    @Test
    fun `an offer with a discount charges the reduced price and keeps the regular one to show`() {
        val (percent, percentErrors) = parseShopOfferPrices(mapOf("item" to "hat", "discount" to mapOf("percent" to 25)), "i", regular)
        assertEquals(emptyList(), percentErrors)
        assertEquals(ShopOfferPrices(charged = ShopPrice("gold", 75), regular = regular), percent)

        val (fixed, _) = parseShopOfferPrices(mapOf("item" to "hat", "discount" to mapOf("price" to 40)), "i", regular)
        assertEquals(ShopOfferPrices(charged = ShopPrice("gold", 40), regular = regular), fixed)

        val (none, _) = parseShopOfferPrices(mapOf("item" to "hat"), "i", regular)
        assertEquals(ShopOfferPrices(charged = regular, regular = null), none)
    }

    @Test
    fun `a discount key with no value fails like any bad value`() {
        val (prices, errors) = parseShopOfferPrices(mapOf("item" to "hat", "discount" to null), "i", regular)
        assertNull(prices)
        assertEquals(listOf(" - i.discount: Must be an object with percent or price"), errors.map(serializer::serialize))
    }
}
