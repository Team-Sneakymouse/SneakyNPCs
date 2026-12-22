package com.danidipp.sneakynpcs.content

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.NpcWalletConfig
import com.danidipp.sneakynpcs.RowAction
import com.danidipp.sneakynpcs.menus.NPCQuestItemReward
import com.danidipp.sneakynpcs.menus.NPCQuestMoneyReward
import com.danidipp.sneakynpcs.shop.ShopPrice
import com.danidipp.sneakynpcs.talk.Action
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** What an NPC becomes on a server, and what of it is left out where the server lacks something it names. */
class NpcResolverTest {
    private val monday = LocalDate.of(2026, 6, 29)

    private fun resolve(json: String, things: ServerThings = FakeThings(), id: String = "Carl"): ResolvedNpc {
        val document = assertNotNull(NpcDocumentParser.parse(id, json).document)
        return NpcResolver(things, monday).resolve(id, document)
    }

    private fun document(rows: String, more: String = "") = """{"format": 1, "name": "Carl", "style": "carl", "rows": [$rows]$more}"""
    private fun shop(vararg offers: String, id: String = "shop") = """{"type": "shop", "id": "$id", "offers": [${offers.joinToString()}]}"""
    private fun offer(item: String, more: String = "") = """{"id": "shop/$item", "item": "$item"$more}"""
    private fun NPC.offers(shop: Int = 0) = shops[shop].items
    private fun ResolvedNpc.said() = problems.map { it.toString() }

    @Test
    fun `rows show their type's label, hint and icon, or their own`() {
        val npc = resolve(document("""{"type": "quests"}, ${shop()}, {"type": "shop", "id": "shop2", "label": "Brickton", "icon": "lom:crest", "offers": []}, {"type": "bank"}""")).npc
        assertEquals(listOf("Quests", "Wares 1", "Brickton", "Banking"), npc.rows.map { it.label })
        assertEquals(listOf(NpcResolver.QUESTS_ICON, NpcResolver.WARES_ICON, "lom:crest", NpcResolver.BANK_ICON), npc.rows.map { it.iconModel })
        assertEquals("Browse wares", resolve(document(shop())).npc.rows.single().label)
    }

    @Test
    fun `an external row is named after its spell, and an unknown spell only warns`() {
        val npc = resolve(document("""{"type": "external", "spell": "npc-carlthekobold-gamblingMenu"}, {"type": "external", "command": "slots open"},
            {"type": "external", "spell": "npc-nadiya-fenceMenu", "label": "Shady", "hint": "No questions asked"}"""), FakeThings(missing = setOf("npc-nadiya-fenceMenu")))
        assertEquals(listOf("Gambling" to "Step this way", "More" to "Step this way", "Shady" to "No questions asked"), npc.npc.rows.map { it.label to it.hint })
        assertTrue(npc.npc.rows.all { it.action is RowAction.Menu })
        assertEquals(listOf("rows[2].spell: unknown spell 'npc-nadiya-fenceMenu'; the row does nothing until MagicSpells has it"), npc.said())
    }

    @Test
    fun `an offer costs its price, or the item's stored value, less its discount`() {
        val npc = resolve(document(shop(
            offer("seeds", """, "price": {"currency": "penny", "amount": 10}"""),
            offer("hat"),
            offer("scarf", """, "discount": {"percent": 50}"""),
            offer("coat", """, "discount": {"price": 3}, "price": {"currency": "holywrit", "amount": 9}"""),
        ))).npc
        assertEquals(listOf(ShopPrice("penny", 10), ShopPrice("silver", 7), ShopPrice("silver", 3), ShopPrice("holywrit", 3)), npc.offers().map { it.price })
        assertEquals(listOf(null, null, ShopPrice("silver", 7), ShopPrice("holywrit", 9)), npc.offers().map { it.regularPrice })
        assertEquals("shop/seeds", npc.offers().first().stockEntryId)
    }

    @Test
    fun `an offer that names something the server doesn't have is left out alone`() {
        val npc = resolve(document(shop(
            offer("ghost"),
            offer("a", """, "requirements": [{"variable": "luck", "min": 1}]"""),
            offer("b", """, "price": {"currency": "doubloons", "amount": 1}"""),
            offer("c"),
            offer("d", """, "discount": {"price": 7}"""),
            offer("fine"),
            offer("ghost2", """, "disabled": true"""),
        )), FakeThings(missing = setOf("ghost", "ghost2", "luck"), worthless = setOf("c")))
        assertEquals(listOf("fine"), npc.npc.offers().map { it.itemId })
        assertEquals(listOf(
            "rows[0].offers[0].item: unknown item 'ghost'; the offer is left out",
            "rows[0].offers[1].requirements[0].variable: unknown variable 'luck'; the offer is left out",
            "rows[0].offers[2].price: unknown currency 'doubloons'; the offer is left out",
            "rows[0].offers[3].price: 'c' has no stored value, so the offer needs a price; the offer is left out",
            "rows[0].offers[4].discount: 7 is not below the regular price 7; the offer is left out",
        ), npc.said())
    }

    @Test
    fun `availability hides offers by the Shop Date, and a random pick is one the server can sell`() {
        fun group(item: String) = offer(item, """, "availability": {"randomGroup": "hats"}""")
        val npc = resolve(document(shop(
            offer("monday", """, "availability": {"weekdays": ["Monday"]}"""),
            offer("tuesday", """, "availability": {"weekdays": ["tuesday"]}"""),
            offer("never", """, "disabled": true"""),
            group("ghost1"), group("hat"), group("ghost2"),
        )), FakeThings(missing = setOf("ghost1", "ghost2")))
        assertEquals(listOf("monday", "hat"), npc.npc.offers().map { it.itemId })
        assertEquals(listOf("Carl:shop/monday", "Carl:shop/hat"), npc.availability.visibleOfferIds)
        assertEquals(listOf("Carl:shop/tuesday"), npc.availability.hiddenOfferIds)
        assertEquals("Carl:shop:hats", npc.availability.randomGroupSelections.single().groupId)
    }

    @Test
    fun `one job that can't work takes the whole list out, and the rest of the NPC stays`() {
        fun job(id: String, item: String, amount: Int = 1) = """{"id": "$id", "dialogue": "d", "items": [{"item": "$item", "amount": $amount}], "rewards": [{"item": "hat", "amount": 100}, {"currency": "coin", "unit": "gold", "amount": 5}]}"""
        val good = resolve(document(shop(offer("hat")), """, "jobs": [${job("one", "goo")}, ${job("two", "goo", 64)}]"""), id = "JackTimbers").npc
        assertEquals(listOf("JackTimbers-one", "JackTimbers-two"), good.jobs.map { it.quest })
        assertEquals(100, assertIs<NPCQuestItemReward>(good.jobs[0].rewards[0]).amount)
        assertEquals(NPCQuestMoneyReward("gold", 5), good.jobs[0].rewards[1])

        val bad = resolve(document(shop(offer("hat")), """, "jobs": [${job("one", "goo")}, ${job("two", "ghost")}, ${job("three", "goo", 65)}]"""), FakeThings(missing = setOf("ghost")))
        assertEquals(emptyList(), bad.npc.jobs)
        assertEquals(1, bad.npc.offers().size)
        assertEquals(listOf("jobs[1].items[0].item", "jobs[2].items[0].amount", "jobs"), bad.problems.map { it.path })
    }

    @Test
    fun `a till buys only in coin, and no till buys nothing`() {
        fun till(currency: String) = resolve(document("", """, "till": {"currency": "$currency", "max": 100, "restockSeconds": 60, "restockAmount": 1}"""))
        assertEquals(NpcWalletConfig("gold", 100, 60, 1, buys = true), till("gold").npc.wallet)
        assertEquals(false, till("dragoncoins").npc.wallet.buys)
        assertEquals(emptyList(), till("dragoncoins").said())
        assertEquals(listOf("till.currency"), till("doubloons").problems.map { it.path })
        assertEquals(false, resolve(document("")).npc.wallet.buys)
    }

    @Test
    fun `a tailor row in an unknown currency is left out`() {
        fun button(currency: String) = """{"title": "t", "lore": [], "price": {"currency": "$currency", "amount": 5}}"""
        val npc = resolve(document("""{"type": "tailor", "shirt": ${button("gold")}, "pants": ${button("holywrit")}, "both": ${button("gold")}}, {"type": "bank"}"""))
        assertEquals(listOf("Banking"), npc.npc.rows.map { it.label })
        assertEquals(listOf("rows[0].pants.price.currency"), npc.problems.map { it.path })
    }

    @Test
    fun `dialogue money the economy doesn't know isn't paid, and keeps the other actions' memory keys`() {
        val npc = resolve(document("""{"type": "talk"}""", """, "dialogue": {"label": "Chat", "entries": [{"node": "a"}], "nodes": {"a": {"text": "hi", "options": [{"id": "o", "text": "Bye.", "do": [
            {"type": "money", "currency": "coin", "amount": 5}, {"type": "money", "currency": "coin", "unit": "gold", "amount": 5, "once": true}, {"type": "item", "item": "ghost"}]}]}}}"""), FakeThings(missing = setOf("ghost")))
        assertEquals("Chat", npc.npc.rows.single().label)
        assertEquals(listOf(Action.Once("opt/a/o#1", Action.Money("coin", "gold", 5)), Action.GiveItem("ghost", 1)), npc.npc.dialogue!!.nodes["a"]!!.options.single().actions)
        assertEquals(listOf(
            "dialogue.nodes.a.options[0]: currency 'coin' has no unit 'coin' (coin needs a unit: penny, silver or gold); the payment is left out",
            "dialogue.nodes.a.options[0]: unknown item 'ghost'",
        ), npc.said())
    }

    @Test
    fun `names and old ids`() {
        fun npc(id: String, name: String, title: String, aliases: List<String> = emptyList()) = NPC(id, name, title, style = "x", aliases = aliases)
        val npcs = NpcSnapshot(listOf(npc("JimmyRoyal", "Jimmy", "Royal"), npc("JimmySlums", "Jimmy", "Slums"), npc("JessebelleBellini", "Jessebelle Bellini", "Grove Florist", listOf("PosyThistledown"))))
        assertEquals("Royal Jimmy", npcs.nameOf("jimmyroyal"))
        assertEquals("Jessebelle Bellini", npcs.nameOf("JessebelleBellini"))
        assertEquals("Carl The Kobold", npcs.nameOf("CarlTheKobold"))
        assertEquals("JessebelleBellini", npcs.find("posythistledown")?.id)
        assertEquals(null, npcs["jimmyroyal"])
        assertEquals(listOf("JessebelleBellini", "JimmyRoyal", "JimmySlums"), npcs.ids.toList())
    }
}
