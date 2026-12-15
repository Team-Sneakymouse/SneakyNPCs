package com.danidipp.sneakynpcs.screens3

import com.danidipp.sneakynpcs.shop.ShopPrice
import kotlin.test.Test
import kotlin.test.assertEquals

class JarOffersTest {
    @Test
    fun `the Home Yule Log leads Mr Chapeau's Christmas shop only`() {
        val offer = JarOffers.firstIn("mrchapeau", "shop2").single()
        assertEquals("item-sneakyyule-home-log", offer.itemId)
        assertEquals(ShopPrice("gold", 1555), offer.price)
        assertEquals(emptyList(), JarOffers.firstIn("MrChapeau", "shop"))
        assertEquals(emptyList(), JarOffers.firstIn("CarlTheKobold", "shop2"))
    }

    @Test
    fun `the lead item goes first once and the rest keep their order`() {
        assertEquals(listOf("log", "a", "b"), JarOffers.lead(listOf("a", "b"), { it == "log" }) { "log" })
        assertEquals(listOf("log", "a", "b"), JarOffers.lead(listOf("a", "log", "b"), { it == "log" }) { error("the yml's entry wins") })
        assertEquals(listOf("a", "b"), JarOffers.lead(listOf("a", "b"), { it == "log" }) { null })
    }
}
