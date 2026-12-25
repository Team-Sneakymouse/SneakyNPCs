package com.danidipp.sneakynpcs.shop

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.NoOpInventoryTransactionLogger
import com.danidipp.sneakynpcs.NpcWalletConfig
import com.danidipp.sneakynpcs.PlayerData
import com.danidipp.sneakynpcs.ShopItemLimitConfig
import com.danidipp.sneakynpcs.api.ShopPurchaseEvent
import com.danidipp.sneakynpcs.menus.ShopMenuItem
import com.danidipp.sneakynpcs.money.FakeEconomy
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.GOLD
import com.danidipp.sneakynpcs.money.NpcMoney
import com.sneakyeconomy.api.Account
import com.sneakyeconomy.api.Charge
import com.sneakyeconomy.api.Counter
import com.sneakyitems.util.magicitems.MagicItem
import java.util.UUID
import net.kyori.adventure.text.Component
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import org.bukkit.Material
import org.bukkit.entity.Item
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.inventory.ItemStack
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.entity.PlayerMock

/** What a buyer ends up with when the change of a broken coin lands in the slot the purchase needed. */
class PurchaseDeliveryTest {
    private val eco = FakeEconomy()
    private val stock = ShopItemStockService()
    private val npc = NPC("merchant", "Merchant", style = "merchant", wallet = NpcWalletConfig("gold", 10L, 60L, 1L))
    private val data = PlayerData(UUID.randomUUID(), mutableSetOf(), mutableMapOf(), mutableMapOf(), mutableMapOf())
    private val limits = ShopItemLimitConfig(100, 0L, 0)
    private lateinit var player: PlayerMock
    private lateinit var wallet: Account

    @BeforeTest
    fun setUp() {
        player = MockBukkit.mock().addPlayer()
        val character = UUID.randomUUID()
        eco.online(player.uniqueId, character)
        wallet = Account.wallet(character)
        eco.set(wallet, 10 * GOLD)
        // every slot but one; armour and off-hand too, as the mock's addItem would use them (the server's doesn't)
        for (slot in 1 until player.inventory.size) player.inventory.setItem(slot, ItemStack(Material.STONE, 64))
    }

    @AfterTest
    fun tearDown() = MockBukkit.unmock()

    /** The economy's counter, whose payment also puts [change] into the inventory. */
    private fun counter(change: ItemStack) = object : Counter by eco {
        override fun charge(charge: Charge): Counter.Paid = eco.charge(charge).also { player.inventory.addItem(change) }
    }

    private fun service(change: ItemStack, cards: CreditCardPayments = NoCreditCards) = ShopTransactionService(
        NpcMoney(eco, counter(change), eco), BalanceService(), RequirementService(), NpcWalletService(FakeEconomy.COIN),
        stock, NoOpInventoryTransactionLogger, cards,
    )

    private fun offer(material: Material) =
        ShopMenuItem("thing", MagicItem(ItemStack(material), null), "entry", false, emptyList(), ShopPrice("gold", 1), limits = limits)

    private fun carried(material: Material) = player.inventory.contents.filterNotNull().filter { it.type == material }.sumOf { it.amount }
    private fun dropped() = player.world.getEntitiesByClass(Item::class.java).map { it.itemStack }

    @Test
    fun `an item the change left no room for lands at the buyer's feet`() {
        val result = service(ItemStack(Material.GOLD_NUGGET, 5)).purchase(player, data, npc, offer(Material.APPLE), 3)

        assertEquals(3, assertIs<ShopTransactionService.PurchaseResult.Success>(result).deliveredQuantity)
        assertEquals(7 * GOLD, eco.get(wallet))
        assertEquals(listOf(Material.APPLE to 3), dropped().map { it.type to it.amount })
        assertEquals(97, stock.getRemainingQuantity(data, npc.id, "entry", limits))
    }

    @Test
    fun `Bulk Pricing charges the reduced price to the penny`() {
        // MockBukkit has no effectiveName, which a purchase tells the bank as its name
        val stone = object : ItemStack(Material.STONE) {
            override fun effectiveName() = Component.text("Stone")
        }
        val block = offer(Material.STONE).copy(magicItem = MagicItem(stone, null), itemId = "item-block-stone", price = ShopPrice("silver", 2))
        val reduced = BulkPricing.apply(listOf(block), listOf(block, block.copy(itemId = "item-deed-grove"))) { 1 }.single()
        assertIs<ShopTransactionService.PurchaseResult.Success>(service(ItemStack(Material.GOLD_NUGGET)).purchase(player, data, npc, reduced, 3))
        assertEquals(10 * GOLD - 3 * 99, eco.get(wallet))
    }

    @Test
    fun `what fits stays in the inventory and only the rest is dropped, in stacks of a legal size`() {
        for (slot in 1..2) player.inventory.setItem(slot, null)
        val result = service(ItemStack(Material.GOLD_NUGGET, 128)).purchase(player, data, npc, offer(Material.DIAMOND_SWORD), 3)

        assertIs<ShopTransactionService.PurchaseResult.Success>(result)
        assertEquals(1, carried(Material.DIAMOND_SWORD))
        assertEquals(listOf(1, 1), dropped().map { it.amount })
    }

    @Test
    fun `a purchase that fits drops nothing`() {
        player.inventory.setItem(1, null)
        val result = service(ItemStack(Material.GOLD_NUGGET, 5)).purchase(player, data, npc, offer(Material.APPLE), 3)

        assertIs<ShopTransactionService.PurchaseResult.Success>(result)
        assertEquals(3, carried(Material.APPLE))
        assertEquals(emptyList(), dropped())
    }

    @Test
    fun `a card purchase that doesn't fit is taken back and credited`() {
        var owed = 0L
        val cards = object : CreditCardPayments {
            override fun charge(player: Player, gold: Long): String {
                owed += gold
                player.inventory.setItem(0, ItemStack(Material.APPLE, 63))
                return "pony"
            }
            override fun refund(player: Player, cardId: String, gold: Long) { owed -= gold }
            override fun cardName(cardId: String) = cardId
        }
        val result = service(ItemStack(Material.GOLD_NUGGET), cards).purchase(player, data, npc, offer(Material.APPLE), 3)

        assertIs<ShopTransactionService.PurchaseResult.Failure>(result)
        assertEquals(0, owed)
        assertEquals(63, carried(Material.APPLE))
        assertEquals(emptyList(), dropped())
        assertEquals(10 * GOLD, eco.get(wallet))
    }

    private fun heard(): MutableList<ShopPurchaseEvent> {
        val events = mutableListOf<ShopPurchaseEvent>()
        MockBukkit.getOrCreateMock().pluginManager.registerEvents(object : Listener {
            @EventHandler fun on(event: ShopPurchaseEvent) { events += event }
        }, MockBukkit.createMockPlugin())
        return events
    }

    @Test
    fun `a purchase tells listeners the slots it landed in, merged ones with only what was added`() {
        player.inventory.setItem(1, ItemStack(Material.APPLE, 60))
        player.inventory.setItem(2, null)
        val events = heard()

        service(ItemStack(Material.GOLD_NUGGET, 5)).purchase(player, data, npc, offer(Material.APPLE), 6)

        val event = events.single()
        assertEquals(player, event.player)
        assertEquals("merchant", event.npcId)
        assertEquals("thing", event.shopItemId)
        assertEquals(Material.APPLE, event.item.type)
        assertEquals(6, event.quantity)
        assertEquals(mapOf(1 to 4, 2 to 2), event.slots)
        assertEquals(64, player.inventory.getItem(1)?.amount)
        assertEquals(2, player.inventory.getItem(2)?.amount)
    }

    @Test
    fun `a purchase that fails or is taken back tells no listener`() {
        val events = heard()
        val cards = object : CreditCardPayments {
            override fun charge(player: Player, gold: Long): String {
                player.inventory.setItem(0, ItemStack(Material.APPLE, 63))
                return "pony"
            }
            override fun refund(player: Player, cardId: String, gold: Long) = Unit
            override fun cardName(cardId: String) = cardId
        }
        service(ItemStack(Material.GOLD_NUGGET), cards).purchase(player, data, npc, offer(Material.APPLE), 3)
        eco.set(wallet, 0L)
        service(ItemStack(Material.GOLD_NUGGET)).purchase(player, data, npc, offer(Material.APPLE), 3)

        assertEquals(emptyList(), events)
    }
}
