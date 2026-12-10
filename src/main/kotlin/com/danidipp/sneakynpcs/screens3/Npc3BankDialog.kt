@file:Suppress("UnstableApiUsage")
package com.danidipp.sneakynpcs.screens3

import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.bank.BankOutcome
import com.danidipp.sneakynpcs.bank.BankRules
import com.danidipp.sneakynpcs.bank.BankService
import com.danidipp.sneakynpcs.bank.TypedAmount
import com.sneakyeconomy.api.money.Money
import com.sneakyeconomy.api.money.MoneyText
import io.papermc.paper.dialog.Dialog
import io.papermc.paper.registry.data.dialog.ActionButton
import io.papermc.paper.registry.data.dialog.DialogBase
import io.papermc.paper.registry.data.dialog.action.DialogAction
import io.papermc.paper.registry.data.dialog.body.DialogBody
import io.papermc.paper.registry.data.dialog.input.DialogInput
import io.papermc.paper.registry.data.dialog.type.DialogType
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickCallback
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.entity.Player

/**
 * The bank page's "how much?" dialog (a Paper dialog, like SneakyGroundItems' price gun): what the source holds in the
 * full form, a field for the amount, and the action's buttons. The amount is read by [BankRules.readAmount]; one that
 * can't be read shows the dialog again with what is accepted, and moves nothing. Every button, Cancel and Esc included,
 * ends in [back], which opens the bank page again; an action's sound and message come after it.
 */
internal object Npc3BankDialog {
    enum class Action(val title: String, val wallet: Boolean) {
        DEPOSIT_CASH("Deposit your cash", false),
        WITHDRAW_CASH("Withdraw as coins or notes", false),
        DEPOSIT_WALLET("Deposit from your wallet", true),
        WITHDRAW_WALLET("Withdraw to your wallet", true),
        CASH_TO_WALLET("Put cash in your wallet", true),
    }

    private const val AMOUNT = "amount"

    /**
     * Shows [action]'s dialog to [player]. [name] is the worn character's (the player's without one); [bank], [wallet]
     * and [carried] are what the page showed, null while not loaded.
     */
    fun show(
        plugin: SneakyNPCs,
        player: Player,
        action: Action,
        name: String,
        bank: Money?,
        wallet: Money?,
        carried: Money,
        error: String? = null,
        typed: String = "",
        back: (Player) -> Unit,
    ) {
        val service = plugin.bankService
        val holds = when (action) {
            Action.DEPOSIT_CASH, Action.CASH_TO_WALLET -> "$name carries ${MoneyText.fullString(carried)}"
            Action.WITHDRAW_CASH, Action.WITHDRAW_WALLET -> "In the bank: ${bank?.let(MoneyText::fullString) ?: "not loaded yet"}"
            Action.DEPOSIT_WALLET -> "Wallet: ${wallet?.let(MoneyText::fullString) ?: "not loaded yet"}"
        }
        val body = buildList {
            add(DialogBody.plainMessage(Component.text(holds)))
            add(DialogBody.plainMessage(Component.text(BankRules.HINT, NamedTextColor.GRAY)))
            if (error != null) add(DialogBody.plainMessage(Component.text(error, NamedTextColor.RED)))
        }

        /** A button that reads the typed amount (null: "all") and runs [run] with it. */
        fun typedButton(label: String, run: (BankService, Player, Money?) -> BankOutcome) = button(label) { who, text ->
            when (val amount = service.read(text)) {
                TypedAmount.Unreadable -> {
                    who.playSound(who.location, "lom:fail_wrong", 1f, 1f)
                    show(plugin, who, action, name, bank, wallet, carried, BankRules.UNREADABLE, text, back)
                }
                TypedAmount.All -> finish(who, back, run(service, who, null))
                is TypedAmount.Of -> finish(who, back, run(service, who, amount.money))
            }
        }

        fun everythingButton(run: (BankService, Player) -> BankOutcome) =
            button("Everything $name carries") { who, _ -> finish(who, back, run(service, who)) }

        val cancel = button("Cancel") { who, _ -> back(who) }
        val type = when (action) {
            Action.DEPOSIT_CASH -> DialogType.multiAction(listOf(
                typedButton("Deposit") { s, p, a -> s.depositCash(p, a) },
                everythingButton { s, p -> s.depositEverything(p) },
            ), cancel, 2)
            Action.WITHDRAW_CASH -> DialogType.multiAction(listOf(
                typedButton("As coins") { s, p, a -> s.withdrawCoins(p, a) },
                typedButton("As bank notes") { s, p, a -> s.withdrawNotes(p, a) },
            ), cancel, 2)
            Action.DEPOSIT_WALLET -> DialogType.confirmation(typedButton("Deposit") { s, p, a -> s.depositWallet(p, a) }, cancel)
            Action.WITHDRAW_WALLET -> DialogType.confirmation(typedButton("Withdraw") { s, p, a -> s.withdrawToWallet(p, a) }, cancel)
            Action.CASH_TO_WALLET -> DialogType.multiAction(listOf(
                typedButton("Put in wallet") { s, p, a -> s.cashToWallet(p, a) },
                everythingButton { s, p -> s.cashToWallet(p, null) },
            ), cancel, 2)
        }
        val dialog = Dialog.create { factory ->
            factory.empty()
                .base(
                    DialogBase.builder(Component.text(action.title, NamedTextColor.GOLD))
                        .canCloseWithEscape(true)
                        .body(body)
                        .inputs(listOf(DialogInput.text(AMOUNT, Component.text("Amount")).initial(typed).maxLength(40).build()))
                        .build(),
                )
                .type(type)
        }
        player.showDialog(dialog)
    }

    /** A dialog button; [click] gets the player and the typed amount's text. */
    private fun button(label: String, click: (Player, String) -> Unit): ActionButton = ActionButton.create(
        Component.text(label), null, 150,
        DialogAction.customClick({ response, audience ->
            val who = audience as? Player ?: return@customClick
            if (!who.isOnline) return@customClick
            click(who, response.getText(AMOUNT).orEmpty())
        }, ClickCallback.Options.builder().uses(1).build()),
    )

    /** The page again with the new amounts, then the bank's sound and message. */
    private fun finish(player: Player, back: (Player) -> Unit, outcome: BankOutcome) {
        back(player)
        SneakyNPCs.getInstance().bankService.feedback(player, outcome)
    }
}
