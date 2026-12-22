package com.danidipp.sneakynpcs.screens3

import com.danidipp.sneakynpcs.shop.ShopPrice
import kotlin.test.Test
import kotlin.test.assertEquals

class JarOffersTest {
    @Test
    fun `the feast then the Home Yule Log lead Mr Chapeau's Christmas shop only`() {
        val offers = JarOffers.firstIn("mrchapeau", "shop2")
        assertEquals(
            listOf(
                "turkey" to 1255,
                "plate" to 65,
                "cranberry" to 85,
                "gravy" to 85,
                "mash" to 95,
                "peas" to 75,
                "carrots" to 75,
                "stuffing" to 115,
                "roast_potatoes" to 105,
                "sprouts" to 75,
                "pigs_in_blankets" to 125,
                "yorkshire_puddings" to 105,
                "sweet_potato" to 105,
                "green_beans" to 95,
                "rolls" to 65,
            ).map { (id, gold) -> "item-sneakychristmas-feast-$id" to ShopPrice("gold", gold) },
            offers.dropLast(1).map { it.itemId to it.price },
        )
        val offer = offers.last()
        assertEquals("item-sneakyyule-home-log", offer.itemId)
        assertEquals(ShopPrice("gold", 1555), offer.price)
        assertEquals(listOf("item-sneakytoys-stim_clicky_pen", "item-sneakytoys-stim_pop_it", "item-sneakytoys-stim_slinky", "item-sneakytoys-army_man", "item-sneakytoys-plane_kit") + KEYBOARDS.map { "item-sneakykeyboards-${it.first}" } + LIGHTERS.map { "item-sneakydrugs-lighter-${it.first}" } + "item-sneakychristmas-dynamite_slingshot" + "item-breadstickBasket" + "item-princessFlip", JarOffers.firstIn("MrChapeau", "shop").map { it.itemId })
        assertEquals(emptyList(), JarOffers.firstIn("CarlTheKobold", "shop2"))
    }

    @Test
    fun `the Clicky Pen and Pop-It Pad lead Mr Chapeau's Magical Goods at 2,500 Dragon Coins, the Slinky at 4,500, the Army Man at 4,000, the Paper Airplane Kit at 3,000`() {
        val prices = JarOffers.firstIn("MrChapeau", "shop").filter { it.itemId.startsWith("item-sneakytoys-") }.associate { it.itemId to it.price }
        assertEquals(ShopPrice("dragoncoins", 2500), prices["item-sneakytoys-stim_clicky_pen"])
        assertEquals(ShopPrice("dragoncoins", 2500), prices["item-sneakytoys-stim_pop_it"])
        assertEquals(ShopPrice("dragoncoins", 4500), prices["item-sneakytoys-stim_slinky"])
        assertEquals(ShopPrice("dragoncoins", 4000), prices["item-sneakytoys-army_man"])
        assertEquals(ShopPrice("dragoncoins", 3000), prices["item-sneakytoys-plane_kit"])
    }

    @Test
    fun `Mr Chapeau sells the ten macro keyboards for Dragon Coins, cheapest first`() {
        val prices = JarOffers.firstIn("MrChapeau", "shop").filter { it.itemId.startsWith("item-sneakykeyboards-") }.map { it.itemId to it.price }
        assertEquals(KEYBOARDS.map { (id, coins) -> "item-sneakykeyboards-$id" to ShopPrice("dragoncoins", coins) }, prices)
    }

    @Test
    fun `Unlimited Breadsticks cost 500 Dragon Coins`() {
        val offer = JarOffers.firstIn("MrChapeau", "shop").single { it.itemId == "item-breadstickBasket" }
        assertEquals(ShopPrice("dragoncoins", 500), offer.price)
    }

    @Test
    fun `the Dynamite Slingshot costs 12,000 Dragon Coins`() {
        val offer = JarOffers.firstIn("MrChapeau", "shop").single { it.itemId == "item-sneakychristmas-dynamite_slingshot" }
        assertEquals(ShopPrice("dragoncoins", 12000), offer.price)
    }

    @Test
    fun `Mr Chapeau sells the eight flip-top lighters for Dragon Coins, cheapest first`() {
        val prices = JarOffers.firstIn("MrChapeau", "shop").filter { it.itemId.startsWith("item-sneakydrugs-lighter-") }.map { it.itemId to it.price }
        assertEquals(LIGHTERS.map { (id, coins) -> "item-sneakydrugs-lighter-$id" to ShopPrice("dragoncoins", coins) }, prices)
    }

    @Test
    fun `Mr Chapeau sells the Princess Flip for 55,555 Dragon Coins`() {
        val offer = JarOffers.firstIn("MrChapeau", "shop").single { it.itemId == "item-princessFlip" }
        assertEquals(ShopPrice("dragoncoins", 55555), offer.price)
    }

    @Test
    fun `the florist sells the garden goods in this order at Rob's prices`() {
        assertEquals(
            listOf("item-gardenPlotSmall" to 500, "item-gardenPlotMedium" to 12000, "item-gardenPlotLarge" to 87000, "item-wateringCan" to 300, "item-scythe" to 1000, "item-gardeningGuide" to 10),
            JarOffers.firstIn("JessebelleBellini", "shop").map { it.itemId to it.price.amount },
        )
        for (id in com.danidipp.sneakynpcs.ConfigManager.JAR_NPCS) {
            assertEquals(true, javaClass.getResource("/npc/$id.yml") != null, "$id.yml ships in the jar")
        }
    }

    @Test
    fun `the lead item goes first once and the rest keep their order`() {
        assertEquals(listOf("log", "a", "b"), JarOffers.lead(listOf("a", "b"), { it == "log" }) { "log" })
        assertEquals(listOf("log", "a", "b"), JarOffers.lead(listOf("a", "log", "b"), { it == "log" }) { error("the yml's entry wins") })
        assertEquals(listOf("a", "b"), JarOffers.lead(listOf("a", "b"), { it == "log" }) { null })
    }

    @Test
    fun `Ursa sells the kegs at Rob's prices, too dear to be sold back`() {
        val kegs = JarOffers.firstIn("UrsaArkadios", "shop").filter { it.itemId.startsWith("item-keg") }
        assertEquals(
            listOf("item-kegSmall" to 15_000, "item-kegMedium" to 150_000, "item-kegLarge" to 1_500_000),
            kegs.map { it.itemId to it.price.amount },
        )
        assertEquals(true, kegs.all { it.price.amount > com.danidipp.sneakynpcs.shop.ShopTransactionService.SELL_CAP_GOLD })
    }

    @Test
    fun `Ursa sells the Brewing Guide at its stored value`() {
        val guide = JarOffers.firstIn("UrsaArkadios", "shop").single { it.itemId == "item-brewingGuide" }
        assertEquals("silver" to 10, guide.price.currencyId to guide.price.amount)
    }

    @Test
    fun `Jessebelle sells the Gardening Guide`() {
        val guide = JarOffers.firstIn("JessebelleBellini", "shop").single { it.itemId == "item-gardeningGuide" }
        assertEquals("silver" to 10, guide.price.currencyId to guide.price.amount)
    }

    @Test
    fun `an NPC placed under an old id opens the renamed one`() {
        assertEquals("JessebelleBellini", com.danidipp.sneakynpcs.ConfigManager.currentId("posythistledown"))
        assertEquals("Carl", com.danidipp.sneakynpcs.ConfigManager.currentId("Carl"))
    }

    /** SneakyKeyboards' service/Keyboard.kt has the same prices. */
    private companion object {
        val LIGHTERS = listOf("waves" to 1500, "leopard" to 2000, "flames" to 2500, "kiss" to 3000, "lacka" to 3500, "ace" to 4000, "ankh" to 4500, "arcane" to 5500)
        val KEYBOARDS = listOf("office" to 1000, "beige" to 1250, "ghost" to 1500, "shadow" to 1800, "neon" to 2200, "carbon" to 2500, "midnight" to 3000, "rgb" to 3500, "obsidian" to 4000, "dip" to 18000)
    }
}
