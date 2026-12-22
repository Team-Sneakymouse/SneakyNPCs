package com.danidipp.sneakynpcs.importer

import java.io.File
import kotlin.system.exitProcess

/**
 * Writes the SQL that fills an empty NPC database from a server's old files and the jar's old content:
 * `./gradlew npcImportSql -PnpcFiles=<plugins/SneakyNPCs/npc> -Pserver=dev-main -PsqlOut=<file.sql>`.
 * Run it with psql: one transaction that stores all or nothing, and refuses a database that has any NPC revision.
 */
fun main(args: Array<String>) {
    val (folder, server, out) = args
    require(server.matches(Regex("[a-z0-9-]+"))) { "not a server id: $server" }
    val files = checkNotNull(File(folder).listFiles()) { "$folder is not a folder" }
        .filter { it.isFile && it.extension.lowercase() in setOf("yml", "yaml") && it.nameWithoutExtension != "ExampleNPC" }
        .associate { it.nameWithoutExtension to it.readText() }
    check(files.isNotEmpty()) { "$folder has no NPC files" }
    val converted = OldNpcConverter.convert(files)
    converted.remarks.forEach { println("note: $it") }
    if (converted.leftOut.isNotEmpty()) {
        converted.leftOut.forEach { (id, why) -> System.err.println("CAN'T BE READ: $id: $why") }
        exitProcess(1)
    }
    File(out).writeText(importSql(converted.documents.mapValues { it.value.toString() }, server))
    println("${files.size} files, ${converted.documents.size} NPCs: $out")
}

internal fun importSql(documents: Map<String, String>, server: String): String = buildString {
    val quote = "\$npc_document\$"
    appendLine("\\set ON_ERROR_STOP on")
    appendLine("SET client_encoding = 'UTF8';")
    appendLine("BEGIN;")
    appendLine("SELECT pg_advisory_xact_lock(hashtextextended('sneakynpcs.npcs', 0));")
    appendLine("CREATE TEMP TABLE npc_import (id text PRIMARY KEY, document jsonb NOT NULL) ON COMMIT DROP;")
    for ((id, document) in documents) {
        check(quote !in document)
        appendLine("INSERT INTO npc_import VALUES ('$id', $quote$document$quote);")
    }
    appendLine(
        """
        DO ${'$'}import${'$'}
        DECLARE
            npc record;
            answer text;
        BEGIN
            IF EXISTS (SELECT 1 FROM sneakynpcs.npc_revisions) THEN
                RAISE EXCEPTION 'this database already has NPCs; nothing was imported';
            END IF;
            FOR npc IN SELECT * FROM npc_import ORDER BY id LOOP
                SELECT status INTO answer FROM sneakynpcs.save_npc(npc.id, npc.document, NULL, 'From the files of $server', 'import');
                IF answer <> 'ok' THEN
                    RAISE EXCEPTION 'save_npc answered % for %; nothing was imported', answer, npc.id;
                END IF;
            END LOOP;
            IF (SELECT count(*) FROM sneakynpcs.npcs) <> ${documents.size} THEN
                RAISE EXCEPTION 'not every NPC is there; nothing was imported';
            END IF;
        END
        ${'$'}import${'$'};
        """.trimIndent(),
    )
    appendLine("COMMIT;")
    appendLine("SELECT count(*) AS npcs FROM sneakynpcs.npcs;")
}
