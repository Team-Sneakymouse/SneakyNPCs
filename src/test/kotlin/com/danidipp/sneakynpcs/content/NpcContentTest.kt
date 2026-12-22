package com.danidipp.sneakynpcs.content

import com.google.gson.JsonObject
import com.sneakydb.SneakyDBApi
import java.time.LocalDate
import java.util.concurrent.CompletableFuture
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame

/** Loading from a real PostgreSQL: what replaces what, in which order, and what is reported. */
class NpcContentTest {
    private val main = LinkedBlockingQueue<() -> Unit>()
    private val retries = mutableListOf<() -> Unit>()
    private val reports = mutableListOf<LoadReport>()
    private val db = GatedDatabase()
    private var server: String? = "dev-main"
    private var has: () -> String = { "a" }
    private var catalogues = 0
    private var loaded: (LoadReport) -> Unit = { reports += it }
    private val troubles = mutableListOf<String>()

    private val host = object : NpcContent.Host {
        override val reportsAs get() = server
        override fun onMain(task: () -> Unit) = main.put(task)
        override fun retryLater(task: () -> Unit) { retries += task }
        override fun catalogue(): JsonObject = JsonObject().apply {
            catalogues++
            addProperty("is", has())
        }
        override fun loaded(report: LoadReport) = loaded.invoke(report)
        override fun trouble(what: String, failure: Throwable) { troubles += "$what: $failure" }
        override fun shopDate(): LocalDate = shopDate.invoke()
    }
    private var shopDate: () -> LocalDate = { LocalDate.of(2026, 12, 23) }
    private var breaks: Throwable? = null
    private val fake = FakeThings(missing = setOf("ghost"))
    private val things = object : ServerThings by fake {
        override fun item(id: String) = if (id == "bomb") throw breaks!! else fake.item(id)
    }
    private val content = NpcContent(NpcStore(db), things, host)

    /** SneakyDB, except that the answer to a read can be held back, or fail. */
    private class GatedDatabase : SneakyDBApi by TestDatabase {
        var reads = 0
        var gate: CompletableFuture<Unit> = CompletableFuture.completedFuture(Unit)
        override fun query(sql: String, parameters: List<*>): CompletableFuture<List<Map<String, Any?>>> {
            reads++
            val rows = TestDatabase.query(sql, parameters)
            return gate.thenCompose { rows }
        }
    }

    @BeforeTest
    fun empty() {
        TestDatabase.clear()
    }

    /** Runs what the main thread is given until nothing comes any more. */
    private fun settle() {
        while (true) (main.poll(300, TimeUnit.MILLISECONDS) ?: return)()
    }

    private fun document(name: String, item: String = "hat") =
        """{"format": 1, "name": "$name", "style": "x", "rows": [{"type": "shop", "id": "shop", "offers": [{"id": "shop/a", "item": "$item"}]}]}"""

    private fun names() = content.snapshot.all.map { it.name }
    private fun statuses() = TestDatabase.query("select npc_id, revision, loaded, problems::text as problems from sneakynpcs.npc_status where server = 'dev-main' order by npc_id", listOf<Any>()).join()

    @Test
    fun `everything is loaded, and then only the NPC that changed`() {
        val (_, carl) = TestDatabase.save("Carl", document("Carl"))
        TestDatabase.save("Jimmy", document("Jimmy"))
        content.loadAll()
        settle()
        assertEquals(listOf("Carl", "Jimmy"), names())

        val jimmy = content.snapshot["Jimmy"]
        TestDatabase.save("Carl", document("Carl the Kobold"), carl)
        content.load("Carl")
        settle()
        assertEquals(listOf("Carl the Kobold", "Jimmy"), names())
        assertSame(jimmy, content.snapshot["Jimmy"])
        assertEquals(listOf(true, false), reports.map { it.everything })
    }

    @Test
    fun `a deleted NPC goes away, with its status`() {
        val (_, carl) = TestDatabase.save("Carl", document("Carl"))
        content.loadAll()
        settle()
        TestDatabase.query("select * from sneakynpcs.delete_npc('Carl', ?, 'gone', 'test')", listOf(carl)).join()
        content.load("Carl")
        settle()
        assertEquals(emptyList(), names())
        assertEquals(emptyList(), statuses())
    }

    @Test
    fun `a broken document keeps the version before, or opens nothing when there is none`() {
        val (_, carl) = TestDatabase.save("Carl", document("Carl"))
        TestDatabase.save("Jimmy", """{"format": 1, "rows": []}""")
        content.loadAll()
        settle()
        assertEquals(listOf("Carl"), names())

        val (_, broken) = TestDatabase.save("Carl", """{"format": 1, "rows": [], "name": "Carl"}""", carl)
        content.load("Carl")
        settle()
        assertEquals(listOf("Carl"), names())
        assertEquals(setOf("Carl"), reports.last().kept)
        val status = statuses().first()
        assertEquals(listOf<Any?>("Carl", broken, false, """[{"path": "style", "message": "is required"}]"""), status.values.toList())
    }

    @Test
    fun `a server reports each NPC it loaded and its catalogue, others only read`() {
        TestDatabase.save("Carl", document("Carl", item = "ghost"))
        server = null
        content.loadAll()
        settle()
        assertEquals(emptyList(), statuses())

        server = "dev-main"
        content.loadAll()
        settle()
        val status = statuses().single()
        assertEquals(true, status["loaded"])
        assertEquals("""[{"path": "rows[0].offers[0].item", "message": "unknown item 'ghost'; the offer is left out"}]""", status["problems"])

        fun stored() = TestDatabase.query("select document->>'is' as is, updated_at from sneakynpcs.catalogue where server = 'dev-main'", listOf<Any>()).join().single()
        val first = stored()
        content.loadAll(thingsChanged = true)
        settle()
        assertEquals(first, stored())
        has = { "b" }
        content.loadAll(thingsChanged = true)
        settle()
        assertEquals("b", stored()["is"])
    }

    @Test
    fun `the catalogue is built on the first load and when the server's things changed, not on a reconnect`() {
        repeat(3) {
            content.loadAll()
            settle()
        }
        assertEquals(1, catalogues)
        content.loadAll(thingsChanged = true)
        content.load("Carl")
        settle()
        assertEquals(2, catalogues)
    }

    @Test
    fun `a catalogue that can't be built, even for an Error, costs nothing else and is tried at the next load`() {
        TestDatabase.save("Carl", document("Carl"))
        has = { throw NoSuchMethodError("definitionNames") }
        var done: LoadReport? = null
        content.loadAll { done = it }
        settle()
        assertEquals(listOf("Carl"), names())
        assertEquals(1, assertNotNull(done).statuses.size)
        assertEquals(1, statuses().size)
        assertEquals(listOf("Writing the catalogue: java.lang.NoSuchMethodError: definitionNames"), troubles)

        has = { "a" }
        content.loadAll()
        settle()
        assertEquals(2, catalogues)
        assertEquals(1, troubles.size)
    }

    @Test
    fun `an Error in one NPC breaks only that one`() {
        TestDatabase.save("Bomb", document("Bomb", item = "bomb"))
        TestDatabase.save("Carl", document("Carl"))
        breaks = NoClassDefFoundError("SomeItem")
        content.loadAll()
        settle()
        assertEquals(listOf("Carl"), names())
        assertEquals("failed to load: java.lang.NoClassDefFoundError: SomeItem", reports.single().statuses.single { !it.loaded }.problems.single().message)
    }

    @Test
    fun `whatever breaks a load, everyone who waits is answered and the next one runs`() {
        TestDatabase.save("Carl", document("Carl"))
        val answers = mutableListOf<String?>()
        shopDate = { throw NoSuchMethodError("shopDate") }
        loaded = { throw IllegalStateException("console") }
        content.loadAll { answers += it.failure?.message; error("sender gone") }
        content.loadAll { answers += it.failure?.message }
        settle()
        assertEquals(listOf<String?>("shopDate", "shopDate"), answers)
        assertEquals(emptyList(), names())
        assertEquals(emptyList(), retries)

        shopDate = { LocalDate.of(2026, 12, 23) }
        content.loadAll { answers += it.failure?.message }
        settle()
        assertEquals(null, answers.last())
        assertEquals(3, answers.size)
        assertEquals(listOf("Carl"), names())
    }

    @Test
    fun `requests during a load wait for it and become one load after it, so nothing older comes last`() {
        val (_, first) = TestDatabase.save("Carl", document("old"))
        val gate = CompletableFuture<Unit>()
        db.gate = gate
        content.loadAll() // has read "old", but its answer is slow
        TestDatabase.save("Carl", document("new"), first)
        db.gate = CompletableFuture.completedFuture(Unit)
        var done: LoadReport? = null
        content.load("Carl")
        content.load("Carl")
        content.loadAll { done = it }
        settle()
        assertEquals(1, db.reads)
        assertEquals(emptyList(), names())

        gate.complete(Unit)
        settle()
        assertEquals(2, db.reads)
        assertEquals(listOf("new"), names())
        assertEquals(1, assertNotNull(done).statuses.size)
    }

    @Test
    fun `a load that fails changes nothing and is tried again`() {
        TestDatabase.save("Carl", document("Carl"))
        content.loadAll()
        settle()
        db.gate = CompletableFuture.failedFuture(IllegalStateException("no database"))
        var done: LoadReport? = null
        content.loadAll { done = it }
        settle()
        assertEquals("no database" to true, assertNotNull(done).let { it.failure?.message to it.retries })
        assertEquals(listOf("Carl"), names())

        TestDatabase.save("Jimmy", document("Jimmy"))
        db.gate = CompletableFuture.completedFuture(Unit)
        retries.single()()
        settle()
        assertEquals(listOf("Carl", "Jimmy"), names())
    }
}
