package com.danidipp.sneakynpcs.bank

import com.danidipp.sneakynpcs.InventoryAuditItems
import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.money.NpcMoney.Answer
import com.danidipp.sneakynpcs.money.Pockets
import com.sneakyeconomy.api.money.Currency
import com.sneakyeconomy.api.money.Money
import com.sneakyitems.util.magicitems.MagicItems
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.entity.Player

/** What a bank action did: [message] is shown to the player, green on success and red on failure. */
data class BankOutcome(val ok: Boolean, val message: String? = null) {
    companion object {
        fun done(message: String? = null) = BankOutcome(true, message)
        fun failed(message: String) = BankOutcome(false, message)
    }
}

/**
 * The bank counter (statements 12, 21, 65): the only place in the game that names the bank. Carried coins and notes go
 * into the player's bank; wallet money of the character worn goes in and out; coins and notes the player names come
 * out of the bank into their hands. Everything goes through SneakyEconomy ([NpcMoney]). Every method runs on the main
 * thread, and every answer is immediate.
 */
class BankService(private val plugin: SneakyNPCs) {
    private val money: NpcMoney get() = plugin.money

    val coin: Currency get() = money.coin

    fun currency(id: String): Currency? = money.currency(id)

    /** The bank's balance, or null while it isn't loaded yet (show it as unknown, decide nothing from it). */
    fun bankBalance(player: Player, currency: Currency = coin): Money? = money.bankBalance(player.uniqueId, currency)

    /** The worn character's wallet, or null while the player wears no character or it isn't loaded yet. */
    fun walletBalance(player: Player): Money? = money.walletBalance(player.uniqueId)

    fun hasCharacter(player: Player): Boolean = money.wallet(player.uniqueId) != null

    fun carried(player: Player, itemId: String): Int = Pockets.count(player, itemId)

    /** What one [itemId] is worth, or zero if the economy doesn't count it as cash. */
    fun faceValue(itemId: String): Money = money.faceValue(itemId) ?: coin.zero()

    /** How many of its coin's unit [count] of [itemId] (a coin or a note) are worth: a 1k Gold note is 1,000 Gold. */
    private fun units(itemId: String, count: Long): Long {
        val per = BankRules.coinOf(itemId)?.let { money.coinUnitValue(it.unitId) } ?: return 0L
        return faceValue(itemId).amount() / per * count
    }

    /** Deposits up to [limit] carried items of [itemId] (a coin or a note) into the bank. */
    fun depositItems(player: Player, itemId: String, limit: Long): BankOutcome {
        val count = minOf(limit, carried(player, itemId).toLong()).toInt()
        if (count <= 0) return BankOutcome.failed(BankRules.nothingToDeposit(itemId))
        return deposit(player, mapOf(itemId to count), BankRules.depositMessage(itemId, units(itemId, count.toLong())))
    }

    /** Deposits every bank note the player carries; coins too when [includeCoins]. */
    fun depositEverything(player: Player, includeCoins: Boolean): BankOutcome {
        val items = if (includeCoins) BankRules.CASH_ITEMS else BankRules.COINS.flatMap { c -> c.notes.map { it.itemId } }
        val carried = Pockets.counts(player, items)
        if (carried.isEmpty()) {
            return BankOutcome.failed(if (includeCoins) "You have no coins or bank notes to deposit." else "You have no bank notes to deposit.")
        }
        val units = BankRules.COINS.associateWith { c -> carried.entries.filter { BankRules.coinOf(it.key) == c }.sumOf { units(it.key, it.value.toLong()) } }
        return deposit(player, carried, BankRules.depositEverythingMessage(units))
    }

    /** [message]: what the player is told once it went in; null for the sound alone. */
    private fun deposit(player: Player, items: Map<String, Int>, message: String?): BankOutcome {
        return when (val answer = money.depositCash(player.uniqueId, items)) {
            is Answer.Done -> {
                logRemoved(player, items)
                BankOutcome.done(message)
            }
            else -> refused(answer)
        }
    }

    /** Withdraws up to [limit] of [itemId] (a coin or a note) from the bank into the player's hands. */
    fun withdrawItems(player: Player, itemId: String, limit: Long): BankOutcome {
        val value = faceValue(itemId)
        if (!value.isPositive) return misconfigured()
        val balance = bankBalance(player)?.amount() ?: return notLoaded()
        if (balance < value.amount()) return BankOutcome.failed(BankRules.tooLittleInBank(itemId, units(itemId, 1)))
        val count = BankRules.withdrawCount(limit, balance, value.amount(), Pockets.room(player, itemId, limit))
        if (count <= 0L) return BankOutcome.failed("Your inventory is full.")
        return when (val answer = money.withdrawCash(player.uniqueId, mapOf(itemId to count.toInt()))) {
            is Answer.Done -> {
                val given = Pockets.give(player, answer.items)
                plugin.inventoryTransactionLogger.log(player, addedItems = given)
                BankOutcome.done()
            }
            else -> refused(answer)
        }
    }

    /** Moves [gold] whole gold of the worn character's wallet into the bank; all of it when [gold] is null. */
    fun depositWallet(player: Player, gold: Long?): BankOutcome {
        if (!hasCharacter(player)) return refused(Answer.NoCharacter)
        val wallet = walletBalance(player) ?: return notLoaded()
        val amount = if (gold == null) wallet else coin.of(gold, "gold").min(wallet)
        if (!amount.isPositive) return BankOutcome.failed("Your wallet is empty.")
        return when (val answer = money.depositWallet(player.uniqueId, amount)) {
            is Answer.Done -> BankOutcome.done("You paid ${amount.longForm()} from your wallet into the bank.")
            else -> refused(answer)
        }
    }

    /** Moves [gold] whole gold (or what is left, if less) from the bank into the worn character's wallet. */
    fun withdrawToWallet(player: Player, gold: Long): BankOutcome {
        if (!hasCharacter(player)) return refused(Answer.NoCharacter)
        val bank = bankBalance(player) ?: return notLoaded()
        val amount = coin.of(gold, "gold").min(bank)
        if (!amount.isPositive) return BankOutcome.failed("Your bank account is empty.")
        return when (val answer = money.withdrawToWallet(player.uniqueId, amount)) {
            is Answer.Done -> BankOutcome.done("You took ${amount.longForm()} from the bank into your wallet.")
            else -> refused(answer)
        }
    }

    fun feedback(player: Player, outcome: BankOutcome) {
        player.playSound(player.location, if (outcome.ok) "lom:buy" else "lom:fail_wrong", 1f, 1f)
        val message = outcome.message ?: return
        player.sendMessage(Component.text(message, if (outcome.ok) NamedTextColor.GREEN else NamedTextColor.RED))
    }

    private fun refused(answer: Answer) = BankOutcome.failed(NpcMoney.message(answer) ?: "That didn't work.")

    private fun logRemoved(player: Player, items: Map<String, Int>) {
        val removed = items.flatMap { (id, n) ->
            MagicItems.getMagicItemFromString(id)?.itemStack?.let { InventoryAuditItems.split(it, n.toLong()) }.orEmpty()
        }
        plugin.inventoryTransactionLogger.log(player, removedItems = removed)
    }

    private fun notLoaded() = BankOutcome.failed("Your bank account isn't loaded yet; try again in a moment.")

    private fun misconfigured() = BankOutcome.failed("The bank is not configured correctly. Please tell Dani.")
}
