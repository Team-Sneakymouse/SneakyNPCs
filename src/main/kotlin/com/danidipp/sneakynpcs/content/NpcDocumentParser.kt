package com.danidipp.sneakynpcs.content

import com.danidipp.sneakynpcs.ShopItemLimitConfig
import com.danidipp.sneakynpcs.ShopOfferAvailabilityConfig
import com.danidipp.sneakynpcs.ShopWeekday
import com.danidipp.sneakynpcs.content.NpcDocument.Offer
import com.danidipp.sneakynpcs.content.NpcDocument.Row
import com.danidipp.sneakynpcs.content.NpcDocument.RowContent
import com.danidipp.sneakynpcs.content.NpcDocument.Till
import com.danidipp.sneakynpcs.menus.ExternalMenuAction
import com.danidipp.sneakynpcs.menus.TailorButtonConfig
import com.danidipp.sneakynpcs.shop.ReputationShopRequirement
import com.danidipp.sneakynpcs.shop.ShopDiscount
import com.danidipp.sneakynpcs.shop.ShopItemRequirement
import com.danidipp.sneakynpcs.shop.DailyLimit
import com.danidipp.sneakynpcs.shop.ShopPrice
import com.danidipp.sneakynpcs.shop.VariableShopRequirement
import com.danidipp.sneakynpcs.talk.Dialogue
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser

/** A read document, or null when it can't be read; [problems] say why, or what was remarked on. */
data class ParsedNpc(val document: NpcDocument?, val problems: List<Problem>)

/**
 * Reads an NPC document (docs/npc-content.md). It knows only the format: anything the format doesn't allow makes the
 * document unreadable, an unknown key is only reported. What the server doesn't have is [NpcResolver]'s business.
 */
object NpcDocumentParser {
    const val FORMAT = 1
    const val MAX_ROWS = 4
    const val MAX_WALLET = 3

    fun parse(npcId: String, json: String): ParsedNpc {
        val root = try {
            JsonParser.parseString(json) as? JsonObject
        } catch (_: JsonParseException) {
            null
        } ?: return ParsedNpc(null, listOf(Problem("", "is not a JSON object")))
        val findings = Findings()
        val fields = Fields(root, "", findings)
        if (fields.int("format") != FORMAT) return ParsedNpc(null, listOf(Problem("format", "must be $FORMAT")))
        val document = document(npcId, fields)
        fields.done()
        return ParsedNpc(document.takeIf { findings.errors.isEmpty() }, findings.errors + findings.remarks)
    }

    private fun document(npcId: String, f: Fields): NpcDocument {
        f.ignore("note")
        val dialogue = f.obj("dialogue")?.let { Dialogue.read(npcId, it) }
        val rows = f.required("rows", emptyList(), f::objects)
        if (rows.size > MAX_ROWS) f.error("rows", "at most $MAX_ROWS, not ${rows.size}")
        val offerIds = HashSet<String>()
        val shopIds = HashSet<String>()
        val style = f.requiredText("style")
        if (style != style.lowercase()) f.error("style", "must be lower case")
        val wallet = f.texts("wallet")
        if (wallet != null && wallet.size !in 1..MAX_WALLET) f.error("wallet", "must have 1 to $MAX_WALLET currency units")
        val parsed = rows.map { row(it, offerIds, shopIds, dialogue != null) }
        for (single in listOf(RowContent.Talk, RowContent.Quests)) {
            if (parsed.count { it.content == single } > 1) f.error("rows", "at most one ${single.toString().lowercase()} row")
        }
        return NpcDocument(
            name = f.requiredText("name"),
            title = f.text("title") ?: "",
            portrait = f.text("portrait"),
            style = style,
            wallet = wallet,
            till = f.obj("till")?.let(::till),
            journal = f.flag("journal") ?: true,
            buysContraband = f.flag("buysContraband") ?: false,
            rows = parsed,
            jobs = jobs(f),
            dialogue = dialogue,
        )
    }

    /** Only the ids: the rest of a job is kept in the document for editors, and nothing here uses it. */
    private fun jobs(document: Fields): List<String> {
        val ids = HashSet<String>()
        return document.objects("jobs").orEmpty().map { f ->
            val id = f.requiredText("id")
            if (id.isNotEmpty() && !ids.add(id)) f.error("id", "another job has the id '$id'")
            id
        }
    }

    private fun till(f: Fields): Till {
        val till = Till(
            currency = f.requiredText("currency"),
            max = f.required("max", 1L) { f.whole(it, 1L..Long.MAX_VALUE) },
            restockSeconds = f.required("restockSeconds", 0L) { f.whole(it) },
            restockAmount = f.required("restockAmount", 0L) { f.whole(it) },
        )
        restocks(f, till.restockSeconds, till.restockAmount)
        f.done()
        return till
    }

    private fun restocks(f: Fields, seconds: Long, amount: Long) {
        if (amount > 0 && seconds == 0L) f.error("restockSeconds", "must be above 0 when restockAmount is")
    }

    // --- rows

    private fun row(f: Fields, offerIds: MutableSet<String>, shopIds: MutableSet<String>, hasDialogue: Boolean): Row {
        val content = when (f.requiredText("type")) {
            "talk" -> RowContent.Talk.also { if (!hasDialogue) f.error("type", "a talk row needs a dialogue") }
            "quests" -> RowContent.Quests
            "bank" -> RowContent.Bank
            "shop" -> shop(f, offerIds, shopIds)
            "tailor" -> RowContent.Tailor(tailorButton(f, "shirt"), tailorButton(f, "pants"), tailorButton(f, "both"))
            "external" -> external(f)
            else -> RowContent.Bank.also { if (f.text("type") != null) f.error("type", "must be talk, quests, shop, tailor, bank or external") }
        }
        val row = Row(content, f.text("label"), f.text("hint"), f.text("icon"))
        f.done()
        return row
    }

    private fun external(f: Fields): RowContent {
        val spell = f.text("spell")
        val command = f.text("command")
        if ((spell == null) == (command == null)) f.error("must have exactly one of spell and command")
        return RowContent.External(if (command != null) ExternalMenuAction.ConsoleCommand(command) else ExternalMenuAction.MagicSpell(spell ?: ""))
    }

    private fun tailorButton(row: Fields, key: String): TailorButtonConfig {
        val nothing = TailorButtonConfig("", emptyList(), ShopPrice("", 1))
        return row.required(key, nothing) {
            row.obj(it)?.let { f ->
                val button = TailorButtonConfig(f.requiredText("title"), f.required("lore", emptyList(), f::texts), f.required("price", nothing.price) { price(f, 1) })
                f.done()
                button
            }
        }
    }

    private fun price(f: Fields, least: Int): ShopPrice? = f.obj("price")?.let { p ->
        val price = ShopPrice(p.requiredText("currency"), p.required("amount", least) { p.int(it, least..Int.MAX_VALUE) })
        p.doneExact()
        price
    }

    private fun shop(f: Fields, offerIds: MutableSet<String>, shopIds: MutableSet<String>): RowContent {
        val id = f.requiredText("id")
        if (id.isNotEmpty() && !shopIds.add(id)) f.error("id", "another shop has the id '$id'")
        val items = HashSet<String>()
        val offers = f.required("offers", emptyList(), f::objects).map { o ->
            val offer = offer(o)
            if (offer.id.isNotEmpty() && !offerIds.add(offer.id)) o.error("id", "another offer has the id '${offer.id}'")
            if (offer.item.isNotEmpty() && !items.add(offer.item)) o.error("item", "this shop already lists '${offer.item}'")
            offer
        }
        return RowContent.Shop(id, offers)
    }

    private fun offer(f: Fields): Offer {
        f.ignore("note")
        val id = f.requiredText("id")
        // a player's stock is saved under it, and YAML reads a dot as a path
        if ('.' in id) f.error("id", "must not contain a dot")
        val offer = Offer(
            id = id,
            item = f.requiredText("item"),
            price = price(f, 0),
            discount = f.obj("discount")?.let(::discount),
            stacks = f.flag("stacks"),
            stock = f.obj("stock")?.let(::stock),
            daily = f.obj("daily")?.let(::daily),
            requirements = f.objects("requirements")?.mapNotNull(::requirement) ?: emptyList(),
            availability = f.obj("availability")?.let(::availability),
            disabled = f.flag("disabled") ?: false,
        )
        f.doneExact()
        return offer
    }

    private fun discount(f: Fields): ShopDiscount? {
        val percent = f.int("percent", 1..100)
        val price = f.int("price")
        if (f.has("percent") == f.has("price")) f.error("must have exactly one of percent and price")
        f.doneExact()
        return percent?.let(ShopDiscount::PercentOff) ?: price?.let(ShopDiscount::FixedPrice)
    }

    private fun stock(f: Fields): ShopItemLimitConfig {
        val stock = ShopItemLimitConfig(
            maxQuantity = f.required("max", 1) { f.int(it, 1..Int.MAX_VALUE) },
            restockIntervalSeconds = f.required("restockSeconds", 0L) { f.whole(it) },
            restockAmount = f.required("restockAmount", 0) { f.int(it) },
        )
        restocks(f, stock.restockIntervalSeconds, stock.restockAmount.toLong())
        f.doneExact()
        return stock
    }

    private fun daily(f: Fields): DailyLimit {
        val daily = DailyLimit(f.required("max", 1) { f.int(it, 1..Int.MAX_VALUE) }, f.requiredText("of"))
        // what was bought is saved as <npc>/<of>=<count>,...
        if (daily.of.any { it in "|,=/" }) f.error("of", "must not contain | , = or /")
        f.doneExact()
        return daily
    }

    private fun requirement(f: Fields): ShopItemRequirement? {
        val reputation = f.number("reputation")
        val hide = f.flag("hide") ?: false
        if (f.has("variable") == f.has("reputation")) f.error("must have exactly one of variable and reputation")
        if (reputation != null && reputation < 0) f.error("reputation", "must be at least 0")
        val requirement = when {
            f.has("variable") -> VariableShopRequirement(f.text("variable") ?: "", f.required("min", 0) { f.int(it, Int.MIN_VALUE..Int.MAX_VALUE) }, hide)
            reputation != null -> ReputationShopRequirement(reputation, hide)
            else -> null
        }
        f.doneExact()
        return requirement
    }

    private fun availability(f: Fields): ShopOfferAvailabilityConfig {
        val weekdays = f.texts("weekdays")?.mapIndexedNotNull { i, day ->
            ShopWeekday.entries.firstOrNull { it.name.equals(day, ignoreCase = true) } ?: null.also { f.error("weekdays[$i]", "'$day' is not a weekday") }
        }
        val chance = f.number("chance")
        if (chance != null && chance !in 0.0..1.0) f.error("chance", "must be 0 to 1")
        val availability = ShopOfferAvailabilityConfig(
            weekdays = weekdays?.toSet() ?: emptySet(),
            daysOfMonth = f.wholes("daysOfMonth", 1..31)?.toSet() ?: emptySet(),
            everyNthDayOfYear = f.int("everyNthDayOfYear", 1..Int.MAX_VALUE),
            randomGroup = f.text("randomGroup"),
            chance = chance,
        )
        f.doneExact()
        return availability
    }
}
