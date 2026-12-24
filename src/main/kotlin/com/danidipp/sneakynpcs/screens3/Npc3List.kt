package com.danidipp.sneakynpcs.screens3

import net.kyori.adventure.text.Component

/**
 * The drawn list (tools/npc3_art.py `pick_list`): ten things to a page, five in slot column 0 and five in column 5, each
 * with its name beside it; the back arrow and the pages under them, and the player's own items below. SneakyDragonCoins'
 * `/dcitems` draws the same art.
 */
internal object Npc3List {
    private const val ROWS = 5
    private val COLUMNS = listOf(0, 5)
    private val WORDS = listOf(1..3, 6..8)
    private val TEXT = listOf(28 to 91, 118 to 169)
    const val PER_PAGE = 10
    const val BACK = 45
    const val PREV = 47
    const val NEXT = 49

    fun pages(count: Int) = (count - 1).coerceAtLeast(0) / PER_PAGE + 1

    /** The slot of the [index]th thing's picture, and those under its name. */
    fun slots(index: Int): Pair<Int, List<Int>> {
        val row = index % ROWS * 9
        return row + COLUMNS[index / ROWS] to WORDS[index / ROWS].map { row + it }
    }

    /** Which thing [slot] belongs to, by its picture or its name; null for the rest. */
    fun indexOf(slot: Int): Int? = (0 until PER_PAGE).firstOrNull { i -> slots(i).let { (item, words) -> slot == item || slot in words } }

    fun title(name: String, right: String, names: List<String>, page: String): Component {
        val t = Npc3Text().art(Npc3Layout.LIST_TOP).name(Npc3Layout.NAME_X, name, Npc3Layout.GOLD)
            .right(Npc3Layout.RIGHT, 6, right, Npc3Layout.MUTED).art(Npc3Layout.MONEY_BOTTOM)
        names.take(PER_PAGE).forEachIndexed { i, label ->
            val (from, to) = TEXT[i / ROWS]
            val y = 18 + 18 * (i % ROWS)
            val lines = Npc3Text.lines(label, to - from)
            lines.forEachIndexed { k, line -> t.text(from, if (lines.size == 1) y + 4 else y + 8 * k, line, Npc3Layout.CREAM) }
        }
        return t.center(70, 112, page, Npc3Layout.CREAM).build()
    }
}
