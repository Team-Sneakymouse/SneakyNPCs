package com.danidipp.sneakynpcs.screens3

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.NoOpInventoryTransactionLogger
import com.danidipp.sneakynpcs.NpcWalletConfig
import com.danidipp.sneakynpcs.PlayerData
import com.danidipp.sneakynpcs.menus.ShopMenuItem
import com.danidipp.sneakynpcs.money.FakeEconomy
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.DRAGON_COINS
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.shop.BalanceService
import com.danidipp.sneakynpcs.shop.DragonCoinShops
import com.danidipp.sneakynpcs.shop.DragonCoinUnlocks
import com.danidipp.sneakynpcs.shop.FakeGlobals
import com.danidipp.sneakynpcs.shop.GiftTag
import com.danidipp.sneakynpcs.shop.GiftWrap
import com.danidipp.sneakynpcs.shop.NoCreditCards
import com.danidipp.sneakynpcs.shop.NoGiftWrap
import com.danidipp.sneakynpcs.shop.NpcWalletService
import com.danidipp.sneakynpcs.shop.RequirementService
import com.danidipp.sneakynpcs.shop.ShopItemStockService
import com.danidipp.sneakynpcs.shop.ShopPrice
import com.danidipp.sneakynpcs.shop.ShopTransactionService
import com.danidipp.sneakynpcs.shop.ShopTransactionService.PurchaseResult
import com.sneakyeconomy.api.Account
import com.sneakyitems.util.magicitems.MagicItem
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
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.entity.PlayerMock

/** Buying a Dragon Coin item step by step, with the real purchase behind the final yes. 20 of 100 Dragon Coins each. */
class DragonCoinFlowTest {
    private class Unlocks : DragonCoinUnlocks {
        override val available = true
        val unlocked = mutableSetOf<String>()
        val gifts = mutableSetOf<String>()
        override fun has(player: Player, itemId: String) = itemId in unlocked
        override fun unlock(player: Player, itemId: String) = unlocked.add(itemId)
        override fun openItems(player: Player) = Unit
        override fun newGift(buyer: Player, itemId: String) = "gift-${gifts.size}".also { gifts += it }
        override fun cancelGift(giftId: String) { gifts -= giftId }
    }

    private class Ware : ItemStack(Material.STICK) {
        override fun effectiveName(): Component = Component.text("Stick")
    }

    private object Wrap : GiftWrap by NoGiftWrap {
        override fun wrap(buyer: Player, item: ItemStack, tag: GiftTag, giftId: String) = ItemStack(Material.PAPER)
    }

    /** Shows a step by remembering its buttons. */
    private inner class Screen : DragonCoinFlow.Ui {
        var at = "nothing"
        var buttons = emptyMap<String, () -> Unit>()
        var shownTag: GiftTag? = null
        /** what the player types on the tag */
        var typed: (GiftTag) -> GiftTag = { it }
        val results = mutableListOf<PurchaseResult>()

        fun press(button: String) = buttons.getValue(button)()

        private fun shows(name: String, vararg choices: Pair<String, () -> Unit>) {
            at = name
            buttons = choices.toMap()
        }

        override fun question(owned: Boolean, mine: () -> Unit, gift: () -> Unit, cancel: () -> Unit) =
            shows(if (owned) "question, owned" else "question", "mine" to mine, "gift" to gift, "cancel" to cancel)
        override fun papers(papers: List<String>, pick: (String) -> Unit, back: () -> Unit) =
            shows("papers", "back" to back, *papers.map { it to { pick(it) } }.toTypedArray())
        override fun tag(tag: GiftTag, next: (GiftTag) -> Unit, back: (GiftTag) -> Unit, cancel: () -> Unit) {
            shownTag = tag
            shows("tag", "next" to { next(typed(tag)) }, "back" to { back(typed(tag)) }, "cancel" to cancel)
        }
        override fun confirmMine(yes: () -> Unit, back: (() -> Unit)?, cancel: () -> Unit) =
            shows("confirm", *listOfNotNull("yes" to yes, back?.let { "back" to it }, "cancel" to cancel).toTypedArray())
        override fun confirmGift(tag: GiftTag, yes: () -> Unit, back: () -> Unit, cancel: () -> Unit) {
            shownTag = tag
            shows("confirm gift", "yes" to yes, "back" to back, "cancel" to cancel)
        }
        override fun buyMine() = bought(service.purchase(player, data, npc, offer, 1))
        override fun buyGift(tag: GiftTag) = bought(service.purchaseGift(player, data, npc, offer, tag))
        override fun openItems() = shows("items")
        override fun shop() = shows("shop")

        private fun bought(result: PurchaseResult) {
            results += result
            shop()
        }
    }

    private val shops = FakeGlobals().let { globals -> DragonCoinShops { globals } }
    private val eco = FakeEconomy()
    private val dc = Unlocks()
    private val npc = NPC("merchant", "Merchant", style = "merchant", wallet = NpcWalletConfig("gold", 10L, 60L, 1L))
    private val data = PlayerData(UUID.randomUUID(), mutableSetOf(), mutableMapOf(), mutableMapOf(), mutableMapOf())
    private val papers = listOf("red", "candycane")
    private val screen = Screen()
    private lateinit var player: PlayerMock
    private lateinit var offer: ShopMenuItem
    private lateinit var service: ShopTransactionService

    @BeforeTest
    fun setUp() {
        player = MockBukkit.mock().addPlayer()
        eco.online(player.uniqueId, UUID.randomUUID())
        eco.set(Account.bank(player.uniqueId), 100, DRAGON_COINS)
        val stack = Ware().apply { editPersistentDataContainer { it.set(NamespacedKey("magicspells", DragonCoinUnlocks.MARKER), PersistentDataType.STRING, "true") } }
        offer = ShopMenuItem("pen", MagicItem(stack, null), "entry", false, emptyList(), ShopPrice("dragoncoins", 20), limits = null)
        service = ShopTransactionService(
            NpcMoney(eco, eco, eco), BalanceService(), RequirementService(), NpcWalletService(FakeEconomy.COIN),
            ShopItemStockService(), NoOpInventoryTransactionLogger, NoCreditCards, dc, Wrap, isClosed = shops::closes,
        )
    }

    @AfterTest
    fun tearDown() = MockBukkit.unmock()

    private fun flow(owned: Boolean = false, papers: List<String> = this.papers) = DragonCoinFlow(screen, owned, papers, "Santa")

    private fun coins() = eco.get(Account.bank(player.uniqueId), DRAGON_COINS)

    private fun presents() = player.inventory.contents.filterNotNull().count { it.type == Material.PAPER }

    private fun press(vararg buttons: String) = buttons.forEach(screen::press)

    @Test
    fun `for myself goes right to the confirmation and is paid once`() {
        flow().start()
        assertEquals("question", screen.at)
        press("mine")
        assertEquals("confirm", screen.at)
        assertEquals(100, coins(), "nothing is paid before the yes")
        val yes = screen.buttons.getValue("yes")
        yes()
        yes()
        assertIs<PurchaseResult.Success>(screen.results.single())
        assertEquals(80, coins())
        assertEquals(setOf("pen"), dc.unlocked)
    }

    @Test
    fun `a gift goes by paper and tag to its confirmation and is paid once`() {
        flow().start()
        press("gift")
        assertEquals("papers", screen.at)
        press("candycane")
        assertEquals(GiftTag("candycane", "", "Santa"), screen.shownTag, "from the buyer, until they write something else")
        screen.typed = { it.copy(to = "Jimmy") }
        press("next")
        assertEquals("confirm gift", screen.at)
        assertEquals(GiftTag("candycane", "Jimmy", "Santa"), screen.shownTag)
        assertEquals(100, coins())
        val yes = screen.buttons.getValue("yes")
        yes()
        yes()
        assertIs<PurchaseResult.Success>(screen.results.single())
        assertEquals(80, coins())
        assertEquals(1, presents())
        assertTrue(dc.unlocked.isEmpty(), "not unlocked for the buyer")
    }

    @Test
    fun `an owned one leads to its copy, or is bought as a gift`() {
        dc.unlocked += "pen"
        flow(owned = true).start()
        assertEquals("question, owned", screen.at)
        press("mine")
        assertEquals("items", screen.at)
        assertEquals(100, coins())
        flow(owned = true).start()
        press("gift", "red", "next", "yes")
        assertIs<PurchaseResult.Success>(screen.results.single())
        assertEquals(1, presents())
    }

    @Test
    fun `without presents nothing is asked`() {
        flow(papers = emptyList()).start()
        assertEquals("confirm", screen.at)
        assertNull(screen.buttons["back"])
        flow(owned = true, papers = emptyList()).start()
        assertEquals("items", screen.at)
    }

    @Test
    fun `right-click starts at the papers`() {
        flow().startGift()
        assertEquals("papers", screen.at)
        press("back")
        assertEquals("shop", screen.at)
    }

    @Test
    fun `cancel at every step leads to the shop and costs nothing`() {
        for (steps in listOf(listOf(), listOf("mine"), listOf("gift", "red"), listOf("gift", "red", "next"))) {
            flow().start()
            press(*steps.toTypedArray(), "cancel")
            assertEquals("shop", screen.at, "after $steps")
        }
        assertEquals(100, coins())
        assertTrue(screen.results.isEmpty() && dc.gifts.isEmpty())
    }

    @Test
    fun `back leads one step back and keeps the tag`() {
        flow().start()
        press("mine", "back")
        assertEquals("question", screen.at)
        press("gift", "red")
        screen.typed = { it.copy(to = "Jimmy") }
        press("next")
        screen.typed = { it }
        press("back")
        assertEquals("tag", screen.at)
        press("back")
        assertEquals("papers", screen.at)
        press("candycane")
        assertEquals(GiftTag("candycane", "Jimmy", "Santa"), screen.shownTag)
        press("back", "back")
        assertEquals("question", screen.at)
    }

    @Test
    fun `the buttons of a pop-up that is gone do nothing`() {
        flow().start()
        press("gift", "red", "next")
        val oldYes = screen.buttons.getValue("yes")
        press("back", "cancel")
        oldYes()
        assertEquals("shop", screen.at)
        assertTrue(screen.results.isEmpty())
        assertEquals(100, coins())
    }

    @Test
    fun `a shop that closes on the way sells nothing`() {
        flow().start()
        press("mine")
        shops.set(false)
        press("yes")
        flow().start()
        press("gift", "red", "next", "yes")
        assertEquals(List(2) { DragonCoinShops.CLOSED }, screen.results.map { assertIs<PurchaseResult.Failure>(it).message })
        assertEquals(100, coins())
        assertTrue(dc.unlocked.isEmpty() && dc.gifts.isEmpty() && player.inventory.isEmpty)
    }

    @Test
    fun `a present with no room for it costs nothing`() {
        for (slot in 0 until player.inventory.size) player.inventory.setItem(slot, ItemStack(Material.STONE, 64))
        flow().startGift()
        press("red", "next", "yes")
        assertIs<PurchaseResult.Failure>(screen.results.single())
        assertEquals(100, coins())
        assertTrue(dc.gifts.isEmpty())
    }

    @Test
    fun `a picture in a pop-up is no Dragon Coin item`() {
        val picture = DragonCoinScreens.pictureOf(offer.magicItem.itemStack)
        assertEquals(Material.STICK, picture.type)
        assertTrue(picture.persistentDataContainer.isEmpty)
        assertTrue(DragonCoinUnlocks.isMarked(offer.magicItem.itemStack), "the offer itself is untouched")
    }
}
