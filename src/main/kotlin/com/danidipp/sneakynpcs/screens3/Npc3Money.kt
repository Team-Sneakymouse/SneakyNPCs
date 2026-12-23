@file:Suppress("UnstableApiUsage")
package com.danidipp.sneakynpcs.screens3

import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.bank.BankOutcome
import com.danidipp.sneakynpcs.bank.BankRules
import com.danidipp.sneakynpcs.bank.BankService
import com.danidipp.sneakynpcs.bank.Coins
import com.danidipp.sneakynpcs.bank.MoneyRow
import com.danidipp.sneakynpcs.bank.NotePage
import com.danidipp.sneakynpcs.bank.NoteRules
import com.danidipp.sneakynpcs.bank.NoteService
import com.danidipp.sneakynpcs.bank.Offer
import com.danidipp.sneakynpcs.money.NpcMoney.Answer
import com.danidipp.sneakynpcs.money.NpcMoney.Place
import com.danidipp.sneakynpcs.screens3.Npc3Layout.CREAM
import com.danidipp.sneakynpcs.screens3.Npc3Layout.GOLD
import com.danidipp.sneakynpcs.screens3.Npc3Layout.MUTED
import com.sneakyeconomy.api.Notes
import com.sneakyeconomy.api.money.Money
import com.sneakyeconomy.api.money.MoneyText
import com.sneakyitems.api.SneakyItemsAPI
import com.sneakyutils.util.DisplayOnlyInventoryHolder
import com.sneakyutils.util.PlayerUtil
import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.datacomponent.item.TooltipDisplay
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.InventoryAction
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import java.util.concurrent.CompletableFuture
import java.util.logging.Level

/**
 * The two money screens, one window: the bank page (an NPC's bank row, [Place.BANK]) and the wallet page ([Place.WALLET],
 * opened from /char and from purses). A picture of every coin and bank note: a click takes one out, a shift-click a
 * stack. The player's own inventory is below, real and usable: a shift-click on money in it puts that stack in, and so
 * does dropping it on the wallet page's empty slot ([DROP_SLOT]). Nothing else leaves the inventory. The bank page takes
 * what the bank is short of from the wallet; the wallet page shows only the wallet.
 *
 * Between the bank page's two balances sits an arrow, pointing where the money goes: left to the bank, right to the
 * wallet. A right-click turns it, a left-click asks how much to move that way ([Npc3BankDialog]) and comes back here.
 *
 * The wallet page has a tab for each kind of special notes ([page]; none: the coins). Such a page shows that kind's own
 * balance and works like the coins': a click takes a note out, a shift-click a stack; a shift-click on notes in the
 * inventory, the empty slot and the "Put in" button put them in. The economy answers a few ticks later ([NoteService]).
 *
 * The art and the words are the title (tools/npc3_art.py), drawn again a tick after every click in the open window
 * ([Npc3Mask.retitleOpen]), so the cursor keeps its place and what it holds. The top holds only pictures and blanks, never
 * an item of value: money dropped on the empty slot is booked at once, and no click, drag or double-click moves anything
 * in or out. What happened stands on the screen, never in the chat. Esc runs [back].
 */
internal class Npc3Money(
    private val plugin: SneakyNPCs,
    private val player: Player,
    private val place: Place,
    /** what the bank page's arrow moves money out of; it starts pointing right, from the bank into the wallet (Rob, 2026-12-16) */
    private var source: Place = Place.BANK,
    /** what the last click did, until the next one */
    private var said: BankOutcome? = null,
    /** Opens the screen this one was opened from; the window just closes if it opens none. */
    private val back: () -> Unit,
) : DisplayOnlyInventoryHolder {
    private var inventory: Inventory = Bukkit.createInventory(this, SIZE, Component.empty())
    private var switching = false
    private var left = false
    private var redrawing = false
    /** the wallet on show; a click does nothing but redraw once the player wears another character */
    private var wallet = plugin.bankService.wallet(player)
    /** the wallet's page of special notes on show, or null for the coins */
    private var page: NotePage? = null
    /** put in since the last redraw: a shift-double-click puts in every stack of a kind at once */
    private val putIn = LinkedHashMap<MoneyRow, Long>()

    override fun getInventory() = inventory

    private val bank: BankService get() = plugin.bankService
    private val notes: NoteService get() = plugin.noteService

    fun open() {
        wallet = bank.wallet(player)
        if (isOpen && Npc3Screen.mask.retitleOpen(player, title())) {
            fill(inventory)
            player.updateInventory()
            return
        }
        val fresh = Bukkit.createInventory(this, SIZE, title())
        inventory = fresh
        fill(fresh)
        switching = true
        try {
            player.openInventory(fresh)
        } finally {
            switching = false
        }
        player.updateInventory()
    }

    private val isOpen: Boolean get() = player.isOnline && player.openInventory.topInventory.getHolder(false) === this

    // --- drawing

    private fun title(): Component {
        if (place == Place.WALLET) return walletTitle()
        val t = window(Npc3Layout.BANK_TOP, "Bank")

        // what the last click did stands over the hint; until then the hint stands alone, in the middle
        box(t, 0, Place.BANK, GOLD)
        box(t, 1, Place.WALLET, MUTED)
        said?.let { said(t, it, SAID_Y) }
        t.center(MIDDLE, if (said == null) ALONE_Y else SECOND_Y, "Shift-click your money to put it in.", MUTED)
        coinLabels(t, LABEL_Y)
        return t.build()
    }

    private fun window(top: Char, title: String): Npc3Text {
        val t = Npc3Text().art(top).name(Npc3Layout.NAME_X, title, GOLD)
        val name = if (wallet != null) PlayerUtil.getCharacterName(player) else player.name
        return t.right(Npc3Layout.RIGHT, 6, Npc3Text.fit(name, NAME_ROOM), MUTED).art(Npc3Layout.MONEY_BOTTOM, 0)
    }

    private fun said(t: Npc3Text, line: BankOutcome, y: Int) =
        t.moneyCenter(MIDDLE, y, Npc3Text.fit(line.message, LINE_ROOM), if (line.ok) GREEN else RED)

    private fun coinLabels(t: Npc3Text, y: Int) {
        BankRules.LABELS.forEachIndexed { i, label -> t.center(middle(FIRST_COL + i), y, label, MUTED) }
        BankRules.ROWS.forEachIndexed { r, row -> t.text(ROW_LABEL_X, Npc3Layout.rowY(FIRST_ROW + r) + 4, row.label, GOLD) }
    }

    /** A page of the wallet, laid out like wallet_preview in tools/npc3_art.py. */
    private fun walletTitle(): Component {
        val page = page
        val t = window(
            when {
                page == null -> Npc3Layout.WALLET_COINS_TOP
                page.offers.size > 4 -> Npc3Layout.WALLET_NOTES_5_TOP
                else -> Npc3Layout.WALLET_NOTES_4_TOP
            },
            "Wallet",
        )
        t.art(Npc3Layout.WALLET_TAB_ON, 8 + 18 * (FIRST_TAB + notes.pages.indexOf(page) + 1) - 2) // -1 without a page: the coins' tab

        // the exact amount while it fits: the page has no hover text for it
        t.text(BOX_X[0], BOX_Y, page?.label ?: "Coins", GOLD)
        if (page == null) {
            val held = balance(Place.WALLET)
            val exact = held?.let(MoneyText::fullString) ?: "..."
            t.moneyRight(WALLET_RIGHT, BOX_Y, if (held == null || Npc3Text.width(exact) <= WALLET_ROOM) exact else MoneyText.compactString(held), CREAM)
            coinLabels(t, WALLET_LABEL_Y)
        } else {
            val held = notes.balance(player, page)
            t.right(WALLET_RIGHT, BOX_Y, held?.let { NoteRules.number(it.amount()) } ?: "...", CREAM)
            Npc3Layout.notes[page.currency.id()]?.let { t.art(it, NOTE_X) }
            page.offers.forEachIndexed { i, offer -> t.center(middle(FIRST_COL + i), NOTE_LABEL_Y, offer.label, MUTED) }
            t.center(PUT_ALL_MIDDLE, Npc3Layout.rowY(PUT_ALL_ROW) + 4, "Put in all you carry", GOLD)
        }
        val y = if (page == null) WALLET_SAID_Y else NOTE_SAID_Y
        said?.let { said(t, it, y) } ?: t.center(MIDDLE, y, if (page == null) "Shift-click your money to put it in." else "Shift-click your notes to put them in.", MUTED)
        t.text(DROP_TEXT_X, DROP_Y, "Drop", MUTED)
        return t.build()
    }

    private fun middle(col: Int) = 8 + 18 * col + 8

    /** One of the two balance boxes: what it is on the left, the amount, short, on the right. */
    private fun box(t: Npc3Text, index: Int, which: Place, colour: Int) {
        val x = BOX_X[index]
        t.text(x, BOX_Y, if (which == Place.BANK) "Bank" else "Wallet", colour)
        val text = balance(which)?.let(MoneyText::compactString) ?: "..."
        if (Npc3Text.width(text) > BOX_ROOM) t.right(x + BOX_WIDTH, BOX_Y, "Hover", MUTED)
        else t.moneyRight(x + BOX_WIDTH, BOX_Y, text, CREAM)
    }

    /** Null while it isn't loaded yet, or no character is worn: shown as unknown, never as zero. */
    private fun balance(which: Place): Money? = if (which == Place.BANK) bank.bankBalance(player) else bank.walletBalance(player)

    private fun fill(inv: Inventory) {
        for (slot in 0 until SIZE) inv.setItem(slot, blank())
        if (place == Place.BANK) {
            val bankTip = tip("Bank", gray("Shared by all your characters.", "Prices are never paid from it.") + amountLines(Place.BANK))
            val walletTip = tip("Wallet", gray("This character's own money.", "Prices are paid from what you", "carry, then from here.") + amountLines(Place.WALLET))
            for (col in 0..3) inv.setItem(Npc3Layout.slot(col, 0), bankTip)
            for (col in 5..8) inv.setItem(Npc3Layout.slot(col, 0), walletTip)
            inv.setItem(ARROW_SLOT, arrow())
        } else {
            inv.setItem(DROP_SLOT, null)
            inv.setItem(Npc3Layout.slot(FIRST_TAB, TAB_ROW), look(tip("Coins", gray("Pennies, silver and gold.")), "money-gold"))
            notes.pages.forEachIndexed { i, tab ->
                inv.setItem(Npc3Layout.slot(FIRST_TAB + 1 + i, TAB_ROW), look(tip(tab.currency.name(), gray("This character's own.", "Prices are never paid from here.")), tab.shown))
            }
            if (page != null) for (slot in PUT_ALL_SLOTS) inv.setItem(slot, tip("Put in all you carry", gray("Every ${page?.label} note", "in your inventory.")))
        }
        pictures(inv)
    }

    private fun pictures(inv: Inventory) {
        page?.let { page ->
            page.offers.forEachIndexed { i, offer -> inv.setItem(Npc3Layout.slot(FIRST_COL + i, FIRST_ROW), picture(page, offer)) }
            return
        }
        BankRules.ROWS.forEachIndexed { r, row ->
            row.offers.forEachIndexed { c, offer -> inv.setItem(Npc3Layout.slot(FIRST_COL + c, FIRST_ROW + r), picture(offer)) }
        }
    }

    /** An empty-looking slot without a tooltip. It is taken, so the client never shows an item landing in it. */
    private fun blank() = ItemStack(Material.PAPER).apply {
        setData(DataComponentTypes.ITEM_MODEL, INVISIBLE)
        setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay().hideTooltip(true).build())
    }

    /** The arrow between the balances: it points from [source] to where the money goes. */
    private fun arrow(): ItemStack {
        val toBank = source == Place.WALLET
        return tip(if (toBank) "Wallet to bank" else "Bank to wallet", listOf(click(LEFT_CLICK, "Move money"), click(RIGHT_CLICK, "Turn around")))
            .apply { setData(DataComponentTypes.ITEM_MODEL, Key.key("lom", if (toBank) "npc3_icon_arrow_left" else "npc3_icon_arrow_right")) }
    }

    /** "[key]<mouse symbol> [words]". The pack has no picture of the Shift key. */
    private fun click(symbol: String, words: String, key: String = "") =
        Line(Component.text(key).append(Component.text("$symbol ", NamedTextColor.WHITE)).append(Component.text(words)))

    /** The coin or note as the inventory shows it, but only a picture: paper with its look, no magic item. */
    private fun picture(offer: Offer): ItemStack {
        // what a click and a shift-click hand out, the latter as many as the money and the room allow right now
        val lines = listOfNotNull(
            bank.coins(offer.itemId, 1)?.let { click(LEFT_CLICK, it.words) },
            bank.coins(offer.itemId, bank.stackSize(player, offer, place))?.let { click(LEFT_CLICK, it.words, "Shift + ") },
        )
        return named(offer, lines)
    }

    private fun picture(page: NotePage, offer: Offer): ItemStack {
        fun words(count: Int) = NoteRules.words(notes.worth(page, offer.itemId, count))
        return named(offer, listOf(click(LEFT_CLICK, words(1)), click(LEFT_CLICK, words(notes.stackSize(player, offer.itemId)), "Shift + ")))
    }

    private fun named(offer: Offer, lines: List<Line>) = look(tip("", lines), offer.itemId).apply {
        val name = SneakyItemsAPI.getItemStack(offer.itemId)?.effectiveName() ?: Component.text(offer.itemId)
        editMeta { it.displayName(Component.empty().color(TextColor.color(GOLD)).append(name).decoration(TextDecoration.ITALIC, false)) }
    }

    /** [stack] with the look of magic item [itemId]. */
    private fun look(stack: ItemStack, itemId: String) = stack.apply {
        setData(DataComponentTypes.ITEM_MODEL, SneakyItemsAPI.getItemStack(itemId)?.getData(DataComponentTypes.ITEM_MODEL) ?: INVISIBLE)
    }

    /** A hover text line. Its [color] colours the words and numbers; a money symbol in it keeps its own colours. */
    private class Line(val text: Component, val color: TextColor = TextColor.color(CREAM)) {
        constructor(text: String, color: TextColor) : this(Component.text(text), color)
    }

    private fun gray(vararg lines: String) = lines.map { Line(it, NamedTextColor.GRAY) }

    /** The exact amount, a line for each unit ([MoneyText.lines]). */
    private fun amountLines(which: Place): List<Line> =
        balance(which)?.let { MoneyText.lines(it).map { line -> Line(line) } } ?: gray("Not loaded yet.")

    private fun tip(name: String, lore: List<Line>) = ItemStack(Material.PAPER).apply {
        setData(DataComponentTypes.ITEM_MODEL, INVISIBLE)
        editMeta { meta ->
            meta.displayName(Component.text(name, TextColor.color(GOLD)).decoration(TextDecoration.ITALIC, false))
            meta.lore(lore.map { it.text.color(it.color).decoration(TextDecoration.ITALIC, false) })
        }
    }

    // --- clicks

    private fun clickedTop(slot: Int, click: ClickType, holding: Boolean) {
        if (slot == ARROW_SLOT && place == Place.BANK) return clickedArrow(click, holding)
        if (slot == DROP_SLOT && place == Place.WALLET) {
            if (holding) page?.let { putNotesIn(it, Notes.From.Cursor(click.isRightClick)) } ?: putIn { bank.depositCursor(player, click.isRightClick, place) }
            return
        }
        if (place == Place.WALLET && slot / 9 == TAB_ROW) return clickedTab(slot % 9 - FIRST_TAB)
        page?.let { return clickedNotes(it, slot, click, holding) }
        val offer = BankRules.ROWS.getOrNull(slot / 9 - FIRST_ROW)?.offers?.getOrNull(slot % 9 - FIRST_COL) ?: return
        // with an item on the cursor what fits can't be told: where the window has to open anew it goes into the inventory
        if (holding) return sound(false)
        if (changedCharacter()) return
        show(bank.withdraw(player, offer, place, stack = click.isShiftClick))
    }

    /** A stack from the player's own inventory: money goes in, anything else stays put. */
    private fun putIn(slot: Int) = page?.let { putNotesIn(it, Notes.From.Slot(slot)) } ?: putIn { bank.deposit(player, slot, place) }

    /** Opens the coins' page (0) or that of a kind of special notes. What the cursor holds stays on it. */
    private fun clickedTab(tab: Int) {
        if (tab !in 0..notes.pages.size) return
        val next = notes.pages.getOrNull(tab - 1)
        if (next == page) return
        page = next
        said = null
        redraw()
    }

    private fun clickedNotes(page: NotePage, slot: Int, click: ClickType, holding: Boolean) {
        if (slot in PUT_ALL_SLOTS) return putNotesIn(page, Notes.From.Everything())
        val offer = page.offers.getOrNull(slot % 9 - FIRST_COL)?.takeIf { slot / 9 == FIRST_ROW } ?: return
        if (holding) return sound(false)
        if (!changedCharacter()) answered(page, notes.takeOut(player, offer.itemId, click.isShiftClick), into = false)
    }

    private fun putNotesIn(page: NotePage, from: Notes.From) {
        if (changedCharacter()) return
        answered(page, notes.putIn(player, page, from), into = true, quiet = from !is Notes.From.Everything)
    }

    /**
     * Shows what became of a move once the economy answers, unless the screen is gone or on another page by then.
     * [quiet]: other things than these notes stay where they are without a word, as on the coins' page.
     */
    private fun answered(page: NotePage, moved: CompletableFuture<Notes.Moved>, into: Boolean, quiet: Boolean = false) {
        moved.whenComplete { answer, failure ->
            if (failure != null) plugin.logger.log(Level.SEVERE, "Special notes of ${player.name} (${page.currency.id()}) failed to move", failure)
            if (left || !isOpen || this.page != page) return@whenComplete
            if (failure != null) return@whenComplete show(BankOutcome(false, BankService.MISCONFIGURED))
            if (quiet && answer.result() == Notes.Result.NOTHING) return@whenComplete
            NoteRules.outcome(answer, page, into)?.let(::show)
        }
    }

    private fun putIn(deposit: () -> Pair<Answer, Coins>?) {
        if (changedCharacter()) return
        val (answer, coins) = deposit() ?: return
        if (answer !is Answer.Done) return show(BankOutcome(false, BankService.refusal(answer)))
        putIn.merge(coins.row, coins.units, Long::plus)
        show(BankOutcome(true, "You put in ${putIn.entries.joinToString(", ") { (row, units) -> Coins(row, units).words }}."))
    }

    private fun changedCharacter(): Boolean {
        if (bank.wallet(player) == wallet) return false
        said = null
        redraw()
        return true
    }

    private fun show(outcome: BankOutcome) {
        said = outcome
        redraw()
    }

    /** Once, a tick later: not from inside the click, and one sound and one window for everything this tick did. */
    private fun redraw() {
        if (redrawing) return
        redrawing = true
        Bukkit.getScheduler().runTask(plugin, Runnable {
            redrawing = false
            putIn.clear()
            if (!isOpen || left) return@Runnable
            said?.let { sound(it.ok) }
            open()
        })
    }

    /** The player moved their own things about: there may be room for another number of coins now. */
    private fun roomChanged() {
        Bukkit.getScheduler().runTask(plugin, Runnable { if (isOpen && !left) pictures(inventory) })
    }

    private fun sound(ok: Boolean) = player.playSound(player.location, if (ok) "lom:buy" else "lom:fail_wrong", 1f, 1f)

    /** Right-click: the arrow turns around. Left-click: asks how much to move, then opens this page anew. */
    private fun clickedArrow(click: ClickType, holding: Boolean) {
        if (click.isRightClick) {
            source = if (source == Place.BANK) Place.WALLET else Place.BANK
            player.playSound(player.location, "lom:ui.button.click", 1f, 1f)
            inventory.setItem(ARROW_SLOT, arrow())
            return
        }
        if (holding) return sound(false)
        if (changedCharacter()) return
        val wearing = wallet ?: return show(BankOutcome(false, BankService.NO_CHARACTER))
        if (left) return
        left = true
        player.playSound(player.location, "lom:ui.button.click", 1f, 1f)
        Bukkit.getScheduler().runTask(plugin, Runnable {
            if (!isOpen) return@Runnable
            player.closeInventory()
            Npc3BankDialog.show(plugin, player, source, wearing) { who, outcome ->
                if (!who.isOnline || who.isDead) return@show
                Npc3Money(plugin, who, place, source, outcome, back).open()
                if (outcome != null) sound(outcome.ok)
            }
        })
    }

    companion object Listener : org.bukkit.event.Listener {
        private const val SIZE = 54
        private val INVISIBLE = Key.key("lom", "invisible")
        /** the bank page's arrow, between the two balances */
        private val ARROW_SLOT = Npc3Layout.slot(4, 0)
        /** the pack's mouse symbols in the default font (lom:default), as SneakyItems' magic-items.yml writes them */
        private const val LEFT_CLICK = "\uE000"
        private const val RIGHT_CLICK = "\uE001"
        /** the wallet page's empty slot, bottom left: money dropped on it goes in */
        private val DROP_SLOT = Npc3Layout.slot(0, 5)
        /** the money pictures' first row and column */
        private const val FIRST_ROW = 1
        private const val FIRST_COL = 4
        private const val MIDDLE = 88
        private const val NAME_ROOM = 110
        /** the balance boxes' text: left edges, width, and the room an amount has beside "Wallet" */
        private val BOX_X = intArrayOf(12, 102)
        private const val BOX_WIDTH = 62
        private const val BOX_ROOM = 38
        private const val BOX_Y = 22
        private const val WALLET_RIGHT = 164
        private const val WALLET_ROOM = 112
        private const val LABEL_Y = 91
        private const val SAID_Y = 105
        private const val SECOND_Y = 116
        private const val ALONE_Y = 110
        /** the word beside the wallet page's empty slot */
        private const val DROP_TEXT_X = 29
        private const val DROP_Y = 112
        /** the wallet's tabs, beside the empty slot: the coins and then each kind of special notes */
        private const val TAB_ROW = 5
        private const val FIRST_TAB = 3
        private const val WALLET_LABEL_Y = 90
        private const val WALLET_SAID_Y = 98
        /** a page of special notes: the large note, the values under the notes, the "Put in" button */
        private const val NOTE_X = 12
        private const val NOTE_LABEL_Y = 56
        private const val NOTE_SAID_Y = 93
        private const val PUT_ALL_ROW = 3
        private const val PUT_ALL_MIDDLE = 124
        private val PUT_ALL_SLOTS = Npc3Layout.slot(FIRST_COL, PUT_ALL_ROW)..Npc3Layout.slot(8, PUT_ALL_ROW)
        private const val ROW_LABEL_X = 11
        private const val LINE_ROOM = 156
        private const val GREEN = Npc3Layout.READY_GREEN
        private const val RED = 0xFF8A80

        private fun of(inventory: Inventory) = inventory.getHolder(false) as? Npc3Money

        /** Last of all plugins, so a click another plugin has stopped (an item that may not move) moves no money either. */
        @EventHandler(priority = EventPriority.HIGHEST)
        fun onClick(event: InventoryClickEvent) {
            val top = event.view.topInventory
            val screen = of(top) ?: return
            if (event.clickedInventory == null) return
            if (event.rawSlot < top.size) {
                event.isCancelled = true
                when (event.click) {
                    ClickType.LEFT, ClickType.SHIFT_LEFT, ClickType.RIGHT, ClickType.SHIFT_RIGHT ->
                        screen.clickedTop(event.rawSlot, event.click, !event.cursor.type.isAir)
                    // the hotbar stack of that number, over the empty slot
                    ClickType.NUMBER_KEY -> if (event.rawSlot == DROP_SLOT && screen.place == Place.WALLET) screen.putIn(event.hotbarButton)
                    else -> {}
                }
                return
            }
            val stopped = event.isCancelled
            if (event.isShiftClick) {
                event.isCancelled = true
                if (!stopped) screen.putIn(event.slot)
            } else if (event.action == InventoryAction.COLLECT_TO_CURSOR || event.action == InventoryAction.MOVE_TO_OTHER_INVENTORY) {
                event.isCancelled = true // a double-click gathers from the pictures too
            } else if (!stopped) {
                screen.roomChanged()
            }
        }

        @EventHandler
        fun onDrag(event: InventoryDragEvent) {
            val top = event.view.topInventory
            val screen = of(top) ?: return
            if (event.rawSlots.any { it < top.size }) event.isCancelled = true else screen.roomChanged()
        }

        @EventHandler
        fun onClose(event: InventoryCloseEvent) {
            val screen = of(event.inventory) ?: return
            if (screen.switching || screen.left) return
            screen.left = true
            // only the player closing it goes back; a teleport, a death or another window doesn't
            if (event.reason != InventoryCloseEvent.Reason.PLAYER || !screen.plugin.isEnabled) return
            val player = screen.player
            Bukkit.getScheduler().runTask(screen.plugin, Runnable {
                if (player.isOnline && !player.isDead && player.openInventory.topInventory.type == org.bukkit.event.inventory.InventoryType.CRAFTING) screen.back()
            })
        }
    }
}
