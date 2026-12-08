package com.danidipp.sneakynpcs.menus

import com.danidipp.sneakynpcs.NPCGui
import com.danidipp.sneakynpcs.PlayerData
import com.danidipp.sneakynpcs.bank.BankCoin
import com.danidipp.sneakynpcs.bank.BankMenuConfig
import com.danidipp.sneakynpcs.bank.BankOutcome
import com.danidipp.sneakynpcs.bank.BankRules
import com.danidipp.sneakynpcs.bank.BankService
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.text.minimessage.MiniMessage
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.inventory.ItemStack
import java.util.UUID

private const val BACKGROUND_SLOT = 8
private const val BACK_SLOT = 45
private const val DEPOSIT_ALL_SLOT = 53
private val COIN_SLOTS = listOf(11, 13, 15)
private const val MEDALS_SLOT = 22
private const val DRAGON_COINS_SLOT = 24
private const val NOTES_SLOT = 30
private const val WALLET_SLOT = 32
/** A balance that isn't loaded yet: never shown as zero. */
private const val UNKNOWN = "not loaded yet, try again in a moment"

/** One page of the bank, drawn over the Royal Bank art. Esc and Back return to the previous menu. */
abstract class BankPage(
    protected val config: BankMenuConfig,
    private val background: String,
) : NPCMenu(MenuType.BANK) {
    private val miniMessage = MiniMessage.miniMessage()

    protected fun service(gui: NPCGui): BankService = gui.plugin.bankService

    override fun open(gui: NPCGui, player: Player, playerData: PlayerData?) = render(gui, player)

    protected fun render(gui: NPCGui, player: Player) {
        val inv = gui.inventory
        inv.clear()
        inv.setItem(BACKGROUND_SLOT, makeItem(background, hideTooltip = shouldHideTooltip(player)))
        inv.setItem(BACK_SLOT, button("lom:icons/back", "<red>Back"))
        draw(gui, player, service(gui))
    }

    protected abstract fun draw(gui: NPCGui, player: Player, bank: BankService)

    final override fun onClick(gui: NPCGui, event: InventoryClickEvent) {
        val player = event.whoClicked as? Player ?: return
        if (event.slot == BACK_SLOT) {
            if (!gui.goBackOneLevel()) gui.close()
            return
        }
        val outcome = click(gui, player, event.slot, event.click) ?: return
        service(gui).feedback(player, outcome)
        if (!gui.isDisposed()) render(gui, player)
    }

    /** Handles a click on [slot]; null when the slot does nothing. */
    protected abstract fun click(gui: NPCGui, player: Player, slot: Int, click: ClickType): BankOutcome?

    protected fun button(model: String, name: String, lore: List<String> = emptyList()): ItemStack =
        makeItem(model).apply {
            editMeta { meta ->
                meta.displayName(text(name))
                meta.lore(lore.map(::text))
            }
        }

    protected fun amount(value: Long) = formatBankDisplayAmount(value)

    private fun text(input: String): Component =
        Component.empty().decoration(TextDecoration.ITALIC, false).append(miniMessage.deserialize(input))
}

/**
 * The bank's main page: deposit and withdraw each coin as items, move money between the worn character's wallet and
 * the bank, see the bank's Dragon Coins and medals, and go to the notes.
 */
class BankMenu(config: BankMenuConfig) : BankPage(config, "lom:gui/bankui1") {
    private val notesMenu = BankNotesMenu(config)
    /** The wallet step (whole gold) each player has picked while this page is open. */
    private val steps = mutableMapOf<UUID, Long>()

    /** Where right-clicking a bank note deposits it (see BankNoteListener), or null to turn that off. */
    val noteDepositRegion get() = config.noteDepositRegion

    override fun childMenus(): List<NPCMenu> = listOf(notesMenu)

    override fun onClose(gui: NPCGui, player: Player) {
        steps.remove(player.uniqueId)
    }

    override fun draw(gui: NPCGui, player: Player, bank: BankService) {
        val inv = gui.inventory
        val balance = bank.bankBalance(player)?.longForm() ?: UNKNOWN
        for ((slot, coin) in COIN_SLOTS.zip(BankRules.COINS)) inv.setItem(slot, coinItem(player, bank, coin, balance))
        bank.currency("medals")?.let { medals ->
            inv.setItem(MEDALS_SLOT, button("lom:sneakycoins_toronto_medal", "<gold>Medals", listOf(
                "<gold>Medals: <aqua>${bank.bankBalance(player, medals)?.let { amount(it.amount()) } ?: UNKNOWN}",
            )))
        }
        bank.currency("dragoncoins")?.let { dragonCoins ->
            inv.setItem(DRAGON_COINS_SLOT, button("lom:items/dragoncoin_3d", "<gold>Dragon Coins", listOf(
                "<gold>Dragon Coins: <aqua>${bank.bankBalance(player, dragonCoins)?.let { amount(it.amount()) } ?: UNKNOWN}",
                "<gray>You cannot withdraw <gold>Dragon Coins",
                "<gray>as you are too weak to hold them.",
            )))
        }
        inv.setItem(NOTES_SLOT, button("lom:gui/icons/banknote", "<gold>Bank Notes", listOf(
            "<gray>Withdraw and deposit large amounts",
            "<gray>of money as <gold>Bank Notes<gray>.",
        )))
        inv.setItem(WALLET_SLOT, walletItem(player, bank, balance))
        inv.setItem(DEPOSIT_ALL_SLOT, button("lom:monica_note_engraved_gold_1m", "<gold>Deposit Everything", listOf(
            "<gray>Deposits every coin and bank note",
            "<gray>you are carrying.",
        )))
    }

    private fun coinItem(player: Player, bank: BankService, coin: BankCoin, balance: String): ItemStack =
        button(coin.model, "<gold>${coin.plural}", listOf(
            "<gold>Bank: <aqua>$balance",
            "<gray>On you: <aqua>${amount(bank.carried(player, coin.itemId).toLong())}",
            "",
            "<yellow>L-Click<gray>: Deposit <aqua>1",
            "<yellow>R-Click<gray>: Withdraw <aqua>1",
            "<yellow>Shift<gray>: Deposit/withdraw a stack",
            "<yellow>Q<gray>: Deposit all",
        ))

    private fun walletItem(player: Player, bank: BankService, balance: String): ItemStack {
        val step = steps[player.uniqueId] ?: BankRules.WALLET_STEPS.first()
        val wallet = bank.walletBalance(player)
        return button("lom:coin_gold", "<gold>Your Wallet", listOfNotNull(
            "<gold>Wallet: <aqua>${wallet?.longForm() ?: if (bank.hasCharacter(player)) UNKNOWN else "-"}",
            "<gold>Bank: <aqua>$balance",
            "",
            "<yellow>L-Click<gray>: Pay <aqua>${amount(step)} Gold<gray> into the bank",
            "<yellow>R-Click<gray>: Take <aqua>${amount(step)} Gold<gray> into your wallet",
            "<yellow>Shift+L/R-Click<gray>: Change the amount",
            "<yellow>Q<gray>: Pay your whole wallet into the bank",
            if (!bank.hasCharacter(player)) "<red>You need to be playing a character." else null,
        ))
    }

    override fun click(gui: NPCGui, player: Player, slot: Int, click: ClickType): BankOutcome? {
        val bank = service(gui)
        COIN_SLOTS.indexOf(slot).takeIf { it >= 0 }?.let { index ->
            val coin = BankRules.COINS[index]
            return when (click) {
                ClickType.LEFT -> bank.depositItems(player, coin.itemId, 1, coin.plural)
                ClickType.SHIFT_LEFT -> bank.depositItems(player, coin.itemId, BankRules.STACK, coin.plural)
                ClickType.RIGHT -> bank.withdrawItems(player, coin.itemId, 1, coin.name)
                ClickType.SHIFT_RIGHT -> bank.withdrawItems(player, coin.itemId, BankRules.STACK, coin.name)
                ClickType.DROP, ClickType.CONTROL_DROP -> bank.depositItems(player, coin.itemId, Long.MAX_VALUE, coin.plural)
                else -> null
            }
        }
        when (slot) {
            NOTES_SLOT -> gui.pushMenu(notesMenu)
            DEPOSIT_ALL_SLOT -> return bank.depositEverything(player, includeCoins = true)
            WALLET_SLOT -> {
                val step = steps[player.uniqueId] ?: BankRules.WALLET_STEPS.first()
                return when (click) {
                    ClickType.LEFT -> bank.depositWallet(player, step)
                    ClickType.RIGHT -> bank.withdrawToWallet(player, step)
                    ClickType.DROP, ClickType.CONTROL_DROP -> bank.depositWallet(player, null)
                    ClickType.SHIFT_LEFT, ClickType.SHIFT_RIGHT -> {
                        steps[player.uniqueId] = BankRules.cycleStep(step, if (click == ClickType.SHIFT_LEFT) 1 else -1)
                        gui.playNavigationSound()
                        render(gui, player)
                        null
                    }
                    else -> null
                }
            }
        }
        return null
    }
}

/** Withdraw and deposit bank notes: a column per coin, a row per denomination. No skill unlocks them. */
class BankNotesMenu(config: BankMenuConfig) : BankPage(config, "lom:gui/bankui") {
    private val columns = listOf(listOf(11, 20, 29, 38), listOf(13, 22, 31, 40), listOf(15, 24, 33, 42))

    override fun draw(gui: NPCGui, player: Player, bank: BankService) {
        val inv = gui.inventory
        val balance = bank.bankBalance(player)?.longForm() ?: UNKNOWN
        for ((coin, slots) in BankRules.COINS.zip(columns)) {
            for ((note, slot) in coin.notes.zip(slots)) {
                inv.setItem(slot, button(note.model, "<green>${coin.name} Bank Note ${note.label}", listOf(
                    "<gold>Bank: <aqua>$balance",
                    "<gray>On you: <aqua>${amount(bank.carried(player, note.itemId).toLong())}",
                    "",
                    "<yellow>L-Click<gray>: Deposit a note",
                    "<yellow>Shift+L-Click<gray>: Deposit all of these notes",
                    "<yellow>R-Click<gray>: Withdraw a note worth <aqua>${bank.faceValue(note.itemId).longForm()}",
                    "<yellow>Shift+R-Click<gray>: Withdraw up to a stack",
                )))
            }
        }
        inv.setItem(DEPOSIT_ALL_SLOT, button("lom:monica_note_engraved_gold_1m", "<gold>Deposit All Notes", listOf(
            "<gray>Deposits every bank note",
            "<gray>you are carrying.",
        )))
    }

    override fun click(gui: NPCGui, player: Player, slot: Int, click: ClickType): BankOutcome? {
        val bank = service(gui)
        if (slot == DEPOSIT_ALL_SLOT) return bank.depositEverything(player, includeCoins = false)
        for ((coin, slots) in BankRules.COINS.zip(columns)) {
            val note = coin.notes.getOrNull(slots.indexOf(slot)) ?: continue
            val name = "${coin.name} note ${note.label}"
            return when (click) {
                ClickType.LEFT -> bank.depositItems(player, note.itemId, 1, "${name}s")
                ClickType.SHIFT_LEFT -> bank.depositItems(player, note.itemId, Long.MAX_VALUE, "${name}s")
                ClickType.RIGHT -> bank.withdrawItems(player, note.itemId, 1, name)
                ClickType.SHIFT_RIGHT -> bank.withdrawItems(player, note.itemId, BankRules.STACK, name)
                else -> null
            }
        }
        return null
    }
}
