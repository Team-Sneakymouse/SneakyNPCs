@file:Suppress("UnstableApiUsage")
package com.danidipp.sneakynpcs.screens3

import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.bank.BankOutcome
import com.danidipp.sneakynpcs.bank.BankRules
import com.danidipp.sneakynpcs.bank.TypedAmount
import com.danidipp.sneakynpcs.money.NpcMoney.Place
import com.sneakyeconomy.api.Account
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
import java.time.Duration

/**
 * The bank page's "how much?" dialog (DaniDipp's, a Paper dialog), behind the arrow between bank and wallet: what the
 * source holds, a field for the amount, a button that moves it and one that moves everything. An amount that can't be
 * read shows the dialog again and moves nothing. Every button, Cancel and Esc included, ends in [show]'s `back`, which
 * opens the bank page again with what happened (null: nothing). The buttons work once, for [CALLBACK_LIFETIME], and only
 * for the character worn when the dialog opened.
 */
internal object Npc3BankDialog {
    private const val AMOUNT = "amount"

    /** Long enough to type an amount, not long enough to bank from anywhere later. */
    private val CALLBACK_LIFETIME: Duration = Duration.ofMinutes(3)

    /** Asks how much to move out of [from] into the other one. [wearing]: the wallet of the character it is for. */
    fun show(
        plugin: SneakyNPCs, player: Player, from: Place, wearing: Account?,
        error: String? = null, typed: String = "", back: (Player, BankOutcome?) -> Unit,
    ) {
        val bank = plugin.bankService

        fun move(who: Player, amount: Money?) = back(who,
            if (bank.wallet(who) == wearing) bank.transfer(who, amount, from) else BankOutcome(false, "You changed character."))

        val holds = if (from == Place.BANK) bank.bankBalance(player) else bank.walletBalance(player)
        val body = buildList {
            add(DialogBody.plainMessage(Component.text(if (from == Place.BANK) "In the bank: " else "In your wallet: ").append(holds?.let(MoneyText::full) ?: Component.text("not loaded yet"))))
            add(DialogBody.plainMessage(Component.text(BankRules.HINT, NamedTextColor.GRAY)))
            if (error != null) add(DialogBody.plainMessage(Component.text(error, NamedTextColor.RED)))
        }
        val buttons = listOf(
            button("Move") { who, text ->
                when (val amount = bank.read(text)) {
                    TypedAmount.Unreadable -> {
                        who.playSound(who.location, "lom:fail_wrong", 1f, 1f)
                        show(plugin, who, from, wearing, BankRules.UNREADABLE, text, back)
                    }
                    TypedAmount.All -> move(who, null)
                    is TypedAmount.Of -> move(who, amount.money)
                }
            },
            button(if (from == Place.BANK) "Everything in the bank" else "Everything in my wallet") { who, _ -> move(who, null) },
        )
        val dialog = Dialog.create { factory ->
            factory.empty()
                .base(
                    DialogBase.builder(Component.text(if (from == Place.BANK) "Bank to wallet" else "Wallet to bank", NamedTextColor.GOLD))
                        .canCloseWithEscape(true)
                        .body(body)
                        .inputs(listOf(DialogInput.text(AMOUNT, Component.text("Amount")).initial(typed).maxLength(MAX_TYPED).build()))
                        .build(),
                )
                .type(DialogType.multiAction(buttons, button("Cancel") { who, _ -> back(who, null) }, 2))
        }
        player.showDialog(dialog)
    }

    private const val MAX_TYPED = 40

    /** A dialog button; [click] gets the player and the typed amount's text. */
    private fun button(label: String, click: (Player, String) -> Unit): ActionButton = ActionButton.create(
        Component.text(label), null, 150,
        DialogAction.customClick({ response, audience ->
            val who = audience as? Player ?: return@customClick
            if (!who.isOnline) return@customClick
            click(who, response.getText(AMOUNT).orEmpty().take(MAX_TYPED))
        }, ClickCallback.Options.builder().uses(1).lifetime(CALLBACK_LIFETIME).build()),
    )
}
