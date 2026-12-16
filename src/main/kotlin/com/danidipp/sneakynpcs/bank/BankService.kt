package com.danidipp.sneakynpcs.bank

import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.money.NpcMoney.Answer
import com.danidipp.sneakynpcs.money.NpcMoney.Place
import com.danidipp.sneakynpcs.money.Pockets
import com.sneakyeconomy.api.Account
import com.sneakyeconomy.api.Posted
import com.sneakyeconomy.api.money.Money
import com.sneakyeconomy.api.money.MoneyText
import com.sneakyitems.util.magicitems.MagicItemBehaviorKeys
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

/** What a click on a money screen did: one short line for the screen, with the economy's money symbols in it. */
data class BankOutcome(val ok: Boolean, val message: String)

/**
 * Moves money for the two money screens (statements 12, 21, 65, 98): a clicked stack of coins or notes goes into the
 * bank or the worn character's wallet, and a picked coin or note comes out of it. Everything goes through SneakyEconomy
 * ([NpcMoney]). Every method runs on the main thread, and every answer is immediate.
 */
class BankService(private val plugin: SneakyNPCs) {
    private val money: NpcMoney get() = plugin.money

    /** The bank's balance, or null while it isn't loaded yet (show it as unknown, decide nothing from it). */
    fun bankBalance(player: Player): Money? = money.bankBalance(player.uniqueId)

    /** The worn character's wallet, or null while the player wears no character or it isn't loaded yet. */
    fun walletBalance(player: Player): Money? = money.walletBalance(player.uniqueId)

    /** The account of the worn character's wallet, or null while the player wears none. */
    fun wallet(player: Player): Account? = money.wallet(player.uniqueId)

    /** What [count] of coin or note [itemId] come to in its own coin; null when the economy doesn't know it. */
    fun coins(itemId: String, count: Int): Coins? {
        val row = BankRules.rowOf(itemId) ?: return null
        val unit = money.coinUnitValue(row.unitId) ?: return null
        return Coins(row, (worth(itemId)?.amount() ?: return null) / unit * count)
    }

    private fun worth(itemId: String): Money? = money.worth(mapOf(itemId to 1))

    /** What a typed amount is: [BankRules.readAmount] with the economy's parser. */
    fun read(text: String): TypedAmount = BankRules.readAmount(text, money.coin, money::parse)

    /** Moves [amount] (null: everything) out of [from] into the other one, the bank or the worn character's wallet. */
    fun transfer(player: Player, amount: Money?, from: Place): BankOutcome {
        if (wallet(player) == null) return BankOutcome(false, NO_CHARACTER)
        val moved = amount ?: (if (from == Place.BANK) bankBalance(player) else walletBalance(player)) ?: return BankOutcome(false, NOT_LOADED)
        if (!moved.isPositive) return BankOutcome(false, if (from == Place.BANK) "Your bank is empty." else "Your wallet is empty.")
        val answer = if (from == Place.BANK) money.withdrawToWallet(player.uniqueId, moved) else money.depositWallet(player.uniqueId, moved)
        if (answer !is Answer.Done) return BankOutcome(false, refusal(answer))
        return BankOutcome(true, "${MoneyText.compactString(moved)} moved to your ${if (from == Place.BANK) "wallet" else "bank"}.")
    }

    /**
     * Puts the stack in [player]'s inventory slot [slot] into [into], and answers with what it came to; null when the
     * stack isn't a coin or bank note the counter takes, which stays where it is.
     */
    fun deposit(player: Player, slot: Int, into: Place): Pair<Answer, Coins>? {
        val stack = player.inventory.getItem(slot)?.clone() ?: return null
        return deposit(player, stack, stack.amount, into) { player.inventory.setItem(slot, it) }
    }

    /** Puts what [player] holds on the cursor, or only one of it, into [into]; answers like [deposit]. */
    fun depositCursor(player: Player, one: Boolean, into: Place): Pair<Answer, Coins>? {
        val stack = player.itemOnCursor.clone()
        return deposit(player, stack, if (one) 1 else stack.amount, into) { player.setItemOnCursor(it) }
    }

    /** [count] of [stack], which [set] replaces where it lies: first with what is left of it, and whole again if refused. */
    private fun deposit(player: Player, stack: ItemStack, count: Int, into: Place, set: (ItemStack?) -> Unit): Pair<Answer, Coins>? {
        if (stack.type.isAir) return null
        val itemId = MagicItemBehaviorKeys.readMagicItemName(stack)?.takeIf { it in BankRules.CASH_ITEMS } ?: return null
        val coins = coins(itemId, count) ?: return null
        val answer = money.depositStack(
            player.uniqueId, itemId, count, into,
            take = { set(if (count < stack.amount) stack.asQuantity(stack.amount - count) else null) },
            putBack = { set(stack) },
        )
        if (answer is Answer.Done) plugin.inventoryTransactionLogger.log(player, removedItems = listOf(stack.asQuantity(count)))
        return answer to coins
    }

    /**
     * Takes one of [offer], or with [stack] as much of a stack as the money and the room allow, out of [from] into the
     * inventory. Nothing moves unless all of it fits and is paid for.
     */
    fun withdraw(player: Player, offer: Offer, from: Place, stack: Boolean): BankOutcome {
        val face = worth(offer.itemId) ?: return BankOutcome(false, MISCONFIGURED)
        val count = if (stack) stackSize(player, offer, from) else 1
        val items = mapOf(offer.itemId to count)
        if (!Pockets.fits(player, items)) return BankOutcome(false, "Your inventory is full.")
        val answer = when (from) {
            Place.BANK -> money.withdrawCash(player.uniqueId, items)
            Place.WALLET -> money.walletToCash(player.uniqueId, items)
        }
        if (answer !is Answer.Done) return BankOutcome(false, refusal(answer))
        val given = Pockets.give(player, answer.items)
        plugin.inventoryTransactionLogger.log(player, addedItems = given)
        val rest = answer.fromWallet?.let { ", ${MoneyText.compactString(it)} from wallet" }.orEmpty()
        return BankOutcome(true, "You took out ${coins(offer.itemId, count)?.words}$rest.")
    }

    /** How many of [offer] a shift-click takes out of [from] right now: a stack, or what the money and the room allow. */
    fun stackSize(player: Player, offer: Offer, from: Place): Int {
        val face = worth(offer.itemId) ?: return 1
        return Pockets.stackSize(player, offer.itemId, funds(player, from), face.amount())
    }

    /** What a withdrawal from [from] can draw on, in base units: the bank page also draws on the wallet. */
    private fun funds(player: Player, from: Place): Long {
        val wallet = walletBalance(player)?.amount() ?: 0L
        return if (from == Place.WALLET) wallet else wallet + (bankBalance(player)?.amount() ?: 0L)
    }

    companion object {
        const val NO_CHARACTER = "You need to be playing a character."
        private const val NOT_LOADED = "Not loaded yet, try again in a moment."
        private const val MISCONFIGURED = "That didn't work. Please tell Dani."

        /** Why nothing moved, short enough for the screen's line. */
        fun refusal(answer: Answer): String = when (answer) {
            Answer.NoCharacter -> NO_CHARACTER
            is Answer.Short -> "You're ${MoneyText.compactString(answer.missing)} short."
            is Answer.Refused -> when (val posted = answer.posted) {
                is Posted.Short -> "You're ${MoneyText.compactString(posted.missing())} short."
                is Posted.Full -> "It can't hold that much."
                is Posted.Away -> NOT_LOADED
                is Posted.Stopped -> "The economy is closed, try again soon."
                else -> MISCONFIGURED
            }
            else -> MISCONFIGURED
        }
    }
}
