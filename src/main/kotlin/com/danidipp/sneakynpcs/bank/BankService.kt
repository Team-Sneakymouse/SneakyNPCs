package com.danidipp.sneakynpcs.bank

import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.money.NpcMoney.Answer
import com.danidipp.sneakynpcs.money.NpcMoney.Place
import com.danidipp.sneakynpcs.money.Pockets
import com.sneakyeconomy.api.Account
import com.sneakyeconomy.api.Posted
import com.sneakyeconomy.api.money.Currency
import com.sneakyeconomy.api.money.Money
import com.sneakyeconomy.api.money.MoneyText
import com.sneakyitems.util.magicitems.MagicItemBehaviorKeys
import org.bukkit.entity.Player

/** What a click on a money screen did: one short line for the screen, with the economy's money symbols in it. */
data class BankOutcome(val ok: Boolean, val message: String)

/**
 * Moves money for the two money screens (statements 12, 21, 65, 98): a clicked stack of coins or notes goes into the
 * bank or the worn character's wallet, and a picked coin or note comes out of it. Everything goes through SneakyEconomy
 * ([NpcMoney]). Every method runs on the main thread, and every answer is immediate.
 */
class BankService(private val plugin: SneakyNPCs) {
    private val money: NpcMoney get() = plugin.money

    fun currency(id: String): Currency? = money.currency(id)

    /** The bank's balance, or null while it isn't loaded yet (show it as unknown, decide nothing from it). */
    fun bankBalance(player: Player, currency: Currency = money.coin): Money? = money.bankBalance(player.uniqueId, currency)

    /** The worn character's wallet, or null while the player wears no character or it isn't loaded yet. */
    fun walletBalance(player: Player): Money? = money.walletBalance(player.uniqueId)

    /** The account of the worn character's wallet, or null while the player wears none. */
    fun wallet(player: Player): Account? = money.wallet(player.uniqueId)

    fun worth(offer: Offer): Money? = money.worth(mapOf(offer.itemId to offer.count))

    /**
     * Puts the stack in [player]'s inventory slot [slot] into [into], and answers with what it was worth; null when the
     * stack isn't a coin or bank note the counter takes, which stays where it is.
     */
    fun deposit(player: Player, slot: Int, into: Place): Pair<Answer, Money>? {
        val inventory = player.inventory
        val stack = inventory.getItem(slot)?.takeUnless { it.type.isAir }?.clone() ?: return null
        val itemId = MagicItemBehaviorKeys.readMagicItemName(stack)?.takeIf { it in BankRules.CASH_ITEMS } ?: return null
        val worth = money.worth(mapOf(itemId to stack.amount)) ?: return null
        val answer = money.depositStack(
            player.uniqueId, itemId, stack.amount, into,
            take = { inventory.setItem(slot, null) },
            putBack = { inventory.setItem(slot, stack) },
        )
        if (answer is Answer.Done) plugin.inventoryTransactionLogger.log(player, removedItems = listOf(stack))
        return answer to worth
    }

    /** Takes [offer] out of [from] into the inventory. Nothing moves unless all of it fits and is paid for. */
    fun withdraw(player: Player, offer: Offer, from: Place): BankOutcome {
        val items = mapOf(offer.itemId to offer.count)
        val worth = worth(offer) ?: return BankOutcome(false, MISCONFIGURED)
        if (!Pockets.fits(player, items)) return BankOutcome(false, "Your inventory is full.")
        val answer = when (from) {
            Place.BANK -> money.withdrawCash(player.uniqueId, items)
            Place.WALLET -> money.walletToCash(player.uniqueId, items)
        }
        if (answer !is Answer.Done) return BankOutcome(false, refusal(answer))
        val given = Pockets.give(player, answer.items)
        plugin.inventoryTransactionLogger.log(player, addedItems = given)
        val rest = answer.fromWallet?.let { ", ${MoneyText.compactString(it)} from your wallet" }.orEmpty()
        return BankOutcome(true, "You took out ${MoneyText.compactString(worth)}$rest.")
    }

    companion object {
        const val NO_CHARACTER = "You need to be playing a character."
        private const val MISCONFIGURED = "That didn't work. Please tell Dani."

        /** Why nothing moved, short enough for the screen's line. */
        fun refusal(answer: Answer): String = when (answer) {
            Answer.NoCharacter -> NO_CHARACTER
            is Answer.Short -> "You're ${MoneyText.compactString(answer.missing)} short."
            is Answer.Refused -> when (val posted = answer.posted) {
                is Posted.Short -> "You're ${MoneyText.compactString(posted.missing())} short."
                is Posted.Full -> "It can't hold that much."
                is Posted.Away -> "Not loaded yet, try again in a moment."
                is Posted.Stopped -> "The economy is closed, try again soon."
                else -> MISCONFIGURED
            }
            else -> MISCONFIGURED
        }
    }
}
