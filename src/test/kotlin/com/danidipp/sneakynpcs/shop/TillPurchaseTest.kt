package com.danidipp.sneakynpcs.shop

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.NoOpInventoryTransactionLogger
import com.danidipp.sneakynpcs.NpcWalletConfig
import com.danidipp.sneakynpcs.PlayerData
import com.danidipp.sneakynpcs.menus.BankMenu
import com.danidipp.sneakynpcs.menus.ShopMenuItem
import com.danidipp.sneakynpcs.money.FakeEconomy
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.GOLD
import com.danidipp.sneakynpcs.money.NpcMoney
import com.sneakyeconomy.api.Account
import com.sneakyitems.util.magicitems.MagicItem
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.entity.PlayerMock

/** Shops are money sinks (SneakyEconomy statement 48): what a player pays an NPC never goes into the NPC's till. */
class TillPurchaseTest {
    private val eco = FakeEconomy()
    private val tills = NpcWalletService(FakeEconomy.COIN)
    // restocks 1 gold an hour, far longer than the test runs
    private val npc = NPC("jimmy", "jimmy", false, NpcWalletConfig("gold", 100L, 3600L, 1L), BankMenu())
    private val data = PlayerData(UUID.randomUUID(), mutableSetOf(), mutableMapOf(), mutableMapOf(), mutableMapOf())
    private lateinit var player: PlayerMock

    @BeforeTest
    fun setUp() {
        player = MockBukkit.mock().addPlayer()
        val character = UUID.randomUUID()
        eco.online(player.uniqueId, character)
        eco.set(Account.wallet(character), 1000 * GOLD)
    }

    @AfterTest
    fun tearDown() = MockBukkit.unmock()

    private fun buy(cards: CreditCardPayments = NoCreditCards) {
        val service = ShopTransactionService(
            NpcMoney(eco, eco, eco), BalanceService(), RequirementService(), tills,
            ShopItemStockService(), NoOpInventoryTransactionLogger, cards,
        )
        val offer = ShopMenuItem("deed", MagicItem(ItemStack(Material.APPLE), null), "entry", false, emptyList(), ShopPrice("gold", 50), limits = null)
        assertIs<ShopTransactionService.PurchaseResult.Success>(service.purchase(player, data, npc, offer, 3))
    }

    @Test
    fun `buying leaves an empty, a half full and a full till as it was`() {
        for (gold in listOf(0L, 40L, 100L)) {
            tills.setNativeWalletAmount(data, npc, gold)
            buy()
            assertEquals(gold * GOLD, tills.available(data, npc), "till of $gold gold")
        }
    }

    @Test
    fun `buying after a sale doesn't give the till back what the sale took`() {
        assertIs<NpcWalletService.SpendResult.Success>(tills.spendForSale(data, npc, 100 * GOLD))
        repeat(3) { buy() }
        assertEquals(0L, tills.available(data, npc))
    }

    @Test
    fun `buying on a card leaves the till as it was`() {
        tills.setNativeWalletAmount(data, npc, 0L)
        buy(object : CreditCardPayments {
            override fun charge(player: Player, gold: Long) = "pony"
            override fun refund(player: Player, cardId: String, gold: Long) = Unit
            override fun cardName(cardId: String) = cardId
        })
        assertEquals(0L, tills.available(data, npc))
    }
}
