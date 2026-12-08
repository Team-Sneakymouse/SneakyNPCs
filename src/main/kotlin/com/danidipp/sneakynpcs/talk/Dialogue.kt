package com.danidipp.sneakynpcs.talk

import com.danidipp.sneakynpcs.money.MoneyCommands
import com.danidipp.sneakynpcs.money.MoneyVariables
import com.danidipp.sneakynpcs.money.TypedMoney
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.InputStream
import java.io.InputStreamReader
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Logger

/**
 * One NPC's conversation tree, read from the jar (src/main/resources/dialogue/<npc id, lower case>.json). The files are
 * made in tools/dialogue-editor/index.html, which draws the tree and previews the talk screen; see docs/dialogue.md.
 *
 * A conversation starts at the first [entries] node whose conditions pass. Each node is a line of speech and up to
 * three [DialogueOption]s; an option leads to another node, or ends the talk when it has no `next`.
 */
data class Dialogue(
    val npcId: String,
    val label: String,
    val hint: String,
    val voice: Voice,
    /** characters revealed per tick */
    val speed: Int,
    val entries: List<Entry>,
    val nodes: Map<String, DialogueNode>,
    val warnings: List<String>,
    /** extra nodes `@chat` may pick besides the daily openers (the file's `chat` list) */
    val chat: List<String> = emptyList(),
    /** quests found in this file (flags `<quest>_taken` / `<quest>_done`), with titles from its optional `quests` block */
    val quests: List<Quest> = emptyList(),
    /** cross-NPC arc steps this file hands out (`quests` entries with `taken`), often handed in at another NPC */
    val steps: List<Quest> = emptyList(),
) {
    /** the nodes `@chat` picks from: the daily openers plus the file's `chat` list */
    val chatPool: List<String> get() = ((entries.lastOrNull { it.also.isNotEmpty() }?.pool ?: emptyList()) + chat).distinct().filter { it in nodes }

    data class Voice(val sound: String, val pitch: Float, val variance: Float, val volume: Float, val every: Int)
    /** [node] plus [also]: one of them is picked at random each time this entry starts the talk */
    data class Entry(val node: String, val conditions: List<Condition>, val also: List<String> = emptyList()) {
        val pool get() = listOf(node) + also
    }

    companion object {
        const val MAX_OPTIONS = 3
        const val HUB = "@hub"
        /** an answer's `next`: a random chat, one of the daily openers (the last entry's `also`) or the file's `chat` nodes */
        const val CHAT = "@chat"

        private val cache = ConcurrentHashMap<String, Result<Dialogue?>>()
        var logger: Logger? = null
        /** Which item ids are cash of SneakyEconomy; set on enable, so a command that gives cash is caught at load. */
        var isCash: (String) -> Boolean = { false }
        /** Whether an economy currency has a unit (`coin`/`gold`, `dragoncoins`/`dragoncoins`); set on enable. */
        var knowsUnit: (currency: String, unit: String) -> Boolean = { _, _ -> true }

        /** The NPC's dialogue from the jar, or null if it has none (or its file is broken: the console says why). */
        fun of(npcId: String): Dialogue? = cache.getOrPut(npcId.lowercase()) {
            runCatching {
                val stream = Dialogue::class.java.getResourceAsStream("/dialogue/${npcId.lowercase()}.json") ?: return@runCatching null
                parse(npcId, stream).also { d -> d.warnings.forEach { logger?.warning("Dialogue '$npcId': $it") } }
            }.onFailure { logger?.warning("Dialogue '$npcId' couldn't be read: ${it.message}") }
        }.getOrNull()

        /** The ids (file names, lower case) of every dialogue in the jar. */
        val ids: List<String> by lazy {
            runCatching {
                val jar = java.io.File(Dialogue::class.java.protectionDomain.codeSource.location.toURI())
                java.util.jar.JarFile(jar).use { f ->
                    f.entries().asSequence().map { it.name }.filter { it.startsWith("dialogue/") && it.endsWith(".json") }
                        .map { it.removePrefix("dialogue/").removeSuffix(".json") }.sorted().toList()
                }
            }.onFailure { logger?.warning("Couldn't list the dialogue files: ${it.message}") }.getOrDefault(emptyList())
        }

        /** Every dialogue in the jar that loads. */
        fun all(): List<Dialogue> = ids.mapNotNull { of(it) }

        fun parse(npcId: String, stream: InputStream): Dialogue {
            val root = stream.use { JsonParser.parseReader(InputStreamReader(it, Charsets.UTF_8)).asJsonObject }
            val warnings = mutableListOf<String>()
            val moneyLines = mutableListOf<String>()
            val voiceJson = root.obj("voice")
            val voice = Voice(
                sound = voiceJson?.str("sound") ?: "minecraft:block.note_block.bit",
                pitch = voiceJson?.num("pitch")?.toFloat() ?: 1.2f,
                variance = voiceJson?.num("variance")?.toFloat() ?: 0.15f,
                volume = voiceJson?.num("volume")?.toFloat() ?: 0.5f,
                every = voiceJson?.num("every")?.toInt()?.coerceAtLeast(1) ?: 2,
            )
            val nodes = LinkedHashMap<String, DialogueNode>()
            root.obj("nodes")?.entrySet()?.forEach { (id, el) ->
                val n = el.asJsonObject
                val options = n.arr("options").mapIndexed { i, o ->
                    val opt = o.asJsonObject
                    DialogueOption(
                        id = opt.str("id") ?: "$id.$i",
                        text = clean(opt.str("text") ?: ""),
                        next = opt.str("next")?.takeIf { it.isNotBlank() },
                        once = opt.bool("once"),
                        daily = opt.num("daily")?.toInt()?.takeIf { it > 0 },
                        conditions = conditions(opt.arr("if"), "opt/$id/${opt.str("id") ?: i}"),
                        actions = actions(opt.arr("do"), "opt/$id/${opt.str("id") ?: i}", moneyLines),
                    )
                }
                val alt = n.arr("alt").mapNotNull { it.takeIf { j -> j.isJsonPrimitive }?.asString?.let(::clean) }
                nodes[id] = DialogueNode(id, clean(n.str("text") ?: ""), options, actions(n.arr("do"), "node/$id", moneyLines), n.bool("once"), alt)
            }
            val entries = root.arr("entries").map { e ->
                val o = e.asJsonObject
                Entry(o.str("node") ?: "", conditions(o.arr("if"), "entry/${o.str("node")}"), o.arr("also").mapNotNull { it.takeIf { j -> j.isJsonPrimitive }?.asString })
            }.ifEmpty { listOfNotNull(root.str("start")?.let { Entry(it, emptyList()) }) }
                .ifEmpty { listOfNotNull(nodes.keys.firstOrNull()?.let { Entry(it, emptyList()) }) }

            if (moneyLines.isNotEmpty()) warnings += "commands that moved old money: " + moneyLines.joinToString("; ")
            // checks: links to missing nodes, too many options, repeated once ids
            entries.flatMap { it.pool }.filter { it !in nodes }.forEach { warnings += "entry points at missing node '$it'" }
            val onceIds = HashSet<String>()
            for (node in nodes.values) {
                if (node.options.size > MAX_OPTIONS) warnings += "node '${node.id}' has ${node.options.size} options; at most $MAX_OPTIONS show at once"
                for (o in node.options) {
                    if (o.next != null && o.next != HUB && o.next != CHAT && o.next !in nodes) warnings += "option '${o.id}' in '${node.id}' leads to missing node '${o.next}'"
                    if (o.once && !onceIds.add(o.id)) warnings += "once-only option id '${o.id}' is used twice; they share one memory"
                }
            }
            val (quests, steps) = findQuests(nodes, entries, root.obj("quests"), warnings).partition { !it.step }
            return Dialogue(
                chat = root.arr("chat").mapNotNull { it.takeIf { j -> j.isJsonPrimitive }?.asString },
                quests = quests,
                steps = steps,
                npcId = root.str("npc") ?: npcId,
                label = root.str("label") ?: "Talk",
                hint = root.str("hint") ?: "Have a word",
                voice = voice,
                speed = root.num("speed")?.toInt()?.coerceIn(1, 20) ?: 1,
                entries = entries,
                nodes = nodes,
                warnings = warnings,
            )
        }

        /**
         * Every quest the file hands out: an action that sets `<quest>_taken`. Its turn-in is the entry that opens on
         * `<quest>_taken` with `has` checks (the `<short>_tin` notice, or an older payoff scene), else the answer that
         * checks `has` and sets `<quest>_done`. Title and summary come from the file's `quests` block.
         *
         * A `quests` entry with `taken` is a quest on its own (in [steps], not [quests]), even with no `_taken` action here: a step of an arc that
         * sends the character to another NPC (the `jfeud_*` flags). `taken`: flag(s) that must all be set, `done`:
         * flag(s) of which any one finishes it, `at`: the NPC (dialogue id) it's handed in at, default this one, `node`:
         * the hand-in node(s) there, default its entries that open on every `taken` flag ([QuestBook] picks the first
         * whose flags pass). Its items are those entries' `has` checks; with none, talking to that NPC hands it in.
         */
        private fun findQuests(nodes: Map<String, DialogueNode>, entries: List<Entry>, meta: JsonObject?, warnings: MutableList<String>): List<Quest> {
            fun flags(actions: List<Action>) = actions.map { if (it is Action.Once) it.action else it }.filterIsInstance<Action.SetFlag>().filter { it.set }.map { it.flag }
            val ids = LinkedHashSet<String>()
            for (n in nodes.values) {
                (flags(n.actions) + n.options.flatMap { flags(it.actions) }).filter { it.endsWith(TAKEN) }.forEach { ids += it.removeSuffix(TAKEN) }
            }
            val own = ids.map { id ->
                val taken = Condition.Flag(id + TAKEN, true)
                val entry = entries.firstOrNull { e -> taken in e.conditions && e.conditions.any { it is Condition.Has } }
                var node = entry?.node
                var items = entry?.conditions?.filterIsInstance<Condition.Has>().orEmpty()
                if (entry == null) {
                    for (n in nodes.values) {
                        val o = n.options.firstOrNull { o -> o.conditions.any { it is Condition.Has } && (id + DONE) in flags(o.actions) } ?: continue
                        node = n.id
                        items = o.conditions.filterIsInstance<Condition.Has>()
                        break
                    }
                }
                val m = meta?.obj(id)
                if (m == null && meta != null) warnings += "quest '$id' has no title in the quests block"
                Quest(id, m?.str("title")?.let(::clean) ?: Quest.fallbackTitle(id), m?.str("summary")?.let(::clean) ?: "", node, items)
            }
            val steps = meta?.entrySet().orEmpty().filter { (id, el) -> id !in ids && el.isJsonObject && el.asJsonObject.has("taken") }.map { (id, el) ->
                val m = el.asJsonObject
                val taken = m.strs("taken")
                val done = m.strs("done").ifEmpty { listOf(id + DONE) }
                val at = m.str("at")?.takeIf { it.isNotBlank() }
                val local = if (at == null) entries.filter { e -> taken.all { Condition.Flag(it, true) in e.conditions } }.map { it.node } else emptyList()
                val node = m.strs("node").ifEmpty { local }
                val items = entries.firstOrNull { it.node == node.firstOrNull() }?.conditions?.filterIsInstance<Condition.Has>().orEmpty()
                if (taken.isEmpty()) warnings += "quest '$id' has an empty taken list"
                Quest(id, m.str("title")?.let(::clean) ?: Quest.fallbackTitle(id), m.str("summary")?.let(::clean) ?: "",
                    node.firstOrNull(), if (at == null) items else emptyList(), taken, done, at, node, step = true)
            }
            return own + steps
        }

        const val TAKEN = "_taken"
        const val DONE = "_done"

        /** [where] names the spot (entry or answer), so a chance roll can be remembered for it */
        private fun conditions(arr: List<JsonElement>, where: String) = arr.mapIndexedNotNull { i, el ->
            val o = el.asJsonObject
            when (o.str("type")) {
                "flag" -> Condition.Flag(o.str("flag") ?: return@mapIndexedNotNull null, true)
                "noflag" -> Condition.Flag(o.str("flag") ?: return@mapIndexedNotNull null, false)
                "rep" -> Condition.Reputation(o.num("min")?.toDouble(), o.num("max")?.toDouble())
                "permission" -> Condition.Permission(o.str("permission") ?: return@mapIndexedNotNull null)
                "tag" -> Condition.Tag(o.str("tag") ?: return@mapIndexedNotNull null, !o.bool("not"))
                "chance" -> Condition.Chance(o.num("percent")?.toDouble() ?: 50.0, "$where#$i")
                "has" -> Condition.Has(o.str("item") ?: return@mapIndexedNotNull null, o.num("amount")?.toInt()?.coerceAtLeast(1) ?: 1)
                else -> null
            }
        }

        /** an action with `"once": true` is wrapped in [Action.Once], keyed by [where] and its place in the list */
        private fun actions(arr: List<JsonElement>, where: String, moneyLines: MutableList<String>) = arr.mapIndexedNotNull { i, el ->
            val o = el.asJsonObject
            moneyCommand(action(o, "$where#$i", moneyLines), "$where#$i", moneyLines)?.let { if (o.bool("once")) Action.Once("$where#$i", it) else it }
        }

        /**
         * A command that moved old money ([com.danidipp.sneakynpcs.money.MoneyCommands]) becomes the economy payment an
         * item or money action makes, or is dropped; either way [moneyLines] gets a line for the load warning.
         */
        internal fun moneyCommand(action: Action?, where: String, moneyLines: MutableList<String>): Action? {
            if (action !is Action.Command) return action
            val found = MoneyCommands.classify(action.command, isCash)
            val mapped = when (found) {
                MoneyCommands.Found.NotMoney -> return action
                is MoneyCommands.Found.Variable -> Action.Money(MoneyVariables.unitOf(found.variable)!!, found.amount)
                is MoneyCommands.Found.Cash -> Action.GiveItem(found.item, found.amount)
                is MoneyCommands.Found.Skip -> null
            }
            val how = MoneyCommands.howToWrite(found, json = true)
            moneyLines += "$where `${action.command}` is $how"
            return mapped
        }

        private fun action(o: JsonObject, where: String, moneyLines: MutableList<String>): Action? {
            return when (o.str("type")) {
                "money" -> money(o, where, moneyLines)
                "item" -> Action.GiveItem(o.str("item") ?: return null, o.num("amount")?.toInt()?.coerceAtLeast(1) ?: 1)
                "take" -> Action.TakeItem(o.str("item") ?: return null, o.num("amount")?.toInt()?.coerceAtLeast(1) ?: 1)
                "rep" -> Action.Reputation(o.num("amount")?.toDouble() ?: 0.0)
                "flag" -> Action.SetFlag(o.str("flag") ?: return null, true)
                "unflag" -> Action.SetFlag(o.str("flag") ?: return null, false)
                "command" -> Action.Command(o.str("command") ?: return null, !o.has("console") || o.bool("console"))
                "sound" -> Action.Sound(o.str("sound") ?: return null, o.num("pitch")?.toFloat() ?: 1f, o.num("volume")?.toFloat() ?: 1f)
                else -> null
            }
        }

        /**
         * A typed money action, `{"type": "money", "currency": "coin", "unit": "gold", "amount": 5}` or
         * `{"type": "money", "currency": "dragoncoins", "amount": 300}`; one the economy doesn't know is dropped with a line.
         */
        private fun money(o: JsonObject, where: String, moneyLines: MutableList<String>): Action? {
            val currency = o.str("currency")
            val unit = o.str("unit") ?: currency
            val amount = o.num("amount")?.toDouble()
            if (currency == null || unit == null || !knowsUnit(currency, unit) || amount == null || amount <= 0 || amount % 1.0 != 0.0) {
                moneyLines += "$where money action $o is not a currency (and, for coin, a unit) with a whole amount > 0; " +
                    "write it as ${TypedMoney.money("coin", "gold", 1, json = true)}"
                return null
            }
            return Action.Money(unit, amount.toLong())
        }

        /** Smart quotes, dashes and ellipses from editors become the plain ones the screen font has. */
        fun clean(text: String) = text
            .replace('‘', '\'').replace('’', '\'').replace('“', '"').replace('”', '"')
            .replace("…", "...").replace('–', '-').replace('—', '-').replace(' ', ' ')
            .replace("\r\n", "\n")

        private fun JsonObject.str(k: String) = get(k)?.takeIf { it.isJsonPrimitive }?.asString
        private fun JsonObject.num(k: String) = get(k)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asNumber
        private fun JsonObject.bool(k: String) = get(k)?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false
        private fun JsonObject.obj(k: String) = get(k)?.takeIf { it.isJsonObject }?.asJsonObject
        private fun JsonObject.arr(k: String): List<JsonElement> = (get(k) as? JsonArray)?.toList() ?: emptyList()
        /** a string or a list of strings */
        private fun JsonObject.strs(k: String): List<String> = str(k)?.let(::listOf)
            ?: arr(k).mapNotNull { it.takeIf { j -> j.isJsonPrimitive }?.asString }
    }
}

/**
 * A quest from a dialogue file: accepted when `<id>_taken` is set, finished when `<id>_done` is. [turnIn] is the node
 * the talk opens at when the character can hand it in (null if the file has none), [items] what it asks for.
 *
 * A step of a cross-NPC arc (a `quests` entry with `taken`, see [Dialogue.findQuests]) names its own flags: accepted
 * when every [takenFlags] flag is set, finished when any [doneFlags] flag is. It's handed in at NPC [at] (null: the
 * file's own NPC) at the first of [nodes] whose entry flags pass; [QuestBook.active] fills in [turnIn] and [items] there.
 */
data class Quest(
    val id: String,
    val title: String,
    val summary: String,
    val turnIn: String?,
    val items: List<Condition.Has>,
    val takenFlags: List<String> = listOf(id + Dialogue.TAKEN),
    val doneFlags: List<String> = listOf(id + Dialogue.DONE),
    val at: String? = null,
    val nodes: List<String> = listOfNotNull(turnIn),
    /** true for a cross-NPC step: it may ask for nothing, and talking to its NPC hands it in */
    val step: Boolean = takenFlags != listOf(id + Dialogue.TAKEN),
) {
    companion object {
        /** "brick_q_lunch" -> "Lunch" */
        fun fallbackTitle(id: String) = id.substringAfter("_q_").split('_').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
    }
}

data class DialogueNode(
    val id: String,
    val text: String,
    val options: List<DialogueOption>,
    /** run when the node is shown; only the first time per character when [once] */
    val actions: List<Action>,
    val once: Boolean,
    /** other ways to say [text]; each visit picks one of text + alt at random */
    val alt: List<String> = emptyList(),
) {
    val texts get() = listOf(text) + alt
}

/**
 * [once]: picked once per character, then it's gone for them (for options that give things).
 * [daily]: picked at most this many times per character per day, then it's gone until tomorrow.
 */
data class DialogueOption(
    val id: String,
    val text: String,
    val next: String?,
    val once: Boolean,
    val conditions: List<Condition>,
    val actions: List<Action>,
    val daily: Int? = null,
)

sealed interface Condition {
    data class Flag(val flag: String, val set: Boolean) : Condition
    data class Reputation(val min: Double?, val max: Double?) : Condition
    data class Permission(val permission: String) : Condition
    /** a /chartag tag (%sneakycharacters_character_hastag_<key>%) */
    data class Tag(val tag: String, val has: Boolean) : Condition
    /** rolled once per character per day for its spot ([key]), so reopening the talk doesn't re-roll it */
    data class Chance(val percent: Double, val key: String = "") : Condition
    /** carries at least [amount] of MagicItem [item] (a quest turn-in; pair it with [Action.TakeItem]) */
    data class Has(val item: String, val amount: Int) : Condition
}

sealed interface Action {
    data class GiveItem(val item: String, val amount: Int) : Action
    /** removes [amount] of MagicItem [item]; an answer with take actions only goes through if they all can be paid */
    data class TakeItem(val item: String, val amount: Int) : Action
    data class Reputation(val amount: Double) : Action
    data class SetFlag(val flag: String, val set: Boolean) : Action
    /** %player% is the player's name; PlaceholderAPI placeholders are filled in */
    data class Command(val command: String, val console: Boolean) : Action
    /** pays [amount] of [unit] (`gold`, `dragoncoins`) through the economy: a typed money action, or an old money command */
    data class Money(val unit: String, val amount: Long) : Action
    data class Sound(val sound: String, val pitch: Float, val volume: Float) : Action
    /** [action] runs only the first time this character gets here ([key]: the answer or node and the action's place) */
    data class Once(val key: String, val action: Action) : Action
}
