package com.danidipp.sneakynpcs.shop

import com.danidipp.sneakynpcs.HubRow
import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.NpcWalletConfig
import com.danidipp.sneakynpcs.RowAction
import com.danidipp.sneakynpcs.menus.ShopMenu
import com.danidipp.sneakynpcs.menus.ShopMenuItem
import com.sneakyitems.util.magicitems.MagicItem
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import org.bukkit.Material
import org.bukkit.inventory.ItemStack
import org.mockbukkit.mockbukkit.MockBukkit

class CurrentOfferTest {
    @BeforeTest fun setUp() { MockBukkit.mock() }
    @AfterTest fun tearDown() = MockBukkit.unmock()

    private fun offer(price: Int, entry: String = "entry") =
        ShopMenuItem("pen", MagicItem(ItemStack(Material.STICK), null), entry, false, emptyList(), ShopPrice("dragoncoins", price), limits = null)

    private fun npc(vararg offers: ShopMenuItem) = NPC("merchant", "Merchant", style = "merchant", wallet = NpcWalletConfig("gold", 10L, 60L, 1L),
        rows = listOf(HubRow("Wares", "", Material.CHEST, RowAction.Shop(ShopMenu("wares", offers.toList())))))

    @Test
    fun `the price and the offer are looked up again`() {
        val shown = offer(20)
        val now = offer(20)
        assertEquals(CurrentOffer.Same(now), CurrentOffer.of(npc(offer(5, "other"), now), shown))
        assertEquals(CurrentOffer.OtherPrice, CurrentOffer.of(npc(offer(25)), shown))
        assertEquals(CurrentOffer.Gone, CurrentOffer.of(npc(offer(20, "other")), shown))
        assertEquals(CurrentOffer.Gone, CurrentOffer.of(null, shown))
    }
}
