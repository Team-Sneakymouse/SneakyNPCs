@file:Suppress("UnstableApiUsage")
package com.danidipp.sneakynpcs.screens3

import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.bank.BankOutcome
import com.danidipp.sneakynpcs.bank.BankRules
import com.danidipp.sneakynpcs.bank.BankService
import com.danidipp.sneakynpcs.bank.Coins
import com.danidipp.sneakynpcs.bank.MoneyRow
import com.danidipp.sneakynpcs.bank.Offer
import com.danidipp.sneakynpcs.money.NpcMoney.Answer
import com.danidipp.sneakynpcs.money.NpcMoney.Place
import com.danidipp.sneakynpcs.screens3.Npc3Layout.CREAM
import com.danidipp.sneakynpcs.screens3.Npc3Layout.GOLD
import com.danidipp.sneakynpcs.screens3.Npc3Layout.MUTED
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
    /** put in since the last redraw: a shift-double-click puts in every stack of a kind at once */
    private val putIn = LinkedHashMap<MoneyRow, Long>()

    override fun getInventory() = inventory

    private val bank: BankService get() = plugin.bankService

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
        val t = Npc3Text().art(if (place == Place.BANK) Npc3Layout.BANK_TOP else Npc3Layout.WALLET_TOP).name(Npc3Layout.NAME_X, if (place == Place.BANK) "Bank" else "Wallet", GOLD)
        val name = if (wallet != null) PlayerUtil.getCharacterName(player) else player.name
        t.right(Npc3Layout.RIGHT, 6, Npc3Text.fit(name, NAME_ROOM), MUTED)
        t.art(Npc3Layout.MONEY_BOTTOM, 0)

        // what the last click did stands over the hint; until then the hint stands alone, in the middle
        val line = said
        val colour = if (line?.ok == true) GREEN else RED
        if (place == Place.BANK) {
            box(t, 0, Place.BANK, GOLD)
            box(t, 1, Place.WALLET, MUTED)
            if (line != null) t.moneyCenter(MIDDLE, SAID_Y, Npc3Text.fit(line.message, LINE_ROOM), colour)
            t.center(MIDDLE, if (line == null) ALONE_Y else SECOND_Y, "Shift-click your money to put it in.", MUTED)
        } else {
            // the exact amount while it fits: this page has no hover text for it
            t.text(BOX_X[0], BOX_Y, "Wallet", GOLD)
            val held = balance(Place.WALLET)
            val exact = held?.let(MoneyText::fullString) ?: "..."
            t.moneyRight(WALLET_RIGHT, BOX_Y, if (held == null || Npc3Text.width(exact) <= WALLET_ROOM) exact else MoneyText.compactString(held), CREAM)
            if (line != null) t.money(DROP_TEXT_X, DROP_SAID_Y, Npc3Text.fit(line.message, DROP_ROOM), colour)
            t.text(DROP_TEXT_X, if (line == null) DROP_ALONE_Y else DROP_Y, "Drop money here to put it in.", MUTED)
        }

        BankRules.LABELS.forEachIndexed { i, label -> t.center(8 + 18 * (FIRST_COL + i) + 8, LABEL_Y, label, MUTED) }
        BankRules.ROWS.forEachIndexed { r, row -> t.text(ROW_LABEL_X, Npc3Layout.rowY(FIRST_ROW + r) + 4, row.label, GOLD) }
        return t.build()
    }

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
        }
        pictures(inv)
    }

    private fun pictures(inv: Inventory) {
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
        val real = SneakyItemsAPI.getItemStack(offer.itemId)
        // what a click and a shift-click hand out, the latter as many as the money and the room allow right now
        val lines = listOfNotNull(
            bank.coins(offer.itemId, 1)?.let { click(LEFT_CLICK, it.words) },
            bank.coins(offer.itemId, bank.stackSize(player, offer, place))?.let { click(LEFT_CLICK, it.words, "Shift + ") },
        )
        return tip("", lines).apply {
            setData(DataComponentTypes.ITEM_MODEL, real?.getData(DataComponentTypes.ITEM_MODEL) ?: INVISIBLE)
            editMeta { it.displayName(Component.empty().color(TextColor.color(GOLD)).append(real?.effectiveName() ?: Component.text(offer.itemId)).decoration(TextDecoration.ITALIC, false)) }
        }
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
            if (holding) putIn { bank.depositCursor(player, click.isRightClick, place) }
            return
        }
        val offer = BankRules.ROWS.getOrNull(slot / 9 - FIRST_ROW)?.offers?.getOrNull(slot % 9 - FIRST_COL) ?: return
        // with an item on the cursor what fits can't be told: where the window has to open anew it goes into the inventory
        if (holding) return sound(false)
        if (changedCharacter()) return
        show(bank.withdraw(player, offer, place, stack = click.isShiftClick))
    }

    /** A stack from the player's own inventory: money goes in, anything else stays put. */
    private fun putIn(slot: Int) = putIn { bank.deposit(player, slot, place) }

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
        /** the wallet page's two lines, beside the empty slot */
        private const val DROP_TEXT_X = 30
        private const val DROP_SAID_Y = 106
        private const val DROP_Y = 117
        private const val DROP_ALONE_Y = 112
        private const val DROP_ROOM = 138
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
