package com.danidipp.sneakynpcs.shop

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.NoOpInventoryTransactionLogger
import com.danidipp.sneakynpcs.NpcWalletConfig
import com.danidipp.sneakynpcs.PlayerData
import com.danidipp.sneakynpcs.money.FakeEconomy
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.GOLD
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.shop.ShopTransactionService.SellResult
import com.sneakyeconomy.api.Account
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import net.kyori.adventure.text.Component
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.entity.PlayerMock
import org.mockbukkit.mockbukkit.inventory.ItemStackMock

/** Regular NPCs refuse contraband, underworld ones buy it like anything else. */
class SellContrabandTest {
    private val eco = FakeEconomy()
    private val till = NpcWalletConfig("gold", 100L, 60L, 1L)
    private val carl = NPC("carl", "Carl The Grocer", style = "x", wallet = till)
    private val nadiya = NPC("nadiya", "Nadiya Azveltara", style = "x", wallet = till, buysContraband = true)
    private val data = PlayerData(UUID.randomUUID(), mutableSetOf(), mutableMapOf(), mutableMapOf(), mutableMapOf())
    private lateinit var player: PlayerMock
    private lateinit var wallet: Account
    private var taken = 0

    // MockBukkit has no effectiveName, and would skip the test that needs it
    private val dust by lazy {
        object : ItemStackMock(Material.SUGAR) {
            override fun effectiveName(): Component = Component.text("Dragon Dust")
        }
    }

    // dust is contraband; a bundle here has dust in it
    private val service by lazy {
        ShopTransactionService(
            NpcMoney(eco, eco, eco), BalanceService(), RequirementService(), NpcWalletService(FakeEconomy.COIN), ShopItemStockService(),
            NoOpInventoryTransactionLogger,
            contraband = { stack ->
                when (stack.type) {
                    Material.SUGAR -> stack
                    Material.BUNDLE -> dust
                    else -> null
                }
            },
        )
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

    private fun worth(material: Material, gold: Int, amount: Int = 1) = ItemStack(material, amount).apply {
        editMeta {
            it.persistentDataContainer.set(NamespacedKey("magicspells", "magicspellpermanentdata_store_value_currency"), PersistentDataType.STRING, "gold")
            it.persistentDataContainer.set(NamespacedKey("magicspells", "magicspellpermanentdata_store_value_amount"), PersistentDataType.STRING, "$gold")
        }
    }

    private fun sell(npc: NPC, stack: ItemStack) = service.sell(player, data, npc, stack) { taken++ }

    @Test
    fun `a regular NPC refuses contraband and says why, whether one or a stack`() {
        for (amount in listOf(1, 40)) {
            assertEquals("Carl doesn't buy contraband.", assertIs<SellResult.Failure>(sell(carl, worth(Material.SUGAR, 1, amount))).message)
        }
        assertEquals(0, taken)
        assertEquals(0, eco.get(wallet))
    }

    @Test
    fun `a regular NPC refuses a bag with contraband in it and names what is inside`() {
        val message = assertIs<SellResult.Failure>(sell(carl, worth(Material.BUNDLE, 2))).message
        assertEquals("There's contraband inside (Dragon Dust). Carl doesn't buy contraband.", message)
        assertEquals(0, taken)
        assertEquals(0, eco.get(wallet))
    }

    @Test
    fun `an underworld NPC buys it, bag and all`() {
        assertIs<SellResult.Success>(sell(nadiya, worth(Material.SUGAR, 3, 2)))
        assertIs<SellResult.Success>(sell(nadiya, worth(Material.BUNDLE, 2)))
        assertEquals(2, taken)
        assertEquals(8 * GOLD, eco.get(wallet))
    }

    @Test
    fun `every NPC still buys the rest`() {
        assertIs<SellResult.Success>(sell(carl, worth(Material.BREAD, 5)))
        assertEquals(5 * GOLD, eco.get(wallet))
    }

    @Test
    fun `SneakyItems says what is contraband`() {
        assertNull(SneakyItemsContraband.within(ItemStack(Material.SUGAR)))
        val weed = ItemStack(Material.FLINT)
        weed.editMeta { it.persistentDataContainer.set(NamespacedKey("magicspells", "magicspellpermanentdata_contraband"), PersistentDataType.STRING, "true") }
        assertEquals(weed, SneakyItemsContraband.within(weed))
    }
}
