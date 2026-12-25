package com.danidipp.sneakynpcs.cards

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.NoOpInventoryTransactionLogger
import com.danidipp.sneakynpcs.NpcWalletConfig
import com.danidipp.sneakynpcs.PlayerData
import com.danidipp.sneakynpcs.menus.ShopMenuItem
import com.danidipp.sneakynpcs.money.FakeEconomy
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.GOLD
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.shop.BalanceService
import com.danidipp.sneakynpcs.shop.NpcWalletService
import com.danidipp.sneakynpcs.shop.RequirementService
import com.danidipp.sneakynpcs.shop.ShopItemStockService
import com.danidipp.sneakynpcs.shop.ShopPrice
import com.danidipp.sneakynpcs.shop.ShopTransactionService
import com.sneakyeconomy.api.Account
import com.sneakyeconomy.api.money.Money
import com.sneakyitems.util.magicitems.MagicItem
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import net.kyori.adventure.text.Component
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.entity.PlayerMock

/** What cards do to money at a shop, against a stand-in for the economy. */
class ShopCardsTest {
    private val eco = FakeEconomy()
    private val money = NpcMoney(eco, eco, eco)
    private val npc = NPC("carl", "Carl", style = "x", wallet = NpcWalletConfig("gold", 100L, 60L, 1L))
    private val data = PlayerData(UUID.randomUUID(), mutableSetOf(), mutableMapOf(), mutableMapOf(), mutableMapOf())
    private val cards = Cards()
    private val service = ShopTransactionService(money, BalanceService(), RequirementService(), NpcWalletService(FakeEconomy.COIN),
        ShopItemStockService(), NoOpInventoryTransactionLogger, contraband = { null }, cards = cards)
    private lateinit var player: PlayerMock
    private lateinit var wallet: Account

    private inner class Cards : ShopCards {
        var percent = 0
        var nothing = false
        var tab = false
        var off = 0L
        val told = mutableListOf<String>()
        override fun salePercent(player: Player) = percent
        override fun paysNothing(player: Player) = nothing
        override fun paidNothing(player: Player) { nothing = false; told += "nothing" }
        override fun tabTakes(player: Player, price: Money) = tab
        override fun onTab(player: Player, price: Money) { tab = false; told += "tab ${price.amount() / GOLD}" }
        override fun cut(player: Player, price: Money): Money? = if (off > 0) money.coin.amount(off) else null
        override fun bought(player: Player, cut: Money) { off = 0; told += "cut" }
    }

    @BeforeTest
    fun setUp() {
        player = MockBukkit.mock().addPlayer()
        val character = UUID.randomUUID()
        eco.online(player.uniqueId, character)
        wallet = Account.wallet(character)
        eco.set(wallet, 0)
    }

    @AfterTest
    fun tearDown() = MockBukkit.unmock()

    private fun bread(gold: Int) = ItemStack(Material.BREAD).apply {
        editMeta {
            it.persistentDataContainer.set(NamespacedKey("magicspells", "magicspellpermanentdata_store_value_currency"), PersistentDataType.STRING, "gold")
            it.persistentDataContainer.set(NamespacedKey("magicspells", "magicspellpermanentdata_store_value_amount"), PersistentDataType.STRING, "$gold")
        }
    }

    private fun sell(gold: Int) = service.sell(player, data, npc, bread(gold)) { }

    private fun offer(gold: Int): ShopMenuItem {
        val stone = object : ItemStack(Material.STONE) {
            override fun effectiveName() = Component.text("Stone")
        }
        return ShopMenuItem("thing", MagicItem(stone, null), "entry", false, emptyList(), ShopPrice("gold", gold), limits = null)
    }

    @Test
    fun `a card's extra comes out of the till and stops where the till ends`() {
        cards.percent = 50
        assertIs<ShopTransactionService.SellResult.Success>(sell(60))
        assertEquals(90 * GOLD, eco.get(wallet))
        assertIs<ShopTransactionService.SellResult.Success>(sell(10))
        assertEquals(100 * GOLD, eco.get(wallet))
        assertIs<ShopTransactionService.SellResult.Failure>(sell(1))
        assertEquals(100 * GOLD, eco.get(wallet))
    }

    @Test
    fun `the small print's first sale pays nothing, the next one again`() {
        cards.nothing = true
        assertIs<ShopTransactionService.SellResult.Success>(sell(5))
        assertEquals(0, eco.get(wallet))
        assertIs<ShopTransactionService.SellResult.Success>(sell(5))
        assertEquals(5 * GOLD, eco.get(wallet))
    }

    @Test
    fun `on the tab nothing is paid, and it is written down once`() {
        cards.tab = true
        val result = service.purchase(player, data, npc, offer(300), 1, onTab = true)
        assertEquals(true, assertIs<ShopTransactionService.PurchaseResult.Success>(result).onTab)
        assertEquals(listOf("tab 300"), cards.told)
        assertIs<ShopTransactionService.PurchaseResult.Failure>(service.purchase(player, data, npc, offer(300), 1, onTab = true))
        assertEquals(1, player.inventory.contents.filterNotNull().filter { it.type == Material.STONE }.sumOf { it.amount })
    }

    @Test
    fun `a cut is only used up by a purchase that went through`() {
        cards.off = 50 * GOLD
        assertIs<ShopTransactionService.PurchaseResult.Failure>(service.purchase(player, data, npc, offer(1_000), 1))
        assertEquals(50 * GOLD, cards.off)
        eco.set(wallet, 1_000 * GOLD)
        assertIs<ShopTransactionService.PurchaseResult.Success>(service.purchase(player, data, npc, offer(1_000), 1))
        assertEquals(50 * GOLD, eco.get(wallet))
        assertEquals(listOf("cut"), cards.told)
    }

    @Test
    fun `a debt takes the wallet first and the rest from the bank, and moves nothing when both are too small`() {
        eco.set(wallet, 10 * GOLD)
        eco.set(Account.bank(player.uniqueId), 5 * GOLD)
        assertIs<NpcMoney.Answer.Short>(money.cardDebt(player.uniqueId, money.coin.amount(100 * GOLD)))
        eco.set(Account.bank(player.uniqueId), 95 * GOLD)
        assertIs<NpcMoney.Answer.Done>(money.cardDebt(player.uniqueId, money.coin.amount(100 * GOLD)))
        assertEquals(5 * GOLD, eco.get(Account.bank(player.uniqueId)))
        assertEquals(0L, eco.get(wallet))
    }
}
