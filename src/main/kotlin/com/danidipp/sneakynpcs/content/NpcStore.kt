package com.danidipp.sneakynpcs.content

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.sneakydb.SneakyDBApi
import java.util.concurrent.CompletableFuture

/** What a server made of an NPC's [revision]: [loaded] is false when it couldn't be read. */
data class NpcStatus(val id: String, val revision: Long, val loaded: Boolean, val problems: List<Problem>)

/** The tables of `db/migrations`: reads the NPCs, and writes what this server made of them. */
class NpcStore(private val db: SneakyDBApi) {
    data class Stored(val id: String, val revision: Long, val document: String)

    /** The NPCs named [ids], or all of them; one that isn't in the answer doesn't exist (any more). */
    fun read(ids: Set<String>?): CompletableFuture<List<Stored>> {
        val rows =
            if (ids == null) db.query("SELECT id, revision, document::text AS document FROM sneakynpcs.npcs", emptyList<Any>())
            else db.query("SELECT id, revision, document::text AS document FROM sneakynpcs.npcs WHERE id IN (SELECT jsonb_array_elements_text(?::jsonb))", listOf(GSON.toJson(ids)))
        return rows.thenApply { found -> found.map { Stored(it["id"] as String, (it["revision"] as Number).toLong(), it["document"] as String) } }
    }

    /** Replaces what [server] reported about the NPCs named [ids], or about all of them, with [statuses]. */
    fun report(server: String, ids: Set<String>?, statuses: List<NpcStatus>): CompletableFuture<Unit> = db.transaction { tx ->
        if (ids == null) tx.execute("DELETE FROM sneakynpcs.npc_status WHERE server = ?", listOf(server))
        else tx.execute("DELETE FROM sneakynpcs.npc_status WHERE server = ? AND npc_id IN (SELECT jsonb_array_elements_text(?::jsonb))", listOf(server, GSON.toJson(ids)))
        val rows = statuses.map { mapOf("npc_id" to it.id, "revision" to it.revision, "loaded" to it.loaded, "problems" to it.problems) }
        tx.execute(
            "INSERT INTO sneakynpcs.npc_status (server, npc_id, revision, loaded, problems) " +
                "SELECT ?, npc_id, revision, loaded, problems FROM jsonb_to_recordset(?::jsonb) AS s (npc_id text, revision bigint, loaded boolean, problems jsonb)",
            listOf(server, GSON.toJson(rows)),
        )
        Unit
    }

    /** Stores what editors can name on [server], when it differs from what is there. */
    fun catalogue(server: String, document: JsonObject): CompletableFuture<Int> = db.execute(
        "INSERT INTO sneakynpcs.catalogue (server, document) VALUES (?, ?::jsonb) " +
            "ON CONFLICT (server) DO UPDATE SET document = excluded.document, updated_at = now() WHERE catalogue.document IS DISTINCT FROM excluded.document",
        listOf(server, GSON.toJson(document)),
    )

    private companion object {
        val GSON = Gson()
    }
}
