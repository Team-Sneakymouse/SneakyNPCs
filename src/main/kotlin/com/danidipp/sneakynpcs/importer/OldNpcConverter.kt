package com.danidipp.sneakynpcs.importer

import com.danidipp.sneakynpcs.content.Fields
import com.danidipp.sneakynpcs.content.Findings
import com.danidipp.sneakynpcs.content.NpcDocumentParser
import com.danidipp.sneakynpcs.content.spacedName
import com.danidipp.sneakynpcs.content.stacksByDefault
import com.danidipp.sneakynpcs.talk.Dialogue
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.InvalidConfigurationException
import org.bukkit.configuration.file.YamlConfiguration

/**
 * TEMPORARY, with the rest of this package: turns an NPC's old sources (its `npc/<id>.yml`, and what the jar said about
 * it) into its document. It keeps what players see, pay and have saved: the hub's rows and their order, offers with the
 * ids their stock is saved under, quest ids.
 */
internal object OldNpcConverter {
    /** [documents] by NPC id. [leftOut]: files that make no NPC, with the reason. [remarks]: what the documents dropped. */
    class Converted(val documents: Map<String, JsonObject>, val leftOut: Map<String, String>, val remarks: List<String>)

    private class CannotConvert(message: String) : Exception(message)

    private val ID = Regex("[A-Za-z0-9_]{1,64}")

    /** Converts the server's [files] (YAML by NPC id) and the NPCs that only the jar has. */
    fun convert(files: Map<String, String>): Converted {
        val documents = LinkedHashMap<String, JsonObject>()
        val leftOut = LinkedHashMap<String, String>()
        val remarks = mutableListOf<String>()
        fun known(id: String) = (documents.keys + leftOut.keys).any { it.equals(id, ignoreCase = true) }
        fun add(id: String, make: () -> JsonObject) {
            try {
                if (!id.matches(ID)) throw CannotConvert("an NPC id is 1 to 64 letters, digits and _")
                if (documents.keys.any { it.equals(id, ignoreCase = true) }) throw CannotConvert("another file has the same id in other case")
                val document = make()
                val parsed = NpcDocumentParser.parse(id, document.toString())
                if (parsed.document == null) throw CannotConvert(parsed.problems.joinToString("; "))
                remarks += parsed.problems.map { "$id: $it" }
                documents[id] = document
            } catch (e: CannotConvert) {
                leftOut[id] = e.message!!
            } catch (e: InvalidConfigurationException) {
                leftOut[id] = "not valid YAML: ${e.message}"
            }
        }
        for ((file, yaml) in files.toSortedMap()) {
            val id = JarContent.spelled(file)
            add(id) { npc(id, yaml, remarks) }
        }
        for (id in JarContent.NPCS) if (!known(id)) add(id) { npc(id, JarContent.npc(id), remarks) }
        for (file in JarContent.DIALOGUES) if (!known(file)) {
            val dialogue = JarContent.dialogue(file)
            val id = dialogue.get("npc").asString
            // only a conversation: quests of others may still be handed in here
            add(id) { document(id, id.lowercase(), null, emptyList(), emptyList(), remarks) }
        }
        return Converted(documents, leftOut, remarks)
    }

    // --- one NPC

    private fun npc(id: String, yaml: String, remarks: MutableList<String>): JsonObject {
        val root = YamlConfiguration().apply { loadFromString(yaml) }
        val style = root.getString("style")?.trim().orEmpty()
        if (style.isEmpty() || style != style.lowercase()) throw CannotConvert("style: missing or not lower case")
        val till = Node.of(root.get("wallet"), "wallet").run {
            allow("currency", "max", "restockInterval", "restockAmount")
            json("currency" to text("currency"), "max" to whole("max"), "restockSeconds" to whole("restockInterval"), "restockAmount" to whole("restockAmount"))
        }
        val menu = Node.of(root.get("rootMenu"), "rootMenu")
        val menus = if (menu.type == "selection") options(menu) else listOf(menu)
        val nested = menus.filter { it.type == "selection" }
        if (nested.isNotEmpty()) remarks += "$id: only the quests of ${nested.joinToString { it.path }} are imported; its rows never showed"
        return document(id, style, till, menus - nested.toSet(), menus.flatMap(::jobs), remarks)
    }

    private fun options(menu: Node): List<Node> {
        menu.allow("type", "gui", "options")
        menu.text("gui")
        return menu.nodes("options").also { if (it.size != 4) throw CannotConvert("${menu.path}.options: must have 4 entries, not ${it.size}") }
    }

    private fun jobs(menu: Node): List<JsonObject> = when (menu.type) {
        "selection" -> options(menu).flatMap(::jobs)
        "quest" -> {
            menu.allow("type", "quests")
            menu.nodes("quests").also { if (it.isEmpty()) throw CannotConvert("${menu.path}.quests: empty") }.map(::job)
        }
        else -> emptyList()
    }

    /** The document of NPC [id], whose rows come from its dialogue and its [menus] the way the hub made them. */
    private fun document(id: String, style: String, till: JsonObject?, menus: List<Node>, jobs: List<JsonObject>, remarks: MutableList<String>): JsonObject {
        val look = JarContent.screens.let { table -> table.getKeys(false).firstOrNull { it.equals(id, ignoreCase = true) }?.let(table::getConfigurationSection) }
        val labels = look?.getConfigurationSection("labels")
        val icons = look?.getConfigurationSection("icons")
        val usedLabels = HashSet<String>()
        fun row(type: String, key: String, vararg own: Pair<String, Any?>): JsonObject {
            // only external rows had a hint of their own
            val hint = if (type == "external") "${key}_hint" else null
            usedLabels += listOfNotNull(key, hint)
            return json("type" to type, *own, "label" to labels?.getString(key), "hint" to hint?.let { labels?.getString(it) }, "icon" to icons?.getString(key))
        }

        val dialogue = if (id.lowercase() in JarContent.DIALOGUES) dialogue(id) else null
        val shops = mutableListOf<JsonObject>()
        val others = mutableListOf<JsonObject>()
        val seen = HashMap<String, Int>()
        for (menu in menus) {
            val type = menu.type
            val key = seen.merge(type, 1, Int::plus)!!.let { if (it > 1) "$type$it" else type }
            when (type) {
                "shop" -> shops += row("shop", key, "id" to key, "offers" to offers(id, key, menu))
                "tailor" -> {
                    menu.allow("type", "shirt", "pants", "both")
                    others += row("tailor", key, "shirt" to button(menu.node("shirt")), "pants" to button(menu.node("pants")), "both" to button(menu.node("both")))
                }
                "bank" -> others += row("bank", key).also { menu.allow("type", "gates", "noteDepositRegion") }
                "external" -> {
                    menu.allow("type", "magicspell", "command")
                    others += row("external", key, "spell" to menu.map["magicspell"], "command" to menu.map["command"])
                }
                // a locked row, the tax counter and the old quest menu never showed on the hub
                "custom" -> menu.allow("type", "gui").also { menu.text("gui") }
                "taxes", "quest" -> Unit
                else -> throw CannotConvert("${menu.path}.type: unknown menu type '$type'")
            }
        }
        val rows = listOfNotNull(
            dialogue?.let { row("talk", "talk") },
            if (shops.isNotEmpty() || dialogue?.quests == true) row("quests", "quests") else null,
        ) + shops + others
        val unfit = rows.drop(NpcDocumentParser.MAX_ROWS).takeIf { it.isNotEmpty() }?.let { "Rows that never fitted on the hub: ${it.joinToString()}" }
        if (unfit != null) remarks += "$id: $unfit"
        val unused = labels?.getKeys(false)?.filterNot { it in usedLabels }?.takeIf { it.isNotEmpty() }
            ?.let { keys -> "Labels of rows it doesn't have now: ${keys.joinToString { "$it: ${labels.getString(it)}" }}" }
        val wallet = look?.getStringList("wallet")?.map { it.trim().lowercase() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }
        return json(
            "format" to NpcDocumentParser.FORMAT,
            "name" to (look?.getString("name") ?: spacedName(id)),
            "title" to look?.getString("title")?.takeIf { it.isNotBlank() },
            "portrait" to look?.getString("portrait")?.lowercase(),
            "style" to style,
            "aliases" to JarContent.RENAMED[id]?.let(::array),
            "wallet" to wallet?.take(NpcDocumentParser.MAX_WALLET)?.let(::array),
            "till" to till,
            "journal" to if (JarContent.WITHOUT_JOURNAL.any { it.equals(id, ignoreCase = true) }) false else null,
            "rows" to array(rows.take(NpcDocumentParser.MAX_ROWS)),
            "jobs" to jobs.takeIf { it.isNotEmpty() }?.let(::array),
            "dialogue" to dialogue?.json,
            "note" to listOfNotNull(JarContent.note(id), unfit, unused).joinToString(". ").takeIf { it.isNotEmpty() },
        )
    }

    private class OldDialogue(val json: JsonObject, val quests: Boolean)

    private fun dialogue(id: String): OldDialogue {
        val json = JarContent.dialogue(id)
        json.remove("npc")
        // the quest log lists quests in the order of the file, which the database doesn't keep
        val read = Dialogue.read(id, Fields(json.deepCopy(), "dialogue", Findings()))
        val order = (read.quests + read.steps).map { it.id }
        if (order.size > 1) json.add("questOrder", array(order))
        return OldDialogue(json, read.quests.isNotEmpty())
    }

    // --- shops

    private fun offers(npcId: String, shop: String, menu: Node): JsonArray {
        menu.allow("type", "items", "bankDisplay")
        val own = menu.nodes("items").map { offer(it, menu.path) }
        if (own.isEmpty()) throw CannotConvert("${menu.path}.items: empty")
        val jar = JarContent.offers.filter { it.npc.equals(npcId, ignoreCase = true) && it.shop == shop }
        val led = jar.asReversed().fold(own) { offers, lead -> lead(offers, lead.item) { jarOffer(lead) } }
        val front = JarContent.FRONT.entries.firstOrNull { (at, _) -> at.first.equals(npcId, ignoreCase = true) && at.second == shop }?.value.orEmpty()
        return array(front.asReversed().fold(led) { offers, item -> lead(offers, item) { null } })
    }

    /** [offers] with the one of [item] moved to the front, or [make]'s put there when there is none. */
    private fun lead(offers: List<JsonObject>, item: String, make: () -> JsonObject?): List<JsonObject> {
        fun matches(offer: JsonObject) = offer.get("item").asString.equals(item, ignoreCase = true)
        val first = offers.firstOrNull(::matches) ?: make() ?: return offers
        return listOf(first) + offers.filterNot(::matches)
    }

    private fun jarOffer(offer: JarContent.Offer) = json(
        "id" to "jar_${offer.item}",
        "item" to offer.item,
        "price" to json("currency" to offer.currency, "amount" to offer.amount),
        "stacks" to if (stacksByDefault(offer.item)) false else null,
        "note" to offer.note,
    )

    private fun offer(entry: Node, shopPath: String): JsonObject {
        entry.allow("item", "buyStacks", "requirements", "limits", "availability", "price", "discount")
        val item = entry.text("item")
        val availability = entry.optional("availability")
        return json(
            // the key the stock of this offer is saved under in player files
            "id" to "${shopPath.replace(".", "/").replace(Regex("\\[(\\d+)]"), "/$1")}/items/$item",
            "item" to item,
            "price" to entry.optional("price")?.run {
                allow("currency", "amount")
                json("currency" to text("currency"), "amount" to map["amount"])
            },
            "discount" to if ("discount" in entry.map) entry.node("discount").let { json("percent" to it.map["percent"], "price" to it.map["price"]) } else null,
            "stacks" to entry.map["buyStacks"],
            "stock" to entry.optional("limits")?.run {
                allow("maxQuantity", "restockInterval", "restockAmount")
                json("max" to whole("maxQuantity"), "restockSeconds" to whole("restockInterval"), "restockAmount" to whole("restockAmount"))
            },
            "requirements" to if (entry.map["requirements"] == null) null else array(entry.nodes("requirements").map(::requirement)),
            // an empty block meant never
            "availability" to availability?.takeIf { it.map.isNotEmpty() }?.run {
                allow("weekdays", "daysOfMonth", "everyNthDayOfYear", "randomGroup", "chance")
                json(*map.map { (key, value) -> key as String to value }.toTypedArray())
            },
            "disabled" to if (availability?.map?.isEmpty() == true) true else null,
        )
    }

    private fun requirement(entry: Node): JsonObject {
        entry.allow("variable", "min", "reputation", "hideOffer")
        return json(
            "variable" to entry.map["variable"],
            "min" to if ("variable" in entry.map) entry.whole("min") else null,
            "reputation" to entry.map["reputation"],
            "hide" to entry.map["hideOffer"],
        )
    }

    private fun button(entry: Node): JsonObject {
        entry.allow("title", "lore", "priceCurrency", "priceAmount")
        return json(
            "title" to entry.text("title"),
            "lore" to entry.map["lore"],
            "price" to json("currency" to entry.text("priceCurrency"), "amount" to entry.whole("priceAmount")),
        )
    }

    // --- quests

    private fun job(entry: Node): JsonObject {
        entry.allow("quest", "dialogue", "hint", "completion", "items", "reward")
        return json(
            "id" to entry.text("quest"),
            "dialogue" to entry.text("dialogue"),
            "hint" to entry.optional("hint")?.let(::tooltip),
            "completion" to entry.optional("completion")?.let(::tooltip),
            "items" to array(entry.nodes("items").map { it.allow("item", "amount"); json("item" to it.text("item"), "amount" to it.whole("amount")) }),
            "rewards" to array(entry.nodes("reward").also { if (it.isEmpty()) throw CannotConvert("${entry.path}.reward: empty") }.map(::reward)),
        )
    }

    private fun tooltip(entry: Node): JsonObject {
        entry.allow("title", "body")
        return json("title" to entry.text("title"), "body" to entry.map["body"])
    }

    private fun reward(entry: Node): JsonObject {
        entry.allow("item", "amount", "currency", "unit", "variable", "operation", "reputation", "command", "asConsole")
        // numbers may be written as text
        return json(*entry.map.map { (key, value) ->
            key as String to if (key in setOf("amount", "reputation") && value is String) value.toBigDecimalOrNull() ?: value else value
        }.toTypedArray())
    }

    // --- YAML and JSON

    private class Node(val map: Map<*, *>, val path: String) {
        val type: String get() = text("type").lowercase()

        fun allow(vararg keys: String) {
            val unknown = map.keys.filterNot { it in keys }
            if (unknown.isNotEmpty()) throw CannotConvert("$path: unknown keys ${unknown.joinToString()}")
        }

        fun text(key: String): String = (map[key] as? String)?.takeIf { it.isNotBlank() } ?: throw CannotConvert("$path.$key: missing or not text")

        fun whole(key: String): Long = when (val value = map[key]) {
            is Number -> value.toLong()
            is String -> value.toLongOrNull()
            else -> null
        } ?: throw CannotConvert("$path.$key: missing or not a number")

        fun node(key: String) = of(map[key], "$path.$key")
        fun optional(key: String): Node? = if (map[key] == null) null else node(key)
        fun nodes(key: String): List<Node> =
            (map[key] as? List<*> ?: throw CannotConvert("$path.$key: missing or not a list")).mapIndexed { i, entry -> of(entry, "$path.$key[$i]") }

        companion object {
            fun of(value: Any?, path: String) = when (value) {
                is Map<*, *> -> Node(value, path)
                is ConfigurationSection -> Node(value.getValues(false), path)
                else -> throw CannotConvert("$path: missing or not a section")
            }
        }
    }

    /** An object of these keys, without those whose value is null. */
    private fun json(vararg entries: Pair<String, Any?>) = JsonObject().apply {
        for ((key, value) in entries) if (value != null) add(key, element(value))
    }

    private fun array(entries: List<Any?>) = JsonArray().apply { entries.forEach { add(element(it)) } }

    private fun element(value: Any?): JsonElement = GSON.toJsonTree(value)

    private val GSON = com.google.gson.Gson()
}
