package com.danidipp.sneakynpcs.money

import com.sneakyeconomy.api.Account
import com.sneakyeconomy.api.Books
import com.sneakyeconomy.api.Charge
import com.sneakyeconomy.api.Counter
import com.sneakyeconomy.api.Entry
import com.sneakyeconomy.api.Posted
import com.sneakyeconomy.api.ShortfallText
import net.kyori.adventure.text.Component
import com.sneakyeconomy.api.Transfer
import com.sneakyeconomy.api.money.Currencies
import com.sneakyeconomy.api.money.Currency
import com.sneakyeconomy.api.money.Money
import com.sneakyeconomy.api.money.Scope
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.logging.Level
import java.util.logging.Logger

/**
 * How SneakyNPCs moves money, over SneakyEconomy's [Books], [Counter] and [Currencies]. Plain Kotlin (players are UUIDs),
 * so the rules run in tests against a stand-in for the economy. Server thread, online players, like the economy's own
 * calls; every account it touches is in memory for a player who is online, so every answer is immediate.
 *
 * - **Buying** (shops, the tailor) is [Counter.charge] into `world/sneakynpcs:buy`: carried cash, then the wallet of the
 *   character worn. The bank never pays. A price in Dragon Coins or medals comes from the player's bank (the economy's
 *   home for a player currency). A carried credit card that takes the whole coin price pays instead ([Cards]), unless a
 *   payer of the economy pays (statement 102): then nothing of the player's does, their card neither. A
 *   purchase on a card that can't be delivered is credited back to the card; cash and wallet money are kept, as on main.
 * - **Selling** to an NPC is new money from `world/sneakynpcs:sell` into the wallet of the character worn, at most what
 *   the NPC's till allows. The till is SneakyNPCs' own number, not an account (statement 67).
 * - **The bank page** is the only place that names the bank (statement 21): a carried stack in ([Counter.retire]), coins
 *   and notes out ([Counter.issue]), with the wallet paying what the bank is short. **The wallet page** does the same
 *   with the worn character's wallet alone.
 * - **Quests** hand out cash items from `world/sneakynpcs:quest`, take them into `world/sneakynpcs:quest-cost`, and
 *   pay money rewards from `world/sneakynpcs:quest`.
 *
 * Nothing pays or charges a player who wears no character: those calls answer [Answer.NoCharacter] and move nothing.
 * A puppet's wallet is the worn character's and its bank the playing player's: that is how the economy answers.
 */
class NpcMoney(
    val books: Books,
    val counter: Counter,
    val currencies: Currencies,
    private val log: Logger? = null,
) {
    val coin: Currency = currencies.currency(COIN).orElseThrow { IllegalStateException("the economy has no '$COIN' currency") }
    private val goldUnits: Long = coin.unit("gold").orElseThrow { IllegalStateException("the coin currency has no gold") }.value()

    /** What became of a request. Every answer that is not [Done], [OnCard] or [Undelivered] moved nothing. */
    sealed interface Answer {
        data object NoCharacter : Answer
        /** Not enough: [missing] more would be needed (for named cash: what of it isn't carried). */
        data class Short(val missing: Money) : Answer
        data class Refused(val posted: Posted) : Answer
        data class Failed(val error: Throwable) : Answer
        /** The NPC's till can't pay that much. */
        data object TillShort : Answer
        /**
         * It happened. [items]: cash items the caller now hands out. [fromWallet]: what of a bank withdrawal the wallet
         * paid, because the bank held too little.
         */
        data class Done(
            val items: Map<String, Int> = emptyMap(),
            val fromWallet: Money? = null,
        ) : Answer
        /** A carried credit card paid [gold] whole gold as debt. */
        data class OnCard(val card: String, val gold: Long) : Answer
        /** Paid, but the purchase couldn't be handed over: a card's charge was credited back; cash and wallet money are kept. */
        data object Undelivered : Answer
    }

    /** What a shop needs of the credit cards (SneakyMobile's DebtApi): one card pays a whole amount or nothing. */
    interface Cards {
        /** Charges [gold] to a carried card that takes all of it; the card, or null (nothing changed). */
        fun charge(gold: Long): String?

        /** Takes [gold] back off [card]. */
        fun credit(card: String, gold: Long)
    }

    // ------------------------------------------------------------------ currencies

    fun currency(id: String): Currency? = currencies.currency(id).orElse(null)

    /** A price written as a unit id and a count (`gold` 5, `dragoncoins` 20); null for a unit the economy doesn't know. */
    fun price(unitId: String, count: Long): Money? = currencies.price(unitId, count).orElse(null)

    /** Whether the economy knows [unitId] as a unit of one of its currencies. */
    fun knowsUnit(unitId: String): Boolean = currencies.currencyOfUnit(unitId).isPresent

    /** Whether [unitId] is a unit of the coin currency (penny, silver, gold). */
    fun isCoinUnit(unitId: String): Boolean = coin.unit(unitId).isPresent

    /** Base units in one [unitId] of the coin currency; null for anything else. */
    fun coinUnitValue(unitId: String): Long? = coin.unit(unitId).map { it.value() }.orElse(null)

    /** What one [itemId] is worth as cash; null when it isn't cash. */
    fun faceValue(itemId: String): Money? = currencies.faceValue(itemId).orElse(null)

    fun isCash(itemId: String): Boolean = faceValue(itemId) != null

    /** What a person typed ("5 gold", "2g 30s"), read by the economy; null when it can't be read. */
    fun parse(text: String): Money? = try {
        currencies.parse(text).orElse(null)
    } catch (e: RuntimeException) { // an amount too large to be money
        null
    }

    // ------------------------------------------------------------------ who and how much

    /** The wallet of the character [player] wears, or null while they wear none. */
    fun wallet(player: UUID): Account? = try {
        counter.home(player, coin).orElse(null)
    } catch (wearsNone: IllegalStateException) {
        null
    }

    /** The id of the character [player] wears; null while they wear none or the wallet isn't loaded yet. */
    fun payingCharacter(player: UUID): String? = wallet(player)?.takeIf(books::here)?.owner()

    /** What the worn character's wallet holds; null while [player] wears none or the wallet isn't loaded yet. */
    fun walletBalance(player: UUID): Money? = wallet(player)?.let { balanceOf(it, coin) }

    /**
     * What [player]'s bank holds of [currency]; null while their bank isn't in memory here (just joined, or still
     * loading). Never read that as zero: it is unknown.
     */
    fun bankBalance(player: UUID, currency: Currency = coin): Money? = balanceOf(Account.bank(player), currency)

    private fun balanceOf(account: Account, currency: Currency): Money? =
        if (books.here(account)) books.balance(account, currency) else null

    // ------------------------------------------------------------------ buying

    /**
     * [player] buys something for [price]; [deliver] hands it over (told whether a card paid) and says whether it
     * arrived. A coin price goes on a carried card that takes all of it, if [cards] has one; otherwise carried cash, then
     * the worn character's wallet (a player currency: their bank) pay into `world/sneakynpcs:buy`. Nothing is handed over
     * before the payment went through. A card's charge for what can't be handed over is credited back; cash and wallet
     * money are not given back, as on main. [price] must be more than nothing. When someone else pays what [player] buys
     * (a payer of the economy: Mommy's Credit Card), no card of theirs is charged. [bought] says what it is, for whoever pays.
     */
    fun buy(player: UUID, price: Money, cards: Cards?, bought: Charge.Purchase? = null, deliver: (onCard: Boolean) -> Boolean): Answer {
        if (wallet(player) == null) return Answer.NoCharacter
        if (price.currency() == coin && cards != null && !othersPay(player, price, bought)) {
            val gold = Math.floorDiv(price.amount() + goldUnits - 1, goldUnits)
            val card = cards.charge(gold)
            if (card != null) {
                if (deliver(true)) return Answer.OnCard(card, gold)
                cards.credit(card, gold)
                return Answer.Undelivered
            }
        }
        val charged = charge(player, price, BUY, bought)
        if (charged !is Answer.Done) return charged
        return if (deliver(false)) charged else Answer.Undelivered
    }

    /**
     * [player] pays [price] into `world/<reason>`: carried cash, then the wallet (a player currency: the bank). A payment
     * the economy refuses (not one the player is merely short for) is logged: who, how much and why.
     */
    fun charge(player: UUID, price: Money, reason: String = BUY, bought: Charge.Purchase? = null): Answer {
        if (wallet(player) == null) return Answer.NoCharacter
        val paid = try {
            counter.charge(chargeOf(player, price, reason, bought))
        } catch (e: RuntimeException) {
            return failed("charging $player $price for $reason", e)
        }
        paid.refused().ifPresent { posted ->
            log?.warning("SneakyNPCs: the economy refused $player paying ${price.longForm()} for $reason: $posted")
        }
        if (!paid.paid()) return paid.refused().map<Answer> { Answer.Refused(it) }.orElse(Answer.Short(paid.missing()))
        return Answer.Done()
    }

    private fun chargeOf(player: UUID, price: Money, reason: String, bought: Charge.Purchase?): Charge {
        val charge = Charge.of(player, price, Account.world(reason), reason)
        return if (bought == null) charge else charge.purchase(bought.merchant(), bought.what())
    }

    /** Whether the economy takes this price from a world account, so nothing of [player]'s is charged. */
    private fun othersPay(player: UUID, price: Money, bought: Charge.Purchase?): Boolean = try {
        counter.quote(chargeOf(player, price, BUY, bought)).parts().let { parts -> parts.isNotEmpty() && parts.all { it.from().isWorld } }
    } catch (e: RuntimeException) {
        log?.log(Level.WARNING, "SneakyNPCs: the economy couldn't say who pays ${price.longForm()} for $player", e)
        false
    }

    /**
     * Why [player] couldn't pay [price] as [buy] and [charge] ask for it, with what they carry and what their wallet holds
     * and, when the bank could cover it, the bank counter's way (statement 95); null when they aren't short or the economy
     * can't say. Moves nothing.
     */
    fun shortfall(player: UUID, price: Money, reason: String = BUY): Counter.Shortfall? = try {
        counter.shortfall(Charge.of(player, price, Account.world(reason), reason)).orElse(null)
    } catch (e: RuntimeException) {
        log?.log(Level.WARNING, "SneakyNPCs: the economy couldn't say what $player is short of for $reason", e)
        null
    }

    /**
     * The bank counter's line for [player] who carries too little of the cash [items] a quest or dialogue takes (nothing
     * but carried cash pays it), when their bank could cover the coin value that is missing; null otherwise.
     */
    fun carriedShortHint(player: UUID, items: Map<String, Int>): Component? =
        carriedShortfall(player, items)?.let { ShortfallText.bankHint(it).orElse(null) }

    /** What [player] is short of for the coin value of cash [items] that only carried cash pays; null when not short. */
    fun carriedShortfall(player: UUID, items: Map<String, Int>, reason: String = QUEST_COST): Counter.Shortfall? {
        val worth = items.entries.sumOf { (id, n) -> faceValue(id)?.takeIf { it.currency() == coin }?.amount()?.times(n) ?: 0L }
        if (worth <= 0L) return null
        return try {
            counter.shortfall(Charge.of(player, coin.amount(worth), Account.world(reason), reason).withoutWallet()).orElse(null)
        } catch (e: RuntimeException) {
            log?.log(Level.WARNING, "SneakyNPCs: the economy couldn't say what $player is short of for $reason", e)
            null
        }
    }

    /** Gives a payment back, each part where it came from (cash as wallet money). Completes on the server thread. */
    private fun refund(entry: Entry, reason: String): CompletableFuture<Posted> = try {
        counter.refund(entry, reason)
    } catch (e: RuntimeException) {
        CompletableFuture.failedFuture(e)
    }

    // ------------------------------------------------------------------ selling

    /**
     * An NPC buys an item from [player] for [amount] of coin, paid from `world/sneakynpcs:sell` into the worn
     * character's wallet, at most [till] base units. Only once the economy took the payment does [take] remove the item
     * and lower the till, in the same tick.
     */
    fun sell(player: UUID, amount: Money, till: Long, take: () -> Unit): Answer {
        if (wallet(player) == null) return Answer.NoCharacter
        if (amount.amount() > till) return Answer.TillShort
        val posted = try {
            counter.pay(player, amount, Account.world(SELL), SELL)
        } catch (e: RuntimeException) {
            return failed("paying $player $amount for a sale", e)
        }
        if (!posted.ok()) return Answer.Refused(posted)
        take()
        return Answer.Done()
    }

    // ------------------------------------------------------------------ card bonuses

    /** New money from `world/sneakynpcs:card-bonus` into the worn character's wallet. */
    fun cardPay(player: UUID, amount: Money): Answer {
        if (wallet(player) == null) return Answer.NoCharacter
        val posted = try {
            counter.pay(player, amount, Account.world(CARD_BONUS), CARD_BONUS)
        } catch (e: RuntimeException) {
            return failed("paying $player $amount for a card bonus", e)
        }
        return if (posted.ok()) Answer.Done() else Answer.Refused(posted)
    }

    /** [amount] of [player]'s own carried cash and wallet goes to `world/sneakynpcs:card-bonus`. */
    fun cardFee(player: UUID, amount: Money): Answer = charge(player, amount, CARD_BONUS)

    /** What [player] owes on the tab: as [cardFee], and from their bank when they carry too little. */
    fun cardDebt(player: UUID, amount: Money): Answer {
        val answer = cardFee(player, amount)
        if (answer !is Answer.Short) return answer
        val held = bankBalance(player) ?: return answer
        val wallet = wallet(player) ?: return Answer.NoCharacter
        if (held < answer.missing) return answer
        // the bank hands over what is missing; should the rest then not go through, that is in their own wallet
        val topped = post(player, Transfer.of(CARD_BONUS, Account.bank(player), wallet, answer.missing).by(player))
        return if (topped is Answer.Done) cardFee(player, amount) else topped
    }

    // ------------------------------------------------------------------ the bank counter

    /** A balance a money screen puts cash into and takes it out of. */
    enum class Place { BANK, WALLET }

    /**
     * One carried stack, [count] of cash item [itemId], goes into [player]'s bank or the worn character's wallet.
     * [take] removes exactly that stack from the inventory and [putBack] returns it to where it was: the stack is gone
     * before the books have its worth, and back in the same step when they refuse it, so it never counts twice.
     * ([Counter.takeCash] would pick which stacks go; here the player has clicked one.)
     */
    fun depositStack(player: UUID, itemId: String, count: Int, into: Place, take: () -> Unit, putBack: () -> Unit): Answer {
        val wallet = wallet(player) ?: return Answer.NoCharacter
        if (count < 1 || faceValue(itemId)?.currency() != coin) return Answer.Failed(IllegalArgumentException("not coin cash: $itemId x$count"))
        val (to, reason) = when (into) {
            Place.BANK -> Account.bank(player) to BANK_DEPOSIT
            Place.WALLET -> wallet to CASH_TO_WALLET
        }
        take()
        val posted = try {
            counter.retire(player, mapOf(itemId to count), to, reason)
        } catch (e: RuntimeException) {
            putBack()
            return failed("taking $itemId x$count from $player for $reason", e)
        }
        if (posted.ok()) return Answer.Done()
        putBack()
        return Answer.Refused(posted)
    }

    /**
     * [items] (coins or notes) come out of [player]'s bank as items, which the caller hands over. What the bank doesn't
     * hold comes out of the worn character's wallet ([Answer.Done.fromWallet]): one transfer, all of it or nothing.
     * [Answer.Short] when the two together hold too little.
     */
    fun withdrawCash(player: UUID, items: Map<String, Int>): Answer {
        val wallet = wallet(player) ?: return Answer.NoCharacter
        val account = Account.bank(player)
        val bank = balanceOf(account, coin) ?: return Answer.Refused(Posted.Away(account))
        val worth = worth(items) ?: return Answer.Failed(IllegalArgumentException("not coin cash: $items"))
        if (worth <= bank) return issue(player, items, account, BANK_WITHDRAW)
        val rest = worth.minus(bank)
        val held = balanceOf(wallet, coin) ?: return Answer.Refused(Posted.Away(wallet))
        if (rest > held) return Answer.Short(rest.minus(held))
        val transfer = if (bank.isPositive) Transfer.of(BANK_WITHDRAW, account, Account.CASH, bank).and(wallet, Account.CASH, rest)
        else Transfer.of(BANK_WITHDRAW, wallet, Account.CASH, rest)
        val posted = post(player, transfer.by(player))
        return if (posted is Answer.Done) Answer.Done(items = items, fromWallet = rest) else posted
    }

    /** The coins or notes [player] names come out of the worn character's wallet as items, which the caller hands over. */
    fun walletToCash(player: UUID, items: Map<String, Int>): Answer {
        val wallet = wallet(player) ?: return Answer.NoCharacter
        val worth = worth(items) ?: return Answer.Failed(IllegalArgumentException("not coin cash: $items"))
        val held = balanceOf(wallet, coin) ?: return Answer.Refused(Posted.Away(wallet))
        if (worth > held) return Answer.Short(worth.minus(held))
        return issue(player, items, wallet, WALLET_TO_CASH)
    }

    /** [amount] of the worn character's wallet goes into [player]'s bank. */
    fun depositWallet(player: UUID, amount: Money): Answer {
        val wallet = wallet(player) ?: return Answer.NoCharacter
        return post(player, Transfer.of(BANK_DEPOSIT, wallet, Account.bank(player), amount).by(player))
    }

    /** [amount] of [player]'s bank goes into the worn character's wallet (a puppet's: the worn character's). */
    fun withdrawToWallet(player: UUID, amount: Money): Answer {
        val wallet = wallet(player) ?: return Answer.NoCharacter
        return post(player, Transfer.of(BANK_WITHDRAW, Account.bank(player), wallet, amount).by(player))
    }

    /** What [items] are worth together; null when one isn't coin cash or a count is below one. */
    fun worth(items: Map<String, Int>): Money? = items.entries.fold(coin.zero()) { sum, (id, n) ->
        val face = faceValue(id)?.takeIf { n > 0 && it.currency() == coin } ?: return null
        sum.plus(face.times(n.toLong()))
    }

    // ------------------------------------------------------------------ quests

    /** Cash items a quest or a dialogue gives [player], made from `world/sneakynpcs:quest`; the caller hands them over. */
    fun questCash(player: UUID, items: Map<String, Int>): Answer {
        if (wallet(player) == null) return Answer.NoCharacter
        return issue(player, items, Account.world(QUEST), QUEST)
    }

    /** Cash items a quest or a dialogue takes from [player], into `world/sneakynpcs:quest-cost`. */
    fun questCost(player: UUID, items: Map<String, Int>): Answer =
        takeCash(player, items, Account.world(QUEST_COST), QUEST_COST)

    /**
     * A typed quest or dialogue money reward: [amount] of unit [unitId] (`gold`, `dragoncoins`) from
     * `world/sneakynpcs:quest` into the worn character's wallet (coin) or [player]'s bank (Dragon Coins, Street Cred,
     * medals).
     */
    fun questReward(player: UUID, unitId: String, amount: Long): Answer {
        val money = try {
            price(unitId, amount)
        } catch (e: ArithmeticException) { // an amount too large to be money: an answer, not a throw into the click
            return failed("pricing $amount $unitId as a quest reward for $player", e)
        } ?: return Answer.Failed(IllegalStateException("the economy has no unit '$unitId'"))
        if (wallet(player) == null) return Answer.NoCharacter
        val posted = try {
            counter.pay(player, money, Account.world(QUEST), QUEST)
        } catch (e: RuntimeException) {
            return failed("paying $player $money as a quest reward", e)
        }
        return if (posted.ok()) Answer.Done() else Answer.Refused(posted)
    }

    /**
     * What a shop requirement on an old money variable reads now: [player]'s bank in that variable's unit, rounded down
     * (the whole coin balance counts, silver and pennies included, for `bankGold`). [Double.NaN] while the bank isn't
     * loaded, which meets no requirement. Null for any other variable.
     */
    fun moneyVariableValue(player: UUID, variable: String): Double? {
        val unit = MoneyVariables.unitOf(variable) ?: return null
        val currency = currencies.currencyOfUnit(unit).orElse(null) ?: return 0.0
        val per = currency.unit(unit).map { it.value() }.orElse(1L)
        val bank = bankBalance(player, currency) ?: return Double.NaN
        return Math.floorDiv(bank.amount(), per).toDouble()
    }

    // ------------------------------------------------------------------ the counter's cash calls, by currency

    /** Takes named cash items, one economy call per currency; if a later one fails, the earlier ones are given back. */
    private fun takeCash(player: UUID, items: Map<String, Int>, to: Account, reason: String): Answer {
        if (wallet(player) == null) return Answer.NoCharacter
        val groups = byCurrency(items) ?: return Answer.Failed(IllegalArgumentException("not cash: $items"))
        val taken = ArrayList<Entry>()
        for ((_, group) in groups) {
            val answer = try {
                val paid = counter.takeCash(player, group, to, reason)
                if (paid.paid()) {
                    paid.entry().ifPresent { taken += it }
                    null
                } else {
                    paid.refused().map<Answer> { Answer.Refused(it) }.orElse(Answer.Short(paid.missing()))
                }
            } catch (e: RuntimeException) {
                failed("taking $group from $player for $reason", e)
            }
            if (answer != null) {
                taken.forEach { entry -> refund(entry, reason).whenComplete { r, e -> if (e != null || r?.ok() != true) logGiveBack(player, entry, r, e) } }
                return answer
            }
        }
        return Answer.Done()
    }

    /** Makes named cash items, one economy call per currency; if a later one is refused, the earlier ones are undone. */
    private fun issue(by: UUID, items: Map<String, Int>, from: Account, reason: String): Answer {
        val groups = byCurrency(items) ?: return Answer.Failed(IllegalArgumentException("not cash: $items"))
        val made = LinkedHashMap<String, Int>()
        val entries = ArrayList<Entry>()
        for ((_, group) in groups) {
            val issued = try {
                counter.issue(by, group, from, reason)
            } catch (e: RuntimeException) {
                undoIssue(entries)
                return failed("issuing $group from $from for $reason", e)
            }
            if (!issued.posted().ok()) {
                undoIssue(entries)
                return Answer.Refused(issued.posted())
            }
            entries += issued.posted().entry()
            issued.items().forEach { (id, n) -> made.merge(id, n, Int::plus) }
        }
        return Answer.Done(items = made)
    }

    private fun undoIssue(entries: List<Entry>) {
        for (entry in entries) {
            books.reverse(entry, entry.reason()).whenComplete { r, e ->
                if (e != null || r?.ok() != true) log?.severe("SneakyNPCs: couldn't undo issued cash ${entry.id()} (${entry.legs()}): ${e ?: r}")
            }
        }
    }

    private fun byCurrency(items: Map<String, Int>): Map<Currency, Map<String, Int>>? {
        val out = LinkedHashMap<Currency, MutableMap<String, Int>>()
        for ((id, n) in items) {
            if (n <= 0) continue
            val value = faceValue(id) ?: return null
            out.getOrPut(value.currency()) { LinkedHashMap() }.merge(id, n, Int::plus)
        }
        return out
    }

    private fun post(player: UUID, transfer: Transfer): Answer {
        val posted = try {
            books.post(transfer)
        } catch (e: RuntimeException) {
            return failed("posting ${transfer.reason()} for $player", e)
        }
        return if (posted.ok()) Answer.Done() else Answer.Refused(posted)
    }

    private fun failed(what: String, e: RuntimeException): Answer {
        log?.log(Level.WARNING, "SneakyNPCs: the economy failed $what", e)
        return Answer.Failed(e)
    }

    private fun logGiveBack(player: UUID, entry: Entry, posted: Posted?, error: Throwable?) {
        log?.severe("SneakyNPCs: couldn't give back ${entry.legs()} to $player (${entry.reason()}): ${error ?: posted}")
    }

    /** Whether [currency] is one a player holds in their bank (Dragon Coins, Street Cred, medals). */
    fun isPlayerCurrency(currency: Currency): Boolean = currency.scope() == Scope.PLAYER

    companion object {
        const val COIN = "coin"
        const val BUY = "sneakynpcs:buy"
        const val SELL = "sneakynpcs:sell"
        const val BANK_DEPOSIT = "sneakynpcs:bank-deposit"
        const val BANK_WITHDRAW = "sneakynpcs:bank-withdraw"
        const val CASH_TO_WALLET = "sneakynpcs:cash-to-wallet"
        const val WALLET_TO_CASH = "sneakynpcs:wallet-to-cash"
        const val QUEST = "sneakynpcs:quest"
        const val CARD_BONUS = "sneakynpcs:card-bonus"
        const val QUEST_COST = "sneakynpcs:quest-cost"

        /** A refusal in words, for the player. */
        fun refusal(posted: Posted): String = when (posted) {
            is Posted.Short -> "You're short ${posted.missing().longForm()}."
            is Posted.Full -> "That account can't hold that much."
            is Posted.Away -> "Your money isn't here right now; try again in a moment."
            is Posted.Gone -> "That payment was lost in a crash; please tell an admin."
            is Posted.Stopped -> "The economy's books are closed right now; try again soon."
            is Posted.Done, is Posted.Repeat -> ""
        }

        /** Why nothing happened, for the player; null for an answer that moved money. */
        fun message(answer: Answer): String? = when (answer) {
            Answer.NoCharacter -> "You need to be playing a character for that."
            is Answer.Short -> "You need ${answer.missing.longForm()} more."
            is Answer.Refused -> refusal(answer.posted)
            is Answer.Failed -> "Something went wrong with the economy. Please tell Dani."
            Answer.TillShort -> "This NPC does not have enough money."
            is Answer.Done, is Answer.OnCard, is Answer.Undelivered -> null
        }
    }
}

/**
 * The old SneakyVariables money variables, which shop requirements may still name. Each is now a unit of
 * an economy currency.
 */
object MoneyVariables {
    private val UNITS = mapOf(
        "bankPenny" to "penny",
        "bankSilver" to "silver",
        "bankGold" to "gold",
        "bankDragonCoin" to "dragoncoins",
        "bankStreetCred" to "streetcred",
        "leaderboardMedals" to "medals",
    )

    val names: Set<String> get() = UNITS.keys

    fun unitOf(variable: String): String? = UNITS[variable]

    fun isMoney(variable: String): Boolean = variable in UNITS
}
