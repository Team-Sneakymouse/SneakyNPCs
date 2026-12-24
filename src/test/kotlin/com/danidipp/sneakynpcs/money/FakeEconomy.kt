package com.danidipp.sneakynpcs.money

import com.sneakyeconomy.api.Account
import com.sneakyeconomy.api.AccountType
import com.sneakyeconomy.api.Books
import com.sneakyeconomy.api.BooksListener
import com.sneakyeconomy.api.Charge
import com.sneakyeconomy.api.Counter
import com.sneakyeconomy.api.Entry
import com.sneakyeconomy.api.Posted
import com.sneakyeconomy.api.Transfer
import com.sneakyeconomy.api.money.CashItem
import com.sneakyeconomy.api.money.Currencies
import com.sneakyeconomy.api.money.Currency
import com.sneakyeconomy.api.money.Money
import com.sneakyeconomy.api.money.Scope
import java.time.Instant
import java.util.Optional
import java.util.UUID
import java.util.concurrent.CompletableFuture
import com.sneakyeconomy.api.money.Unit as MoneyUnit

/**
 * A small in-memory stand-in for the economy's [Books], [Counter] and [Currencies], with the rules SneakyNPCs relies
 * on: the currencies and cash items of Lords of Minecraft; a transfer happens whole or not at all; an account stops at
 * zero; `post` needs every account in memory; a charge takes the accounts it names, then carried cash, then the home of
 * the currency (the worn character's wallet for coin, the player's bank for a player currency), never the bank unless
 * named; `takeCash` takes exactly the named items or nothing; `issue` books the items' worth into cash; a refund
 * returns each part where it came from (cash as wallet money), once; a player who wears no character makes every
 * counter call throw; a payer pays the whole price of the players in [paidFor]. Carried cash is a count per item id; change of a broken coin comes back as pennies. Not the
 * economy: only what these tests need, and the rest throws.
 */
class FakeEconomy : Books, Counter, Currencies {

    companion object {
        /** The world account Mommy's Credit Card pays from. */
        val CARD: Account = Account.world("sneakysdg:mommys-credit-card")

        val COIN: Currency = Currency.of(
            "coin", "Coins", Scope.CHARACTER,
            MoneyUnit("penny", 1, "Penny", "Pennies", "p"),
            MoneyUnit("silver", 50, "Silver", "Silver", "s"),
            MoneyUnit("gold", 2500, "Gold", "Gold", "g"),
        )
        val DRAGON_COINS: Currency = Currency.single("dragoncoins", Scope.PLAYER, "Dragon Coin", "Dragon Coins", "dc")
        val STREET_CRED: Currency = Currency.single("streetcred", Scope.PLAYER, "Street Cred", "Street Cred", "cred")
        val MEDALS: Currency = Currency.single("medals", Scope.PLAYER, "Medal", "Medals", "medals")
        val GOLD_BARS: Currency = Currency.single("goldbar", Scope.ITEMS, "Gold Bar", "Gold Bars", "bars")
        val ALL = listOf(COIN, DRAGON_COINS, STREET_CRED, MEDALS, GOLD_BARS)
        const val GOLD = 2500L

        fun gold(n: Long): Money = COIN.amount(n * GOLD)

        val CASH: List<CashItem> = buildList {
            add(CashItem("money-penny", COIN.amount(1), true))
            add(CashItem("money-silver", COIN.amount(50), true))
            add(CashItem("money-gold", COIN.amount(GOLD), true))
            add(CashItem("item-goldbar", GOLD_BARS.amount(1), true))
            for ((size, count) in listOf("1k" to 1_000L, "10k" to 10_000L, "100k" to 100_000L, "1m" to 1_000_000L)) {
                add(CashItem("item-pennyNote$size", COIN.amount(count), false))
                add(CashItem("item-silverNote$size", COIN.amount(count * 50), false))
                add(CashItem("item-goldNote$size", COIN.amount(count * GOLD), false))
            }
        }
    }

    private val balances = HashMap<Pair<Account, Currency>, Long>()
    val journal = ArrayList<Entry>()
    /** player -> the character they wear (absent: none) */
    val wearing = HashMap<UUID, UUID>()
    /** player -> carried cash, item id to count */
    val carried = HashMap<UUID, MutableMap<String, Int>>()
    /** players and characters whose accounts are in memory */
    val present = HashSet<UUID>()
    private val payer = HashMap<UUID, UUID>()
    private val refunded = HashSet<UUID>()
    private val reversed = HashSet<UUID>()
    var running = true
    /** [retire] throws */
    var broken = false

    fun online(player: UUID, character: UUID) {
        wearing[player] = character
        present += character
        present += player
    }

    fun get(a: Account, c: Currency = COIN): Long = balances[a to c] ?: 0L
    fun set(a: Account, amount: Long, c: Currency = COIN) { balances[a to c] = amount }
    fun cashOf(player: UUID): MutableMap<String, Int> = carried.getOrPut(player) { HashMap() }
    fun give(player: UUID, item: String, n: Int) { cashOf(player).merge(item, n, Int::plus) }

    private fun valueOf(item: String): Money = faceValue(item).orElseThrow { IllegalArgumentException("not cash: $item") }

    /** What [player] carries of [currency], in base units. */
    fun carriedValue(player: UUID, currency: Currency): Long =
        cashOf(player).entries.filter { valueOf(it.key).currency() == currency }.sumOf { valueOf(it.key).amount() * it.value }

    // ------------------------------------------------------------------ Currencies

    override fun currency(currencyId: String): Optional<Currency> = Optional.ofNullable(ALL.firstOrNull { it.id() == currencyId })
    override fun all(): Collection<Currency> = ALL
    override fun currencyOfUnit(unitId: String): Optional<Currency> = Optional.ofNullable(ALL.firstOrNull { it.unit(unitId).isPresent })
    override fun price(unitId: String, count: Long): Optional<Money> = currencyOfUnit(unitId).map { it.of(count, unitId) }
    /** "5 gold", "2g 30s", "3 silver, 10 pennies", "150 dragoncoins": counts with a unit's id, name or symbol, one currency. */
    override fun parse(text: String): Optional<Money> {
        var total: Money? = null
        val rest = text.trim().lowercase()
        if (rest.isEmpty()) return Optional.empty()
        for (part in Regex("""(\d[\d,_]*)\s*([a-z]+)[\s,]*""").findAll(rest).also { parts ->
            if (parts.sumOf { it.value.length } != rest.length) return Optional.empty()
        }) {
            val (count, word) = part.destructured
            val unit = ALL.flatMap { it.units() }.firstOrNull { word in listOf(it.id(), it.symbol(), it.singular().lowercase(), it.plural().lowercase()) }
                ?: return Optional.empty()
            val money = currencyOfUnit(unit.id()).get().of(count.replace(",", "").replace("_", "").toLong(), unit.id())
            if (total != null && total.currency() != money.currency()) return Optional.empty()
            total = total?.plus(money) ?: money
        }
        return Optional.ofNullable(total)
    }
    override fun faceValue(itemId: String): Optional<Money> = Optional.ofNullable(CASH.firstOrNull { it.itemId() == itemId }?.value())
    override fun cash(currency: Currency): List<CashItem> = CASH.filter { it.value().currency() == currency }.sortedByDescending { it.value().amount() }
    override fun coinsFor(amount: Money): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        var rest = amount.amount()
        for (item in cash(amount.currency()).filter { it.issued() }) {
            val count = rest / item.value().amount()
            if (count > 0) out[item.itemId()] = Math.toIntExact(count)
            rest %= item.value().amount()
        }
        return out
    }

    // ------------------------------------------------------------------ Books

    override fun register(type: AccountType): CompletableFuture<Void> = throw UnsupportedOperationException()
    override fun type(typeId: String): Optional<AccountType> = Optional.empty()

    override fun here(account: Account): Boolean {
        if (account.isFree) return true
        val owner = runCatching { UUID.fromString(account.owner()) }.getOrNull()
        return owner != null && owner in present
    }

    override fun balance(account: Account, currency: Currency): Money {
        check(here(account) && !account.isFree) { "not in memory: $account" }
        return currency.amount(get(account, currency))
    }

    override fun balanceLater(account: Account, currency: Currency): CompletableFuture<Money> = throw UnsupportedOperationException()
    override fun available(account: Account, currency: Currency): Money = balance(account, currency)

    override fun post(transfer: Transfer): Posted = postAll(listOf(transfer))

    override fun postAll(transfers: List<Transfer>): Posted {
        for (t in transfers) {
            require(t.key().isEmpty) { "a keyed transfer can't be posted" }
            for (l in t.legs()) {
                if (!here(l.from())) return Posted.Away(l.from())
                if (!here(l.to())) return Posted.Away(l.to())
            }
        }
        return apply(transfers)
    }

    override fun postLater(transfer: Transfer): CompletableFuture<Posted> = CompletableFuture.completedFuture(apply(listOf(transfer)))

    /** Accounts that refuse any money coming in ([Posted.Full]). */
    val full = HashSet<Account>()

    private fun apply(transfers: List<Transfer>): Posted {
        if (!running) return Posted.Stopped()
        val delta = LinkedHashMap<Pair<Account, Currency>, Long>()
        for (t in transfers) for (l in t.legs()) {
            val c = l.amount().currency()
            require(c.scope() != Scope.ITEMS || (l.from().isFree && l.to().isFree)) { "gold bars only move between cash and the world" }
            delta.merge(l.from() to c, -l.amount().amount(), Long::plus)
            delta.merge(l.to() to c, l.amount().amount(), Long::plus)
        }
        for ((key, d) in delta) {
            val (a, c) = key
            if (a.isFree) continue
            if (d > 0 && a in full) return Posted.Full(a, c.amount(d))
            val after = get(a, c) + d
            if (after < 0) return Posted.Short(a, c.amount(-after))
        }
        delta.forEach { (key, d) -> if (!key.first.isFree) balances.merge(key, d, Long::plus) }
        var last: Posted? = null
        for (t in transfers) {
            val e = Entry(UUID.randomUUID(), Instant.now(), t.reason(), t.by(), t.key(), t.legs())
            journal += e
            last = Posted.Done(e)
        }
        return last!!
    }

    override fun reverse(entry: Entry, reason: String): CompletableFuture<Posted> {
        if (!reversed.add(entry.id())) return CompletableFuture.completedFuture(Posted.Repeat(entry))
        var t: Transfer? = null
        for (l in entry.legs()) t = t?.and(l.to(), l.from(), l.amount()) ?: Transfer.of(reason, l.to(), l.from(), l.amount())
        return CompletableFuture.completedFuture(apply(listOf(t!!)))
    }

    override fun limit(account: Account, atMost: Money) = throw UnsupportedOperationException()
    override fun holding(typeId: String, keyPrefix: String): List<Account> = throw UnsupportedOperationException()
    override fun statement(account: Account, limit: Int): CompletableFuture<List<Entry>> = throw UnsupportedOperationException()
    override fun moved(from: Account, reason: String, currency: Currency, since: Instant): CompletableFuture<Money> = throw UnsupportedOperationException()
    override fun movedBy(player: UUID, reason: String, currency: Currency, since: Instant): CompletableFuture<Money> = throw UnsupportedOperationException()
    override fun entry(id: UUID): CompletableFuture<Optional<Entry>> = throw UnsupportedOperationException()
    override fun ranking(typeId: String, currency: Currency, order: Books.Order, limit: Int): CompletableFuture<List<Books.Held>> = throw UnsupportedOperationException()
    override fun ranking(typeId: String, name: String, currency: Currency, order: Books.Order, limit: Int): CompletableFuture<List<Books.Held>> = throw UnsupportedOperationException()
    override fun supply(currency: Currency): CompletableFuture<Money> = throw UnsupportedOperationException()
    override fun sources(currency: Currency, since: Instant): CompletableFuture<Map<String, Money>> = throw UnsupportedOperationException()
    override fun listen(listener: BooksListener) = throw UnsupportedOperationException()
    override fun running(): Boolean = running

    // ------------------------------------------------------------------ Counter

    private fun worn(player: UUID): UUID = wearing[player] ?: throw IllegalStateException("$player wears no character")

    override fun home(player: UUID, currency: Currency): Optional<Account> {
        val character = worn(player)
        return when (currency.scope()) {
            Scope.CHARACTER -> Optional.of(Account.wallet(character))
            Scope.PLAYER -> Optional.of(Account.bank(player))
            Scope.ITEMS -> Optional.empty()
        }
    }

    override fun homeLater(player: UUID, currency: Currency): CompletableFuture<Optional<Account>> = throw UnsupportedOperationException()
    override fun own(player: UUID, typeId: String): Account = Account.of(typeId, worn(player))
    override fun funds(player: UUID, currency: Currency): Money = throw UnsupportedOperationException()
    /** Players whose prices a payer of the real counter pays (Mommy's Credit Card). */
    val paidFor = HashSet<UUID>()

    /** Every charge asked for, paid or not. */
    val charges = mutableListOf<Charge>()

    /** A payer's price is its part alone; else carried cash, then the home. Accounts named first aren't modelled here. */
    override fun quote(charge: Charge): Counter.Quote {
        val c = charge.price().currency()
        if (charge.player() in paidFor) return Counter.Quote(charge.price(), charge.price(), c.zero(), listOf(Counter.Part(CARD, charge.price())))
        val price = charge.price().amount()
        val cash = if (charge.coins()) minOf(price, carriedValue(charge.player(), c)) else 0L
        val home = home(charge.player(), c).orElse(null)
        val held = if (charge.wallet() && home != null) minOf(price - cash, get(home, c)) else 0L
        val parts = listOfNotNull(
            if (cash > 0) Counter.Part(Account.CASH, c.amount(cash)) else null,
            if (held > 0) Counter.Part(home!!, c.amount(held)) else null,
        )
        return Counter.Quote(charge.price(), c.amount(cash + held), c.amount(price - cash - held), parts)
    }

    /** Short of a coin or player-currency price: what is carried and held at home (coin: the wallet), the bank of a coin. */
    override fun shortfall(charge: Charge): Optional<Counter.Shortfall> {
        val player = charge.player()
        worn(player)
        if (player in paidFor) return Optional.empty()
        val c = charge.price().currency()
        val carriedHeld = if (charge.coins()) carriedValue(player, c) else null
        val home = home(player, c).orElse(null)
        val homeHeld = if (charge.wallet() && home != null) get(home, c) else null
        val missing = charge.price().amount() - (carriedHeld ?: 0L) - (homeHeld ?: 0L)
        if (missing <= 0L) return Optional.empty()
        val walletHeld = homeHeld.takeIf { c.scope() == Scope.CHARACTER }
        val bank = if (c.scope() == Scope.CHARACTER && (carriedHeld != null || homeHeld != null)) get(Account.bank(player), c) else null
        return Optional.of(Counter.Shortfall(
            charge.price(), c.amount(missing),
            Optional.ofNullable(carriedHeld?.let { c.amount(it) }),
            Optional.ofNullable(walletHeld?.let { c.amount(it) }),
            Optional.ofNullable(bank?.let { c.amount(it) }),
        ))
    }

    override fun charge(charge: Charge): Counter.Paid = charge(charge, listOf())

    override fun charge(charge: Charge, then: List<Transfer>): Counter.Paid {
        charges += charge
        val character = worn(charge.player())
        val c = charge.price().currency()
        val zero = c.zero()
        var need = charge.price().amount()
        val parts = ArrayList<Counter.Part>()
        if (charge.player() in paidFor) {
            parts += Counter.Part(CARD, charge.price())
            need = 0
        }
        for (s in charge.first()) {
            val a = if (s is Charge.Source.Own) Account.of(s.typeId(), character) else (s as Charge.Source.Of).account()
            val take = minOf(need, get(a, c))
            if (take > 0) parts += Counter.Part(a, c.amount(take))
            need -= take
        }
        val fromCash = if (charge.coins()) minOf(need, carriedValue(charge.player(), c)) else 0L
        need -= fromCash
        if (fromCash > 0) parts += Counter.Part(Account.CASH, c.amount(fromCash))
        val home = home(charge.player(), c).orElse(null)
        val fromHome = if (charge.wallet() && home != null) minOf(need, get(home, c)) else 0L
        need -= fromHome
        if (fromHome > 0) parts += Counter.Part(home!!, c.amount(fromHome))
        if (need > 0) return Counter.Paid(charge.price(), zero, c.amount(need), listOf(), mapOf(), mapOf(), zero, Optional.empty(), Optional.empty())
        var t: Transfer? = null
        for (part in parts) {
            val from = if (part.from() == Account.CASH && c.scope() == Scope.ITEMS) Account.CASH else part.from()
            t = t?.and(from, charge.to(), part.amount()) ?: Transfer.of(charge.reason(), from, charge.to(), part.amount())
        }
        val before = journal.size
        val r = postAll(listOf(t!!.by(charge.player())) + then)
        if (!r.ok()) return Counter.Paid(charge.price(), zero, zero, listOf(), mapOf(), mapOf(), zero, Optional.of(r), Optional.empty())
        if (fromCash > 0) spendCash(charge.player(), c, fromCash)
        val entry = journal[before]
        payer[entry.id()] = character
        return Counter.Paid(charge.price(), charge.price(), zero, parts, mapOf(), mapOf(), zero, Optional.empty(), Optional.of(entry))
    }

    /** Removes [amount] worth of carried cash of [c], largest first; change comes back as the smallest item. */
    private fun spendCash(player: UUID, c: Currency, amount: Long) {
        val items = cashOf(player)
        val mine = items.keys.filter { valueOf(it).currency() == c }
        val total = mine.sumOf { valueOf(it).amount() * items[it]!! }
        mine.forEach { items.remove(it) }
        val rest = total - amount
        if (rest > 0) {
            val smallest = CASH.filter { it.value().currency() == c && it.issued() }.minBy { it.value().amount() }
            items.merge(smallest.itemId(), (rest / smallest.value().amount()).toInt(), Int::plus)
        }
    }

    override fun refund(entry: Entry, reason: String): CompletableFuture<Posted> {
        if (!refunded.add(entry.id())) return CompletableFuture.completedFuture(Posted.Repeat(entry))
        val character = payer[entry.id()]
        var t: Transfer? = null
        for (l in entry.legs()) {
            val back = if (l.from() == Account.CASH) Account.wallet(character!!) else l.from()
            t = t?.and(l.to(), back, l.amount()) ?: Transfer.of(reason, l.to(), back, l.amount())
        }
        val r = apply(listOf(t!!))
        if (!r.ok()) refunded -= entry.id()
        return CompletableFuture.completedFuture(r)
    }

    override fun pay(player: UUID, amount: Money, from: Account, reason: String): Posted {
        val home = home(player, amount.currency()).orElseThrow { UnsupportedOperationException("item currencies") }
        return post(Transfer.of(reason, from, home, amount).by(player))
    }

    override fun payCoins(player: UUID, amount: Money, from: Account, reason: String): Posted = throw UnsupportedOperationException()
    override fun issue(amount: Money, from: Account, reason: String): Counter.Issued = throw UnsupportedOperationException()

    override fun issue(items: Map<String, Int>, from: Account, reason: String): Counter.Issued {
        val worth = worth(items)
        val r = post(Transfer.of(reason, from, Account.CASH, worth))
        return Counter.Issued(r, if (r.ok()) items else mapOf())
    }

    override fun issue(by: UUID, amount: Money, from: Account, reason: String): Counter.Issued = throw UnsupportedOperationException()

    override fun issue(by: UUID, items: Map<String, Int>, from: Account, reason: String): Counter.Issued {
        val worth = worth(items)
        val r = post(Transfer.of(reason, from, Account.CASH, worth).by(by))
        return Counter.Issued(r, if (r.ok()) items else mapOf())
    }

    override fun retire(items: Map<String, Int>, to: Account, reason: String): Posted = throw UnsupportedOperationException()

    /** Cash the caller has taken away itself: only the books move. */
    override fun retire(by: UUID, items: Map<String, Int>, to: Account, reason: String): Posted {
        if (broken) throw IllegalStateException("broken")
        return post(Transfer.of(reason, Account.CASH, to, worth(items)).by(by))
    }

    override fun takeCash(player: UUID, items: Map<String, Int>, to: Account, reason: String): Counter.Paid {
        val character = worn(player)
        val worth = worth(items)
        val c = worth.currency()
        val zero = c.zero()
        val have = cashOf(player)
        val missing = items.entries.sumOf { (id, n) -> maxOf(0, n - (have[id] ?: 0)) * valueOf(id).amount() }
        if (missing > 0) return Counter.Paid(worth, zero, c.amount(missing), listOf(), mapOf(), mapOf(), zero, Optional.empty(), Optional.empty())
        val before = journal.size
        val r = post(Transfer.of(reason, Account.CASH, to, worth).by(player))
        if (!r.ok()) return Counter.Paid(worth, zero, zero, listOf(), mapOf(), mapOf(), zero, Optional.of(r), Optional.empty())
        items.forEach { (id, n) -> have.merge(id, -n, Int::plus); if (have[id] == 0) have.remove(id) }
        val entry = journal[before]
        payer[entry.id()] = character
        return Counter.Paid(worth, worth, zero, listOf(Counter.Part(Account.CASH, worth)), items, mapOf(), zero, Optional.empty(), Optional.of(entry))
    }

    private fun worth(items: Map<String, Int>): Money {
        var total: Money? = null
        for ((id, n) in items) {
            val v = valueOf(id).times(n.toLong())
            require(total == null || total.currency() == v.currency()) { "items of more than one currency" }
            total = total?.plus(v) ?: v
        }
        return total!!
    }
}
