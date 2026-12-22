package com.danidipp.sneakynpcs.content

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.ShopOfferAvailabilityReport
import com.danidipp.sneakynpcs.currentShopDate
import com.google.gson.JsonObject
import java.time.LocalDate
import java.util.concurrent.CompletableFuture

/**
 * What one load did. [failure]: nothing changed, and when [retries] it is tried again. Otherwise [statuses] has every NPC
 * it read, and [kept] those of them that couldn't be read and still run the version before.
 */
data class LoadReport(
    val everything: Boolean,
    val statuses: List<NpcStatus>,
    val kept: Set<String>,
    val availability: ShopOfferAvailabilityReport,
    val failure: Throwable? = null,
    val retries: Boolean = false,
)

/**
 * The server's NPCs, read from the database. [snapshot] is replaced whole, on the main thread. Everything here runs on
 * the main thread, except reading the database and the documents.
 *
 * Loads run one after another: a request that comes during a load waits, and together with others that wait becomes the
 * next one. So a load always reads the database after the one before it, and an older state never replaces a newer one.
 * Whatever goes wrong in a load, it ends, says so, answers who waits for it and lets the next one start.
 */
class NpcContent(
    private val store: NpcStore,
    private val things: ServerThings,
    private val host: Host,
) {
    interface Host {
        /** The id this server reports under, or null on a server that only reads. */
        val reportsAs: String?
        fun onMain(task: () -> Unit)
        /** Runs [task] on the main thread after a while, to try a failed load again. */
        fun retryLater(task: () -> Unit)
        /** What the server has now, for editors. Slow, so only asked for when it may have changed. */
        fun catalogue(): JsonObject
        fun loaded(report: LoadReport)
        /** [what] failed, and the NPCs work without it. */
        fun trouble(what: String, failure: Throwable)
        fun shopDate(): LocalDate = currentShopDate()
    }

    @Volatile
    var snapshot: NpcSnapshot = NpcSnapshot.EMPTY
        private set

    /** What one load reads ([ids], or everything when null) and who waits for it. */
    private class Load(val ids: Set<String>?, val waiting: List<(LoadReport) -> Unit>)

    private var loading = false
    private var everything = false
    private val changed = LinkedHashSet<String>()
    private val waiting = mutableListOf<(LoadReport) -> Unit>()
    /** The catalogue wasn't written since the server's things may have changed. */
    private var catalogueDue = true

    /**
     * Reads every NPC again; [done] gets the result of the load that does it. [thingsChanged]: the server's items, spells
     * or variables may be others now.
     */
    fun loadAll(thingsChanged: Boolean = false, done: ((LoadReport) -> Unit)? = null) {
        everything = true
        catalogueDue = catalogueDue || thingsChanged
        done?.let(waiting::add)
        next()
    }

    /** Reads one NPC again. */
    fun load(id: String) {
        changed += id
        next()
    }

    private fun next() {
        if (loading || (!everything && changed.isEmpty())) return
        loading = true
        val load = Load(if (everything) null else changed.toSet(), waiting.toList())
        everything = false
        changed.clear()
        waiting.clear()
        future { store.read(load.ids) }
            .thenApplyAsync { rows -> rows.map { it to parse(it) } }
            .whenComplete { read, failure -> host.onMain { if (failure != null) unread(load, failure.cause ?: failure) else finish(load, read) } }
    }

    private fun parse(stored: NpcStore.Stored): ParsedNpc = try {
        NpcDocumentParser.parse(stored.id, stored.document)
    } catch (e: Throwable) { // also an Error, such as a document nested too deep: only this NPC is broken
        broken(e)
    }

    private fun broken(e: Throwable) = ParsedNpc(null, listOf(Problem("", "failed to load: $e")))

    /** The database didn't answer: the same is read again later, or now when more was asked for meanwhile. */
    private fun unread(load: Load, failure: Throwable) {
        answer(load, failed(load, failure, retries = true))
        val more = everything || changed.isNotEmpty()
        if (load.ids == null) everything = true else changed += load.ids
        loading = false
        if (more) next() else host.retryLater(::next)
    }

    private fun finish(load: Load, read: List<Pair<NpcStore.Stored, ParsedNpc>>) {
        val report = try {
            swap(load, read)
        } catch (e: Throwable) {
            failed(load, e, retries = false)
        }
        answer(load, report)
        val written = if (report.failure == null) write(load, report.statuses) else CompletableFuture.completedFuture(null)
        // the next load starts after this one's statuses are written, so older ones never replace newer ones either
        written.whenComplete { _, _ ->
            host.onMain {
                loading = false
                next()
            }
        }
    }

    private fun failed(load: Load, failure: Throwable, retries: Boolean) =
        LoadReport(load.ids == null, emptyList(), emptySet(), ShopOfferAvailabilityReport(currentShopDate()), failure, retries)

    /** Puts what was read into a new [snapshot]. */
    private fun swap(load: Load, read: List<Pair<NpcStore.Stored, ParsedNpc>>): LoadReport {
        val before = snapshot
        val shopDate = host.shopDate()
        val resolver = NpcResolver(things, shopDate)
        val npcs = LinkedHashMap<String, NPC>()
        if (load.ids != null) before.all.filter { it.id !in load.ids }.associateByTo(npcs) { it.id }
        val statuses = mutableListOf<NpcStatus>()
        val kept = mutableSetOf<String>()
        val offers = mutableListOf<ShopOfferAvailabilityReport>()
        for ((stored, parsed) in read) {
            var problems = parsed.problems
            val resolved = try {
                parsed.document?.let { resolver.resolve(stored.id, it) }
            } catch (e: Throwable) {
                problems = broken(e).problems
                null
            }
            if (resolved != null) {
                problems = problems + resolved.problems
                npcs[stored.id] = resolved.npc
                offers += resolved.availability
            } else {
                before[stored.id]?.let {
                    npcs[stored.id] = it
                    kept += stored.id
                }
            }
            statuses += NpcStatus(stored.id, stored.revision, resolved != null, problems)
        }
        snapshot = NpcSnapshot(npcs.values)
        return LoadReport(load.ids == null, statuses, kept, ShopOfferAvailabilityReport.merge(shopDate, offers))
    }

    private fun answer(load: Load, report: LoadReport) {
        attempt("Reporting a load of the NPCs") { host.loaded(report) }
        for (done in load.waiting) attempt("Answering a reload of the NPCs") { done(report) }
    }

    /** Writes npc_status and, when due, the catalogue. Never fails: trouble is reported. */
    private fun write(load: Load, statuses: List<NpcStatus>): CompletableFuture<*> {
        val server = host.reportsAs ?: return CompletableFuture.completedFuture(null)
        val reported = reported("Writing npc_status", future { store.report(server, load.ids, statuses) }) {}
        if (load.ids != null || !catalogueDue) return reported
        // false before it is built: a change from now on makes it due again
        catalogueDue = false
        val catalogue = future { CompletableFuture.completedFuture(host.catalogue()) }.thenCompose { store.catalogue(server, it) }
        return CompletableFuture.allOf(reported, reported("Writing the catalogue", catalogue) { catalogueDue = true })
    }

    /** [work], completing normally either way; its failure is reported and [failed] runs, on the main thread. */
    private fun reported(what: String, work: CompletableFuture<*>, failed: () -> Unit): CompletableFuture<*> = work.handle { _, failure ->
        if (failure != null) host.onMain {
            failed()
            attempt(what) { throw failure.cause ?: failure }
        }
    }

    private fun attempt(what: String, task: () -> Unit) {
        try {
            task()
        } catch (e: Throwable) {
            runCatching { host.trouble(what, e) }
        }
    }

    private fun <T> future(start: () -> CompletableFuture<T>): CompletableFuture<T> = try {
        start()
    } catch (e: Throwable) {
        CompletableFuture.failedFuture(e)
    }
}
