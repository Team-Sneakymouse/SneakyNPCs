package com.danidipp.sneakynpcs.content

import com.danidipp.sneakynpcs.ShopItemLimitConfig
import com.danidipp.sneakynpcs.ShopOfferAvailabilityConfig
import com.danidipp.sneakynpcs.ShopWeekday
import com.danidipp.sneakynpcs.content.NpcDocument.Reward
import com.danidipp.sneakynpcs.content.NpcDocument.RowContent
import com.danidipp.sneakynpcs.menus.ExternalMenuAction
import com.danidipp.sneakynpcs.menus.NPCQuestCommandReward
import com.danidipp.sneakynpcs.menus.NPCQuestReputationReward
import com.danidipp.sneakynpcs.menus.NPCQuestSkippedReward
import com.danidipp.sneakynpcs.menus.NPCQuestVariableOperation
import com.danidipp.sneakynpcs.menus.NPCQuestVariableReward
import com.danidipp.sneakynpcs.shop.ReputationShopRequirement
import com.danidipp.sneakynpcs.shop.ShopDiscount
import com.danidipp.sneakynpcs.shop.ShopPrice
import com.danidipp.sneakynpcs.shop.VariableShopRequirement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The format in docs/npc-content.md: what is read, what makes a document unreadable, and what is only reported. */
class NpcDocumentParserTest {
    private fun document(rows: String = "[]", more: String = "") = """{"format": 1, "name": "Carl", "style": "carl", "rows": $rows$more}"""
    private fun shop(vararg offers: String) = """[{"type": "shop", "id": "shop", "offers": [${offers.joinToString()}]}]"""
    private fun offer(more: String) = """{"id": "a", "item": "item-a", $more}"""

    private fun parse(json: String) = NpcDocumentParser.parse("Carl", json)

    private fun read(json: String): NpcDocument = parse(json).let { parsed ->
        assertEquals(emptyList(), parsed.problems)
        assertNotNull(parsed.document)
    }

    /** The document can't be read, for exactly these reasons. */
    private fun assertBroken(json: String, vararg problems: String) {
        val parsed = parse(json)
        assertNull(parsed.document)
        assertEquals(problems.toList(), parsed.problems.map { it.toString() })
    }

    private fun assertBrokenOffer(more: String, vararg problems: String) =
        assertBroken(document(shop(offer(more))), *problems.map { "rows[0].offers[0].$it" }.toTypedArray())

    private fun assertBrokenJob(job: String, vararg problems: String) = assertBroken(document(more = """, "jobs": [$job]"""), *problems.map { "jobs[0]$it" }.toTypedArray())

    @Test
    fun `the least an NPC needs`() {
        val npc = read(document())
        assertEquals("Carl", npc.name)
        assertEquals("", npc.title)
        assertNull(npc.till)
        assertEquals(true, npc.journal)
    }

    @Test
    fun `null is the same as leaving a key out`() {
        assertNull(read(document(more = """, "dialogue": null, "till": null, "title": null""")).dialogue)
    }

    @Test
    fun `something that isn't a document of this format`() {
        assertBroken("[]", ": is not a JSON object".drop(2))
        assertBroken("{", "is not a JSON object")
        assertBroken("""{"name": "Carl"}""", "format: must be 1")
        assertBroken("""{"format": 2, "future": true}""", "format: must be 1")
    }

    @Test
    fun `a required field that is missing or of the wrong type`() {
        assertBroken("""{"format": 1}""", "rows: is required", "style: is required", "name: is required")
        assertBroken("""{"format": 1, "name": 5, "style": "Carl", "rows": {}}""", "rows: must be a list", "style: must be lower case", "name: must be text")
        assertBroken(document("""["shop"]"""), "rows[0]: must be an object")
    }

    @Test
    fun `an unknown key is reported and ignored`() {
        val parsed = parse(document(shop("""{"id": "a", "item": "item-a", "cost": 3, "note": "cheap"}"""), """, "colour": "red", "note": "x""""))
        assertNotNull(parsed.document)
        assertEquals(listOf("rows[0].offers[0].cost: unknown key, ignored", "colour: unknown key, ignored"), parsed.problems.map { it.toString() })
    }

    @Test
    fun `rows of every type in their order`() {
        val button = """{"title": "Shirt", "lore": ["a", ""], "price": {"currency": "gold", "amount": 50}}"""
        val npc = read(document("""[
            {"type": "tailor", "shirt": $button, "pants": $button, "both": $button}, {"type": "bank", "label": "Vault"},
            {"type": "external", "command": "slots open %player_name%", "hint": "Try"}, {"type": "external", "spell": "fence", "icon": "lom:x"}]"""))
        val (tailor, bank, command, spell) = npc.rows
        assertEquals(ShopPrice("gold", 50), assertIs<RowContent.Tailor>(tailor.content).both.price)
        assertEquals("Vault", bank.label)
        assertEquals(RowContent.External(ExternalMenuAction.ConsoleCommand("slots open %player_name%")), command.content)
        assertEquals("Try", command.hint)
        assertEquals(RowContent.External(ExternalMenuAction.MagicSpell("fence")), spell.content)
        assertEquals("lom:x", spell.icon)
    }

    @Test
    fun `rows the hub can't show`() {
        val bank = """{"type": "bank"}"""
        assertBroken(document("[$bank, $bank, $bank, $bank, $bank]"), "rows: at most 4, not 5")
        assertBroken(document("""[{"type": "quests"}, {"type": "quests"}]"""), "rows: at most one quests row")
        assertBroken(document("""[{"type": "talk"}]"""), "rows[0].type: a talk row needs a dialogue")
        assertBroken(document("""[{"type": "taxes"}]"""), "rows[0].type: must be talk, quests, shop, tailor, bank or external")
        assertBroken(document("""[{"type": "external"}]"""), "rows[0]: must have exactly one of spell and command")
        assertBroken(document("""[{"type": "external", "spell": "a", "command": "b"}]"""), "rows[0]: must have exactly one of spell and command")
        assertBroken(document("""[{"type": "tailor", "shirt": {"title": "a", "lore": [], "price": {"currency": "gold", "amount": 0}}, "pants": 3}]"""),
            "rows[0].shirt.price.amount: must be at least 1, not 0", "rows[0].pants: must be an object", "rows[0].both: is required")
    }

    @Test
    fun `an offer with everything`() {
        val npc = read(document(shop("""{"id": "rootMenu/items/item-a", "item": "item-a", "price": {"currency": "penny", "amount": 10}, "discount": {"percent": 25},
            "stacks": true, "stock": {"max": 65, "restockSeconds": 12000, "restockAmount": 1},
            "requirements": [{"variable": "skillFishing", "min": 3, "hide": true}, {"reputation": 12.5}],
            "availability": {"weekdays": ["monday"], "daysOfMonth": [1, 31], "everyNthDayOfYear": 3, "randomGroup": "hats", "chance": 0.2}, "disabled": true}""")))
        val offer = (npc.rows.single().content as RowContent.Shop).offers.single()
        assertEquals("rootMenu/items/item-a", offer.id)
        assertEquals(ShopPrice("penny", 10), offer.price)
        assertEquals(ShopDiscount.PercentOff(25), offer.discount)
        assertEquals(true, offer.stacks)
        assertEquals(ShopItemLimitConfig(65, 12000, 1), offer.stock)
        assertEquals(listOf(VariableShopRequirement("skillFishing", 3, true), ReputationShopRequirement(12.5, false)), offer.requirements)
        assertEquals(ShopOfferAvailabilityConfig(setOf(ShopWeekday.MONDAY), setOf(1, 31), 3, "hats", 0.2), offer.availability)
        assertEquals(true, offer.disabled)
    }

    @Test
    fun `ids that can't be told apart or saved`() {
        assertBroken(document("""[{"type": "shop", "id": "s", "offers": [{"id": "a", "item": "x"}]}, {"type": "shop", "id": "s", "offers": [{"id": "a", "item": "x"}]}]"""),
            "rows[1].id: another shop has the id 's'", "rows[1].offers[0].id: another offer has the id 'a'")
        assertBroken(document(shop("""{"id": "a", "item": "x"}""", """{"id": "b", "item": "x"}""")), "rows[0].offers[1].item: this shop already lists 'x'")
        assertBroken(document(shop("""{"id": "a.b", "item": "x"}""")), "rows[0].offers[0].id: must not contain a dot")
    }

    @Test
    fun `offers whose values the format doesn't allow`() {
        assertBrokenOffer(""""price": 5""", "price: must be an object")
        assertBrokenOffer(""""price": {"currency": "gold", "amount": "5"}""", "price.amount: must be a number")
        assertBrokenOffer(""""price": {"currency": "gold", "amount": 1.5}""", "price.amount: must be a whole number")
        assertBrokenOffer(""""price": {"amount": -1}""", "price.currency: is required", "price.amount: must be at least 0, not -1")
        assertBrokenOffer(""""discount": {"percent": 150}""", "discount.percent: must be 1 to 100, not 150")
        assertBroken(document(shop(offer(""""discount": {"percent": 5, "price": 5}"""))), "rows[0].offers[0].discount: must have exactly one of percent and price")
        assertBroken(document(shop(offer(""""discount": {}"""))), "rows[0].offers[0].discount: must have exactly one of percent and price")
        assertBrokenOffer(""""stacks": "yes"""", "stacks: must be true or false")
        assertBrokenOffer(""""stock": {"max": 0, "restockSeconds": 0, "restockAmount": 0}""", "stock.max: must be at least 1, not 0")
        assertBrokenOffer(""""stock": {"max": 5, "restockSeconds": 0, "restockAmount": 1}""", "stock.restockSeconds: must be above 0 when restockAmount is")
        assertBrokenOffer(""""stock": {"max": 5}""", "stock.restockSeconds: is required", "stock.restockAmount: is required")
        assertBroken(document(shop(offer(""""requirements": [{"variable": "a", "min": 1, "reputation": 2}]"""))), "rows[0].offers[0].requirements[0]: must have exactly one of variable and reputation")
        assertBrokenOffer(""""requirements": [{"variable": "a"}, {"reputation": -1}]""", "requirements[0].min: is required", "requirements[1].reputation: must be at least 0")
        assertBrokenOffer(""""availability": {"weekdays": ["mon"], "daysOfMonth": [0, "1"], "everyNthDayOfYear": 0, "chance": 1.5}""",
            "availability.weekdays[0]: 'mon' is not a weekday", "availability.chance: must be 0 to 1",
            "availability.daysOfMonth[0]: must be a whole number from 1 to 31", "availability.daysOfMonth[1]: must be a whole number from 1 to 31",
            "availability.everyNthDayOfYear: must be at least 1, not 0")
    }

    @Test
    fun `a till and a wallet`() {
        assertEquals(NpcDocument.Till("gold", 1000, 1800, 1), read(document(more = """, "till": {"currency": "gold", "max": 1000, "restockSeconds": 1800, "restockAmount": 1}""")).till)
        assertBroken(document(more = """, "till": {"currency": "gold", "max": 0, "restockSeconds": 0, "restockAmount": 1}"""), "till.max: must be at least 1, not 0", "till.restockSeconds: must be above 0 when restockAmount is")
        assertBroken(document(more = """, "wallet": []"""), "wallet: must have 1 to 3 currency units")
        assertBroken(document(more = """, "wallet": ["penny", 5]"""), "wallet[1]: must be text")
    }

    @Test
    fun `a job with every kind of reward`() {
        val job = read(document(more = """, "jobs": [{"id": "q1", "dialogue": "intro", "hint": {"title": "Hint", "body": ["a"]}, "items": [{"item": "item-a", "amount": 99}],
            "rewards": [{"item": "money-silver", "amount": 100}, {"currency": "coin", "unit": "gold", "amount": 5}, {"currency": "dragoncoins", "amount": 300},
                {"variable": "bankBounty", "operation": "subtract", "amount": 0.5}, {"reputation": 12.5}, {"command": "say hi"}, {"command": "say hi", "asConsole": true}]}]""")).jobs.single()
        assertEquals("Hint", job.hint?.title)
        assertNull(job.completion)
        assertEquals(
            listOf(
                Reward.Items(NpcDocument.ItemCount("money-silver", 100)),
                Reward.Money("coin", "gold", 5),
                Reward.Money("dragoncoins", "dragoncoins", 300),
                Reward.Other(NPCQuestVariableReward("bankBounty", NPCQuestVariableOperation.SUBTRACT, 0.5)),
                Reward.Other(NPCQuestReputationReward(12.5)),
                Reward.Other(NPCQuestCommandReward("say hi", false)),
                Reward.Other(NPCQuestCommandReward("say hi", true)),
            ),
            job.rewards,
        )
    }

    @Test
    fun `jobs the format doesn't allow`() {
        assertBrokenJob("{}", ".items: is required", ".id: is required", ".dialogue: is required", ".rewards: is required")
        assertBrokenJob("""{"id": "a", "dialogue": "b", "items": [], "rewards": [{"item": "a", "reputation": 1, "amount": 1}, {}]}""",
            ".rewards[0]: must have exactly one of item, currency, variable, reputation and command", ".rewards[1]: must have exactly one of item, currency, variable, reputation and command")
        assertBrokenJob("""{"id": "a", "dialogue": "b", "items": [], "rewards": [{"variable": "v", "operation": "multiply", "amount": 1}, {"currency": "gold", "amount": 0}, {"reputation": -1}]}""",
            ".rewards[0].operation: must be set, add or subtract", ".rewards[1].amount: must be at least 1, not 0", ".rewards[2].reputation: must be at least 0")
        val eleven = List(11) { """{"item": "a", "amount": 1}""" }
        assertBrokenJob("""{"id": "a", "dialogue": "b", "items": $eleven, "rewards": []}""", ".items: at most 10, not 11")
    }

    @Test
    fun `a reward on an old money variable that can't be paid is skipped alone`() {
        fun reward(operation: String, amount: Number): Pair<Reward, List<Problem>> {
            val parsed = parse(document(more = """, "jobs": [{"id": "a", "dialogue": "b", "items": [], "rewards": [{"variable": "bankDragonCoin", "operation": "$operation", "amount": $amount}]}]"""))
            return parsed.document!!.jobs.single().rewards.single() to parsed.problems
        }
        val (paid, none) = reward("add", 300)
        assertEquals(Reward.Other(NPCQuestVariableReward("bankDragonCoin", NPCQuestVariableOperation.ADD, 300.0)), paid)
        assertEquals(emptyList(), none)
        for ((operation, amount) in listOf("set" to 5, "subtract" to 5, "add" to 0, "add" to 1.5)) {
            val (skipped, problems) = reward(operation, amount)
            assertIs<NPCQuestSkippedReward>((skipped as Reward.Other).reward)
            assertEquals("jobs[0].rewards[0].variable", problems.single().path)
        }
    }

    @Test
    fun `a broken dialogue breaks the document, an unwise one doesn't`() {
        assertBroken(document(more = """, "dialogue": {"entries": [{"node": "a"}], "nodes": {"a": "hi"}}"""), "dialogue.nodes.a: must be an object", "dialogue.entries: points at missing node 'a'")
        val parsed = parse(document(more = """, "dialogue": {"npc": "Carl", "entries": [{"node": "b"}], "nodes": {"a": {"text": "hi"}}}"""))
        assertNotNull(parsed.document)
        assertEquals(listOf("dialogue.entries: points at missing node 'b'", "dialogue.npc: unknown key, ignored"), parsed.problems.map { it.toString() })
    }
}
