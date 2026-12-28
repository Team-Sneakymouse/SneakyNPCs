package com.danidipp.sneakynpcs.shop

import com.danidipp.sneakynpcs.menus.ShopMenuItem
import com.sneakyitems.util.magicitems.MagicItem
import org.bukkit.Material
import org.bukkit.inventory.ItemStack
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.mockbukkit.mockbukkit.MockBukkit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class BulkPricingTest {
    @BeforeEach
    fun setUp() {
        MockBukkit.mock()
    }

    @AfterEach
    fun tearDown() = MockBukkit.unmock()

    private fun offer(item: String, price: ShopPrice, regular: ShopPrice? = null) =
        ShopMenuItem(item, MagicItem(ItemStack(Material.STONE), null), "shop/$item", false, emptyList(), price, regular, limits = null)

    private val deed by lazy { offer("item-deed-brickton", ShopPrice("gold", 100)) }

    private fun apply(offers: List<ShopMenuItem>, rank: () -> Int) = BulkPricing.apply(offers, offers + deed, rank)

    @Test
    fun `only a shop with one district's deed sells District Blocks`() {
        val bed = offer("item-block-red_bed", ShopPrice("gold", 1))
        assertEquals(setOf("item-block-red_bed"), BulkPricing.districtBlocks(listOf(bed, deed, offer("item-bread", ShopPrice("gold", 1)))))
        assertEquals(emptySet(), BulkPricing.districtBlocks(listOf(bed)))
        val property = listOf(bed, deed, offer("item-deed-grove", ShopPrice("gold", 100)))
        assertEquals(emptySet(), BulkPricing.districtBlocks(property))
        assertSame(property, BulkPricing.apply(property, property) { error("the rank isn't asked for") })
    }

    @Test
    fun `a percent a rank comes off District Blocks and nothing else`() {
        val block = offer("item-block-brickton_bricks", ShopPrice("silver", 2))
        val bread = offer("item-bread", ShopPrice("silver", 2))
        val (cheap, same) = apply(listOf(block, bread)) { 1 }
        assertEquals(ShopPrice("penny", 99), cheap.price)
        assertEquals(ShopPrice("penny", 100), cheap.regularPrice)
        assertEquals("shop/item-block-brickton_bricks", cheap.stockEntryId)
        assertSame(bread, same)
        assertEquals(ShopPrice("penny", 50), apply(listOf(block)) { 50 }.single().price)
    }

    @Test
    fun `without the perk, or without a block on the shelf, the offers stay as they are`() {
        val blocks = listOf(offer("item-block-oak_sign", ShopPrice("gold", 1)))
        assertSame(blocks, apply(blocks) { 0 })
        val food = listOf(offer("item-bread", ShopPrice("gold", 1)))
        assertSame(food, apply(food) { error("the rank isn't asked for") })
    }

    @Test
    fun `it comes on top of the shop's own discount, whose full price stays struck through`() {
        assertEquals(
            ShopPrice("penny", 3375) to ShopPrice("penny", 5000),
            BulkPricing.reduced(ShopPrice("silver", 75), ShopPrice("gold", 2), 10),
        )
    }

    @Test
    fun `never free, never dearer, and other currencies keep their unit`() {
        assertEquals(ShopPrice("penny", 1) to null, BulkPricing.reduced(ShopPrice("penny", 1), null, 50))
        assertEquals(ShopPrice("gold", 0) to null, BulkPricing.reduced(ShopPrice("gold", 0), null, 50))
        assertEquals(ShopPrice("holywrit", 5) to ShopPrice("holywrit", 10), BulkPricing.reduced(ShopPrice("holywrit", 10), null, 50))
        // too much for an Int of pennies: whole gold
        assertEquals(ShopPrice("gold", 900_000) to ShopPrice("gold", 1_000_000), BulkPricing.reduced(ShopPrice("gold", 1_000_000), null, 10))
    }

    @Test
    fun `no SneakyLeveling means no rank`() {
        val server = org.bukkit.Bukkit.getServer() as org.mockbukkit.mockbukkit.ServerMock
        assertEquals(0, SneakyLevelingBulkPricingRank().of(server.addPlayer()))
        assertNull(server.pluginManager.getPlugin("SneakyLeveling"))
    }
}
