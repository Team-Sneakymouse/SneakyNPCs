package com.danidipp.sneakynpcs.screens3

/** The talk screen's layout and text wrapping (kept apart from [Npc3Talk] so tests can load it without the server). */
internal object Npc3TalkLayout {
    // layout in GUI px: tools/npc3_art.py (TALK_*) draws to the same numbers, and the Dashboard's dialogue editor reads them from there
    const val LINE_Y0 = 21
    const val LINE_STEP = 10
    const val LINES = 10
    const val NARROW = 6
    const val NARROW_X = 64
    const val WIDE_X = 10
    const val RIGHT = 168
    val ROWS = intArrayOf(139, 157, 175)
    val CARDS = listOf(7 to 79, 97 to 169)


    fun lineX(i: Int) = if (i < NARROW) NARROW_X else WIDE_X

    /** Speech -> pages of lines; tools/npc3_art.py (talk_wrap) and the Dashboard's dialogue editor wrap the same way. */
    fun wrap(text: String): List<List<String>> {
        fun room(i: Int) = RIGHT - lineX(i)
        val pages = mutableListOf<List<String>>()
        var lines = mutableListOf<String>()
        fun push(line: String) {
            lines += line
            if (lines.size == LINES) {
                pages += lines
                lines = mutableListOf()
            }
        }
        for (para in text.split('\n')) {
            var line = ""
            for (word in para.split(' ')) {
                val cand = if (line.isEmpty()) word else "$line $word"
                if (Npc3Text.width(cand) <= room(lines.size)) {
                    line = cand
                    continue
                }
                if (line.isNotEmpty()) push(line)
                line = word
                while (Npc3Text.width(line) > room(lines.size)) {
                    var cut = line
                    while (cut.length > 1 && Npc3Text.width(cut) > room(lines.size)) cut = cut.dropLast(1)
                    push(cut)
                    line = line.substring(cut.length)
                }
            }
            push(line)
        }
        if (lines.isNotEmpty()) pages += lines
        return pages
    }

    /** An answer on a card: up to 5 centred lines of [room] px. */
    fun cardWrap(text: String, room: Int, most: Int = 5): List<String> {
        val lines = mutableListOf<String>()
        var line = ""
        for (word in text.split(' ')) {
            val cand = if (line.isEmpty()) word else "$line $word"
            if (Npc3Text.width(cand) <= room || line.isEmpty()) line = cand
            else {
                lines += line
                line = word
            }
        }
        lines += line
        return lines.take(most).map { Npc3Text.fit(it, room) }
    }
}
