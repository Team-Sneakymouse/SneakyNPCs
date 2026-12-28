package com.danidipp.sneakynpcs.shop

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.NoOpInventoryTransactionLogger
import com.danidipp.sneakynpcs.money.FakeEconomy
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.GOLD
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.shop.ShopTransactionService.PurchaseResult
import com.sneakyeconomy.api.Account
import com.sneakyeconomy.api.money.MoneyText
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
import kotlin.test.assertNull
import kotlin.test.assertTrue
import net.kyori.adventure.text.Component
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.entity.PlayerMock

/** Nadiya's weed seeds: five strains a day out of those SneakyDrugs allows, and one bean a day for each character. */
class DailySeedsTest {
    /** MockBukkit has no effectiveName, which the receipt needs: a test that calls it is skipped, not failed. */
    private class Seed(private val strain: String) : ItemStack(Material.WHEAT_SEEDS) {
        init {
            editPersistentDataContainer {
                it.set(NamespacedKey("test", "strain"), PersistentDataType.STRING, strain)
                // what an NPC pays for one, which is not what it costs
                it.set(NamespacedKey("magicspells", "magicspellpermanentdata_store_value_currency"), PersistentDataType.STRING, "silver")
                it.set(NamespacedKey("magicspells", "magicspellpermanentdata_store_value_amount"), PersistentDataType.STRING, "5")
            }
        }

        override fun effectiveName(): Component = Component.text(strain)
        override fun clone(): ItemStack = Seed(strain)
    }

    /** What SneakyVariables keeps for one character. It outlives a [DailySeeds], as the database outlives a restart. */
    private class Kept(var loaded: Boolean = true) : VariableOwner {
        var text = ""

        override fun ref(): OwnerRef = OwnerRef.global()
        override fun isLoaded() = loaded
        override fun getString(name: String) = text.also { assertEquals(DailySeeds.VARIABLE, name) }
        override fun setString(name: String, value: String) { text = value }
        override fun getNumber(name: String) = error("not used")
        override fun setNumber(name: String, value: Double) = error("not used")
        override fun add(name: String, delta: Double) = error("not used")
        override fun reset(name: String) = error("not used")
        override fun block(name: String, pos: BlockPos): BlockVariable = error("not used")
        override fun blocks(name: String): Map<BlockPos, Any> = error("not used")
        override fun values(): Map<String, Any> = error("not used")
    }

    private val strains = (1..10).map { "strain$it" }
    private val eco = FakeEconomy()
    private val npc = NPC("NadiyaAzveltara", "Nadiya Azveltara", style = "nadiyaazveltara")
    private var allowed: Map<String, PricedSeed> = emptyMap()
    private var day = LocalDate.of(2026, 12, 24)
    private lateinit var player: PlayerMock
    private lateinit var wallet: Account
    private lateinit var service: ShopTransactionService

    @BeforeTest
    fun setUp() {
        player = MockBukkit.mock().addPlayer()
        allowed = strains.associateWith { bean(it) }
        val character = UUID.randomUUID()
        eco.online(player.uniqueId, character)
        wallet = Account.wallet(character)
        eco.set(wallet, 5000L * GOLD)
        service = ShopTransactionService(
            NpcMoney(eco, eco, eco), BalanceService(), RequirementService(), NpcWalletService(FakeEconomy.COIN),
            ShopItemStockService(), NoOpInventoryTransactionLogger,
        )
    }

    @AfterTest
    fun tearDown() = MockBukkit.unmock()

    private fun bean(strain: String, gold: Int = 400) = PricedSeed(Seed(strain), gold)
    private fun seeds(kept: VariableOwner?) = DailySeeds({ allowed }, { day }) { kept }
    private fun DailySeeds.all() = page(0, 36)
    private fun DailySeeds.ids() = all().map { it.id }
    private fun carried() = player.inventory.contents.filterNotNull().filter { it.type == Material.WHEAT_SEEDS }.sumOf { it.amount }

    private fun refused(seeds: DailySeeds, shown: LiveWare) {
        val money = eco.get(wallet)
        val had = carried()
        assertIs<PurchaseResult.Failure>(service.purchaseLive(player, npc, seeds, shown))
        assertEquals(money, eco.get(wallet), "nothing is charged")
        assertEquals(had, carried())
    }

    @Test
    fun `every day has five different strains, all of them allowed`() {
        val seen = mutableSetOf<String>()
        repeat(200) {
            val ids = seeds(Kept()).ids()
            assertEquals(5, ids.toSet().size)
            assertEquals(5, ids.size)
            assertTrue(strains.containsAll(ids))
            seen += ids
            day = day.plusDays(1)
        }
        assertEquals(strains.toSet(), seen, "every strain has its day")
    }

    @Test
    fun `the draw is the same after a restart, for everyone and in any order`() {
        val first = seeds(Kept()).ids()
        allowed = strains.reversed().associateWith { bean(it) }
        assertEquals(first, seeds(Kept()).ids())
        // written down, so that a change of the draw itself shows: it would reshuffle a running day
        assertEquals(listOf("strain5", "strain8", "strain10", "strain9", "strain3"), first)
    }

    @Test
    fun `a strain that comes or goes during the day moves at most one`() {
        val before = seeds(Kept()).ids()
        allowed = allowed + ("newstrain" to bean("newstrain"))
        assertTrue(seeds(Kept()).ids().count { it in before } >= 4)
        allowed = (strains - before[0]).associateWith { bean(it) }
        val after = seeds(Kept()).ids()
        assertEquals(5, after.size)
        assertEquals(before.drop(1), after.take(4))
    }

    @Test
    fun `a bean costs what SneakyDrugs asks, and one without a price isn't sold`() {
        val stacks = listOf("a", "b", "odd", "free", "none", "absurd").associateWith { Seed(it) }
        allowed = SneakyDrugsOrdinarySeeds.priced(stacks, mapOf("a" to 1_000_000L, "b" to 12_500_000_000L, "odd" to 2501L, "free" to 0L, "absurd" to Long.MAX_VALUE, "gone" to 7L))
        assertEquals(mapOf("a" to ShopPrice("gold", 400), "b" to ShopPrice("gold", 5_000_000), "odd" to ShopPrice("gold", 2)), seeds(Kept()).all().associate { it.id to it.price })
        // a SneakyDrugs from before the prices
        assertTrue(SneakyDrugsOrdinarySeeds.priced(stacks, null).isEmpty())
    }

    @Test
    fun `a bean for a million gold is paid to the penny, or not at all`() {
        allowed = mapOf("dear" to bean("dear", 1_000_000))
        val price = 1_000_000L * GOLD
        assertEquals(2_500_000_000L, price, "more pennies than an Int holds")
        val dear = seeds(Kept()).all().single()
        assertEquals("1,000,000g", MoneyText.fullString(FakeEconomy.COIN.amount(price)))
        eco.set(wallet, price - 1)
        val kept = Kept()
        refused(seeds(kept), dear)
        assertEquals("", kept.text)
        eco.set(wallet, price + 7)
        assertIs<PurchaseResult.Success>(service.purchaseLive(player, npc, seeds(kept), dear))
        assertEquals(7L, eco.get(wallet))
        assertEquals(1, carried())
    }

    @Test
    fun `one bean a day, whichever, also after a restart`() {
        val kept = Kept()
        val shown = seeds(kept).all()
        assertEquals(5, shown.size)
        assertIs<PurchaseResult.Success>(service.purchaseLive(player, npc, seeds(kept), shown[2]))
        assertEquals(1, carried())
        assertTrue(seeds(kept).all().let { it.size == 5 && it.all { bean -> bean.soldOut } })
        // from a page drawn before the first
        shown.forEach { refused(seeds(kept), it) }
        // another character has their own
        assertIs<PurchaseResult.Success>(service.purchaseLive(player, npc, seeds(Kept()), shown[2]))
    }

    @Test
    fun `a page left open past midnight sells what today has`() {
        val kept = Kept()
        val yesterday = seeds(kept).all()
        assertIs<PurchaseResult.Success>(service.purchaseLive(player, npc, seeds(kept), yesterday.first()))
        do day = day.plusDays(1) while (seeds(kept).ids().toSet() == yesterday.map { it.id }.toSet())
        val today = seeds(kept)
        val gone = yesterday.first { it.id !in today.ids() }
        assertNull(today.find(gone.id))
        refused(today, gone)
        val seed = today.all().first()
        assertIs<PurchaseResult.Success>(service.purchaseLive(player, npc, today, seed))
        assertEquals("$day|${seed.id}", kept.text, "yesterday's don't count any more")
        refused(today, seed)
    }

    @Test
    fun `nothing is sold while the limit can't be read, or without SneakyDrugs`() {
        for (kept in listOf(null, Kept(loaded = false))) {
            assertTrue(seeds(kept).all().all { it.soldOut })
            refused(seeds(kept), seeds(Kept()).all().first())
        }
        assertTrue(SneakyDrugsOrdinarySeeds().all().isEmpty())
        allowed = emptyMap()
        assertEquals(0, seeds(Kept()).count())
    }

    @Test
    fun `a seed that wasn't handed over doesn't count`() {
        val kept = Kept()
        for (slot in 0 until player.inventory.size) player.inventory.setItem(slot, ItemStack(Material.STONE, 64))
        refused(seeds(kept), seeds(kept).all().first())
        assertEquals("", kept.text)
    }
}
