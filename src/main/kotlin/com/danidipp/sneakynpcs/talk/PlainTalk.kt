package com.danidipp.sneakynpcs.talk

/**
 * The part of a [Dialogue] that is only words: what a passer-by nobody knows can hear. For whoever isn't a player here, like
 * Moonwell's visitors, so it's an allow list: a new condition, action or special link stays out until somebody lets it in here.
 *
 * Left out: entries and answers with any condition, answers that do anything but make a sound, that can be picked only so
 * often, or that lead to the hub, and nodes that do something or whose text is filled in for a player (`%...%`).
 */
class PlainTalk private constructor(private val nodes: Map<String, Node>, private val starts: List<String>, private val chat: List<String>) {
    private class Node(val texts: List<String>, val answers: List<Answer>)
    private class Answer(val text: String, val next: String?)

    /** What is said, and up to three answers to it. None: the talk is over. */
    data class Said(val node: String, val text: String, val answers: List<String>)

    /** How a talk begins, with [pick] choosing among so many. */
    fun start(pick: (Int) -> Int): Said = say(starts[pick(starts.size)], pick)

    /** What follows answer [n] to [node], or null when that ends the talk or there is no such answer. */
    fun answer(node: String, n: Int, pick: (Int) -> Int): Said? {
        val next = nodes[node]?.answers?.getOrNull(n)?.next ?: return null
        if (next != Dialogue.CHAT) return say(next, pick)
        val others = chat.filter { it != node }.ifEmpty { chat }
        return say(others[pick(others.size)], pick)
    }

    private fun say(id: String, pick: (Int) -> Int): Said {
        val node = nodes.getValue(id)
        return Said(id, node.texts[pick(node.texts.size)], node.answers.map { it.text })
    }

    companion object {
        /** Null when nothing of it is for everybody. */
        fun of(d: Dialogue): PlainTalk? {
            val plain = d.nodes.filterValues { n -> harmless(n.actions) && n.texts.all(::words) }
            // The first entry anybody passes, as in the game. Others would only come up for somebody the NPC knows.
            val starts = d.entries.firstOrNull { it.conditions.isEmpty() }?.pool.orEmpty().filter { it in plain }
            if (starts.isEmpty()) return null
            val chat = d.chatPool.filter { it in plain }
            val nodes = plain.mapValues { (_, n) ->
                Node(n.texts, n.options.filter { open(it) && leads(it.next, plain.keys, chat) }.take(Dialogue.MAX_OPTIONS).map { Answer(it.text, it.next) })
            }
            return PlainTalk(nodes, starts, chat)
        }

        private fun open(o: DialogueOption) = o.conditions.isEmpty() && !o.once && o.daily == null && harmless(o.actions) && words(o.text)
        private fun leads(next: String?, plain: Set<String>, chat: List<String>) = next == null || next in plain || next == Dialogue.CHAT && chat.isNotEmpty()
        private fun harmless(actions: List<Action>) = actions.all { it is Action.Sound }
        private fun words(text: String) = text.isNotBlank() && '%' !in text
    }
}
