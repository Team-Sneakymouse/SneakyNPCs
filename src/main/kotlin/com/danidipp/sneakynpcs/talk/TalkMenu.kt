package com.danidipp.sneakynpcs.talk

/**
 * Which answers of a line show. On top of an answer's own conditions: a quest that was taken leaves every menu, also when
 * the answer leading to it doesn't say so itself, and a line never ends with nothing to say but a way back.
 */
object TalkMenu {
    /** Added where every answer is gone. */
    const val BACK = "_back"

    /** The `_taken` flags the answers of [node] set. */
    private fun offered(node: DialogueNode): Set<String> = node.options.flatMap(::accepts).toSet()

    private fun accepts(o: DialogueOption) = o.actions.map { if (it is Action.Once) it.action else it }.filterIsInstance<Action.SetFlag>()
        .filter { it.set && it.flag.endsWith(Dialogue.TAKEN) }.map { it.flag }

    /** Only there to offer a quest: every other answer closes the talk, goes back to a main menu or says more about the quest. */
    private fun offerPage(d: Dialogue, node: DialogueNode, from: DialogueNode, quests: Set<String>): Boolean {
        val main = d.entries.lastOrNull()?.node
        if (node.id == main || node.options.any { HandIn.takes(it) }) return false
        return node.options.filter { accepts(it).isEmpty() }.all { o ->
            val next = o.next?.let(d.nodes::get)
            next == null || next.id == main || next.id == from.id || next.id == node.id || offered(next) == quests
        }
    }

    /** True when [o] on [node] leads to a quest that was already taken, or takes it once more. */
    private fun gone(d: Dialogue, node: DialogueNode, o: DialogueOption, flag: (String) -> Boolean): Boolean {
        if (HandIn.takes(o)) return false
        val own = accepts(o)
        if (own.isNotEmpty() && own.all(flag) && d.quests.any { q -> q.takenFlags.any { it in own } }) return true
        val next = o.next?.let(d.nodes::get) ?: return false
        val quests = offered(next)
        return quests.isNotEmpty() && quests.all(flag) && offered(node) != quests && offerPage(d, next, node, quests)
    }

    /** The answers of [node] that show: [shows] is an answer's own say (conditions, once, daily), [flag] the character's flags. */
    fun visible(d: Dialogue, node: DialogueNode, flag: (String) -> Boolean, shows: (DialogueOption) -> Boolean): List<DialogueOption> {
        val left = node.options.filter { shows(it) && !gone(d, node, it, flag) }
            .sortedBy { it.next != Dialogue.HUB } // "Quests and Shop" is always answer 1 (Rob, 2026-12-03)
            .take(Dialogue.MAX_OPTIONS)
        val main = d.entries.lastOrNull()?.node
        if (left.isNotEmpty() || node.options.isEmpty() || node.id == main || main !in d.nodes || node.options.any { HandIn.takes(it) }) return left
        return listOf(DialogueOption(BACK, "Never mind.", main, false, emptyList(), emptyList()))
    }

    /**
     * The entry a talk starts at: the first that [passes]. One that opens by chance keeps its roll all day, so it opens
     * the talk only the first time that day ([firstToday] by its node, which also remembers it).
     */
    fun start(d: Dialogue, passes: (Dialogue.Entry) -> Boolean, firstToday: (String) -> Boolean): Dialogue.Entry? =
        d.entries.firstOrNull { e -> e.node in d.nodes && passes(e) && (e.conditions.none { it is Condition.Chance } || firstToday(e.node)) }
}
