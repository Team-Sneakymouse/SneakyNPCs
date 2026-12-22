package com.danidipp.sneakynpcs.content

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.ShopOfferAvailabilityReport
import com.danidipp.sneakynpcs.currentShopDate
import com.google.gson.JsonObject
import java.time.LocalDate
import java.util.concurrent.CompletableFuture

/**
 * What one load did. [failure]: nothing was read, and nothing changed. Otherwise [statuses] has every NPC it read, and
 * [kept] those of them that couldn't be read and still run the version before.
 */
data class LoadReport(
    val everything: Boolean,
    val statuses: List<NpcStatus>,
    val kept: Set<String>,
    val availability: ShopOfferAvailabilityReport,
    val failure: Throwable? = null,
)

/**
 * The server's NPCs, read from the database. [snapshot] is replaced whole, on the main thread. Everything here runs on
 * the main thread, except reading the database and the documents.
 *
 * Loads run one after another: a request that comes during a load waits, and together with others that wait becomes the
 * next one. So a load always reads the database after the one before it, and an older state never replaces a newer one.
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
        fun catalogue(): JsonObject
        /** A new snapshot is in place. */
        fun swapped()
        fun loaded(report: LoadReport)
        fun reportFailed(failure: Throwable)
        fun shopDate(): LocalDate = currentShopDate()
    }

    @Volatile
    var snapshot: NpcSnapshot = NpcSnapshot.EMPTY
        private set

    private var loading = false
    private var everything = false
    private val changed = LinkedHashSet<String>()
    private val waiting = mutableListOf<(LoadReport) -> Unit>()

    /** Reads every NPC again; [done] gets the result of the load that does it. */
    fun loadAll(done: ((LoadReport) -> Unit)? = null) {
        everything = true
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
        val ids = if (everything) null else changed.toSet()
        val done = waiting.toList()
        everything = false
        changed.clear()
        waiting.clear()
        store.read(ids)
            .thenApplyAsync { rows -> rows.map { it to parse(it) } }
            .whenComplete { read, failure -> host.onMain { if (failure != null) failed(ids, failure.cause ?: failure, done) else apply(ids, read, done) } }
    }

    private fun parse(stored: NpcStore.Stored): ParsedNpc = try {
        NpcDocumentParser.parse(stored.id, stored.document)
    } catch (e: RuntimeException) {
        broken(e)
    }

    private fun broken(e: RuntimeException) = ParsedNpc(null, listOf(Problem("", "failed to load: $e")))

    private fun failed(ids: Set<String>?, failure: Throwable, done: List<(LoadReport) -> Unit>) {
        finish(LoadReport(ids == null, emptyList(), emptySet(), ShopOfferAvailabilityReport(host.shopDate()), failure), done)
        if (ids == null) everything = true else changed += ids
        loading = false
        host.retryLater(::next)
    }

    private fun apply(ids: Set<String>?, read: List<Pair<NpcStore.Stored, ParsedNpc>>, done: List<(LoadReport) -> Unit>) {
        val before = snapshot
        val resolver = NpcResolver(things, host.shopDate())
        val npcs = LinkedHashMap<String, NPC>()
        if (ids != null) before.all.filter { it.id !in ids }.associateByTo(npcs) { it.id }
        val statuses = mutableListOf<NpcStatus>()
        val kept = mutableSetOf<String>()
        val offers = mutableListOf<ShopOfferAvailabilityReport>()
        for ((stored, parsed) in read) {
            var problems = parsed.problems
            val resolved = try {
                parsed.document?.let { resolver.resolve(stored.id, it) }
            } catch (e: RuntimeException) {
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
        host.swapped()
        finish(LoadReport(ids == null, statuses, kept, ShopOfferAvailabilityReport.merge(host.shopDate(), offers)), done)
        val written = try {
            report(ids, statuses)
        } catch (e: RuntimeException) {
            CompletableFuture.failedFuture<Unit>(e)
        }
        written.whenComplete { _, failure ->
            host.onMain {
                if (failure != null) host.reportFailed(failure.cause ?: failure)
                loading = false
                next()
            }
        }
    }

    private fun finish(report: LoadReport, done: List<(LoadReport) -> Unit>) {
        host.loaded(report)
        done.forEach { it(report) }
    }

    /** Written before the next load starts, so the statuses of an older load never replace newer ones either. */
    private fun report(ids: Set<String>?, statuses: List<NpcStatus>): CompletableFuture<*> {
        val server = host.reportsAs ?: return CompletableFuture.completedFuture(null)
        val written = store.report(server, ids, statuses)
        if (ids != null) return written
        val catalogue = host.catalogue()
        return written.thenCompose { store.catalogue(server, catalogue) }
    }
}
