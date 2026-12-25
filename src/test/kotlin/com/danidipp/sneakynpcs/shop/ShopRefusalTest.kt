package com.danidipp.sneakynpcs.shop

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.NoOpInventoryTransactionLogger
import com.danidipp.sneakynpcs.PlayerData
import com.danidipp.sneakynpcs.menus.ShopMenuItem
import com.danidipp.sneakynpcs.money.FakeEconomy
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.GOLD
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.shop.ShopTransactionService.PurchaseResult
import com.sneakyeconomy.api.Account
import com.sneakyitems.util.magicitems.MagicItem
import com.sneakyvariables.api.BlockPos
import com.sneakyvariables.api.BlockVariable
import com.sneakyvariables.api.OwnerRef
import com.sneakyvariables.api.VariableOwner
import java.time.LocalDate
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import net.kyori.adventure.text.Component
import org.bukkit.Material
import org.bukkit.inventory.ItemStack
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.entity.PlayerMock

/** Why an offer isn't sold: too little reputation, by its name, and the daily limit of an account. */
class ShopRefusalTest {
    /** MockBukkit has no effectiveName, which the receipt needs. */
    private class Egg(material: Material = Material.EGG) : ItemStack(material) {
        override fun effectiveName(): Component = Component.text("Egg")
        override fun clone(): ItemStack = Egg(type).also { it.amount = amount }
    }

    private class Kept(var loaded: Boolean = true) : VariableOwner {
        var text = ""
        override fun ref(): OwnerRef = OwnerRef.global()
        override fun isLoaded() = loaded
        override fun getString(name: String) = text.also { assertEquals(DailyPurchases.VARIABLE, name) }
        override fun setString(name: String, value: String) { text = value }
        override fun getNumber(name: String) = error("not used")
        override fun setNumber(name: String, value: Double) = error("not used")
        override fun add(name: String, delta: Double) = error("not used")
        override fun reset(name: String) = error("not used")
        override fun block(name: String, pos: BlockPos): BlockVariable = error("not used")
        override fun blocks(name: String): Map<BlockPos, Any> = error("not used")
        override fun values(): Map<String, Any> = error("not used")
    }

    private val eco = FakeEconomy()
    private val npc = NPC("professoroakley", "Professor Oakley", style = "professoroakley")
    private val kept = Kept()
    private var day = LocalDate.of(2026, 12, 25)
    private var level = 1.0
    private lateinit var player: PlayerMock
    private lateinit var wallet: Account
    private lateinit var service: ShopTransactionService

    @BeforeTest
    fun setUp() {
        player = MockBukkit.mock().addPlayer()
        wear()
        service = ShopTransactionService(
            NpcMoney(eco, eco, eco), BalanceService(), RequirementService { _, _ -> level }, NpcWalletService(FakeEconomy.COIN),
            ShopItemStockService(), NoOpInventoryTransactionLogger, dailyPurchases = DailyPurchases({ day }) { kept },
        )
    }

    @AfterTest
    fun tearDown() = MockBukkit.unmock()

    /** Puts a new character with 100 gold on. */
    private fun wear() {
        val character = UUID.randomUUID()
        eco.online(player.uniqueId, character)
        wallet = Account.wallet(character)
        eco.set(wallet, 100 * GOLD)
    }

    private fun data(reputation: Double = 0.0) = PlayerData(UUID.randomUUID(), mutableSetOf(), mutableMapOf(npc.id to reputation), mutableMapOf(), mutableMapOf())
    private fun needs(vararg requirements: ShopItemRequirement) =
        ShopMenuItem("egg", MagicItem(Egg(), null), "entry", false, requirements.toList(), ShopPrice("gold", 1), limits = null)
    private val eggs = DailyLimit(5, "eggs")
    private fun egg(id: String = "egg") =
        ShopMenuItem(id, MagicItem(Egg(), null), "shop/$id", true, emptyList(), ShopPrice("gold", 1), limits = null, daily = eggs)

    private fun buy(offer: ShopMenuItem, count: Int = 1, data: PlayerData = data()) = service.purchase(player, data, npc, offer, count)
    private fun carried() = player.inventory.contents.filterNotNull().filter { it.type == Material.EGG }.sumOf { it.amount }
    private fun refused(why: String, result: PurchaseResult) = assertEquals(why, assertIs<PurchaseResult.Failure>(result).message)

    @Test
    fun `too little reputation names the level needed and the one they have`() {
        eco.set(wallet, 0)   // no money either: reputation comes first
        refused("You need Friend reputation (50) with Professor Oakley. You're at Familiar (49).", buy(needs(ReputationShopRequirement(50.0)), data = data(49.9)))
        refused("You need Familiar reputation (10) with Professor Oakley. You're at Stranger (0).", buy(needs(ReputationShopRequirement(10.0)), data = data()))
        assertEquals(0, carried())
    }

    @Test
    fun `an amount between two levels is said as a number`() {
        // 120 is Confidant already, so "Confidant" would be no help
        refused("You need 300 reputation with Professor Oakley. You have 120.", buy(needs(ReputationShopRequirement(300.0)), data = data(120.0)))
        refused("You need 12.5 reputation with Professor Oakley. You have 12.", buy(needs(ReputationShopRequirement(12.5)), data = data(12.4)))
        assertEquals(listOf("Needs Confidant reputation (100)", "You're at Friend (62)"), ReputationGap(100.0, 62.0).lines())
        assertEquals(listOf("Needs 1,000 reputation", "You have 120"), ReputationGap(1000.0, 120.0).lines())
    }

    @Test
    fun `just enough reputation buys`() {
        assertIs<PurchaseResult.Success>(buy(needs(ReputationShopRequirement(50.0)), data = data(50.0)))
        assertEquals(99 * GOLD, eco.get(wallet))
    }

    @Test
    fun `with two requirements reputation is said first, and the higher one of two`() {
        val both = needs(VariableShopRequirement("skill", 3), ReputationShopRequirement(50.0))
        refused("You need Friend reputation (50) with Professor Oakley. You're at Stranger (3).", buy(both, data = data(3.0)))
        refused("You do not meet the requirements.", buy(both, data = data(50.0)))
        level = 3.0
        assertIs<PurchaseResult.Success>(buy(both, data = data(50.0)))
        val two = needs(ReputationShopRequirement(10.0), ReputationShopRequirement(100.0), ReputationShopRequirement(50.0))
        refused("You need Confidant reputation (100) with Professor Oakley. You're at Stranger (3).", buy(two, data = data(3.0)))
    }

    @Test
    fun `the levels are the ones of the hub`() {
        assertEquals(listOf("Stranger", "Stranger", "Familiar", "Friend", "Confidant", "Confidant"), listOf(0.0, 9.9, 10.0, 50.0, 100.0, 500.0).map { Standing.of(it).title })
        assertEquals(listOf(Standing.FAMILIAR, Standing.FRIEND, null), listOf(0.0, 10.0, 100.0).map { Standing.after(it) })
    }

    @Test
    fun `five eggs a day over every kind, for every character of the account`() {
        repeat(3) { assertIs<PurchaseResult.Success>(buy(egg())) }
        wear()
        // a stack is cut to what is left
        assertEquals(2, assertIs<PurchaseResult.Success>(buy(egg("rare"), 16)).deliveredQuantity)
        assertEquals(98 * GOLD, eco.get(wallet))
        for (count in listOf(1, 16)) for (kind in listOf("egg", "rare")) refused("You've bought your 5 eggs for today.", buy(egg(kind), count))
        assertEquals(98 * GOLD, eco.get(wallet), "nothing is charged")
        assertEquals(5, carried())
        assertEquals("2026-12-25|professoroakley/eggs=5", kept.text)
        // something else, and another NPC, count for themselves
        assertIs<PurchaseResult.Success>(buy(egg().copy(daily = DailyLimit(5, "hats"))))
        assertIs<PurchaseResult.Success>(service.purchase(player, data(), npc.copy(id = "other"), egg(), 1))
        day = day.plusDays(1)
        assertIs<PurchaseResult.Success>(buy(egg()))
        assertEquals("2026-12-26|professoroakley/eggs=1", kept.text)
    }

    @Test
    fun `a purchase that fails doesn't count, and one that can't be counted isn't sold`() {
        eco.set(wallet, 0)
        assertIs<PurchaseResult.Failure>(buy(egg()))
        assertEquals("", kept.text)
        eco.set(wallet, 100 * GOLD)
        kept.loaded = false
        refused(DailyPurchases.UNREADABLE, buy(egg()))
        assertEquals(100 * GOLD, eco.get(wallet))
        assertEquals(0, carried())
    }
}
