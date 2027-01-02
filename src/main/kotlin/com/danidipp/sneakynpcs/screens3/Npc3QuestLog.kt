@file:Suppress("UnstableApiUsage")
package com.danidipp.sneakynpcs.screens3

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.screens3.Npc3Layout.CREAM
import com.danidipp.sneakynpcs.screens3.Npc3Layout.GOLD
import com.danidipp.sneakynpcs.screens3.Npc3Layout.MUTED
import com.danidipp.sneakynpcs.screens3.Npc3Layout.READY_GREEN
import com.danidipp.sneakynpcs.talk.QuestBook
import com.danidipp.sneakynpcs.talk.QuestTracker
import com.danidipp.sneakynpcs.talk.Sneakymon
import com.sneakyutils.util.DisplayOnlyInventoryHolder
import io.papermc.paper.datacomponent.DataComponentTypes
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.inventory.InventoryType
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack

/**
 * The quest log (the hub's Quests row, /questlog, /sneakynpcs quests): every dialogue quest the current character
 * accepted and hasn't handed in ([QuestBook]), five a page, each with what it asks for and whether they carry it now.
 * The chosen quest's details show over the hidden inventory. Players collect the items themselves; there's no crafting
 * (Rob, 2026-12-03). The button beside the X tracks the chosen quest on the HUD, or stops (Rob, 2027-01-02;
 * [com.danidipp.sneakynpcs.talk.QuestTracker]); a right-click on a row does the same.
 * Opened from an NPC's hub ([from]), that NPC's quests come first, and a ready one of theirs can be handed in from
 * here (it opens their talk at the turn-in); Esc goes back to their hub.
 */
internal class Npc3QuestLog(
    private val plugin: SneakyNPCs,
    private val player: Player,
    private val from: NPC? = null,
) : DisplayOnlyInventoryHolder {
    private var inventory: Inventory = Bukkit.createInventory(this, 54, Component.empty())
    private var quests: List<QuestBook.Active> = emptyList()
    private var page = 0
    private var selected = 0
    private var tracked: List<String> = emptyList()
    /** Shown in red in place of the chosen quest's status, until the next click. */
    private var notice: String? = null
    private var switching = false
    private var ended = false

    override fun getInventory() = inventory

    fun open() {
        plugin.questTracker.refreshSoon(player)
        load()
        openWindow()
    }

    private fun load() {
        val here = from?.id
        val all = QuestBook.active(player)
        // this NPC's quests first, and among them the ones ready to hand in
        quests = all.sortedWith(compareBy({ !it.npcId.equals(here, ignoreCase = true) }, { !(it.npcId.equals(here, ignoreCase = true) && QuestBook.ready(player, it.quest)) }))
        tracked = plugin.questTracker.tracked(player)
        selected = selected.coerceIn(0, (quests.size - 1).coerceAtLeast(0))
        page = page.coerceIn(0, pages() - 1)
    }

    private fun pages() = if (quests.isEmpty()) 1 else (quests.size - 1) / ROWS + 1

    private fun npcName(npcId: String) = plugin.npcs.nameOf(npcId)

    private fun handInHere(a: QuestBook.Active?) =
        a != null && from != null && a.npcId.equals(from.id, ignoreCase = true) && QuestBook.ready(player, a.quest)

    // --- drawing

    private fun title(): Component {
        val t = Npc3Text().art(Npc3Layout.QUEST_TOP).name(Npc3Layout.NAME_X, "Quest Log", GOLD)
        t.right(Npc3Layout.RIGHT, 6, if (quests.isEmpty()) "Nothing on the go" else "${quests.size} on the go", MUTED)
        t.art(Npc3Layout.QUEST_BOTTOM, 0)
        if (quests.isEmpty()) {
            t.center(70, 40, "No quests yet.", CREAM)
        }
        for (row in 0 until ROWS) {
            val a = quests.getOrNull(page * ROWS + row) ?: break
            val y = Npc3Layout.rowY(row)
            val chosen = page * ROWS + row == selected
            val ready = QuestBook.ready(player, a.quest)
            // light green, gold once ready; no "ready!" or "1 of 2" (Rob, 2026-12-03). The chosen row's giver is brighter.
            val on = a.key in tracked
            if (on) t.art(Npc3Layout.trackRibbon(row), RIBBON_X)
            t.text(TEXT_X, y, Npc3Text.fit(a.quest.title, if (on) RIBBON_X - 2 - TEXT_X else TEXT_W), if (ready) GOLD else READY_GREEN)
            t.text(TEXT_X, y + 8, Npc3Text.fit(npcName(a.npcId), TEXT_W), if (chosen) CREAM else MUTED)
        }
        t.center(70, 112, "${page + 1} / ${pages()}", CREAM)

        val a = quests.getOrNull(selected)
        if (a != null) {
            t.text(Npc3Layout.PANEL_LEFT, 141, Npc3Text.fit(a.quest.title, 90), if (QuestBook.ready(player, a.quest)) GOLD else READY_GREEN)
            t.right(Npc3Layout.PANEL_RIGHT, 141, Npc3Text.fit(npcName(a.npcId), 70), MUTED)
            Npc3TalkLayout.cardWrap(a.quest.summary.ifBlank { "${npcName(a.npcId)} asked you for this." }, SUMMARY_W, 3)
                .forEachIndexed { i, line -> t.text(Npc3Layout.PANEL_LEFT, 152 + 10 * i, line, CREAM) }
            val (line, colour) = notice?.let { it to Npc3Layout.LOCKED_RED } ?: statusLine(a)
            t.center(88, 185, Npc3Text.fit(line, 156), colour)
            val on = a.key in tracked
            t.art(if (on) Npc3Layout.TRACK_BUTTON_ON else Npc3Layout.TRACK_BUTTON, TRACK_X)
            t.center(TRACK_X + 35, 201, trackLabel(on), if (on) CREAM else GOLD)
            t.text(Npc3Layout.PANEL_LEFT, 201, "Tracked ${tracked.size}/${QuestTracker.MOST}", MUTED)
        } else {
            t.center(88, 160, "Your quests will show here.", MUTED)
        }
        return t.build()
    }

    private fun statusLine(a: QuestBook.Active): Pair<String, Int> {
        val missing = a.quest.items.filter { QuestBook.carried(player, it.item) < it.amount }
        return when {
            handInHere(a) -> "Click here to hand it in" to READY_GREEN
            missing.isEmpty() -> "Take it to ${npcName(a.npcId)}" to READY_GREEN
            else -> "Still missing: " + missing.joinToString(", ") { "${it.amount - QuestBook.carried(player, it.item)} ${itemName(it.item)}" } to MUTED
        }
    }

    private fun fill(inv: Inventory) {
        inv.clear()
        for (row in 0 until ROWS) {
            val index = page * ROWS + row
            val a = quests.getOrNull(index) ?: break
            val ready = QuestBook.ready(player, a.quest)
            val lore = listOf(npcName(a.npcId)) + Npc3TalkLayout.cardWrap(a.quest.summary, 150, 4).filter { it.isNotBlank() } +
                listOf(if (index == selected && handInHere(a)) "$LEFT_CLICK Hand it in" else "$LEFT_CLICK See it below",
                    "$RIGHT_CLICK ${trackLabel(a.key in tracked)}")
            val icon = item(if (ready) Material.ENCHANTED_BOOK else Material.WRITABLE_BOOK, a.quest.title, lore)
            inv.setItem(Npc3Layout.slot(0, row), icon)
            val label = button(a.quest.title, lore)
            for (col in 1..5) inv.setItem(Npc3Layout.slot(col, row), label)
            a.quest.items.take(3).forEachIndexed { i, need ->
                inv.setItem(Npc3Layout.slot(6 + i, row), needIcon(need.item, need.amount))
            }
        }
        inv.setItem(BACK, button(from?.let { "Back to ${it.name}" } ?: "Close"))
        if (pages() > 1) {
            inv.setItem(PREV, button("Previous page"))
            inv.setItem(NEXT, button("Next page"))
        }
    }

    /** What a quest asks for: the item, the amount needed, and what the player has. */
    private fun needIcon(item: String, amount: Int): ItemStack {
        val have = QuestBook.carried(player, item)
        val lore = listOf("Needs $amount, you have $have", if (have >= amount) "Got it!" else "Still to find")
        val stack = QuestBook.icon(player, item, amount) ?: item(Material.BARRIER, item, listOf("Unknown item"))
        stack.editMeta { meta ->
            val old = meta.lore() ?: emptyList()
            meta.lore(lore.map { Component.text(it, if (have >= amount) NamedTextColor.GREEN else NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false) } +
                (if (old.isNotEmpty()) listOf(Component.empty()) + old else emptyList()))
        }
        return stack
    }

    private fun bottomItems(): Array<ItemStack?> {
        val items = arrayOfNulls<ItemStack>(36)
        val a = quests.getOrNull(selected)
        if (a != null) {
            val details = button(a.quest.title, listOf(npcName(a.npcId)) + Npc3TalkLayout.cardWrap(a.quest.summary, 150, 6) + listOf(statusLine(a).first))
            for (i in 0 until 27) items[i] = details
            val on = a.key in tracked
            val track = button(trackLabel(on), listOf(if (on) "Take it off the right of your screen" else "Show what's left to do at the right of your screen", TRACK_HINT), NamedTextColor.GREEN)
            for (i in TRACK) items[i] = track
        }
        items[CLOSE] = button("Close")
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
            val slot = raw - 54
            if (slot == CLOSE) return leave()
            if (slot in TRACK) return quests.getOrNull(selected)?.let(::track) ?: Unit
            if (slot < 27) quests.getOrNull(selected)?.takeIf { handInHere(it) }?.let { handIn(it) }
            return
        }
        val row = raw / 9
        val col = raw % 9
        when {
            raw == BACK -> if (from != null) back() else leave()
            raw == PREV || raw == NEXT -> {
                if (pages() <= 1) return
                page = (page + (if (raw == NEXT) 1 else -1) + pages()) % pages()
                selected = page * ROWS
                click()
                redraw()
            }
            row < ROWS -> {
                val index = page * ROWS + row
                val a = quests.getOrNull(index) ?: return
                if (event.isRightClick) {
                    selected = index
                    return track(a)
                }
                if (index == selected && handInHere(a)) return handIn(a)
                selected = index
                click()
                redraw()
            }
        }
    }

    private fun track(a: QuestBook.Active) {
        if (plugin.questTracker.toggle(player, a.key) == QuestTracker.Answer.FULL) notice = TRACK_FULL
        click()
        redraw()
    }

    private fun click() = player.playSound(player.location, "lom:ui.button.click", 1f, 1f)

    private fun fail(message: String) {
        player.playSound(player.location, "lom:fail_wrong", 1f, 1f)
        player.sendMessage(plugin.prefix.append(Component.text(message, NamedTextColor.RED)))
    }

    private fun handIn(a: QuestBook.Active) {
        val npc = from ?: return
        click()
        ended = true
        if (!Npc3Talk(plugin, npc, player, a.dialogue).open(a.quest.turnIn)) {
            ended = false
            fail("${npc.name} has nothing to say right now.")
        }
    }

    private fun back() {
        ended = true
        click()
        val npc = from ?: return leave()
        Npc3Screen(plugin, npc, player).open()
    }

    private fun leave() {
        ended = true
        player.closeInventory()
    }

    companion object Listener : org.bukkit.event.Listener {
        private const val ROWS = 5
        private const val TEXT_X = 28
        private const val TEXT_W = 84
        private const val SUMMARY_W = 156
        private val BACK = Npc3Layout.slot(0, 5)
        private val PREV = Npc3Layout.slot(2, 5)
        private val NEXT = Npc3Layout.slot(4, 5)
        private const val CLOSE = 27 + 4
        /** the Track button: the hotbar's last four slots */
        private val TRACK = 27 + 5..27 + 8
        private const val TRACK_X = 99
        /** the pack's pictures of the mouse buttons, drawn white in lore */
        private const val LEFT_CLICK = "\uE000"
        private const val RIGHT_CLICK = "\uE001"
        private const val RIBBON_X = 105

        fun trackLabel(tracked: Boolean) = if (tracked) "Untrack" else "Track"
        const val TRACK_FULL = "Five tracked already. Untrack one first."
        const val TRACK_HINT = "You can track five quests at once"

        private val mask get() = Npc3Screen.mask

        private val names = java.util.concurrent.ConcurrentHashMap<String, String>()

        /** "item-boxedpizza" -> the item's name ("Boxed Pizza"), remembered once known */
        fun itemName(item: String): String = names[item] ?: Sneakymon.speciesOf(item)?.let { Sneakymon.source.name(it) ?: it } ?: run {
            val stack = com.sneakyitems.util.magicitems.MagicItems.getMagicItemFromString(item)?.itemStack
            val name = stack?.let { PlainTextComponentSerializer.plainText().serialize(it.effectiveName()) }
                ?: item.removePrefix("item-").replaceFirstChar { it.uppercase() }
            names[item] = name
            name
        }

        fun button(name: String, lore: List<String> = emptyList(), colour: NamedTextColor = NamedTextColor.YELLOW) = item(Material.PAPER, name, lore, colour).apply {
            setData(DataComponentTypes.ITEM_MODEL, NamespacedKey("lom", "invisible"))
        }

        fun item(material: Material, name: String, lore: List<String> = emptyList(), colour: NamedTextColor = NamedTextColor.YELLOW) = ItemStack(material).apply {
            editMeta { meta ->
                meta.displayName(Component.text(name, colour).decoration(TextDecoration.ITALIC, false))
                meta.lore(lore.filter { it.isNotEmpty() }.map {
                    val mouse = if (it.startsWith(LEFT_CLICK) || it.startsWith(RIGHT_CLICK)) 1 else 0
                    val grey = Component.text(it.drop(mouse), NamedTextColor.GRAY)
                    (if (mouse == 0) grey else Component.text(it.take(mouse), NamedTextColor.WHITE).append(grey)).decoration(TextDecoration.ITALIC, false)
                })
            }
        }

        @EventHandler
        fun onClick(event: InventoryClickEvent) {
            val log = event.inventory.holder as? Npc3QuestLog ?: return
            event.isCancelled = true
            log.onClick(event)
        }

        @EventHandler
        fun onDrag(event: InventoryDragEvent) {
            if (event.inventory.holder is Npc3QuestLog) event.isCancelled = true
        }

        @EventHandler
        fun onClose(event: InventoryCloseEvent) {
            val log = event.inventory.holder as? Npc3QuestLog ?: return
            val player = log.player
            if (mask.closed(player)) Bukkit.getScheduler().runTask(log.plugin, Runnable { if (player.isOnline) player.updateInventory() })
            if (log.switching || log.ended) return
            val npc = log.from ?: return
            // Esc: back to the NPC's hub
            Bukkit.getScheduler().runTask(log.plugin, Runnable {
                if (player.isOnline && player.openInventory.topInventory.type == InventoryType.CRAFTING) Npc3Screen(log.plugin, npc, player).open()
            })
        }
    }
}
