package com.danidipp.sneakynpcs

import com.danidipp.sneakynpcs.shop.ShopPrice
import com.danidipp.sneakynpcs.shop.ShopSale
import com.danidipp.sneakynpcs.shop.applyTo
import com.danidipp.sneakynpcs.shop.salePercentOff
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ShopSaleTest {
    private val serializer = PlainTextComponentSerializer.plainText()
    private val regular = ShopPrice(currencyId = "gold", amount = 100)

    @Test
    fun `percent sale takes that much off in the same currency`() {
        assertEquals(ShopPrice("gold", 75), ShopSale.PercentOff(25).applyTo(regular))
        assertEquals(ShopPrice("gold", 0), ShopSale.PercentOff(100).applyTo(regular))
    }

    @Test
    fun `percent sale rounds halves down but never to free`() {
        // 3 at 50% off is 1.5 -> 1
        assertEquals(1, ShopSale.PercentOff(50).applyTo(ShopPrice("gold", 3)).amount)
        // 7 at 30% off is 4.9 -> 5
        assertEquals(5, ShopSale.PercentOff(30).applyTo(ShopPrice("gold", 7)).amount)
        // 1 at 90% off would round to 0; only 100% makes it free
        assertEquals(1, ShopSale.PercentOff(90).applyTo(ShopPrice("gold", 1)).amount)
    }

    @Test
    fun `fixed sale price replaces the amount`() {
        assertEquals(ShopPrice("gold", 40), ShopSale.FixedPrice(40).applyTo(regular))
    }

    @Test
    fun `percent off tag is rounded`() {
        assertEquals(25, salePercentOff(regular, ShopPrice("gold", 75)))
        assertEquals(33, salePercentOff(ShopPrice("gold", 3), ShopPrice("gold", 2)))
        assertNull(salePercentOff(ShopPrice("gold", 0), ShopPrice("gold", 0)))
    }

    @Test
    fun `sale config parses percent and price`() {
        assertEquals(ShopSale.PercentOff(25), parseShopSaleConfig(mapOf("percent" to 25), "s", regular).first)
        assertEquals(ShopSale.FixedPrice(40), parseShopSaleConfig(mapOf("price" to 40), "s", regular).first)
        assertEquals(ShopSale.FixedPrice(0), parseShopSaleConfig(mapOf("price" to 0), "s", regular).first)
    }

    @Test
    fun `sale config rejects bad values`() {
        fun errors(raw: Any?) = parseShopSaleConfig(raw, "s", regular).let { (sale, errs) ->
            assertNull(sale)
            errs.map(serializer::serialize)
        }
        assertEquals(listOf(" - s: Must be an object with percent or price"), errors(25))
        assertEquals(listOf(" - s: Missing percent or price"), errors(emptyMap<String, Any>()))
        assertEquals(listOf(" - s: Set percent or price, not both"), errors(mapOf("percent" to 10, "price" to 5)))
        assertEquals(listOf(" - s.percent: Must be between 1 and 100 (got 0)"), errors(mapOf("percent" to 0)))
        assertEquals(listOf(" - s.percent: Must be between 1 and 100 (got 150)"), errors(mapOf("percent" to 150)))
        assertEquals(listOf(" - s.percent: Must be a whole number"), errors(mapOf("percent" to "25%")))
        assertEquals(
            listOf(" - s.price: Must be >= 0 and below the regular price 100 (got 100)"),
            errors(mapOf("price" to 100)),
        )
        assertEquals(
            listOf(" - s: Unknown sale keys amount", " - s: Missing percent or price"),
            errors(mapOf("amount" to 5)),
        )
    }
}
