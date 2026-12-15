@file:Suppress("UnstableApiUsage")
package com.danidipp.sneakynpcs.screens3

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.bank.BankOutcome
import com.danidipp.sneakynpcs.bank.BankService
import com.danidipp.sneakynpcs.bank.Carried
import com.danidipp.sneakynpcs.screens3.Npc3Layout.CREAM
import com.danidipp.sneakynpcs.screens3.Npc3Layout.GOLD
import com.danidipp.sneakynpcs.screens3.Npc3Layout.MUTED
import com.sneakyeconomy.api.money.Money
import com.sneakyeconomy.api.money.MoneyText
import com.sneakyutils.util.DisplayOnlyInventoryHolder
import com.sneakyutils.util.PlayerUtil
import io.papermc.paper.datacomponent.DataComponentTypes
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextColor
import net.kyori.adventure.text.format.TextDecoration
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
 * The bank page (an NPC's bank row): three boxes always in sight, what is in the bank, what the player carries in
 * coins and notes, and the worn character's wallet, with word buttons between them that move money, two arrows between
 * the cash and the wallet (cash into wallet, wallet into cash), and the bank's Dragon Coins, which stay here. Drawn
 * like the other NPC screens: the window and the words are the title (tools/npc3_art.py), the player's inventory is
 * hidden under it ([Npc3Mask]), and the exact amounts and what each
 * button does are in the hover texts. A button asks how much in a dialog ([Npc3BankDialog]), which closes the window;
 * after the dialog the page opens again with the new amounts. No hidden keys: every click on a button is the same.
 * Esc goes back to the NPC's hub.
 */
internal class Npc3Bank(
    private val plugin: SneakyNPCs,
    private val player: Player,
    private val from: Pair<Npc3Config, NPC>,
) : DisplayOnlyInventoryHolder {
    private var inventory: Inventory = Bukkit.createInventory(this, 54, Component.empty())
    private var switching = false
    private var ended = false

    override fun getInventory() = inventory

    private val bank: BankService get() = plugin.bankService

    /** What the page shows, read once per drawing. A balance that isn't loaded yet is null: never shown as zero. */
    private class Shown(
        val character: Boolean,
        /** the worn character's name, or without one the player's own */
        val name: String,
        val bank: Money?,
        val wallet: Money?,
        val carried: Carried,
        val dragonCoins: Money?,
    )

    private fun shown(): Shown {
        val character = bank.hasCharacter(player)
        return Shown(
            character = character,
            name = if (character) PlayerUtil.getCharacterName(player) else player.name,
            bank = bank.bankBalance(player),
            wallet = bank.walletBalance(player),
            carried = bank.carried(player),
            dragonCoins = bank.currency("dragoncoins")?.let { bank.bankBalance(player, it) },
        )
    }

    fun open() {
        val s = shown()
        val fresh = Bukkit.createInventory(this, 54, title(s))
        inventory = fresh
        fill(fresh, s)
        switching = true
        mask.opening(player, 54)
        player.openInventory(fresh)
        mask.opened(player)
        mask.show(player, bottomItems(s))
        player.updateInventory()
        switching = false
    }

    // --- drawing

    private fun title(s: Shown): Component {
        val t = Npc3Text().art(Npc3Layout.BANK_TOP).name(Npc3Layout.NAME_X, "Bank", GOLD)
        t.right(Npc3Layout.RIGHT, 6, Npc3Text.fit(s.name, NAME_ROOM), MUTED)
        t.art(Npc3Layout.BANK_BOTTOM, 0)

        // the bank box is one line: its label on the left, the amount on the right
        t.text(BANK_LEFT, BANK_Y, "In the bank", MUTED)
        val banked = s.bank?.let(MoneyText::compactString)
        if (banked == null || Npc3Text.width(banked) > BANK_ROOM) t.right(BANK_RIGHT, BANK_Y, if (banked == null) NOT_LOADED else "Hover to see", MUTED)
        else t.moneyRight(BANK_RIGHT, BANK_Y, banked, CREAM)

        // every button needs a character worn; without one its words are greyed
        val words = if (s.character) GOLD else MUTED
        t.center(CASH_X + ARROW_ROOM, DEPOSIT_Y, "Deposit", words)
        t.center(CASH_X + ARROW_ROOM, WITHDRAW_Y, "Withdraw", words)
        t.center(WALLET_X + ARROW_ROOM, DEPOSIT_Y, "Deposit", words)
        t.center(WALLET_X + ARROW_ROOM, WITHDRAW_Y, "Withdraw", words)

        t.center(CASH_X, BOX_LABEL_Y, "You carry", MUTED)
        amount(t, CASH_X, BOX_AMOUNT_Y, s.carried.total, BOX_ROOM)
        split(t, SPLIT_Y, "Coins", s.carried.coins)
        split(t, SPLIT_Y + SPLIT_STEP, "Notes", s.carried.notes)
        t.center(WALLET_X, BOX_LABEL_Y, "Wallet", MUTED)
        if (s.character) amount(t, WALLET_X, BOX_AMOUNT_Y, s.wallet, BOX_ROOM)
        else t.center(WALLET_X, BOX_AMOUNT_Y, "No character", MUTED)
        t.center(WALLET_X, SPLIT_Y, "Pays prices after", MUTED)
        t.center(WALLET_X, SPLIT_Y + SPLIT_STEP, "what you carry", MUTED)

        t.text(Npc3Layout.PANEL_LEFT, DRAGON_Y, "Dragon Coins", MUTED)
        val dragon = s.dragonCoins
        if (dragon != null) t.moneyRight(Npc3Layout.PANEL_RIGHT, DRAGON_Y, MoneyText.compactString(dragon), CREAM)
        else t.right(Npc3Layout.PANEL_RIGHT, DRAGON_Y, NOT_LOADED, MUTED)
        t.center(88, 158, "Prices are paid from what you carry,", CREAM)
        t.center(88, 168, "then from your wallet. Never the bank.", CREAM)
        t.center(88, 184, "Hover a box or a button for more.", MUTED)
        return t.build()
    }

    /** An amount in a box, short ([MoneyText.compactString]); one that isn't loaded yet says so. */
    private fun amount(t: Npc3Text, x: Int, y: Int, money: Money?, room: Int) {
        val text = money?.let(MoneyText::compactString)
        if (text == null || Npc3Text.width(text) > room) t.center(x, y, if (text == null) NOT_LOADED else "Hover to see", MUTED)
        else t.moneyCenter(x, y, text, CREAM)
    }

    /** A line under the cash box's rule: what part of the carried cash is [label], its amount on the right. */
    private fun split(t: Npc3Text, y: Int, label: String, money: Money) {
        t.text(CASH_LEFT, y, label, MUTED)
        val text = MoneyText.compactString(money)
        if (Npc3Text.width(text) > SPLIT_ROOM) t.right(CASH_RIGHT, y, "Hover", MUTED)
        else t.moneyRight(CASH_RIGHT, y, text, CREAM)
    }

    private fun fill(inv: Inventory, s: Shown) {
        inv.clear()
        val bankBox = tip("In the bank", sub("Accessible to all characters", "Prices are never paid from it") + amountLines(s.bank))
        for (col in 1..7) inv.setItem(Npc3Layout.slot(col, 0), bankBox)

        val noCharacter = if (s.character) emptyList() else listOf(Line(NO_CHARACTER, NamedTextColor.RED))
        val depositCash = tip("Deposit cash", sub("Everything you carry, or an amount you type.") + noCharacter)
        val withdrawCash = tip("Withdraw cash", sub("As coins or as bank notes. Asks how much.") + noCharacter)
        val depositWallet = tip("Deposit from wallet", sub("Asks how much.") + noCharacter)
        val withdrawWallet = tip("Withdraw to wallet", sub("Asks how much.") + noCharacter)
        for (col in 0..3) {
            inv.setItem(Npc3Layout.slot(col, DEPOSIT_ROW), depositCash)
            inv.setItem(Npc3Layout.slot(col, WITHDRAW_ROW), withdrawCash)
        }
        for (col in 5..8) {
            inv.setItem(Npc3Layout.slot(col, DEPOSIT_ROW), depositWallet)
            inv.setItem(Npc3Layout.slot(col, WITHDRAW_ROW), withdrawWallet)
        }

        val c = s.carried
        val cashBox = tip("${s.name} carries", amountLines(c.total) + listOf(
            Line(""),
            Line(MoneyText.full(c.coins).append(Component.text(" in coins")), NamedTextColor.GRAY),
            Line(MoneyText.full(c.notes).append(Component.text(" in bank notes")), NamedTextColor.GRAY),
        ))
        val walletBox = if (s.character) tip("${s.name}'s wallet", amountLines(s.wallet) + listOf(Line(""), Line("Pays prices after what you carry", NamedTextColor.GRAY))) else tip("Wallet", noCharacter)
        val cashToWallet = tip("Cash into wallet", sub("Puts the coins and notes you carry", "into your wallet, without the bank.") + noCharacter)
        val walletToCash = tip("Wallet into cash", sub("Takes money from your wallet as coins", "or as bank notes. Asks how much.") + noCharacter)
        for (row in 3..5) {
            for (col in 0..3) inv.setItem(Npc3Layout.slot(col, row), cashBox)
            for (col in 5..8) inv.setItem(Npc3Layout.slot(col, row), walletBox)
        }
        // the two arrows between the boxes, one slot each
        inv.setItem(Npc3Layout.slot(4, CASH_TO_WALLET_ROW), cashToWallet)
        inv.setItem(Npc3Layout.slot(4, WALLET_TO_CASH_ROW), walletToCash)
    }

    /** The 36 items over the hidden inventory: the Dragon Coins row and the close button. */
    private fun bottomItems(s: Shown): Array<ItemStack?> {
        val items = arrayOfNulls<ItemStack>(36)
        val dragon = tip("Dragon Coins", amountLines(s.dragonCoins) + listOf(Line(""), Line("Cannot be moved here", NamedTextColor.GRAY)))
        for (col in 0..8) items[col] = dragon
        items[CLOSE] = tip("Close", emptyList())
        return items
    }

    /** A hover text line. Its [color] colours the words and numbers; a money symbol in it keeps its own colours. */
    private class Line(val text: Component, val color: TextColor = TextColor.color(CREAM)) {
        constructor(text: String, color: TextColor = TextColor.color(CREAM)) : this(Component.text(text), color)
    }

    private fun sub(vararg lines: String) = lines.map { Line(it, NamedTextColor.GRAY) }

    /** The exact amount, a line for each unit ([MoneyText.lines]); one that isn't loaded yet says so. */
    private fun amountLines(money: Money?): List<Line> =
        money?.let { MoneyText.lines(it).map { line -> Line(line) } } ?: listOf(Line(UNKNOWN, NamedTextColor.GRAY))

    private fun tip(name: String, lore: List<Line>) = ItemStack(Material.PAPER).apply {
        setData(DataComponentTypes.ITEM_MODEL, NamespacedKey("lom", "invisible"))
        editMeta { meta ->
            meta.displayName(Component.text(name, TextColor.color(GOLD)).decoration(TextDecoration.ITALIC, false))
            meta.lore(lore.map { it.text.color(it.color).decoration(TextDecoration.ITALIC, false) })
        }
    }

    // --- clicks

    private fun onClick(event: InventoryClickEvent) {
        val raw = event.rawSlot
        if (raw < 0) return
        if (raw >= 54) {
            if (raw - 54 == CLOSE) leave()
            return
        }
        val row = raw / 9
        val col = raw % 9
        val action = when {
            row == DEPOSIT_ROW && col <= 3 -> Npc3BankDialog.Action.DEPOSIT_CASH
            row == WITHDRAW_ROW && col <= 3 -> Npc3BankDialog.Action.WITHDRAW_CASH
            row == DEPOSIT_ROW && col >= 5 -> Npc3BankDialog.Action.DEPOSIT_WALLET
            row == WITHDRAW_ROW && col >= 5 -> Npc3BankDialog.Action.WITHDRAW_WALLET
            row == CASH_TO_WALLET_ROW && col == 4 -> Npc3BankDialog.Action.CASH_TO_WALLET
            row == WALLET_TO_CASH_ROW && col == 4 -> Npc3BankDialog.Action.WALLET_TO_CASH
            else -> return
        }
        if (!bank.hasCharacter(player)) {
            bank.feedback(player, BankOutcome.failed(NO_CHARACTER))
            return
        }
        player.playSound(player.location, "lom:ui.button.click", 1f, 1f)
        val s = shown()
        ended = true
        player.closeInventory()
        Npc3BankDialog.show(plugin, player, action, s.bank, s.wallet, s.carried.total) { who ->
            if (who.isOnline) Npc3Bank(plugin, who, from).open()
        }
    }

    private fun leave() {
        ended = true
        player.closeInventory()
    }

    companion object Listener : org.bukkit.event.Listener {
        private const val CLOSE = 27 + 4
        /** the rows of the buttons and of the two arrows (col 4) between the cash and wallet boxes */
        private const val DEPOSIT_ROW = 1
        private const val WITHDRAW_ROW = 2
        private const val CASH_TO_WALLET_ROW = 3
        private const val WALLET_TO_CASH_ROW = 5
        /** the bank box's one line: its label from the left, the amount to the right */
        private const val BANK_LEFT = 32
        private const val BANK_RIGHT = 144
        private const val BANK_Y = 23
        /** centres of the cash side and the wallet side */
        private const val CASH_X = 43
        private const val WALLET_X = 133
        /** the cash box's coins and notes lines, under its rule */
        private const val CASH_LEFT = 12
        private const val CASH_RIGHT = 74
        /** the buttons' words sit right of centre, beside the arrow drawn on them */
        private const val ARROW_ROOM = 5
        private const val DEPOSIT_Y = 40
        private const val WITHDRAW_Y = 58
        private const val BOX_LABEL_Y = 77
        private const val BOX_AMOUNT_Y = 88
        private const val SPLIT_Y = 103
        private const val SPLIT_STEP = 10
        private const val DRAGON_Y = 143
        private const val BANK_ROOM = 67
        private const val BOX_ROOM = 66
        private const val SPLIT_ROOM = 38
        private const val NAME_ROOM = 110
        private const val NOT_LOADED = "Not loaded yet"
        /** a balance that isn't loaded yet: never shown as zero */
        private const val UNKNOWN = "Not loaded yet, try again in a moment."
        private const val NO_CHARACTER = "You need to be playing a character."

        private val mask get() = Npc3Screen.mask

        @EventHandler
        fun onClick(event: InventoryClickEvent) {
            val page = event.inventory.holder as? Npc3Bank ?: return
            event.isCancelled = true
            page.onClick(event)
        }

        @EventHandler
        fun onDrag(event: InventoryDragEvent) {
            if (event.inventory.holder is Npc3Bank) event.isCancelled = true
        }

        @EventHandler
        fun onClose(event: InventoryCloseEvent) {
            val page = event.inventory.holder as? Npc3Bank ?: return
            val player = page.player
            if (mask.closed(player)) Bukkit.getScheduler().runTask(page.plugin, Runnable { if (player.isOnline) player.updateInventory() })
            if (page.switching || page.ended) return
            val (config, npc) = page.from
            // Esc: back to the NPC's hub
            Bukkit.getScheduler().runTask(page.plugin, Runnable {
                if (player.isOnline && player.openInventory.topInventory.type == InventoryType.CRAFTING) Npc3Screen(page.plugin, config, npc, player).open()
            })
        }
    }
}
