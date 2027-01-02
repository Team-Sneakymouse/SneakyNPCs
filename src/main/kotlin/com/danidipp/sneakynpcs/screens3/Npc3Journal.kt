@file:Suppress("UnstableApiUsage")
package com.danidipp.sneakynpcs.screens3

import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.screens3.Npc3Layout.INK
import com.danidipp.sneakynpcs.screens3.Npc3Layout.INK_FADED
import com.danidipp.sneakynpcs.screens3.Npc3Layout.INK_GREEN
import com.danidipp.sneakynpcs.screens3.Npc3Layout.INK_RED
import com.danidipp.sneakynpcs.screens3.Npc3Layout.QUEST_GOLD
import com.danidipp.sneakynpcs.screens3.Npc3Layout.QUEST_GREEN
import com.danidipp.sneakynpcs.screens3.Npc3QuestLog.Listener.button
import com.danidipp.sneakynpcs.screens3.Npc3QuestLog.Listener.item
import com.danidipp.sneakynpcs.screens3.Npc3QuestLog.Listener.itemName
import com.danidipp.sneakynpcs.screens3.Npc3QuestLog.Listener.trackLabel
import com.danidipp.sneakynpcs.screens3.Npc3QuestLog.Listener.TRACK_FULL
import com.danidipp.sneakynpcs.screens3.Npc3QuestLog.Listener.TRACK_HINT
import com.danidipp.sneakynpcs.talk.QuestBook
import com.danidipp.sneakynpcs.talk.QuestTracker
import com.sneakyutils.util.DisplayOnlyInventoryHolder
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack

/**
 * The Questing Journal's book (right-click the [QuestingJournal] item): the quest log drawn as an open book, its own
 * window in the opengui3 title-art style. Left page: the quests the current character accepted and hasn't handed in
 * ([QuestBook.active]), five a page, with who gave each and how much of it they carry; the page corners flip pages.
 * Right page: the chosen quest's title, giver and summary. Below the binding strap (the masked inventory): what it
 * asks for and how many the player has, and where to take it. Quests are handed in at the NPC; all it changes is
 * which are tracked on the HUD (Rob, 2027-01-02), with the words beside the wax seal.
 */
internal class Npc3Journal(
    private val plugin: SneakyNPCs,
    private val player: Player,
) : DisplayOnlyInventoryHolder {
    private var inventory: Inventory = Bukkit.createInventory(this, 54, Component.empty())
    private var quests: List<QuestBook.Active> = emptyList()
    private var page = 0
    private var selected = 0
    private var tracked: List<String> = emptyList()
    /** Shown in red in place of the chosen quest's status, until the next click. */
    private var notice: String? = null
    private var switching = false

    override fun getInventory() = inventory

    fun open() {
        plugin.questTracker.refreshSoon(player)
        load()
        player.playSound(player.location, Sound.ITEM_BOOK_PAGE_TURN, 1f, 1f)
        openWindow()
    }

    private fun load() {
        // ready ones first, so the book opens on what can be handed in
        quests = QuestBook.active(player).sortedBy { !QuestBook.ready(player, it.quest) }
        tracked = plugin.questTracker.tracked(player)
        selected = selected.coerceIn(0, (quests.size - 1).coerceAtLeast(0))
        page = page.coerceIn(0, pages() - 1)
    }

    private fun pages() = if (quests.isEmpty()) 1 else (quests.size - 1) / ROWS + 1

    private fun npcName(npcId: String) = plugin.npcs.nameOf(npcId)

    /** quest names are light green, gold once everything is carried (no "ready!" or "1 of 2": Rob, 2026-12-03) */
    private fun nameColour(a: QuestBook.Active) = if (QuestBook.ready(player, a.quest)) QUEST_GOLD else QUEST_GREEN

    // --- drawing

    private fun title(): Component {
        val t = Npc3Text().art(Npc3Layout.JOURNAL_TOP).name(LIST_X, "Quests", INK)
        t.right(LIST_RIGHT, 6, if (quests.isEmpty()) "none yet" else "${quests.size} on the go", INK_FADED)
        t.art(Npc3Layout.JOURNAL_BOTTOM, 0)

        if (quests.isEmpty()) {
            t.center(LIST_CENTER, 40, "No quests yet.", INK)
            t.center(PAGE_CENTER, 60, "Your quests will", INK_FADED)
            t.center(PAGE_CENTER, 69, "be written here.", INK_FADED)
        }
        for (row in 0 until ROWS) {
            val index = page * ROWS + row
            val a = quests.getOrNull(index) ?: break
            val y = Npc3Layout.rowY(row)
            if (index == selected) t.text(MARK_X, y + 1, ">", INK)
            t.text(LIST_X, y + 1, Npc3Text.fit(a.quest.title, LIST_W), nameColour(a))
            t.text(LIST_X, y + 9, Npc3Text.fit(npcName(a.npcId), LIST_W), if (index == selected) INK else INK_FADED)
        }
        t.center(50, 112, "${page + 1} / ${pages()}", INK)

        val a = quests.getOrNull(selected) ?: return t.build()
        t.center(PAGE_CENTER, 6, Npc3Text.fit(npcName(a.npcId), PAGE_W), INK_FADED)
        Npc3TalkLayout.cardWrap(a.quest.title, PAGE_W, 2).forEachIndexed { i, line -> t.text(PAGE_X, 20 + 9 * i, line, nameColour(a)) }
        Npc3TalkLayout.cardWrap(a.quest.summary.ifBlank { "${npcName(a.npcId)} asked you for this." }, PAGE_W, SUMMARY_LINES)
            .forEachIndexed { i, line -> t.text(PAGE_X, 44 + 9 * i, line, INK) }

        // below the strap: what it asks for (left), where to take it (right)
        a.quest.items.take(NEED_ROWS).forEachIndexed { r, need ->
            val y = 139 + 18 * r
            val have = QuestBook.carried(player, need.item)
            t.text(NEED_X, y + 1, Npc3Text.fit(itemName(need.item), NEED_W), INK)
            t.text(NEED_X, y + 9, "${have.coerceAtMost(need.amount)} / ${need.amount}", if (have >= need.amount) INK_GREEN else INK_RED)
        }
        if (a.quest.items.size > NEED_ROWS) t.text(LIST_X, 199, "+${a.quest.items.size - NEED_ROWS} more", INK_FADED)
        val (status, colour) = notice?.let { it to INK_RED } ?: statusLine(a)
        Npc3TalkLayout.cardWrap(status, PAGE_W, 3).forEachIndexed { i, line -> t.text(PAGE_X, 141 + 9 * i, line, colour) }
        t.text(PAGE_X, 175, "Hand quests in at the", INK_FADED)
        t.text(PAGE_X, 184, "NPC who gave them.", INK_FADED)
        t.text(PAGE_X, 201, "[ ${trackLabel(a.key in tracked)} ]", if (a.key in tracked) INK_FADED else INK)
        return t.build()
    }

    private fun statusLine(a: QuestBook.Active): Pair<String, Int> {
        val missing = a.quest.items.filter { QuestBook.carried(player, it.item) < it.amount }
        return if (missing.isEmpty()) "Take it to ${npcName(a.npcId)}." to INK_GREEN
        else "Still missing: " + missing.joinToString(", ") { "${it.amount - QuestBook.carried(player, it.item)} ${itemName(it.item)}" } to INK
    }

    private fun lore(a: QuestBook.Active) =
        listOf(npcName(a.npcId)) + Npc3TalkLayout.cardWrap(a.quest.summary, 150, 6).filter { it.isNotBlank() }

    private fun fill(inv: Inventory) {
        inv.clear()
        for (row in 0 until ROWS) {
            val index = page * ROWS + row
            val a = quests.getOrNull(index) ?: break
            val label = button(a.quest.title, lore(a) + listOf(if (index == selected) "Open on the right page" else "Click to read it"))
            for (col in 0..3) inv.setItem(Npc3Layout.slot(col, row), label)
        }
        quests.getOrNull(selected)?.let { a ->
            val details = button(a.quest.title, lore(a))
            for (row in 0 until ROWS) for (col in 5..8) inv.setItem(Npc3Layout.slot(col, row), details)
        }
        if (pages() > 1) {
            inv.setItem(PREV, button("Previous page"))
            inv.setItem(NEXT, button("Next page"))
        }
    }

    /** What a quest asks for: the item, the amount needed, and what the player has. */
    private fun needIcon(item: String, amount: Int): ItemStack {
        val have = QuestBook.carried(player, item)
        val lines = listOf("Needs $amount, you have $have", if (have >= amount) "Got it!" else "Still to find")
        val stack = QuestBook.icon(player, item, amount) ?: item(Material.BARRIER, item, listOf("Unknown item"))
        stack.editMeta { meta ->
            val old = meta.lore() ?: emptyList()
            meta.lore(lines.map { Component.text(it, if (have >= amount) NamedTextColor.GREEN else NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false) } +
                (if (old.isNotEmpty()) listOf(Component.empty()) + old else emptyList()))
        }
        return stack
    }

    private fun bottomItems(): Array<ItemStack?> {
        val items = arrayOfNulls<ItemStack>(36)
        val a = quests.getOrNull(selected)
        if (a != null) {
            a.quest.items.take(NEED_ROWS).forEachIndexed { r, need -> items[r * 9] = needIcon(need.item, need.amount) }
            val status = button(statusLine(a).first, listOf("Hand quests in at the NPC who gave them"))
            for (r in 0 until NEED_ROWS) for (col in 5..8) items[r * 9 + col] = status
            val on = a.key in tracked
            val track = button(trackLabel(on), listOf(if (on) "Take it off the right of your screen" else "Show what's left to do at the right of your screen", TRACK_HINT), NamedTextColor.GREEN)
            for (i in TRACK) items[i] = track
        }
        items[CLOSE] = button("Close the journal")
        return items
    }

    private fun openWindow() {
        val fresh = Bukkit.createInventory(this, 54, title())
        inventory = fresh
        fill(fresh)
        switching = true
        mask.opening(player, 54)
        player.openInventory(fresh)
        mask.opened(player)
        mask.show(player, bottomItems())
        player.updateInventory()
        switching = false
    }

    /** Redraws in place (the cursor stays put); reopens if the window can't be retitled. */
    private fun redraw() {
        load()
        if (!mask.retitle(player, title())) return openWindow()
        fill(inventory)
        mask.show(player, bottomItems())
        player.updateInventory()
    }

    // --- clicks

    private fun onClick(event: InventoryClickEvent) {
        val raw = event.rawSlot
        if (raw < 0) return
        notice = null
        if (raw >= 54) {
            if (raw - 54 == CLOSE) player.closeInventory()
            if (raw - 54 in TRACK) quests.getOrNull(selected)?.let(::track)
            return
        }
        val row = raw / 9
        val col = raw % 9
        when {
            raw == PREV || raw == NEXT -> {
                if (pages() <= 1) return
                page = (page + (if (raw == NEXT) 1 else -1) + pages()) % pages()
                selected = page * ROWS
                player.playSound(player.location, Sound.ITEM_BOOK_PAGE_TURN, 1f, 1f)
                redraw()
            }
            row < ROWS && col <= 3 -> {
                val index = page * ROWS + row
                if (quests.getOrNull(index) == null || index == selected) return
                selected = index
                player.playSound(player.location, "lom:ui.button.click", 1f, 1f)
                redraw()
            }
        }
    }

    private fun track(a: QuestBook.Active) {
        if (plugin.questTracker.toggle(player, a.key) == QuestTracker.Answer.FULL) notice = TRACK_FULL
        player.playSound(player.location, "lom:ui.button.click", 1f, 1f)
        redraw()
    }

    companion object Listener : org.bukkit.event.Listener {
        private const val ROWS = 5
        private const val LIST_X = 13
        private const val MARK_X = 8
        private const val LIST_RIGHT = 84
        private const val LIST_W = LIST_RIGHT - LIST_X
        private const val LIST_CENTER = 46
        private const val PAGE_X = 92
        private const val PAGE_W = 76
        private const val PAGE_CENTER = 130
        private const val SUMMARY_LINES = 7
        private const val NEED_ROWS = 3
        private const val NEED_X = 28
        private const val NEED_W = 56
        private val PREV = Npc3Layout.slot(0, 5)
        private val NEXT = Npc3Layout.slot(8, 5)
        /** the wax seal on the hotbar's last slot */
        private const val CLOSE = 27 + 8
        /** the words beside the seal */
        private val TRACK = 27 + 5..27 + 7

        private val mask get() = Npc3Screen.mask

        @EventHandler
        fun onClick(event: InventoryClickEvent) {
            val book = event.inventory.holder as? Npc3Journal ?: return
            event.isCancelled = true
            book.onClick(event)
        }

        @EventHandler
        fun onDrag(event: InventoryDragEvent) {
            if (event.inventory.holder is Npc3Journal) event.isCancelled = true
        }

        @EventHandler
        fun onClose(event: InventoryCloseEvent) {
            val book = event.inventory.holder as? Npc3Journal ?: return
            val player = book.player
            if (mask.closed(player)) Bukkit.getScheduler().runTask(book.plugin, Runnable { if (player.isOnline) player.updateInventory() })
        }
    }
}
