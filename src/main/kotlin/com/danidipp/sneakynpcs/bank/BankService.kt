package com.danidipp.sneakynpcs.bank

import com.danidipp.sneakynpcs.InventoryAuditItems
import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.menus.formatBankDisplayAmount
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.money.NpcMoney.Answer
import com.danidipp.sneakynpcs.money.Pockets
import com.sneakyeconomy.api.money.Currency
import com.sneakyeconomy.api.money.Money
import com.sneakyeconomy.api.money.MoneyText
import com.sneakyitems.util.magicitems.MagicItems
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

/**
 * What a bank action did: [message] is shown to the player, green on success and red on failure. It has no colour of
 * its own; an amount in it is [MoneyText]'s component, whose money symbols stay in their own colours.
 */
data class BankOutcome(val ok: Boolean, val message: Component? = null) {
    companion object {
        fun done(message: Component? = null) = BankOutcome(true, message)
        fun done(message: String) = done(Component.text(message))
        fun failed(message: Component) = BankOutcome(false, message)
        fun failed(message: String) = failed(Component.text(message))
    }
}

/** The worth of the coins and of the bank notes a player carries. */
data class Carried(val coins: Money, val notes: Money) {
    val total: Money get() = coins.plus(notes)
}

/**
 * The bank counter (statements 12, 21, 65): the only place in the game that names the bank. Carried coins and notes go
 * into the player's bank, all of them or an amount; wallet money of the character worn goes in and out; carried cash
 * goes into the wallet without the bank; and an amount comes out of the bank or the wallet as coins or as bank notes. Everything goes
 * through SneakyEconomy ([NpcMoney]). An amount of null means everything the source holds. Every method runs on the
 * main thread, and every answer is immediate.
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

    /** What a typed amount is: [BankRules.readAmount] with the economy's parser. */
    fun read(text: String): TypedAmount = BankRules.readAmount(text, coin, money::parse)

    /** The coins and the bank notes the player carries where the counter takes them from, by the economy's worth. */
    fun carried(player: Player): Carried = worth(Pockets.counts(player, BankRules.CASH_ITEMS))

    /** What carried cash items ([items]: item id to count) are worth, coins and notes apart. */
    private fun worth(items: Map<String, Int>): Carried {
        var coins = coin.zero()
        var notes = coin.zero()
        for ((itemId, count) in items) {
            val worth = money.faceValue(itemId)?.takeIf { it.currency() == coin }?.times(count.toLong()) ?: continue
            if (BankRules.COINS.any { it.itemId == itemId }) coins = coins.plus(worth) else notes = notes.plus(worth)
        }
        return Carried(coins, notes)
    }

    /** How many of its coin's unit [count] of [itemId] (a coin or a note) are worth: a 1k Gold note is 1,000 Gold. */
    private fun units(itemId: String, count: Long): Long {
        val per = BankRules.coinOf(itemId)?.let { money.coinUnitValue(it.unitId) } ?: return 0L
        val worth = money.faceValue(itemId)?.amount() ?: return 0L
        return worth / per * count
    }

    // ------------------------------------------------------------------ cash in

    /** Deposits every coin and bank note the player carries. */
    fun depositEverything(player: Player): BankOutcome {
        val carried = Pockets.counts(player, BankRules.CASH_ITEMS)
        if (carried.isEmpty()) return BankOutcome.failed("You have no coins or bank notes to deposit.")
        val units = BankRules.COINS.associateWith { c -> carried.entries.filter { BankRules.coinOf(it.key) == c }.sumOf { units(it.key, it.value.toLong()) } }
        return when (val answer = money.depositCash(player.uniqueId, carried)) {
            is Answer.Done -> {
                logRemoved(player, carried)
                BankOutcome.done(BankRules.depositEverythingMessage(units))
            }
            else -> refused(answer)
        }
    }

    /** Deposits [amount] of the cash the player carries; the counter picks the coins and notes. */
    fun depositCash(player: Player, amount: Money?): BankOutcome {
        if (amount == null) return depositEverything(player)
        return when (val answer = money.depositCash(player.uniqueId, amount)) {
            is Answer.Done -> {
                logCharged(player, answer)
                BankOutcome.done(words("You deposited ", amount, " into the bank.", banked(answer)))
            }
            else -> refused(answer)
        }
    }

    /** Puts [amount] of the cash the player carries (all of it when null) into the worn character's wallet. */
    fun cashToWallet(player: Player, amount: Money?): BankOutcome {
        if (!hasCharacter(player)) return refused(Answer.NoCharacter)
        if (amount != null) {
            return when (val answer = money.cashToWallet(player.uniqueId, amount)) {
                is Answer.Done -> {
                    logCharged(player, answer)
                    BankOutcome.done(words("You put ", amount, " into your wallet.", banked(answer)))
                }
                else -> refused(answer)
            }
        }
        val items = Pockets.counts(player, BankRules.CASH_ITEMS)
        if (items.isEmpty()) return BankOutcome.failed("You have no coins or bank notes to put in your wallet.")
        val worth = worth(items).total
        return when (val answer = money.cashToWallet(player.uniqueId, items)) {
            is Answer.Done -> {
                logRemoved(player, items)
                BankOutcome.done(words("You put ", worth, " into your wallet."))
            }
            else -> refused(answer)
        }
    }

    // ------------------------------------------------------------------ wallet

    /** Moves [amount] of the worn character's wallet (all of it when null) into the bank. */
    fun depositWallet(player: Player, amount: Money?): BankOutcome {
        if (!hasCharacter(player)) return refused(Answer.NoCharacter)
        val moved = amount ?: walletBalance(player) ?: return notLoaded()
        if (!moved.isPositive) return BankOutcome.failed("Your wallet is empty.")
        return when (val answer = money.depositWallet(player.uniqueId, moved)) {
            is Answer.Done -> BankOutcome.done(words("You paid ", moved, " from your wallet into the bank."))
            else -> refused(answer)
        }
    }

    /** Moves [amount] of the bank (all of it when null) into the worn character's wallet. */
    fun withdrawToWallet(player: Player, amount: Money?): BankOutcome {
        if (!hasCharacter(player)) return refused(Answer.NoCharacter)
        val moved = amount ?: bankBalance(player) ?: return notLoaded()
        if (!moved.isPositive) return BankOutcome.failed("Your bank account is empty.")
        return when (val answer = money.withdrawToWallet(player.uniqueId, moved)) {
            is Answer.Done -> BankOutcome.done(words("You took ", moved, " from the bank into your wallet."))
            else -> refused(answer)
        }
    }

    // ------------------------------------------------------------------ cash out

    /** Where cash comes out of: the player's bank, or the worn character's wallet. */
    enum class Source(val from: String, val empty: String, val notLoaded: String) {
        BANK("from the bank", "Your bank account is empty.", "Your bank account isn't loaded yet; try again in a moment."),
        WALLET("from your wallet", "Your wallet is empty.", "Your wallet isn't loaded yet; try again in a moment."),
    }

    /** What [source] holds; null while it isn't loaded yet. */
    private fun balance(player: Player, source: Source): Money? = when (source) {
        Source.BANK -> bankBalance(player)
        Source.WALLET -> walletBalance(player)
    }

    /** Withdraws [amount] (all of [source] when null) as the fewest coins, if they all fit in the inventory. */
    fun withdrawCoins(player: Player, amount: Money?, source: Source): BankOutcome {
        if (!hasCharacter(player)) return refused(Answer.NoCharacter)
        val holds = balance(player, source) ?: return BankOutcome.failed(source.notLoaded)
        val wanted = amount ?: holds
        if (!wanted.isPositive) return BankOutcome.failed(source.empty)
        if (wanted > holds) return refused(Answer.Short(wanted.minus(holds)))
        val coins = try {
            money.coinsFor(wanted)
        } catch (tooMany: ArithmeticException) { // more of one coin than an inventory count can say
            return BankOutcome.failed(INVENTORY_FULL)
        }
        return handOut(player, coins, source, words("You withdrew ", wanted, " ${source.from} as coins."))
    }

    /**
     * Withdraws [amount] (all of [source], as gold, when null): of each coin typed, its whole thousands as the fewest of
     * that coin's notes, the rest as coins, if they all fit in the inventory. If no coin reaches a thousand nothing moves.
     */
    fun withdrawNotes(player: Player, amount: TypedAmount.Of?, source: Source): BankOutcome {
        if (!hasCharacter(player)) return refused(Answer.NoCharacter)
        val holds = balance(player, source) ?: return BankOutcome.failed(source.notLoaded)
        val wanted = amount?.money ?: holds
        val parts = amount?.parts ?: mapOf(BankRules.GOLD to wanted)
        if (!wanted.isPositive) return BankOutcome.failed(source.empty)
        if (wanted > holds) return refused(Answer.Short(wanted.minus(holds)))
        val unitValues = parts.keys.associateWith { money.coinUnitValue(it.unitId) ?: return misconfigured() }
        val split = try {
            BankRules.notesWithdrawal(parts, unitValues, money::faceValue, money::coinsFor)
        } catch (tooMany: ArithmeticException) { // more of one coin than an inventory count can say
            return BankOutcome.failed(INVENTORY_FULL)
        }
        val (items, rest) = split
            ?: return BankOutcome.failed(notesStart(parts.keys))
        val restWords = if (rest.isPositive) words(", ", rest, " of it as coins") else Component.empty()
        return handOut(player, items, source, words("You withdrew ", wanted, " ${source.from} in bank notes", restWords, "."))
    }

    /** Why no notes came out: a coin's notes start at a thousand of it. */
    private fun notesStart(coins: Set<BankCoin>): String {
        val thousand = formatBankDisplayAmount(BankRules.NOTES_FROM)
        val coin = coins.singleOrNull() ?: return "Bank notes start at $thousand of one coin: ${thousand}g, ${thousand}s or ${thousand}p."
        return "${coin.plural} notes start at $thousand ${coin.plural}."
    }

    /** [items] are made from [source] and go into the inventory; nothing moves unless all of them fit. */
    private fun handOut(player: Player, items: Map<String, Int>, source: Source, message: Component): BankOutcome {
        if (!Pockets.fits(player, items)) return BankOutcome.failed(INVENTORY_FULL)
        val answer = when (source) {
            Source.BANK -> money.withdrawCash(player.uniqueId, items)
            Source.WALLET -> money.walletToCash(player.uniqueId, items)
        }
        return when (answer) {
            is Answer.Done -> {
                val given = Pockets.give(player, answer.items)
                plugin.inventoryTransactionLogger.log(player, addedItems = given)
                BankOutcome.done(message)
            }
            else -> refused(answer)
        }
    }

    fun feedback(player: Player, outcome: BankOutcome) {
        player.playSound(player.location, if (outcome.ok) "lom:buy" else "lom:fail_wrong", 1f, 1f)
        val message = outcome.message ?: return
        player.sendMessage(message.color(if (outcome.ok) NamedTextColor.GREEN else NamedTextColor.RED))
    }

    /**
     * A message of words and amounts in the order given: a [Money] is written in the economy's full form
     * ([MoneyText.full]), so a colour put on the message colours the numbers and leaves the money symbols their own.
     */
    private fun words(vararg parts: Any): Component = Component.text().apply {
        for (part in parts) it.append(
            when (part) {
                is Money -> MoneyText.full(part)
                is Component -> part
                is String -> Component.text(part)
                else -> throw IllegalArgumentException("not words or an amount: $part")
            },
        )
    }.build()

    /** The change of a broken bank note, which the counter put into the wallet, in words. */
    private fun banked(answer: Answer.Done): Component =
        answer.banked?.let { words(" The change of a bank note, ", it, ", went into your wallet.") } ?: Component.empty()

    private fun refused(answer: Answer) = BankOutcome.failed(NpcMoney.message(answer) ?: "That didn't work.")

    private fun stacks(items: Map<String, Int>): List<ItemStack> = items.flatMap { (id, n) ->
        MagicItems.getMagicItemFromString(id)?.itemStack?.let { InventoryAuditItems.split(it, n.toLong()) }.orEmpty()
    }

    private fun logRemoved(player: Player, items: Map<String, Int>) {
        plugin.inventoryTransactionLogger.log(player, removedItems = stacks(items))
    }

    /** An amount the counter took from carried cash: the coins and notes it removed, and the coins it gave back. */
    private fun logCharged(player: Player, answer: Answer.Done) {
        plugin.inventoryTransactionLogger.log(player, addedItems = stacks(answer.change), removedItems = stacks(answer.taken))
    }

    private fun notLoaded() = BankOutcome.failed("Your bank account isn't loaded yet; try again in a moment.")

    private fun misconfigured() = BankOutcome.failed("The bank is not configured correctly. Please tell Dani.")

    companion object {
        const val INVENTORY_FULL = "Your inventory is full."
    }
}
