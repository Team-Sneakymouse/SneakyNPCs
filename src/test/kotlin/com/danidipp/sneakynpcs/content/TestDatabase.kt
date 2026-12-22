package com.danidipp.sneakynpcs.content

import com.sneakydb.SneakyDBApi
import com.sneakydb.SneakyDBTransaction
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import java.io.File
import java.sql.Connection
import java.sql.PreparedStatement
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.function.Function

/**
 * A PostgreSQL that lives for the test run, with the plugin's migrations applied to an empty database in order, each in
 * its own transaction. It stands in for SneakyDB with the same binding and row shape, running calls on the caller's
 * thread; calls at the same time are on connections of their own.
 */
internal object TestDatabase : SneakyDBApi {
    private val postgres: EmbeddedPostgres = EmbeddedPostgres.builder().start().also { server ->
        Runtime.getRuntime().addShutdownHook(Thread { runCatching { server.close() } })
    }

    init {
        connect().use { connection ->
            connection.createStatement().use { it.execute("create schema sneakynpcs") } // the operator's step
            connection.autoCommit = false
            val scripts = File(javaClass.getResource("/db/migrations")!!.toURI()).listFiles()!!.sorted()
            scripts.forEachIndexed { i, script ->
                check(script.name.matches(Regex("V0*${i + 1}__[A-Za-z0-9_-]+\\.sql"))) { "script ${i + 1} is named ${script.name}" }
                connection.createStatement().use { it.execute(script.readText()) }
                connection.commit()
            }
        }
    }

    fun connect(): Connection = postgres.postgresDatabase.connection

    /** Empties the plugin's tables. */
    fun clear(): TestDatabase = apply {
        execute("truncate sneakynpcs.npcs, sneakynpcs.npc_revisions, sneakynpcs.npc_status, sneakynpcs.catalogue restart identity", listOf<Any>()).join()
    }

    fun save(id: String, document: String, expected: Long? = null, comment: String = "test", editor: String = "test"): Pair<String, Long?> =
        query("select * from sneakynpcs.save_npc(?, ?::jsonb, ?::bigint, ?, ?)", listOf(id, document, expected, comment, editor)).join().single()
            .let { it["status"] as String to it["npc_revision"] as Long? }

    override fun query(sql: String, parameters: List<*>): CompletableFuture<List<Map<String, Any?>>> = transaction { it.query(sql, parameters) }

    override fun execute(sql: String, parameters: List<*>): CompletableFuture<Int> = transaction { it.execute(sql, parameters) }

    private val idle = ConcurrentLinkedQueue<Connection>()

    override fun <T> transaction(work: Function<SneakyDBTransaction, T>): CompletableFuture<T> {
        val connection = idle.poll() ?: connect().apply { autoCommit = false }
        return try {
            val result = work.apply(On(connection))
            connection.commit()
            CompletableFuture.completedFuture(result)
        } catch (failure: Exception) {
            connection.rollback()
            CompletableFuture.failedFuture(failure)
        } finally {
            idle += connection
        }
    }

    private class On(private val connection: Connection) : SneakyDBTransaction {
        override fun query(sql: String, parameters: List<*>): List<Map<String, Any?>> = bind(sql, parameters).use { statement ->
            statement.executeQuery().use { rows ->
                buildList {
                    while (rows.next()) add((1..rows.metaData.columnCount).associate { rows.metaData.getColumnLabel(it) to rows.getObject(it) })
                }
            }
        }

        override fun execute(sql: String, parameters: List<*>): Int = bind(sql, parameters).use { it.executeUpdate() }

        private fun bind(sql: String, parameters: List<*>): PreparedStatement = connection.prepareStatement(sql).also { statement ->
            parameters.forEachIndexed { i, value -> statement.setObject(i + 1, value) }
        }
    }

    override fun whenReady(): CompletableFuture<Void> = CompletableFuture.completedFuture(null)
    override fun isAvailable() = true
}
