package com.danidipp.sneakynpcs.screens3

import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.TextColor

/**
 * Draws an NPC Screens 3 screen through its title (SneakyRoamin's MenuText technique), with the fonts from
 * tools/npc3_art.py: `lom:npc3/art` holds the window art and portraits, `lom:npc3/line_<y>` puts text at container y,
 * `lom:npc3/name` is the header, and private-use spaces move the pen. x and y are container GUI px; the pen starts at 8.
 * Every text glyph is followed by KERN (-1), which undoes the client's 1 px gap after bitmap glyphs.
 */
internal class Npc3Text {
    private var title: Component = Component.empty()
    private var pen = 8

    /** Paints art (a window half or a portrait) at x; call it before any text so the text draws on top. */
    fun art(glyph: Char, x: Int = 0): Npc3Text {
        val parts = tiles[glyph.code] ?: listOf(glyph.code to 0)
        for ((code, dx) in parts) {
            moveTo(x + dx)
            title = title.append(Component.text(code.toChar()).font(ART_FONT).color(WHITE))
            pen += widths[code] ?: 0
        }
        return this
    }

    fun text(x: Int, y: Int, text: String, color: Int): Npc3Text {
        moveTo(x)
        val clean = clean(text)
        title = title.append(Component.text(kerned(clean)).font(line(y)).color(TextColor.color(color)))
        pen += width(clean)
        return this
    }

    fun right(x: Int, y: Int, text: String, color: Int) = text(x - width(text), y, text, color)

    fun center(x: Int, y: Int, text: String, color: Int) = text(x - width(text) / 2, y, text, color)

    /**
     * An amount as SneakyEconomy's MoneyText writes it: the counts in [color], each money symbol in white, so its
     * picture keeps its own colours. The symbols are in the line fonts from y 6 down.
     */
    fun money(x: Int, y: Int, text: String, color: Int): Npc3Text {
        var at = x
        for (run in moneyRuns(text)) {
            text(at, y, run, if (run.first() in MONEY_SYMBOLS) WHITE_RGB else color)
            at += width(run)
        }
        return this
    }

    fun moneyRight(x: Int, y: Int, text: String, color: Int) = money(x - width(text), y, text, color)

    fun moneyCenter(x: Int, y: Int, text: String, color: Int) = money(x - width(text) / 2, y, text, color)

    /** The header line (name font) at y [Npc3Layout.NAME_Y]. */
    fun name(x: Int, text: String, color: Int): Npc3Text {
        moveTo(x)
        val clean = clean(text)
        title = title.append(Component.text(kerned(clean)).font(NAME_FONT).color(TextColor.color(color)))
        pen += nameWidth(clean)
        return this
    }

    fun build(): Component = title

    private fun moveTo(x: Int) {
        var delta = x - pen
        val shifts = StringBuilder()
        for (bit in 7 downTo 0) {
            val step = 1 shl bit
            while (delta >= step) {
                shifts.append((SHIFT_BASE + 8 + bit).toChar())
                delta -= step
            }
            while (delta <= -step) {
                shifts.append((SHIFT_BASE + bit).toChar())
                delta += step
            }
        }
        if (shifts.isNotEmpty()) title = title.append(Component.text(shifts.toString()).font(line(FIRST_LINE)))
        pen = x
    }

    companion object {
        private const val FIRST_LINE = 5
        private const val SHIFT_BASE = 0xE110
        private const val KERN = ''
        private val WHITE = TextColor.color(0xffffff)
        private val ART_FONT = Key.key("lom", "npc3/art")
        private val NAME_FONT = Key.key("lom", "npc3/name")
        const val BAR = ''
        /** SneakyEconomy's money symbols (gold, silver, penny, Dragon Coin, Street Cred): MoneyText writes them after counts. */
        const val MONEY_SYMBOLS = "\uED60\uED61\uED62\uED63\uED64"
        private const val WHITE_RGB = 0xFFFFFF

        private val widths = HashMap<Int, Int>()
        private val nameWidths = HashMap<Int, Int>()
        /** Window half -> its tile glyphs and their x offsets; the halves are cut up to fit the 256 px font atlas. */
        private val tiles = HashMap<Int, MutableList<Pair<Int, Int>>>()

        init {
            Npc3Text::class.java.getResourceAsStream("/npc3_font.txt")!!.bufferedReader().readLines()
                .filter { it.isNotBlank() && !it.startsWith("#") }
                .forEach { line ->
                    val parts = line.split(' ')
                    when (parts[0]) {
                        "name" -> nameWidths[parts[1].toInt()] = parts[2].toInt()
                        "tile" -> tiles.getOrPut(parts[1].toInt()) { ArrayList() } += parts[2].toInt() to parts[3].toInt()
                        else -> widths[parts[0].toInt()] = parts[1].toInt()
                    }
                }
        }

        /** Only the fonts' glyphs: printable ASCII, the bar and the money symbols; anything else becomes '?'. */
        private fun clean(text: String) = text.map { if (it.code in 32..126 || it == BAR || it in MONEY_SYMBOLS) it else '?' }.joinToString("")

        /** [text] cut into runs of money symbols and runs of everything else. */
        private fun moneyRuns(text: String): List<String> {
            val runs = ArrayList<String>()
            for (ch in text) {
                val last = runs.lastOrNull()
                if (last != null && (last.first() in MONEY_SYMBOLS) == (ch in MONEY_SYMBOLS)) runs[runs.size - 1] = last + ch else runs += ch.toString()
            }
            return runs
        }

        private fun kerned(text: String) = buildString { text.forEach { append(it); if (it != ' ') append(KERN) } }

        fun width(text: String): Int = clean(text).sumOf { widths[it.code] ?: 0 }

        fun nameWidth(text: String): Int = clean(text).sumOf { nameWidths[it.code] ?: 0 }

        /** text cut to fit [max] px, ending in ".." when cut */
        fun fit(text: String, max: Int): String {
            if (width(text) <= max) return text
            var cut = text
            while (cut.isNotEmpty() && width("$cut..") > max) cut = cut.dropLast(1)
            return "${cut.trimEnd()}.."
        }

        /** [name] on one line, or on two when it's longer than [max] px; a line that still doesn't fit is cut ([fit]). */
        fun lines(name: String, max: Int): List<String> {
            if (width(name) <= max) return listOf(name)
            val words = name.split(' ')
            // as many words as fit go first, at least one
            val first = (words.size downTo 1).firstOrNull { width(words.take(it).joinToString(" ")) <= max } ?: 1
            return listOf(words.take(first), words.drop(first)).filter { it.isNotEmpty() }.map { fit(it.joinToString(" "), max) }
        }

        /**
         * Text at a new height looks blurry until the height is in craftengine-resources `plugins/sneakynpcs/text-heights.yml`
         * ("Text heights" in its `plugins/README.md`).
         */
        private fun line(y: Int) = Key.key("lom", "npc3/line_${y.coerceIn(FIRST_LINE, 222)}")
    }
}

/** Layout numbers in GUI px; tools/npc3_art.py draws the art to the same ones. */
internal object Npc3Layout {
    const val NAME_X = 9
    const val RIGHT = 167
    const val PORTRAIT_X = 6
    const val OPTION_TEXT_X = 83
    const val PANEL_LEFT = 10
    const val PANEL_RIGHT = 166
    const val BAR_SEGMENTS = 52
    const val WALLET_X = 93
    const val WALLET_BAR_Y = 153
    const val WALLET_SEGMENTS = 24

    const val GOLD = 0xF6C85A
    const val CREAM = 0xF5ECD7
    const val MUTED = 0xA9BFA0
    const val BAR_EMPTY = 0x344A32
    const val WALLET_GREEN = 0x5FD35F

    const val HUB_TOP = ''
    const val HUB_BOTTOM = ''
    const val SHOP_TOP = ''
    const val SHOP_BOTTOM = ''
    /** quest log window (Npc3QuestLog): E209-E20A, after the talk art (E20B-E20C were the dropped craft window) */
    const val QUEST_TOP = ''
    const val QUEST_BOTTOM = ''
    const val READY_GREEN = 0x8CD678
    /** "[Need Questing License!]" on the hub's Quests row (Rob, 2026-12-04) */
    const val LOCKED_RED = 0xE0473C
    /** Questing Journal book (Npc3Journal): E20B-E20C, after the quest log; dark inks for its parchment pages */
    const val JOURNAL_TOP = ''
    const val JOURNAL_BOTTOM = ''
    /** the money screens (Npc3Money: bank and wallet): E20D-E20E, after the Questing Journal */
    const val BANK_TOP = ''
    const val WALLET_TOP = '\uE20F'
    const val MONEY_BOTTOM = ''
    /** the wallet's pages: the coins', and one for a kind with four or five special notes; [WALLET_TOP] is the one from before */
    const val WALLET_COINS_TOP = '\uE3F0'
    const val WALLET_NOTES_4_TOP = '\uE3F1'
    const val WALLET_NOTES_5_TOP = '\uE3F2'
    /** the list of ten by name ([Npc3List]); its bottom is [MONEY_BOTTOM] */
    const val LIST_TOP = '\uE3F3'
    /** the rim around the open page's tab, and the large note of each kind (tools/npc3_art.py NOTE_KINDS) */
    const val WALLET_TAB_ON = '\uE500'
    val notes = mapOf("spacevegas" to '\uE501', "lacka" to '\uE502', "princess" to '\uE503', "micebucks" to '\uE504', "radical" to '\uE505')
    /** the quest log's Track button, the same lit while the quest is tracked, and the ribbon on a tracked quest's row */
    const val TRACK_BUTTON = '\uE506'
    const val TRACK_BUTTON_ON = '\uE507'
    fun trackRibbon(row: Int) = '\uE508' + row
    const val INK = 0x4A2E1A
    const val INK_FADED = 0x8C6C4A
    const val INK_RED = 0x96241E
    const val INK_GREEN = 0x2E6828
    /** quest names: light green, gold once ready to hand in (Rob, 2026-12-03); QUEST_* on parchment, READY_GREEN/GOLD on the dark screens */
    const val QUEST_GREEN = 0x4E963C
    const val QUEST_GOLD = 0xC48C1E

    /** in tools/npc3_art.py's PORTRAITS order (rendered from the knowledge base's Citizens NPC skins) */
    val portraits = listOf(
        "default", "carl", "mrchapeau", "rina", "valerian", "lyra", "willow", "nadiya", "cindilyn", "valeree", "lionel",
        "cynthia", "talon", "john", "jimmy", "vivian", "darrius", "minotaur",
        "ur_sallazhar_sintour",
        "ur_gwyneth_sunsword",
        "ur_kallark_gandolin",
        "ur_trusty_neconni",
        "ur_davey_dave_davidson",
        "ur_xavius_barringster",
        "ur_galen_sunsword",
        "ur_lann_mcroberts",
        "ur_johnny_feo",
        "ur_nisovin",
        "ur_friar_veseran",
        "ur_coober",
        "ur_trandon_barringster",
        "ur_phinease_barringster",
        "ur_ca_rell",
        "ur_templeton_barringster_vii",
        "ur_virgo_sunsword",
        "ur_jenathorn_barringster",
        "ur_cecilia_briggs",
        "ur_fox_sunsword",
        "jessebelle",
        "ursa",
        "professoroakley",
    )

    fun portrait(name: String): Char = (0xE400 + portraits.indexOf(name).coerceAtLeast(0)).toChar()

    fun slot(col: Int, row: Int) = row * 9 + col

    fun rowY(row: Int) = 18 + 18 * row
}
