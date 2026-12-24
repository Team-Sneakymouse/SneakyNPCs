package com.danidipp.sneakynpcs.shop

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.NoOpInventoryTransactionLogger
import com.danidipp.sneakynpcs.money.FakeEconomy
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.GOLD
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.shop.ShopTransactionService.PurchaseResult
import com.sneakyeconomy.api.Account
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import net.kyori.adventure.text.Component
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.entity.PlayerMock

/** Nadiya's weed seeds: five strains a day out of those SneakyDrugs allows, and one of each for each character. */
class DailySeedsTest {
    /** MockBukkit has no effectiveName, which the receipt needs: a test that calls it is skipped, not failed. */
    private class Seed(private val strain: String, silver: Int?) : ItemStack(Material.WHEAT_SEEDS) {
        private val price = silver

        init {
            editPersistentDataContainer {
                it.set(NamespacedKey("test", "strain"), PersistentDataType.STRING, strain)
                if (silver == null) return@editPersistentDataContainer
                it.set(NamespacedKey("magicspells", "magicspellpermanentdata_store_value_currency"), PersistentDataType.STRING, "silver")
                it.set(NamespacedKey("magicspells", "magicspellpermanentdata_store_value_amount"), PersistentDataType.STRING, "$silver")
            }
        }

        override fun effectiveName(): Component = Component.text(strain)
        override fun clone(): ItemStack = Seed(strain, price)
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
    private var allowed: Map<String, ItemStack> = emptyMap()
    private var day = LocalDate.of(2026, 12, 24)
    private lateinit var player: PlayerMock
    private lateinit var wallet: Account
    private lateinit var service: ShopTransactionService

    @BeforeTest
    fun setUp() {
        player = MockBukkit.mock().addPlayer()
        allowed = strains.associateWith { Seed(it, 5) }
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
        allowed = strains.reversed().associateWith { Seed(it, 5) }
        assertEquals(first, seeds(Kept()).ids())
        // written down, so that a change of the draw itself shows: it would reshuffle a running day
        assertEquals(listOf("strain5", "strain8", "strain10", "strain9", "strain3"), first)
    }

    @Test
    fun `a strain that comes or goes during the day moves at most one`() {
        val before = seeds(Kept()).ids()
        allowed = allowed + ("newstrain" to Seed("newstrain", 5))
        assertTrue(seeds(Kept()).ids().count { it in before } >= 4)
        allowed = (strains - before[0]).associateWith { Seed(it, 5) }
        val after = seeds(Kept()).ids()
        assertEquals(5, after.size)
        assertEquals(before.drop(1), after.take(4))
    }

    @Test
    fun `a seed is sold at its stored value and one without isn't sold`() {
        assertTrue(seeds(Kept()).all().all { it.price == ShopPrice("silver", 5) && !it.soldOut })
        allowed = mapOf("a" to Seed("a", 5), "free" to Seed("free", null), "zero" to Seed("zero", 0))
        assertEquals(listOf("a"), seeds(Kept()).ids())
    }

    @Test
    fun `one of each, five in all, also after a restart`() {
        val kept = Kept()
        val shown = seeds(kept).all()
        for ((i, seed) in shown.withIndex()) {
            assertIs<PurchaseResult.Success>(service.purchaseLive(player, npc, seeds(kept), seed))
            assertEquals(i + 1, carried())
            refused(seeds(kept), seed) // a second of the strain, from a page drawn before the first
        }
        assertTrue(seeds(kept).all().all { it.soldOut })
        // a sixth: a strain that came during the day
        allowed = (1..60).map { "late$it" }.associateWith { Seed(it, 5) }
        val sixth = seeds(Kept()).all().first()
        assertTrue(assertNotNull(seeds(kept).find(sixth.id)).soldOut)
        refused(seeds(kept), sixth)
        // another character has their own five
        assertIs<PurchaseResult.Success>(service.purchaseLive(player, npc, seeds(Kept()), sixth))
    }

    @Test
    fun `a page left open past midnight sells what today has`() {
        val kept = Kept()
        val yesterday = seeds(kept).all()
        yesterday.forEach { assertIs<PurchaseResult.Success>(service.purchaseLive(player, npc, seeds(kept), it)) }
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
        assertTrue(ReflectiveOrdinarySeeds().all().isEmpty())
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
