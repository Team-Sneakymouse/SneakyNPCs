package com.danidipp.sneakynpcs.shop

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.NoOpInventoryTransactionLogger
import com.danidipp.sneakynpcs.NpcWalletConfig
import com.danidipp.sneakynpcs.PlayerData
import com.danidipp.sneakynpcs.menus.ShopMenuItem
import com.danidipp.sneakynpcs.money.FakeEconomy
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.GOLD
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.shop.ShopTransactionService.PurchaseResult
import com.sneakyeconomy.api.Account
import com.sneakyitems.util.magicitems.MagicItem
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.entity.PlayerMock

/** Dragon Coin items: one paid unlock, or a present that unlocks nothing for its buyer. */
class DragonCoinPurchaseTest {
    private class Unlocks : DragonCoinUnlocks {
        override var available = true
        val toys = mutableSetOf<String>()
        override fun isAccountItem(itemId: String) = itemId in toys
        val unlocked = mutableSetOf<String>()
        val gifts = mutableSetOf<String>()
        override fun has(player: Player, itemId: String) = itemId in unlocked
        override fun unlock(player: Player, itemId: String) = unlocked.add(itemId).also { if (it) player.inventory.addItem(ItemStack(Material.STICK)) }
        override fun openItems(player: Player) = Unit
        override fun newGift(buyer: Player, itemId: String) = "gift-$itemId".also { gifts += it }
        override fun cancelGift(giftId: String) { gifts -= giftId }
    }

    private class Wrap(var works: Boolean = true) : GiftWrap by NoGiftWrap {
        var inside: ItemStack? = null
        override fun wrap(buyer: Player, item: ItemStack, tag: GiftTag, giftId: String): ItemStack? {
            inside = item
            return if (works) ItemStack(Material.PAPER) else null
        }
    }

    private val eco = FakeEconomy()
    private val dc = Unlocks()
    private val wrap = Wrap()
    private val npc = NPC("merchant", "Merchant", style = "merchant", wallet = NpcWalletConfig("gold", 10L, 60L, 1L))
    private val data = PlayerData(UUID.randomUUID(), mutableSetOf(), mutableMapOf(), mutableMapOf(), mutableMapOf())
    private val tag = GiftTag("red", "Jimmy", "Santa")
    private lateinit var player: PlayerMock
    private lateinit var wallet: Account
    private lateinit var offer: ShopMenuItem
    private lateinit var service: ShopTransactionService

    @BeforeTest
    fun setUp() {
        player = MockBukkit.mock().addPlayer()
        val character = UUID.randomUUID()
        eco.online(player.uniqueId, character)
        wallet = Account.wallet(character)
        eco.set(wallet, 10 * GOLD)
        val stack = ItemStack(Material.STICK).apply {
            editPersistentDataContainer { it.set(NamespacedKey("magicspells", DragonCoinUnlocks.MARKER), PersistentDataType.STRING, "true") }
        }
        offer = ShopMenuItem("pen", MagicItem(stack, null), "entry", false, emptyList(), ShopPrice("gold", 4), limits = null)
        service = ShopTransactionService(
            NpcMoney(eco, eco, eco), BalanceService(), RequirementService(), NpcWalletService(FakeEconomy.COIN),
            ShopItemStockService(), NoOpInventoryTransactionLogger, NoCreditCards, dc, wrap,
        )
    }

    @AfterTest
    fun tearDown() = MockBukkit.unmock()

    private fun carried(material: Material) = player.inventory.contents.filterNotNull().filter { it.type == material }.sumOf { it.amount }

    @Test
    fun `it is bought once, however many are asked for`() {
        assertEquals(1, assertIs<PurchaseResult.Success>(service.purchase(player, data, npc, offer, 64)).deliveredQuantity)
        assertEquals(6 * GOLD, eco.get(wallet))
        assertEquals(1, carried(Material.STICK), "only SneakyDragonCoins' copy")
        assertIs<PurchaseResult.Failure>(service.purchase(player, data, npc, offer, 1))
        assertEquals(6 * GOLD, eco.get(wallet), "an owned one costs nothing more")
    }

    @Test
    fun `without the money nothing is unlocked and no gift is left`() {
        eco.set(wallet, 3 * GOLD)
        assertIs<PurchaseResult.Failure>(service.purchase(player, data, npc, offer, 1))
        assertIs<PurchaseResult.Failure>(service.purchaseGift(player, data, npc, offer, tag))
        assertTrue(dc.unlocked.isEmpty() && dc.gifts.isEmpty())
        assertTrue(player.inventory.isEmpty)
    }

    @Test
    fun `a gift is paid and unlocks nothing for the buyer`() {
        assertIs<PurchaseResult.Success>(service.purchaseGift(player, data, npc, offer, tag))
        assertEquals(6 * GOLD, eco.get(wallet))
        assertEquals(setOf("gift-pen"), dc.gifts)
        assertTrue(dc.unlocked.isEmpty())
        assertEquals(1, carried(Material.PAPER))
        assertEquals(0, carried(Material.STICK))
    }

    @Test
    fun `a present that can't be made, or has no room, costs nothing`() {
        wrap.works = false
        assertIs<PurchaseResult.Failure>(service.purchaseGift(player, data, npc, offer, tag))
        assertTrue(dc.gifts.isEmpty())
        wrap.works = true
        for (slot in 0 until player.inventory.size) player.inventory.setItem(slot, ItemStack(Material.STONE, 64))
        assertIs<PurchaseResult.Failure>(service.purchaseGift(player, data, npc, offer, tag))
        assertEquals(10 * GOLD, eco.get(wallet))
    }

    /** An unmarked toy for 20 of the 100 Dragon Coins in the bank. */
    private fun toy() = ShopMenuItem("toy-stackit", MagicItem(ItemStack(Material.STICK), null), "toy", false, emptyList(), ShopPrice("dragoncoins", 20), limits = null)
        .also { eco.set(Account.bank(player.uniqueId), 100, FakeEconomy.DRAGON_COINS) }

    private fun coins() = eco.get(Account.bank(player.uniqueId), FakeEconomy.DRAGON_COINS)

    @Test
    fun `a toy is unlocked once, or given as a present that holds no second one`() {
        val toy = toy()
        dc.toys += toy.itemId
        assertIs<PurchaseResult.Success>(service.purchase(player, data, npc, toy, 5))
        assertEquals(setOf("toy-stackit"), dc.unlocked)
        assertEquals(80, coins())
        assertIs<PurchaseResult.Failure>(service.purchase(player, data, npc, toy, 1))
        assertIs<PurchaseResult.Success>(service.purchaseGift(player, data, npc, toy, tag))
        assertTrue(DragonCoinUnlocks.isMarked(wrap.inside), "the present gives the unlock, not the item in it")
        assertTrue(!DragonCoinUnlocks.isMarked(toy.magicItem.itemStack), "the offer itself is untouched")
        assertEquals(60, coins())
    }

    @Test
    fun `a toy nobody can unlock is never sold as a plain item`() {
        val toy = toy()
        assertIs<PurchaseResult.Failure>(service.purchase(player, data, npc, toy, 1))
        assertIs<PurchaseResult.Failure>(service.purchaseGift(player, data, npc, toy, tag))
        assertEquals(100, coins())
        assertTrue(player.inventory.isEmpty)
    }

    @Test
    fun `nothing is sold while the unlocks can't be read`() {
        dc.available = false
        assertIs<PurchaseResult.Failure>(service.purchase(player, data, npc, offer, 1))
        assertIs<PurchaseResult.Failure>(service.purchaseGift(player, data, npc, offer, tag))
        assertEquals(10 * GOLD, eco.get(wallet))
    }
}
