package com.danidipp.sneakynpcs.talk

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
) {
    data class Voice(val sound: String, val pitch: Float, val variance: Float, val volume: Float, val every: Int)
    /** [node] plus [also]: one of them is picked at random each time this entry starts the talk */
    data class Entry(val node: String, val conditions: List<Condition>, val also: List<String> = emptyList()) {
        val pool get() = listOf(node) + also
    }

    companion object {
        const val MAX_OPTIONS = 3
        const val HUB = "@hub"

        private val cache = ConcurrentHashMap<String, Result<Dialogue?>>()
        var logger: Logger? = null

        /** The NPC's dialogue from the jar, or null if it has none (or its file is broken: the console says why). */
        fun of(npcId: String): Dialogue? = cache.getOrPut(npcId.lowercase()) {
            runCatching {
                val stream = Dialogue::class.java.getResourceAsStream("/dialogue/${npcId.lowercase()}.json") ?: return@runCatching null
                parse(npcId, stream).also { d -> d.warnings.forEach { logger?.warning("Dialogue '$npcId': $it") } }
            }.onFailure { logger?.warning("Dialogue '$npcId' couldn't be read: ${it.message}") }
        }.getOrNull()

        fun parse(npcId: String, stream: InputStream): Dialogue {
            val root = stream.use { JsonParser.parseReader(InputStreamReader(it, Charsets.UTF_8)).asJsonObject }
            val warnings = mutableListOf<String>()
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
                        conditions = conditions(opt.arr("if"), "opt/$id/${opt.str("id") ?: i}"),
                        actions = actions(opt.arr("do"), "opt/$id/${opt.str("id") ?: i}"),
                    )
                }
                val alt = n.arr("alt").mapNotNull { it.takeIf { j -> j.isJsonPrimitive }?.asString?.let(::clean) }
                nodes[id] = DialogueNode(id, clean(n.str("text") ?: ""), options, actions(n.arr("do"), "node/$id"), n.bool("once"), alt)
            }
            val entries = root.arr("entries").map { e ->
                val o = e.asJsonObject
                Entry(o.str("node") ?: "", conditions(o.arr("if"), "entry/${o.str("node")}"), o.arr("also").mapNotNull { it.takeIf { j -> j.isJsonPrimitive }?.asString })
            }.ifEmpty { listOfNotNull(root.str("start")?.let { Entry(it, emptyList()) }) }
                .ifEmpty { listOfNotNull(nodes.keys.firstOrNull()?.let { Entry(it, emptyList()) }) }

            // checks: links to missing nodes, too many options, repeated once ids
            entries.flatMap { it.pool }.filter { it !in nodes }.forEach { warnings += "entry points at missing node '$it'" }
            val onceIds = HashSet<String>()
            for (node in nodes.values) {
                if (node.options.size > MAX_OPTIONS) warnings += "node '${node.id}' has ${node.options.size} options; at most $MAX_OPTIONS show at once"
                for (o in node.options) {
                    if (o.next != null && o.next != HUB && o.next !in nodes) warnings += "option '${o.id}' in '${node.id}' leads to missing node '${o.next}'"
                    if (o.once && !onceIds.add(o.id)) warnings += "once-only option id '${o.id}' is used twice; they share one memory"
                }
            }
            return Dialogue(
                npcId = npcId,
                label = root.str("label") ?: "Talk",
                hint = root.str("hint") ?: "Have a word",
                voice = voice,
                speed = root.num("speed")?.toInt()?.coerceIn(1, 20) ?: 1,
                entries = entries,
                nodes = nodes,
                warnings = warnings,
            )
        }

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
        private fun actions(arr: List<JsonElement>, where: String) = arr.mapIndexedNotNull { i, el ->
            val o = el.asJsonObject
            action(o)?.let { if (o.bool("once")) Action.Once("$where#$i", it) else it }
        }

        private fun action(o: JsonObject): Action? {
            return when (o.str("type")) {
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

/** [once]: picked once per character, then it's gone for them (for options that give things). */
data class DialogueOption(
    val id: String,
    val text: String,
    val next: String?,
    val once: Boolean,
    val conditions: List<Condition>,
    val actions: List<Action>,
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
    data class Sound(val sound: String, val pitch: Float, val volume: Float) : Action
    /** [action] runs only the first time this character gets here ([key]: the answer or node and the action's place) */
    data class Once(val key: String, val action: Action) : Action
}
