package com.danidipp.sneakynpcs.importer

import com.google.gson.JsonObject
import com.sneakydb.SneakyDBApi
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.logging.Logger

/**
 * TEMPORARY: fills an empty database once with the NPCs of the server's old files ([folder], left as they are) and of the
 * jar, on a main server ([server] is null on the others). Delete this package, its call in SneakyNPCs.kt, its tests and `src/main/resources/import` when Live has done it.
 */
class NpcImport(private val db: SneakyDBApi, private val folder: File, private val server: String?, private val log: Logger) {

    /** Completes when there is nothing (more) to import; fails when the import did, with nothing stored. Can run again. */
    fun run(): CompletableFuture<Unit> = db.query(ANY, emptyList<Any>()).thenComposeAsync { rows ->
        if (rows.single()["found"] == true) return@thenComposeAsync CompletableFuture.completedFuture(Unit)
        if (server == null) {
            log.info("The database has no NPCs yet. This isn't a main server, so it doesn't import the old files; it gets the NPCs once a main server has.")
            return@thenComposeAsync CompletableFuture.completedFuture(Unit)
        }
        val files = files()
        if (files.isEmpty()) {
            log.warning("The database has no NPCs, and neither does $folder.")
            return@thenComposeAsync CompletableFuture.completedFuture(Unit)
        }
        val converted = OldNpcConverter.convert(files)
        converted.remarks.forEach { log.warning("NPC import: $it") }
        converted.leftOut.forEach { (id, why) -> log.severe("NPC import: '$id' is LEFT OUT, it can't be read: $why") }
        store(converted.documents).thenApply { stored ->
            if (stored) log.info("NPC import: stored ${converted.documents.size} NPCs from ${files.size} files and the jar; left out ${converted.leftOut.size}. The files are no longer read.")
            else log.info("NPC import: another server has filled the database meanwhile.")
        }
    }

    private fun files(): Map<String, String> =
        folder.listFiles { file -> file.isFile && file.extension.lowercase() in setOf("yml", "yaml") }.orEmpty()
            // the sample that this plugin used to write into an empty folder
            .filterNot { it.nameWithoutExtension == "ExampleNPC" }
            .associate { it.nameWithoutExtension to it.readText() }

    /** All of them or none. False when the database isn't empty after all. */
    private fun store(documents: Map<String, JsonObject>): CompletableFuture<Boolean> = db.transaction { tx ->
        // save_npc's own lock, taken before looking, so that of two servers only one finds the database empty
        tx.query("SELECT pg_advisory_xact_lock(hashtextextended('sneakynpcs.npcs', 0))", emptyList<Any>())
        if (tx.query(ANY, emptyList<Any>()).single()["found"] == true) return@transaction false
        for ((id, document) in documents) {
            val status = tx.query("SELECT status FROM sneakynpcs.save_npc(?, ?::jsonb, NULL, ?, 'import')", listOf(id, document.toString(), "From the files of $server"))
                .single()["status"]
            check(status == "ok") { "save_npc answered '$status' for '$id'" }
        }
        true
    }

    private companion object {
        const val ANY = "SELECT EXISTS (SELECT 1 FROM sneakynpcs.npc_revisions) AS found"
    }
}
