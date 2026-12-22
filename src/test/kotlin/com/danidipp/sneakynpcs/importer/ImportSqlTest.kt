package com.danidipp.sneakynpcs.importer

import com.danidipp.sneakynpcs.content.TestDatabase
import java.sql.SQLException
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ImportSqlTest {
    private val documents = mapOf(
        "Carl" to """{"format": 1, "name": "Carl's \"$1\" \\ ${'$'}${'$'}", "style": "carl", "rows": []}""",
        "Jimmy" to """{"format": 1, "name": "Jimmy", "style": "jimmy", "rows": []}""",
    )

    @BeforeTest
    fun empty() { TestDatabase.clear() }

    /** What psql does, except for its own \set line. */
    private fun run(sql: String) = TestDatabase.connect().use { connection ->
        connection.createStatement().use { it.execute(sql.lines().filterNot { line -> line.startsWith("\\") }.joinToString("\n")) }
    }
    private fun names() = TestDatabase.query("select id, document->>'name' as name from sneakynpcs.npcs order by id", listOf<Any>()).join().map { it["id"] to it["name"] }

    @Test
    fun `stores every NPC once, and refuses a database that has any`() {
        run(importSql(documents, "dev-main"))
        assertEquals(listOf<Pair<Any?, Any?>>("Carl" to "Carl's \"$1\" \\ $$", "Jimmy" to "Jimmy"), names())
        val again = assertFailsWith<SQLException> { run(importSql(mapOf("Rob" to documents.getValue("Jimmy")), "dev-main")) }
        assertTrue("already has NPCs" in again.message!!)
        assertEquals(2, names().size)
    }

    @Test
    fun `one that can't be stored stops all`() {
        assertFailsWith<SQLException> { run(importSql(documents + ("Zed" to """{"format": 2}"""), "dev-main")) }
        assertEquals(emptyList(), names())
    }
}
