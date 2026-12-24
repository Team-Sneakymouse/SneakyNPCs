package com.danidipp.sneakynpcs.bank

import com.sneakyeconomy.api.Notes
import com.sneakyeconomy.api.Notes.Moved
import com.sneakyeconomy.api.money.Currency
import com.sneakyeconomy.api.money.Money
import com.sneakyitems.api.SneakyItemsAPI
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.util.Locale
import java.util.concurrent.CompletableFuture

/** The page of one kind of special notes. [shown]: the note that stands for it on its tab. */
data class NotePage(val currency: Currency, val label: String, val shown: String, val offers: List<Offer>)

/** The fixed rules and words of the wallet's pages of special notes. The kinds and what a note is worth are the economy's. */
object NoteRules {
    /** The economy's kind -> its short name and the note on its tab, the one tools/npc3_art.py draws large (NOTE_KINDS). */
    private val LOOKS = mapOf(
        "spacevegas" to ("Space Vegas" to "item-casinoDollar1k"),
        "lacka" to ("Lacka" to "item-lackaDollar1k"),
        "princess" to ("Princess" to "item-princessDollar100k"),
        "micebucks" to ("Mice Bucks" to "item-cash100"),
        "radical" to ("Radical" to "item-radicalDollar5m"),
    )

    /** The pages in the economy's order. A kind the art has no picture of has no page. */
    fun pages(notes: Notes): List<NotePage> = notes.kinds().mapNotNull { kind ->
        val (label, shown) = LOOKS[kind.id()] ?: return@mapNotNull null
        NotePage(kind, label, shown, notes.notes(kind).map { Offer(it.itemId(), short(it.value().amount())) })
    }

    /** A note's value as its heading: "25", "500", "10k", "100m". */
    fun short(value: Long): String = when {
        value >= 1_000_000 && value % 1_000_000 == 0L -> "${value / 1_000_000}m"
        value >= 1_000 && value % 1_000 == 0L -> "${value / 1_000}k"
        else -> value.toString()
    }

    fun number(amount: Long): String = String.format(Locale.ROOT, "%,d", amount)

    /** "1,000 Space Vegas Dollars", "1 Mice Buck". */
    fun words(money: Money): String =
        number(money.amount()) + " " + if (money.amount() == 1L) money.currency().base().singular() else money.currency().name()

    /**
     * What the page says about a move; null when there is nothing to say: a click while the last move is still being
     * saved. [into]: whether notes were put in.
     */
    fun outcome(moved: Moved, page: NotePage, into: Boolean): BankOutcome? = when (moved.result()) {
        Notes.Result.DONE -> BankOutcome(true, "You ${if (into) "put in" else "took out"} ${words(moved.worth().orElseThrow())}.")
        Notes.Result.BUSY -> null
        Notes.Result.NOTHING -> BankOutcome(false, "No ${page.currency.name()} there.")
        Notes.Result.SHORT -> BankOutcome(false, "You haven't put in that much.")
        Notes.Result.NO_ROOM -> BankOutcome(false, "Your inventory is full.")
        Notes.Result.NO_CHARACTER -> BankOutcome(false, BankService.NO_CHARACTER)
        Notes.Result.CLOSED -> BankOutcome(false, "The economy is closed, try again soon.")
    }
}

/**
 * Special notes in and out of the worn character's wallet, through SneakyEconomy's [Notes]. Main thread. The answers
 * arrive on it a few ticks later, once the notes are safe; the economy moves the items itself.
 */
class NoteService(private val notes: Notes, private val log: (player: Player, removed: List<ItemStack>, added: List<ItemStack>) -> Unit) {
    val pages: List<NotePage> = NoteRules.pages(notes)

    /** Null while the player wears no character or it isn't loaded yet. */
    fun balance(player: Player, page: NotePage): Money? = notes.balance(player.uniqueId, page.currency).orElse(null)

    /** What [count] of note [itemId] come to. */
    fun worth(page: NotePage, itemId: String, count: Int): Money =
        notes.notes(page.currency).first { it.itemId() == itemId }.value().times(count.toLong())

    /** How many of a note a shift-click takes out now: at least one, so that a click that can't be met is refused for its reason. */
    fun stackSize(player: Player, itemId: String): Int = notes.most(player.uniqueId, itemId).coerceAtLeast(1)

    fun putIn(player: Player, page: NotePage, from: Notes.From): CompletableFuture<Moved> =
        notes.putIn(player.uniqueId, page.currency, from).thenApply { it.also { log(player, stacks(it), emptyList()) } }

    fun takeOut(player: Player, itemId: String, stack: Boolean): CompletableFuture<Moved> =
        notes.takeOut(player.uniqueId, itemId, if (stack) stackSize(player, itemId) else 1).thenApply { it.also { log(player, emptyList(), stacks(it)) } }

    private fun stacks(moved: Moved): List<ItemStack> = moved.notes().flatMap { (itemId, count) ->
        val note = SneakyItemsAPI.getItemStack(itemId) ?: return@flatMap emptyList()
        generateSequence(count) { it - note.maxStackSize }.takeWhile { it > 0 }.map { note.asQuantity(minOf(it, note.maxStackSize)) }.toList()
    }
}
