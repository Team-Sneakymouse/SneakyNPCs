package com.danidipp.sneakynpcs.shop

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.NoOpInventoryTransactionLogger
import com.danidipp.sneakynpcs.NpcWalletConfig
import com.danidipp.sneakynpcs.PlayerData
import com.danidipp.sneakynpcs.menus.ShopMenuItem
import com.danidipp.sneakynpcs.money.FakeEconomy
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.DRAGON_COINS
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.GOLD
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.shop.ShopTransactionService.PurchaseResult
import com.sneakyeconomy.api.Account
import com.sneakyeconomy.api.Charge
import com.sneakyitems.util.magicitems.MagicItem
import com.sneakyvariables.api.Scope
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import net.kyori.adventure.text.Component
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.entity.PlayerMock

/** The switch that closes the Dragon Coin shops: nothing priced in Dragon Coins is sold, and everything else is. */
class DragonCoinShopsTest {
    private class Unlocks : DragonCoinUnlocks {
        override val available = true
        val unlocked = mutableSetOf<String>()
        var gifts = 0
        override fun has(player: Player, itemId: String) = itemId in unlocked
        override fun unlock(player: Player, itemId: String) = unlocked.add(itemId)
        override fun openItems(player: Player) = Unit
        override fun newGift(buyer: Player, itemId: String) = "gift-$itemId".also { gifts++ }
        override fun cancelGift(giftId: String) = Unit
    }

    /** MockBukkit has no effectiveName, which the receipt needs: a test that calls it is skipped, not failed. */
    private class Ware : ItemStack(Material.STICK) {
        override fun effectiveName(): Component = Component.text("Stick")
    }

    private object Wrap : GiftWrap by NoGiftWrap {
        override fun wrap(buyer: Player, item: ItemStack, tag: GiftTag, giftId: String) = ItemStack(Material.PAPER)
    }

    private val globals = FakeGlobals()
    private val shops = DragonCoinShops { globals }
    private val eco = FakeEconomy()
    private val dc = Unlocks()
    private val npc = NPC("merchant", "Merchant", style = "merchant", wallet = NpcWalletConfig("gold", 10L, 60L, 1L))
    private val data = PlayerData(UUID.randomUUID(), mutableSetOf(), mutableMapOf(), mutableMapOf(), mutableMapOf())
    private val tag = GiftTag("red", "Jimmy", "Santa")
    private lateinit var player: PlayerMock
    private lateinit var wallet: Account
    private lateinit var bank: Account
    private lateinit var service: ShopTransactionService

    @BeforeTest
    fun setUp() {
        player = MockBukkit.mock().addPlayer()
        val character = UUID.randomUUID()
        eco.online(player.uniqueId, character)
        wallet = Account.wallet(character)
        bank = Account.bank(player.uniqueId)
        eco.set(wallet, 10 * GOLD)
        eco.set(bank, 100, DRAGON_COINS)
        service = ShopTransactionService(
            NpcMoney(eco, eco, eco), BalanceService(), RequirementService(), NpcWalletService(FakeEconomy.COIN),
            ShopItemStockService(), NoOpInventoryTransactionLogger, NoCreditCards, dc, Wrap, isClosed = shops::closes,
        )
    }

    @AfterTest
    fun tearDown() = MockBukkit.unmock()

    private fun offer(currency: String, amount: Int, marked: Boolean = false): ShopMenuItem {
        val stack = Ware()
        if (marked) stack.editPersistentDataContainer { it.set(NamespacedKey("magicspells", DragonCoinUnlocks.MARKER), PersistentDataType.STRING, "true") }
        return ShopMenuItem("$currency-$marked", MagicItem(stack, null), "entry", false, emptyList(), ShopPrice(currency, amount), limits = null)
    }

    private fun assertClosed(result: PurchaseResult) = assertEquals(DragonCoinShops.CLOSED, assertIs<PurchaseResult.Failure>(result).message)

    @Test
    fun `while they are off nothing is sold for Dragon Coins and no coins are taken`() {
        // the offers are from before it was switched off, as in a window that was already open
        val plain = offer("dragoncoins", 20)
        val item = offer("dragoncoins", 20, marked = true)
        shops.set(false)
        assertClosed(service.purchase(player, data, npc, plain, 1))
        assertClosed(service.purchase(player, data, npc, item, 1))
        assertClosed(service.purchaseGift(player, data, npc, item, tag))
        assertEquals(DragonCoinShops.CLOSED, service.charge(player, ShopPrice("dragoncoins", 20), Charge.Purchase("Merchant", "Shirt")).failure)
        assertEquals(100, eco.get(bank, DRAGON_COINS))
        assertTrue(player.inventory.isEmpty && dc.unlocked.isEmpty())
        assertEquals(0, dc.gifts, "no present is made")
    }

    @Test
    fun `while they are off everything in other money is sold`() {
        shops.set(false)
        assertIs<PurchaseResult.Success>(service.purchase(player, data, npc, offer("gold", 1), 1))
        assertIs<PurchaseResult.Success>(service.purchase(player, data, npc, offer("gold", 1, marked = true), 1))
        assertNull(service.charge(player, ShopPrice("gold", 1), Charge.Purchase("Merchant", "Shirt")).failure)
        assertEquals(7 * GOLD, eco.get(wallet))
    }

    @Test
    fun `they are on by default, and again once switched back on`() {
        assertIs<PurchaseResult.Success>(service.purchase(player, data, npc, offer("dragoncoins", 20), 1))
        shops.set(false)
        shops.set(true)
        assertIs<PurchaseResult.Success>(service.purchaseGift(player, data, npc, offer("dragoncoins", 20, marked = true), tag))
        assertEquals(60, eco.get(bank, DRAGON_COINS))
    }

    @Test
    fun `the state is a stored global value, so it is still there after a restart`() {
        assertTrue(shops.set(false))
        assertFalse(DragonCoinShops { globals }.open, "a new switch on the same values")
        assertEquals(setOf(DragonCoinShops.DEFINITION.name()), globals.numbers.keys)
        assertTrue(DragonCoinShops.DEFINITION.persistent())
        assertEquals(Scope.GLOBAL, DragonCoinShops.DEFINITION.scope())
        assertEquals(0.0, DragonCoinShops.DEFINITION.defaultNumber(), "0 is open")
    }

    @Test
    fun `a write that isn't taken is reported`() {
        globals.works = false
        assertFalse(shops.set(false))
        assertTrue(shops.open)
    }
}
