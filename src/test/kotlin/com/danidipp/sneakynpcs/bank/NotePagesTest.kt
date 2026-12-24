package com.danidipp.sneakynpcs.bank

import com.danidipp.sneakynpcs.content.Catalogue
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.COIN
import com.danidipp.sneakynpcs.screens3.Npc3Layout
import com.sneakyeconomy.api.Notes
import com.sneakyeconomy.api.Notes.Moved
import com.sneakyeconomy.api.Notes.Result
import com.sneakyeconomy.api.money.CashItem
import com.sneakyeconomy.api.money.Currency
import com.sneakyeconomy.api.money.Money
import com.sneakyeconomy.api.money.Scope
import java.util.Optional
import java.util.UUID
import java.util.concurrent.CompletableFuture
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotePagesTest {
    private val vegas = kind("spacevegas", "Space Vegas Dollar")
    private val mice = kind("micebucks", "Mice Buck")
    private val unknown = kind("moonrocks", "Moon Rock")
    private val notes = object : Notes {
        override fun kinds() = listOf(vegas, mice, unknown)
        override fun notes(kind: Currency) = when (kind) {
            vegas -> listOf(note("item-casinoDollar1k", vegas, 1_000), note("item-casinoDollar1m", vegas, 1_000_000))
            else -> listOf(note("item-cash25", kind, 25))
        }
        override fun balance(player: UUID, kind: Currency): Optional<Money> = Optional.empty()
        override fun busy(player: UUID) = false
        override fun most(player: UUID, itemId: String) = 0
        override fun putIn(player: UUID, kind: Currency, from: Notes.From): CompletableFuture<Moved> = error("not asked")
        override fun takeOut(player: UUID, itemId: String, count: Int): CompletableFuture<Moved> = error("not asked")
    }

    private fun kind(id: String, name: String) = Currency.single(id, Scope.CHARACTER, name, "${name}s", id)

    private fun note(id: String, kind: Currency, worth: Long) = CashItem(id, kind.amount(worth), false)

    @Test
    fun `each kind the art knows has a page with its notes under their values`() {
        val pages = NoteRules.pages(notes)
        assertEquals(listOf("Space Vegas", "Mice Bucks"), pages.map { it.label })
        assertEquals(listOf(Offer("item-casinoDollar1k", "1k"), Offer("item-casinoDollar1m", "1m")), pages[0].offers)
        for (page in pages) assertNotNull(Npc3Layout.notes[page.currency.id()], page.label)
    }

    @Test
    fun `values are written short`() {
        assertEquals(listOf("1", "25", "500", "1k", "50k", "500k", "5m", "100m", "1500"), listOf<Long>(1, 25, 500, 1_000, 50_000, 500_000, 5_000_000, 100_000_000, 1_500).map(NoteRules::short))
    }

    @Test
    fun `a page says what moved, and nothing about a click that came too soon`() {
        val page = NoteRules.pages(notes)[1]
        fun done(amount: Long) = Moved(Result.DONE, mapOf("item-cash1" to 1), Optional.of(mice.amount(amount)))
        assertEquals(BankOutcome(true, "You put in 1,234 Mice Bucks."), NoteRules.outcome(done(1_234), page, into = true))
        assertEquals(BankOutcome(true, "You took out 1 Mice Buck."), NoteRules.outcome(done(1), page, into = false))
        assertNull(NoteRules.outcome(Moved.nothing(Result.BUSY), page, into = false))
        for (result in Result.entries - Result.DONE - Result.BUSY) {
            assertFalse(assertNotNull(NoteRules.outcome(Moved.nothing(result), page, into = true)).ok)
        }
    }

    @Test
    fun `no price can be in special notes`() {
        val priced = Catalogue.priced(listOf(COIN, vegas, mice), notes.kinds().take(2))
        assertEquals(listOf(COIN), priced)
        assertTrue(vegas !in priced)
    }
}
