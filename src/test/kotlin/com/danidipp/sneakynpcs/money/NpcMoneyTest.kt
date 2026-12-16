package com.danidipp.sneakynpcs.money

import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.COIN
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.DRAGON_COINS
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.GOLD
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.GOLD_BARS
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.MEDALS
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.gold
import com.danidipp.sneakynpcs.money.NpcMoney.Answer
import com.danidipp.sneakynpcs.money.NpcMoney.Place
import com.sneakyeconomy.api.Account
import com.sneakyeconomy.api.Posted
import com.sneakyeconomy.api.ShortfallText
import java.util.Optional
import java.util.UUID
import java.util.logging.Handler
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NpcMoneyTest {
    private val eco = FakeEconomy()
    private val money = NpcMoney(eco, eco, eco)
    private val player = UUID.randomUUID()
    private val character = UUID.randomUUID()
    private val wallet = Account.wallet(character)
    private val bank = Account.bank(player)

    init {
        eco.online(player, character)
    }

    private class FakeCards(var room: Long) : NpcMoney.Cards {
        var owed = 0L
        override fun charge(gold: Long): String? = if (gold <= room) "pony".also { room -= gold; owed += gold } else null
        override fun credit(card: String, gold: Long) { room += gold; owed -= gold }
    }

    // ------------------------------------------------------------------ buying

    @Test
    fun `a purchase takes carried cash first, then the wallet, and never the bank`() {
        eco.give(player, "money-gold", 2)
        eco.set(wallet, 10 * GOLD)
        eco.set(bank, 100 * GOLD)
        var delivered = false
        val answer = money.buy(player, gold(5), null) { delivered = true; true }
        assertIs<Answer.Done>(answer)
        assertTrue(delivered)
        assertEquals(0L, eco.carriedValue(player, COIN))
        assertEquals(7 * GOLD, eco.get(wallet))
        assertEquals(100 * GOLD, eco.get(bank))
    }

    @Test
    fun `a purchase the player can't afford takes nothing and hands nothing over`() {
        eco.give(player, "money-gold", 1)
        eco.set(wallet, GOLD)
        eco.set(bank, 100 * GOLD)
        var delivered = false
        val answer = money.buy(player, gold(5), null) { delivered = true; true }
        assertEquals(Answer.Short(gold(3)), answer)
        assertFalse(delivered)
        assertEquals(GOLD, eco.carriedValue(player, COIN))
        assertEquals(GOLD, eco.get(wallet))
    }

    @Test
    fun `a short purchase says what is missing, what is carried and in the wallet, and that the bank counter can cover it`() {
        eco.give(player, "money-gold", 1)
        eco.set(wallet, GOLD)
        eco.set(bank, 100 * GOLD)
        val lines = ShortfallText.lineStrings(money.shortfall(player, gold(5))!!)
        assertEquals(3, lines.size)
        assertTrue(lines[0].startsWith("You need ") && lines[0].endsWith(" more."), lines[0])
        assertTrue(lines[1].startsWith("You carry ") && "your wallet holds" in lines[1], lines[1])
        assertTrue(lines[2].startsWith("Your bank holds ") && lines[2].endsWith("move some into your wallet at the bank counter."), lines[2])
    }

    @Test
    fun `a short purchase with a bank that can't cover it has no bank line, and an affordable one is not short`() {
        eco.set(wallet, GOLD)
        eco.set(bank, GOLD)
        assertEquals(2, ShortfallText.lineStrings(money.shortfall(player, gold(5))!!).size)
        eco.set(wallet, 5 * GOLD)
        assertNull(money.shortfall(player, gold(5)))
    }

    @Test
    fun `a quest cost that only carried cash pays gets the bank's way of taking coins out`() {
        eco.give(player, "money-gold", 1)
        eco.set(wallet, 100 * GOLD)
        eco.set(bank, 100 * GOLD)
        val hint = ShortfallText.bankHintString(money.carriedShortfall(player, mapOf("money-gold" to 5))!!)
        assertTrue(hint.orElseThrow().endsWith("take some out as coins at the bank counter."), hint.toString())
    }

    @Test
    fun `a refused purchase hands nothing over`() {
        eco.set(wallet, 10 * GOLD)
        eco.running = false
        var delivered = false
        val answer = money.buy(player, gold(5), null) { delivered = true; true }
        assertIs<Answer.Refused>(answer)
        assertIs<Posted.Stopped>(answer.posted)
        assertFalse(delivered)
    }

    @Test
    fun `a purchase the economy refuses is logged with who, how much and why`() {
        val records = mutableListOf<LogRecord>()
        val log = Logger.getAnonymousLogger().apply {
            useParentHandlers = false
            addHandler(object : Handler() {
                override fun publish(record: LogRecord) { records += record }
                override fun flush() {}
                override fun close() {}
            })
        }
        eco.set(wallet, 10 * GOLD)
        eco.running = false
        NpcMoney(eco, eco, eco, log).buy(player, gold(5), null) { true }
        val line = records.single().message
        assertTrue(player.toString() in line && gold(5).longForm() in line && "Stopped" in line, line)
    }

    @Test
    fun `a paid purchase that can't be handed over keeps the cash and wallet money, as on main`() {
        eco.give(player, "money-gold", 2)
        eco.set(wallet, 10 * GOLD)
        var onCard: Boolean? = null
        assertEquals(Answer.Undelivered, money.buy(player, gold(5), null) { onCard = it; false })
        assertEquals(false, onCard)
        assertEquals(7 * GOLD, eco.get(wallet))
    }

    @Test
    fun `a card that takes the whole price pays it in whole gold, rounded up, and no money moves`() {
        eco.set(wallet, 10 * GOLD)
        val cards = FakeCards(room = 100)
        val answer = money.buy(player, COIN.amount(5 * GOLD + 1), cards) { true }
        assertEquals(Answer.OnCard("pony", 6), answer)
        assertEquals(6, cards.owed)
        assertEquals(10 * GOLD, eco.get(wallet))
    }

    @Test
    fun `a card purchase that can't be handed over is taken back off the card`() {
        val cards = FakeCards(room = 100)
        var onCard: Boolean? = null
        assertEquals(Answer.Undelivered, money.buy(player, gold(5), cards) { onCard = it; false })
        assertEquals(true, onCard)
        assertEquals(0, cards.owed)
    }

    @Test
    fun `a card without room for all of it leaves the price to cash and wallet`() {
        eco.set(wallet, 10 * GOLD)
        val cards = FakeCards(room = 4)
        assertIs<Answer.Done>(money.buy(player, gold(5), cards) { true })
        assertEquals(0, cards.owed)
        assertEquals(5 * GOLD, eco.get(wallet))
    }

    @Test
    fun `a price in Dragon Coins comes from the player's bank and never goes on a card`() {
        eco.set(bank, 30, DRAGON_COINS)
        val cards = FakeCards(room = 1000)
        assertIs<Answer.Done>(money.buy(player, DRAGON_COINS.amount(20), cards) { true })
        assertEquals(10, eco.get(bank, DRAGON_COINS))
        assertEquals(0, cards.owed)
    }

    @Test
    fun `nothing charges a player who wears no character`() {
        val nobody = UUID.randomUUID()
        val cards = FakeCards(room = 100)
        assertEquals(Answer.NoCharacter, money.buy(nobody, gold(1), cards) { true })
        assertEquals(0, cards.owed)
        assertEquals(Answer.NoCharacter, money.charge(nobody, gold(1)))
    }

    @Test
    fun `a purchase goes to world sneakynpcs buy`() {
        eco.set(wallet, 10 * GOLD)
        money.buy(player, gold(5), null) { true }
        val leg = eco.journal.last().legs().single()
        assertEquals(Account.world("sneakynpcs:buy"), leg.to())
        assertEquals("sneakynpcs:buy", eco.journal.last().reason())
    }

    // ------------------------------------------------------------------ selling

    @Test
    fun `a sale pays the worn character's wallet from the world, then takes the item`() {
        var taken = false
        assertIs<Answer.Done>(money.sell(player, gold(3), till = 10 * GOLD) { taken = true })
        assertTrue(taken)
        assertEquals(3 * GOLD, eco.get(wallet))
        assertEquals(Account.world("sneakynpcs:sell"), eco.journal.last().legs().single().from())
    }

    @Test
    fun `a sale the till can't pay moves nothing and takes nothing`() {
        var taken = false
        assertEquals(Answer.TillShort, money.sell(player, gold(3), till = 2 * GOLD) { taken = true })
        assertFalse(taken)
        assertEquals(0, eco.get(wallet))
    }

    @Test
    fun `a sale the economy refuses keeps the item and the till`() {
        eco.running = false
        var taken = false
        assertIs<Answer.Refused>(money.sell(player, gold(3), till = 10 * GOLD) { taken = true })
        assertFalse(taken)
    }

    // ------------------------------------------------------------------ the bank

    /** The player's clicked stack, as [BankService] moves it: gone with take, back with putBack. */
    private fun putIn(item: String, count: Int, into: Place, by: UUID = player): Answer {
        eco.give(by, item, count)
        val before = eco.cashOf(by)[item]!!
        val answer = money.depositStack(by, item, count, into, take = { eco.give(by, item, -count) }, putBack = { eco.give(by, item, count) })
        assertEquals(if (answer is Answer.Done) before - count else before, eco.cashOf(by)[item])
        return answer
    }

    @Test
    fun `a stack goes into the bank, and the wallet stays as it was`() {
        eco.set(wallet, 5)
        assertIs<Answer.Done>(putIn("money-penny", 30, Place.BANK))
        assertIs<Answer.Done>(putIn("item-goldNote1k", 2, Place.BANK))
        assertEquals(30 + 2000 * GOLD, eco.get(bank))
        assertEquals(5, eco.get(wallet))
        assertTrue(eco.journal.all { it.reason() == NpcMoney.BANK_DEPOSIT && it.by() == Optional.of(player) })
    }

    @Test
    fun `a stack goes into the wallet, and the bank stays as it was`() {
        eco.set(bank, 5)
        assertIs<Answer.Done>(putIn("item-silverNote10k", 1, Place.WALLET))
        assertEquals(10_000 * 50, eco.get(wallet))
        assertEquals(5, eco.get(bank))
        assertEquals(NpcMoney.CASH_TO_WALLET, eco.journal.single().reason())
    }

    @Test
    fun `a stack the economy doesn't take is put back, and nothing is booked`() {
        for (place in Place.entries) {
            eco.running = false
            assertIs<Answer.Refused>(putIn("money-gold", 7, place))
            eco.running = true
            eco.broken = true
            assertIs<Answer.Failed>(putIn("money-gold", 7, place))
            eco.broken = false
        }
        eco.full += bank
        assertIs<Answer.Refused>(putIn("money-gold", 7, Place.BANK))
        assertEquals(0, eco.get(bank))
        assertEquals(0, eco.get(wallet))
        assertTrue(eco.journal.isEmpty())
    }

    @Test
    fun `anything but coins and their notes is never taken`() {
        for (item in listOf("item-goldbar", "item-casinoDollar", "item-curlyCheck")) for (place in Place.entries) {
            assertIs<Answer.Failed>(money.depositStack(player, item, 1, place, take = { error("taken") }, putBack = { error("put back") }))
        }
        assertIs<Answer.Failed>(money.depositStack(player, "money-gold", 0, Place.BANK, take = { error("taken") }, putBack = { error("put back") }))
        assertTrue(eco.journal.isEmpty())
    }

    @Test
    fun `nobody without a character moves cash`() {
        val stranger = UUID.randomUUID()
        eco.present += stranger
        eco.set(Account.bank(stranger), 5 * GOLD)
        for (place in Place.entries) assertEquals(Answer.NoCharacter, putIn("money-gold", 5, place, stranger))
        assertEquals(Answer.NoCharacter, money.withdrawCash(stranger, mapOf("money-gold" to 1)))
        assertEquals(Answer.NoCharacter, money.walletToCash(stranger, mapOf("money-gold" to 1)))
        assertEquals(5 * GOLD, eco.get(Account.bank(stranger)))
    }

    @Test
    fun `a withdrawal the bank covers leaves the wallet alone`() {
        eco.set(bank, 2000 * GOLD)
        eco.set(wallet, 2000 * GOLD)
        val items = mapOf("item-goldNote1k" to 1)
        assertEquals(Answer.Done(items = items), money.withdrawCash(player, items))
        assertEquals(1000 * GOLD, eco.get(bank))
        assertEquals(2000 * GOLD, eco.get(wallet))
        assertEquals(Optional.of(player), eco.journal.single().by())
        assertEquals(NpcMoney.BANK_WITHDRAW, eco.journal.single().reason())
    }

    @Test
    fun `what the bank is short of comes out of the wallet, in one entry`() {
        eco.set(bank, 600 * GOLD)
        eco.set(wallet, 500 * GOLD)
        val items = mapOf("item-goldNote1k" to 1)
        assertEquals(Answer.Done(items = items, fromWallet = gold(400)), money.withdrawCash(player, items))
        assertEquals(0, eco.get(bank))
        assertEquals(100 * GOLD, eco.get(wallet))
        val entry = eco.journal.single()
        assertEquals(1000 * GOLD, entry.legs().sumOf { it.amount().amount() })
        assertTrue(entry.legs().all { it.to() == Account.CASH })
    }

    @Test
    fun `a stack of notes comes out whole, the bank first and the wallet for the rest`() {
        eco.set(bank, 50_000 * GOLD)
        eco.set(wallet, 60_000 * GOLD)
        val items = mapOf("item-goldNote1k" to 99)
        assertEquals(Answer.Done(items = items, fromWallet = gold(49_000)), money.withdrawCash(player, items))
        assertEquals(0, eco.get(bank))
        assertEquals(11_000 * GOLD, eco.get(wallet))
    }

    @Test
    fun `an empty bank leaves it all to the wallet`() {
        eco.set(wallet, 3 * GOLD)
        assertEquals(Answer.Done(items = mapOf("money-gold" to 1), fromWallet = gold(1)), money.withdrawCash(player, mapOf("money-gold" to 1)))
        assertEquals(2 * GOLD, eco.get(wallet))
        assertEquals(0, eco.get(bank))
    }

    @Test
    fun `bank and wallet together too short make no items and keep every penny`() {
        eco.set(bank, 600 * GOLD)
        eco.set(wallet, 300 * GOLD)
        assertEquals(Answer.Short(gold(100)), money.withdrawCash(player, mapOf("item-goldNote1k" to 1)))
        eco.set(wallet, 500 * GOLD)
        eco.running = false
        assertIs<Answer.Refused>(money.withdrawCash(player, mapOf("item-goldNote1k" to 1)))
        assertEquals(600 * GOLD, eco.get(bank))
        assertEquals(500 * GOLD, eco.get(wallet))
        assertTrue(eco.journal.isEmpty())
    }

    @Test
    fun `the wallet pays out only its own money`() {
        eco.set(wallet, 1200 * GOLD)
        eco.set(bank, 5000 * GOLD)
        val items = mapOf("item-goldNote1k" to 1)
        assertEquals(Answer.Done(items = items), money.walletToCash(player, items))
        assertEquals(200 * GOLD, eco.get(wallet))
        assertEquals(Answer.Short(gold(800)), money.walletToCash(player, items))
        assertEquals(200 * GOLD, eco.get(wallet))
        assertEquals(5000 * GOLD, eco.get(bank))
        assertEquals(NpcMoney.WALLET_TO_CASH, eco.journal.single().reason())
    }

    @Test
    fun `a puppeteer's withdrawal uses their own bank and the worn character's wallet`() {
        val owner = UUID.randomUUID()
        val puppeteer = UUID.randomUUID()
        eco.online(puppeteer, character) // wears the owner's character
        eco.present += owner
        eco.set(Account.bank(puppeteer), 5 * GOLD)
        eco.set(Account.bank(owner), 50 * GOLD)
        eco.set(wallet, 4 * GOLD)
        assertIs<Answer.Done>(money.withdrawCash(puppeteer, mapOf("money-gold" to 7)))
        assertEquals(0, eco.get(Account.bank(puppeteer)))
        assertEquals(50 * GOLD, eco.get(Account.bank(owner)))
        assertEquals(2 * GOLD, eco.get(wallet))
    }

    @Test
    fun `the bank shows what it holds of each currency`() {
        eco.set(bank, 7 * GOLD)
        eco.set(bank, 12, MEDALS)
        assertEquals(gold(7), money.bankBalance(player))
        assertEquals(MEDALS.amount(12), money.bankBalance(player, MEDALS))
        assertNull(money.walletBalance(UUID.randomUUID()))
    }

    @Test
    fun `a bank that isn't loaded is unknown, not zero, and meets no requirement`() {
        val joining = UUID.randomUUID()
        eco.wearing[joining] = UUID.randomUUID() // wears a character, accounts not in memory yet
        assertNull(money.bankBalance(joining))
        assertTrue(money.moneyVariableValue(joining, "bankGold")!!.isNaN())
    }

    // ------------------------------------------------------------------ quests

    @Test
    fun `a quest's cash reward is new money from world sneakynpcs quest`() {
        val answer = money.questCash(player, mapOf("money-silver" to 3, "item-goldbar" to 2))
        assertEquals(Answer.Done(items = mapOf("money-silver" to 3, "item-goldbar" to 2)), answer)
        val froms = eco.journal.flatMap { it.legs() }.map { it.from() }.toSet()
        assertEquals(setOf(Account.world("sneakynpcs:quest")), froms)
        assertEquals(setOf(Optional.of(player)), eco.journal.map { it.by() }.toSet())
    }

    @Test
    fun `a quest's cash cost is taken from what the player carries, every currency of it`() {
        eco.give(player, "money-gold", 50)
        eco.give(player, "item-goldbar", 5)
        assertIs<Answer.Done>(money.questCost(player, mapOf("money-gold" to 50, "item-goldbar" to 5)))
        assertTrue(eco.cashOf(player).isEmpty())
        assertTrue(eco.journal.all { e -> e.legs().all { it.to() == Account.world("sneakynpcs:quest-cost") } })
    }

    @Test
    fun `a quest cost the player doesn't carry in full takes nothing`() {
        eco.give(player, "money-gold", 50)
        eco.give(player, "item-goldbar", 4)
        assertIs<Answer.Short>(money.questCost(player, mapOf("money-gold" to 50, "item-goldbar" to 5)))
        assertEquals(4, eco.cashOf(player)["item-goldbar"])
        // the gold went first and came back as wallet money
        assertEquals(50 * GOLD, eco.get(wallet) + eco.carriedValue(player, COIN))
    }

    @Test
    fun `old money variables in quest rewards pay the wallet or the bank`() {
        assertIs<Answer.Done>(money.questVariableReward(player, "bankGold", 2)!!)
        assertIs<Answer.Done>(money.questVariableReward(player, "bankSilver", 3)!!)
        assertIs<Answer.Done>(money.questVariableReward(player, "bankDragonCoin", 100)!!)
        assertIs<Answer.Done>(money.questVariableReward(player, "leaderboardMedals", 1)!!)
        assertEquals(2 * GOLD + 150, eco.get(wallet))
        assertEquals(0, eco.get(bank))
        assertEquals(100, eco.get(bank, DRAGON_COINS))
        assertEquals(1, eco.get(bank, MEDALS))
        assertNull(money.questVariableReward(player, "bankBounty", 50))
    }

    @Test
    fun `a typed money reward pays exactly as the old variable it replaces`() {
        // an amount too large to be money is an answer, not a throw, and pays nothing
        assertIs<Answer.Failed>(money.questReward(player, "gold", Long.MAX_VALUE / 2))
        assertIs<Answer.Done>(money.questReward(player, "gold", 2))
        assertIs<Answer.Done>(money.questReward(player, "dragoncoins", 100))
        assertEquals(2 * GOLD, eco.get(wallet))
        assertEquals(100, eco.get(bank, DRAGON_COINS))
        assertIs<Answer.Done>(money.questVariableReward(player, "bankGold", 2)!!)
        assertIs<Answer.Done>(money.questVariableReward(player, "bankDragonCoin", 100)!!)
        assertEquals(4 * GOLD, eco.get(wallet))
        assertEquals(200, eco.get(bank, DRAGON_COINS))
    }

    @Test
    fun `a shop requirement on an old money variable reads the bank in that unit`() {
        eco.set(bank, 3 * GOLD + 49 * 50)
        assertEquals(3.0, money.moneyVariableValue(player, "bankGold"))
        assertEquals(3 * 50.0 + 49, money.moneyVariableValue(player, "bankSilver"))
        assertNull(money.moneyVariableValue(player, "QuestingAllXP"))
    }

    @Test
    fun `gold bars are cash of their own currency`() {
        assertEquals(GOLD_BARS.amount(1), money.faceValue("item-goldbar"))
        assertNull(money.faceValue("item-holyWrit"))
    }

    @Test
    fun `wallet money moves into the bank and back in any amount, not only whole gold`() {
        eco.set(wallet, 10 * GOLD)
        assertIs<Answer.Done>(money.depositWallet(player, COIN.amount(GOLD + 73)))
        assertEquals(9 * GOLD - 73, eco.get(wallet))
        assertIs<Answer.Done>(money.withdrawToWallet(player, COIN.amount(23)))
        assertEquals(GOLD + 50, eco.get(bank))
        assertEquals(9 * GOLD - 50, eco.get(wallet))
    }

    @Test
    fun `wallet money moves into the bank and back`() {
        eco.set(wallet, 10 * GOLD)
        assertIs<Answer.Done>(money.depositWallet(player, gold(4)))
        assertEquals(6 * GOLD, eco.get(wallet))
        assertEquals(4 * GOLD, eco.get(bank))
        assertIs<Answer.Done>(money.withdrawToWallet(player, gold(1)))
        assertEquals(7 * GOLD, eco.get(wallet))
        assertEquals(3 * GOLD, eco.get(bank))
        assertIs<Answer.Refused>(money.withdrawToWallet(player, gold(4)))
        assertEquals(3 * GOLD, eco.get(bank))
    }

    @Test
    fun `more than the source holds moves nothing between wallet and bank`() {
        eco.set(wallet, 2 * GOLD)
        eco.set(bank, 3 * GOLD)
        assertIs<Answer.Refused>(money.depositWallet(player, gold(3)))
        assertIs<Answer.Refused>(money.withdrawToWallet(player, gold(4)))
        assertEquals(2 * GOLD, eco.get(wallet))
        assertEquals(3 * GOLD, eco.get(bank))
    }
}
