package com.danidipp.sneakynpcs.shop

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.NoOpInventoryTransactionLogger
import com.danidipp.sneakynpcs.api.ShopPurchaseEvent
import com.danidipp.sneakynpcs.money.FakeEconomy
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.GOLD
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.shop.ShopTransactionService.PurchaseResult
import com.sneakyeconomy.api.Account
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.bukkit.Material
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.inventory.ItemStack
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.entity.PlayerMock

/** Gossip Girl's past issues: paid like any offer, asked for again at the click, and never charged without a paper. */
class BackIssuePurchaseTest {
    private class Shelf(var now: LiveWare?) : BackIssues {
        override fun count() = if (now == null) 0 else 1
        override fun page(from: Int, count: Int) = listOfNotNull(now)
        override fun find(id: String) = now?.takeIf { it.id == id }
    }

    private val eco = FakeEconomy()
    private val npc = NPC("CindilynLotus", "Cindilyn Lotus", style = "cindilynlotus")
    private lateinit var player: PlayerMock
    private lateinit var wallet: Account
    private lateinit var service: ShopTransactionService

    private fun issue(gold: Int, soldOut: Boolean = false) = LiveWare("abc", ItemStack(Material.PAPER), ShopPrice("gold", gold), soldOut)

    @BeforeTest
    fun setUp() {
        player = MockBukkit.mock().addPlayer()
        val character = UUID.randomUUID()
        eco.online(player.uniqueId, character)
        wallet = Account.wallet(character)
        eco.set(wallet, 10 * GOLD)
        service = ShopTransactionService(
            NpcMoney(eco, eco, eco), BalanceService(), RequirementService(), NpcWalletService(FakeEconomy.COIN),
            ShopItemStockService(), NoOpInventoryTransactionLogger,
        )
    }

    @AfterTest
    fun tearDown() = MockBukkit.unmock()

    private fun papers() = player.inventory.contents.filterNotNull().filter { it.type == Material.PAPER }.sumOf { it.amount }

    private fun refused(shelf: Shelf, shown: LiveWare) {
        assertIs<PurchaseResult.Failure>(service.purchaseLive(player, npc, shelf, shown))
        assertEquals(10 * GOLD, eco.get(wallet), "nothing is charged")
        assertEquals(0, papers())
    }

    @Test
    fun `one click is one paper at its price`() {
        val events = mutableListOf<ShopPurchaseEvent>()
        MockBukkit.getMock()!!.pluginManager.registerEvents(object : Listener {
            @EventHandler fun on(e: ShopPurchaseEvent) { events += e }
        }, MockBukkit.createMockPlugin())
        assertIs<PurchaseResult.Success>(service.purchaseLive(player, npc, Shelf(issue(4)), issue(4)))
        assertEquals(6 * GOLD, eco.get(wallet))
        assertEquals(1, papers())
        assertEquals(BackIssues.ITEM_ID to 1, events.single().let { it.shopItemId to it.quantity })
    }

    @Test
    fun `what changed since the page was drawn is not sold`() {
        refused(Shelf(issue(8)), issue(4))              // a new issue came out
        refused(Shelf(issue(4, soldOut = true)), issue(4)) // a new day began
        refused(Shelf(null), issue(4))                  // it was taken back
    }

    @Test
    fun `without the money or the room nothing moves`() {
        refused(Shelf(issue(1_000_000)), issue(1_000_000))
        for (slot in 0 until player.inventory.size) player.inventory.setItem(slot, ItemStack(Material.STONE, 64))
        refused(Shelf(issue(4)), issue(4))
    }

    @Test
    fun `without SneakyGossipGirl there is nothing`() {
        val none = SneakyGossipGirlBackIssues()
        assertEquals(0, none.count())
        assertTrue(none.page(0, 36).isEmpty())
        assertNull(none.find("abc"))
    }

    @Test
    fun `an answer that isn't an issue with a price is left out`() {
        val good = mapOf("id" to "abc", "item" to ItemStack(Material.PAPER), "unit" to "silver", "amount" to 5, "soldOut" to false)
        val read = assertNotNull(SneakyGossipGirlBackIssues.read(good))
        assertEquals(ShopPrice("silver", 5), read.price)
        assertFalse(read.soldOut)
        for (key in listOf("id", "item", "unit", "amount")) assertNull(SneakyGossipGirlBackIssues.read(good - key), key)
        assertNull(SneakyGossipGirlBackIssues.read(good + ("amount" to 0)))
        assertTrue(assertNotNull(SneakyGossipGirlBackIssues.read(good - "soldOut")).soldOut, "unknown is not for sale")
    }
}
