package com.danidipp.sneakynpcs.content

import org.postgresql.PGConnection
import java.sql.SQLException
import java.util.concurrent.CompletionException
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The migration's tables and functions, on a real PostgreSQL. */
class MigrationTest {
    private val db = TestDatabase
    private fun document(name: String) = """{"format": 1, "name": "$name", "style": "x", "rows": []}"""

    @BeforeTest
    fun empty() {
        db.clear()
    }

    private fun delete(id: String, expected: Long?) =
        db.query("select * from sneakynpcs.delete_npc(?, ?::bigint, 'gone', 'test')", listOf(id, expected)).join().single()
            .let { it["status"] as String to it["npc_revision"] as Long? }

    private fun history(id: String) = db.query("select document::text as d from sneakynpcs.npc_revisions where npc_id = ? order by id", listOf(id)).join().map { it["d"] }

    @Test
    fun `a save stores the document and its history, and a save of the same document changes nothing`() {
        val (created, first) = db.save("Carl", document("Carl"))
        assertEquals("ok", created)
        assertEquals("unchanged" to first, db.save("Carl", """{"rows": [], "style": "x", "name": "Carl", "format": 1}""", first))
        val (updated, second) = db.save("Carl", document("Carl the Kobold"), first)
        assertEquals("ok", updated)
        assertTrue(second!! > first!!)
        assertEquals(2, history("Carl").size)
        assertEquals(second, db.query("select revision from sneakynpcs.npcs where id = 'Carl'", listOf<Any>()).join().single()["revision"])
    }

    @Test
    fun `a save from an old revision is a conflict and stores nothing`() {
        val (_, first) = db.save("Carl", document("a"))
        val (_, second) = db.save("Carl", document("b"), first)
        assertEquals("conflict" to second, db.save("Carl", document("c"), first))
        assertEquals("conflict" to second, db.save("Carl", document("c"), null))
        assertEquals("conflict" to null, db.save("Nobody", document("c"), 5))
        assertEquals(2, history("Carl").size)
        assertEquals(0, history("Nobody").size)
    }

    @Test
    fun `an id that differs only in case is a conflict`() {
        val (_, first) = db.save("Carl", document("a"))
        assertEquals("conflict" to first, db.save("carl", document("b"), null))
        assertEquals("conflict" to first, db.save("carl", document("b"), first))
    }

    @Test
    fun `a delete keeps the history and the NPC can come back`() {
        val (_, first) = db.save("Carl", document("a"))
        assertEquals("conflict" to first, delete("Carl", first!! + 1))
        assertEquals("conflict" to null, delete("Nobody", 1))
        val (status, gone) = delete("Carl", first)
        assertEquals("ok", status)
        assertTrue(gone!! > first)
        assertNull(history("Carl").last())
        assertEquals("ok", db.save("Carl", document("a"), null).first)
    }

    @Test
    fun `bad arguments are refused`() {
        fun refused(save: () -> Unit) {
            val failure = assertFailsWith<CompletionException> { save() }.cause as SQLException
            assertEquals("22023", failure.sqlState, failure.message)
        }
        refused { db.save("Mr. Chapeau", document("a")) }
        refused { db.save("", document("a")) }
        refused { db.save("Carl", "[]") }
        refused { db.save("Carl", """{"format": 2, "rows": []}""") }
        refused { db.save("Carl", """{"format": 1}""") }
        refused { db.save("Carl", document("a"), comment = " ") }
        refused { db.save("Carl", document("a"), comment = "x".repeat(201)) }
        refused { db.save("Carl", document("a"), editor = "") }
        assertEquals(0, history("Carl").size)
    }

    @Test
    fun `a save and a delete notify with the NPC's id, a refused save doesn't`() {
        db.connect().use { listener ->
            listener.createStatement().use { it.execute("listen sneakynpcs") }
            val (_, revision) = db.save("Carl", document("a"))
            db.save("Carl", document("a"), revision)
            db.save("Carl", document("b"), null)
            delete("Carl", revision)
            assertEquals(listOf("Carl", "Carl"), listener.unwrap(PGConnection::class.java).getNotifications(1000).map { it.parameter })
        }
    }
}
