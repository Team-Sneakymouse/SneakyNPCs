@file:Suppress("UnstableApiUsage")
package com.danidipp.sneakynpcs.screens3

import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.bank.BankOutcome
import com.danidipp.sneakynpcs.bank.BankRules
import com.danidipp.sneakynpcs.bank.BankService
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
 * opened from /char and from purses). A picture of every coin and bank note: a click takes that one out. The player's own
 * inventory is below, real and usable, and a shift-click on money in it puts that stack in. Nothing else leaves the
 * inventory. The bank page takes what the bank is short of from the wallet; the wallet page only shows the bank.
 *
 * The art and the words are the title (tools/npc3_art.py), so every change opens the window anew, a tick after the click.
 * The top holds only pictures, never an item of value: no click, drag or double-click moves anything in or out of it.
 * What happened stands on the screen, never in the chat. Esc and the arrow run [back].
 */
internal class Npc3Money(
    private val plugin: SneakyNPCs,
    private val player: Player,
    private val place: Place,
    /** Opens the screen this one was opened from; the window just closes if it opens none. */
    private val back: () -> Unit,
) : DisplayOnlyInventoryHolder {
    private var inventory: Inventory = Bukkit.createInventory(this, SIZE, Component.empty())
    private var switching = false
    private var left = false
    private var redrawing = false
    /** the wallet on show; a click does nothing but redraw once the player wears another character */
    private var wallet = plugin.bankService.wallet(player)
    /** what the last click did, until the next one */
    private var said: BankOutcome? = null
    /** put in since the last redraw: a shift-double-click puts in every stack of a kind at once */
    private var putIn: Money? = null

    override fun getInventory() = inventory

    private val bank: BankService get() = plugin.bankService

    fun open() {
        wallet = bank.wallet(player)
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
        val t = Npc3Text().art(Npc3Layout.MONEY_TOP).name(Npc3Layout.NAME_X, if (place == Place.BANK) "Bank" else "Wallet", GOLD)
        val name = if (wallet != null) PlayerUtil.getCharacterName(player) else player.name
        t.right(Npc3Layout.RIGHT, 6, Npc3Text.fit(name, NAME_ROOM), MUTED)
        t.art(Npc3Layout.MONEY_BOTTOM, 0)

        box(t, 0, place, GOLD)
        box(t, 1, if (place == Place.BANK) Place.WALLET else Place.BANK, MUTED)

        val line = said
        if (line == null) t.center(MIDDLE, SAID_Y, HINT, CREAM)
        else if (Npc3Text.width(line.message) > LINE_ROOM) t.center(MIDDLE, SAID_Y, Npc3Text.fit(line.message, LINE_ROOM), if (line.ok) GREEN else RED)
        else t.moneyCenter(MIDDLE, SAID_Y, line.message, if (line.ok) GREEN else RED)
        if (place == Place.BANK) {
            val dragon = bank.currency("dragoncoins")?.let { bank.bankBalance(player, it) }
            t.moneyCenter(MIDDLE, SECOND_Y, "Dragon Coins  " + (dragon?.let(MoneyText::compactString) ?: "..."), MUTED)
        } else {
            t.center(MIDDLE, SECOND_Y, "Your wallet pays after what you carry.", MUTED)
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
        val bankTip = tip("Bank", gray("Shared by all your characters.", "Prices are never paid from it.") + amountLines(Place.BANK))
        val walletTip = tip("Wallet", gray("This character's own money.", "Prices are paid from what you", "carry, then from here.") + amountLines(Place.WALLET))
        for (col in 0..3) inv.setItem(Npc3Layout.slot(col, 0), if (place == Place.BANK) bankTip else walletTip)
        for (col in 4..7) inv.setItem(Npc3Layout.slot(col, 0), if (place == Place.BANK) walletTip else bankTip)
        inv.setItem(BACK_SLOT, tip("Back", emptyList()))
        BankRules.ROWS.forEachIndexed { r, row ->
            row.offers.forEachIndexed { c, offer -> inv.setItem(Npc3Layout.slot(FIRST_COL + c, FIRST_ROW + r), picture(offer)) }
        }
    }

    /** The coin or note as the inventory shows it, but only a picture: paper with its look, no magic item. */
    private fun picture(offer: Offer): ItemStack {
        val real = SneakyItemsAPI.getItemStack(offer.itemId)
        val own = balance(place)
        val have = if (place == Place.BANK) own?.let { b -> balance(Place.WALLET)?.let(b::plus) } else own
        val worth = bank.worth(offer)
        val lines = ArrayList<Line>()
        if (worth != null) lines += Line(MoneyText.full(worth))
        lines += when {
            worth == null || own == null || have == null -> Line("Not loaded yet.", NamedTextColor.GRAY)
            worth <= own -> Line("Click to take it out.", NamedTextColor.GRAY)
            worth <= have -> Line(Component.text("Click to take it out, ").append(MoneyText.full(worth.minus(own))).append(Component.text(" of it from your wallet.")), NamedTextColor.GRAY)
            else -> Line("You don't have that much.", NamedTextColor.RED)
        }
        val name = if (offer.count > 1) "${offer.count} x " else ""
        return tip("", lines).apply {
            setData(DataComponentTypes.ITEM_MODEL, real?.getData(DataComponentTypes.ITEM_MODEL) ?: INVISIBLE)
            editMeta { it.displayName(Component.text(name, TextColor.color(GOLD)).append(real?.effectiveName() ?: Component.text(offer.itemId)).decoration(TextDecoration.ITALIC, false)) }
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

    private fun clickedTop(slot: Int, holding: Boolean) {
        if (slot == BACK_SLOT) return leave()
        val offer = BankRules.ROWS.getOrNull(slot / 9 - FIRST_ROW)?.offers?.getOrNull(slot % 9 - FIRST_COL) ?: return
        // with an item on the cursor what fits can't be told: the cursor goes back into the inventory on the redraw
        if (holding) return sound(false)
        if (changedCharacter()) return
        show(bank.withdraw(player, offer, place))
    }

    /** A shift-click in the player's own inventory: money goes in, anything else stays put. */
    private fun putIn(slot: Int) {
        if (changedCharacter()) return
        val (answer, worth) = bank.deposit(player, slot, place) ?: return
        if (answer !is Answer.Done) return show(BankOutcome(false, BankService.refusal(answer)))
        val total = putIn?.plus(worth) ?: worth
        putIn = total
        show(BankOutcome(true, "You put in ${MoneyText.compactString(total)}."))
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
            putIn = null
            if (!isOpen || left) return@Runnable
            said?.let { sound(it.ok) }
            open()
        })
    }

    private fun sound(ok: Boolean) = player.playSound(player.location, if (ok) "lom:buy" else "lom:fail_wrong", 1f, 1f)

    /** Back to where the screen was opened from, a tick later. */
    private fun leave() {
        if (left) return
        left = true
        player.playSound(player.location, "lom:ui.button.click", 1f, 1f)
        Bukkit.getScheduler().runTask(plugin, Runnable {
            if (!isOpen) return@Runnable
            back()
            if (isOpen) player.closeInventory()
        })
    }

    companion object Listener : org.bukkit.event.Listener {
        private const val SIZE = 54
        private val INVISIBLE = Key.key("lom", "invisible")
        private val BACK_SLOT = Npc3Layout.slot(8, 0)
        private const val HINT = "Click to take out. Shift-click to put in."
        /** the money pictures' first row and column */
        private const val FIRST_ROW = 3
        private const val FIRST_COL = 2
        private const val MIDDLE = 88
        private const val NAME_ROOM = 110
        /** the balance boxes' text: left edges, width, and the room an amount has beside "Wallet" */
        private val BOX_X = intArrayOf(12, 84)
        private const val BOX_WIDTH = 62
        private const val BOX_ROOM = 38
        private const val BOX_Y = 22
        private const val SAID_Y = 38
        private const val SECOND_Y = 49
        private const val LABEL_Y = 62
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
                        screen.clickedTop(event.rawSlot, !event.cursor.type.isAir)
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
            }
        }

        @EventHandler
        fun onDrag(event: InventoryDragEvent) {
            val top = event.view.topInventory
            if (of(top) != null && event.rawSlots.any { it < top.size }) event.isCancelled = true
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
