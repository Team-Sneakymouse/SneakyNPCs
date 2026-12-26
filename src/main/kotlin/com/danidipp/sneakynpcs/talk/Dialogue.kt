package com.danidipp.sneakynpcs.talk

import com.danidipp.sneakynpcs.content.Fields

/**
 * One NPC's conversation tree: the `dialogue` of its document (docs/npc-content.md; docs/dialogue.md has the format).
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
    /** extra nodes `@chat` may pick besides the daily openers (the `chat` list) */
    val chat: List<String> = emptyList(),
    /** quests this dialogue hands out (flags `<quest>_taken` / `<quest>_done`), with titles from its optional `quests` block */
    val quests: List<Quest> = emptyList(),
    /** cross-NPC arc steps this dialogue hands out (`quests` entries with `taken`), often handed in at another NPC */
    val steps: List<Quest> = emptyList(),
    /** remembered for the whole account, not for each character: its flags, once-only answers and daily limits */
    val account: Boolean = false,
) {
    /** the nodes `@chat` picks from: the daily openers plus the `chat` list */
    val chatPool: List<String> get() = ((entries.lastOrNull { it.also.isNotEmpty() }?.pool ?: emptyList()) + chat).distinct().filter { it in nodes }

    data class Voice(val sound: String, val pitch: Float, val variance: Float, val volume: Float, val every: Int)
    /** [node] plus [also]: one of them is picked at random each time this entry starts the talk */
    data class Entry(val node: String, val conditions: List<Condition>, val also: List<String> = emptyList()) {
        val pool get() = listOf(node) + also
    }

    companion object {
        const val MAX_OPTIONS = 3
        const val HUB = "@hub"
        /** an answer's `next`: a random chat, one of the daily openers (the last entry's `also`) or the `chat` nodes */
        const val CHAT = "@chat"

        /** Reads the dialogue of NPC [npcId]; what it finds wrong goes to the document's problems. */
        internal fun read(npcId: String, f: Fields): Dialogue {
            f.ignore("editor")
            val start = f.text("start")
            val nodes = f.objectsByName("nodes").mapValues { (id, n) -> node(id, n) }
            val entries = (f.objects("entries") ?: emptyList()).map { e ->
                val node = e.requiredText("node")
                Entry(node, conditions(e, "entry/$node"), e.texts("also") ?: emptyList()).also { e.doneExact() }
            }.ifEmpty { listOfNotNull(start?.let { Entry(it, emptyList()) }) }
                .ifEmpty {
                    f.remark("entries", "none, so the talk starts at any node")
                    listOfNotNull(nodes.keys.firstOrNull()?.let { Entry(it, emptyList()) })
                }

            entries.flatMap { it.pool }.filter { it !in nodes }.forEach { f.remark("entries", "points at missing node '$it'") }
            val onceIds = HashSet<String>()
            for (node in nodes.values) {
                if (node.options.size > MAX_OPTIONS) f.remark("nodes.${node.id}", "has ${node.options.size} options; at most $MAX_OPTIONS show at once")
                for (o in node.options) {
                    if (o.next != null && o.next != HUB && o.next != CHAT && o.next !in nodes) f.remark("nodes.${node.id}", "option '${o.id}' leads to missing node '${o.next}'")
                    if (o.once && !onceIds.add(o.id)) f.remark("nodes.${node.id}", "once-only option id '${o.id}' is used twice; they share one memory")
                }
            }
            val order = f.texts("questOrder") ?: emptyList()
            val (quests, steps) = findQuests(nodes, entries, f)
                .sortedBy { quest -> order.indexOf(quest.id).let { if (it < 0) order.size else it } }
                .partition { !it.step }
            val dialogue = Dialogue(
                npcId = npcId,
                label = f.text("label") ?: "Talk",
                hint = f.text("hint") ?: "Have a word",
                voice = voice(f.obj("voice")),
                speed = f.int("speed")?.coerceIn(1, 20) ?: 1,
                entries = entries,
                nodes = nodes,
                chat = f.texts("chat") ?: emptyList(),
                quests = quests,
                steps = steps,
                account = f.flag("account") ?: false,
            )
            f.done()
            return dialogue
        }

        private fun voice(f: Fields?): Voice {
            val voice = Voice(
                sound = f?.text("sound") ?: "minecraft:block.note_block.bit",
                pitch = f?.number("pitch")?.toFloat() ?: 1.2f,
                variance = f?.number("variance")?.toFloat() ?: 0.15f,
                volume = f?.number("volume")?.toFloat() ?: 0.5f,
                every = f?.int("every")?.coerceAtLeast(1) ?: 2,
            )
            f?.done()
            return voice
        }

        private fun node(id: String, f: Fields): DialogueNode {
            f.ignore("editor")
            val options = (f.objects("options") ?: emptyList()).mapIndexed { i, o ->
                val optionId = o.text("id")
                val where = "opt/$id/${optionId ?: i}"
                DialogueOption(
                    id = optionId ?: "$id.$i",
                    text = clean(o.text("text") ?: ""),
                    next = o.text("next"),
                    once = o.flag("once") ?: false,
                    daily = o.int("daily", 1..Int.MAX_VALUE),
                    conditions = conditions(o, where),
                    actions = actions(o, where),
                ).also { o.doneExact("text", "next") }
            }
            val node = DialogueNode(id, clean(f.text("text") ?: ""), options, actions(f, "node/$id"), f.flag("once") ?: false, (f.texts("alt") ?: emptyList()).map(::clean))
            f.doneExact("text")
            return node
        }

        /**
         * Every quest the dialogue hands out: an action that sets `<quest>_taken`. Its turn-in is the entry that opens on
         * `<quest>_taken` with `has` checks (the `<short>_tin` notice, or an older payoff scene), else the answer that
         * checks `has` and sets `<quest>_done`. Title and summary come from the `quests` block.
         *
         * A `quests` entry with `taken` is a quest on its own (in [steps], not [quests]), even with no `_taken` action here: a step of an arc that
         * sends the character to another NPC (the `jfeud_*` flags). `taken`: flag(s) that must all be set, `done`:
         * flag(s) of which any one finishes it, `at`: the NPC it's handed in at, default this one, `node`:
         * the hand-in node(s) there, default its entries that open on every `taken` flag ([QuestBook] picks the first
         * whose flags pass). Its items are those entries' `has` checks; with none, talking to that NPC hands it in.
         */
        private fun findQuests(nodes: Map<String, DialogueNode>, entries: List<Entry>, f: Fields): List<Quest> {
            fun flags(actions: List<Action>) = actions.map { if (it is Action.Once) it.action else it }.filterIsInstance<Action.SetFlag>().filter { it.set }.map { it.flag }
            val hasBlock = f.has("quests")
            val block = f.objectsByName("quests")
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
                val m = block[id]
                if (m == null && hasBlock) f.remark("quests", "quest '$id' has no title here")
                Quest(id, m?.text("title")?.let(::clean) ?: Quest.fallbackTitle(id), m?.text("summary")?.let(::clean) ?: "", node, items)
            }
            val steps = block.filter { (id, m) -> id !in ids && m.has("taken") }.map { (id, m) ->
                val taken = m.textOrTexts("taken")
                val done = m.textOrTexts("done").ifEmpty { listOf(id + DONE) }
                val at = m.text("at")
                val local = if (at == null) entries.filter { e -> taken.all { Condition.Flag(it, true) in e.conditions } }.map { it.node } else emptyList()
                val node = m.textOrTexts("node").ifEmpty { local }
                val items = entries.firstOrNull { it.node == node.firstOrNull() }?.conditions?.filterIsInstance<Condition.Has>().orEmpty()
                if (taken.isEmpty()) f.remark("quests.$id.taken", "is empty")
                Quest(id, m.text("title")?.let(::clean) ?: Quest.fallbackTitle(id), m.text("summary")?.let(::clean) ?: "",
                    node.firstOrNull(), if (at == null) items else emptyList(), taken, done, at, node, step = true)
            }
            block.values.forEach { m ->
                m.ignore("title", "summary", "taken", "done", "at", "node")
                m.done()
            }
            return own + steps
        }

        const val TAKEN = "_taken"
        const val DONE = "_done"

        /** [where] names the spot (entry or answer), so a chance roll can be remembered for it */
        private fun conditions(f: Fields, where: String): List<Condition> = (f.objects("if") ?: emptyList()).mapIndexedNotNull { i, c ->
            val condition = when (c.requiredText("type")) {
                "flag" -> Condition.Flag(c.requiredText("flag"), true)
                "noflag" -> Condition.Flag(c.requiredText("flag"), false)
                "rep" -> Condition.Reputation(c.number("min"), c.number("max"))
                    .also { if (!c.has("min") && !c.has("max")) c.error("needs min or max") }
                "permission" -> Condition.Permission(c.requiredText("permission"))
                "tag" -> Condition.Tag(c.requiredText("tag"), !(c.flag("not") ?: false))
                "chance" -> Condition.Chance(c.number("percent") ?: 50.0, "$where#$i")
                "has" -> Condition.Has(c.requiredText("item"), c.int("amount", 1..Int.MAX_VALUE) ?: 1)
                else -> null.also { c.error("type", "is not a condition") }
            }
            c.doneExact()
            condition
        }

        /** an action with `"once": true` is wrapped in [Action.Once], keyed by [where] and its place in the list */
        private fun actions(f: Fields, where: String): List<Action> = (f.objects("do") ?: emptyList()).mapIndexedNotNull { i, a ->
            val once = a.flag("once") ?: false
            val action = when (a.requiredText("type")) {
                "money" -> a.requiredText("currency").let { Action.Money(it, a.text("unit") ?: it, a.required("amount", 1L) { key -> a.whole(key, 1L..Long.MAX_VALUE) }) }
                "item" -> Action.GiveItem(a.requiredText("item"), a.int("amount", 1..Int.MAX_VALUE) ?: 1)
                "take" -> Action.TakeItem(a.requiredText("item"), a.int("amount", 1..Int.MAX_VALUE) ?: 1)
                "rep" -> Action.Reputation(a.number("amount") ?: 0.0)
                "flag" -> Action.SetFlag(a.requiredText("flag"), true)
                "unflag" -> Action.SetFlag(a.requiredText("flag"), false)
                "command" -> Action.Command(a.requiredText("command"), a.flag("console") ?: true)
                "sound" -> Action.Sound(a.requiredText("sound"), a.number("pitch")?.toFloat() ?: 1f, a.number("volume")?.toFloat() ?: 1f)
                else -> null.also { a.error("type", "is not an action") }
            }
            a.doneExact()
            if (once && action != null) Action.Once("$where#$i", action) else action
        }

        /** Smart quotes, dashes and ellipses from editors become the plain ones the screen font has. */
        fun clean(text: String) = text
            .replace('‘', '\'').replace('’', '\'').replace('“', '"').replace('”', '"')
            .replace("…", "...").replace('–', '-').replace('—', '-').replace(' ', ' ')
            .replace("\r\n", "\n")
    }
}

/**
 * A quest from a dialogue: accepted when `<id>_taken` is set, finished when `<id>_done` is. [turnIn] is the node
 * the talk opens at when the character can hand it in (null if there is none), [items] what it asks for.
 *
 * A step of a cross-NPC arc (a `quests` entry with `taken`) names its own flags: accepted
 * when every [takenFlags] flag is set, finished when any [doneFlags] flag is. It's handed in at NPC [at] (null: the
 * dialogue's own NPC) at the first of [nodes] whose entry flags pass; [QuestBook.active] fills in [turnIn] and [items] there.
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
    /** carries at least [amount] of MagicItem [item] (a quest turn-in; pair it with [Action.TakeItem]), or has a [Sneakymon] species */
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
    /** pays [amount] of [currency]'s [unit] (`coin`/`gold`, `dragoncoins`/`dragoncoins`) through the economy */
    data class Money(val currency: String, val unit: String, val amount: Long) : Action
    data class Sound(val sound: String, val pitch: Float, val volume: Float) : Action
    /** [action] runs only the first time this character gets here ([key]: the answer or node and the action's place) */
    data class Once(val key: String, val action: Action) : Action
}
