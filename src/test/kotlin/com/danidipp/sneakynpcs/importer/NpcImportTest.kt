package com.danidipp.sneakynpcs.importer

import com.danidipp.sneakynpcs.content.FakeThings
import com.danidipp.sneakynpcs.content.Fields
import com.danidipp.sneakynpcs.content.Findings
import com.danidipp.sneakynpcs.content.NpcDocumentParser
import com.danidipp.sneakynpcs.content.NpcResolver
import com.danidipp.sneakynpcs.content.TestDatabase
import com.danidipp.sneakynpcs.talk.Dialogue
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.sneakydb.SneakyDBApi
import com.sneakydb.SneakyDBTransaction
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import java.time.LocalDate
import java.util.Collections
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.function.Function
import java.util.logging.Handler
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** TEMPORARY, with the importer: how the old files and the jar's content become documents, and that all are stored or none. */
class NpcImportTest {
    private val folder = File(javaClass.getResource("/old-npcs")!!.toURI())
    private val converted = convert(folder)

    private fun convert(folder: File) = OldNpcConverter.convert(folder.listFiles()!!.filter { it.extension in setOf("yml", "yaml") }.associate { it.nameWithoutExtension to it.readText() })
    private fun json(text: String) = JsonParser.parseString(text)
    private fun document(id: String): JsonObject = converted.documents.getValue(id)
    private fun rows(id: String) = document(id).getAsJsonArray("rows").map { it.asJsonObject }
    private fun offers(id: String, row: Int) = rows(id)[row].getAsJsonArray("offers").map { it.asJsonObject }

    @Test
    fun `a file's rows come in the order of the hub, at most four`() {
        assertEquals(listOf("talk", "quests", "shop", "tailor"), rows("CarlTheKobold").map { it.get("type").asString })
        assertEquals("Carl the Kobold", document("CarlTheKobold").get("name").asString)
        assertEquals(json("""{"currency": "gold", "max": 1000, "restockSeconds": 1800, "restockAmount": 1}"""), document("CarlTheKobold").get("till"))
        assertTrue("npc-carlthekobold-gamblingMenu" in document("CarlTheKobold").get("note").asString)
        assertTrue(converted.remarks.any { it.startsWith("CarlTheKobold: Rows that never fitted") })
        assertEquals(listOf("quests", "shop"), rows("shop").map { it.get("type").asString })
    }

    @Test
    fun `an offer keeps the id its stock is saved under, and everything it said`() {
        assertEquals(
            json("""[
                {"id": "rootMenu/options/1/items/item-spellThread-dirty", "item": "item-spellThread-dirty", "stacks": true, "stock": {"max": 50, "restockSeconds": 12000, "restockAmount": 1}},
                {"id": "rootMenu/options/1/items/item-monday", "item": "item-monday", "requirements": [{"variable": "skillFishing", "min": 3, "hide": true}, {"reputation": 10}], "availability": {"weekdays": ["monday"]}},
                {"id": "rootMenu/options/1/items/item-hat", "item": "item-hat", "price": {"currency": "gold", "amount": 8}, "discount": {"percent": 25}},
                {"id": "rootMenu/options/1/items/item-placeholder", "item": "item-placeholder", "disabled": true}]""").toString(),
            rows("CarlTheKobold")[2].get("offers").toString(),
        )
        assertEquals("rootMenu/items/item-wood", offers("shop", 1).single().get("id").asString)
    }

    @Test
    fun `quests become jobs with their ids`() {
        assertEquals(
            json("""[{"id": "goo_1", "dialogue": "goo", "hint": {"title": "<gold>Goo", "body": ["<white>Find some"]}, "items": [{"item": "item-goo", "amount": 99}],
                "rewards": [{"reputation": 12.5}, {"variable": "bankDragonCoin", "operation": "add", "amount": 3}, {"command": "say hi", "asConsole": true}]}]""").toString(),
            document("CarlTheKobold").get("jobs").toString(),
        )
    }

    @Test
    fun `the jar's offers lead their shop, the server's own entry of one at its place, and the front items before them`() {
        val magical = offers("MrChapeau", 1).map { it.get("id").asString }
        assertEquals(listOf("rootMenu/options/1/items/item-characterCrystal", "rootMenu/options/1/items/item-prototypekit", "jar_item-sneakytoys-stim_clicky_pen"), magical.take(3))
        assertEquals(listOf("jar_item-breadstickBasket", "rootMenu/options/1/items/item-princessFlip", "rootMenu/options/1/items/item-own"), magical.takeLast(3))
        assertEquals(5, offers("MrChapeau", 1).first { it.get("item").asString == "item-princessFlip" }.getAsJsonObject("price").get("amount").asInt)
        val christmas = offers("MrChapeau", 2)
        assertEquals("jar_item-sneakychristmas-feast-turkey", christmas.first().get("id").asString)
        assertEquals("rootMenu/options/2/items/item-paper", christmas.last().get("id").asString)
        assertEquals(listOf("shop", "shop2"), rows("MrChapeau").drop(1).map { it.get("id").asString })
        assertEquals(listOf("Magical Goods", "Christmas Supplies"), rows("MrChapeau").drop(1).map { it.get("label").asString })
        assertEquals(false, document("MrChapeau").get("journal").asBoolean)
    }

    @Test
    fun `NPCs of the jar come along, with a file or without`() {
        assertEquals(listOf("PosyThistledown"), document("JessebelleBellini").getAsJsonArray("aliases").map { it.asString })
        assertEquals("jar_item-gardenPlotSmall", offers("JessebelleBellini", 2).first().get("id").asString)
        // a conversation without a file: quests of others may be handed in there
        assertEquals(listOf("talk", "quests"), rows("JimmySlums").map { it.get("type").asString })
        assertEquals("Slums", document("JimmySlums").get("title").asString)
    }

    @Test
    fun `an NPC that Dev and Live spell differently always gets Live's id`() {
        val yaml = """
            style: vivianazveltara
            wallet: { currency: gold, max: 1, restockInterval: 0, restockAmount: 0 }
            rootMenu: { type: quest, quests: [{ quest: one, dialogue: d, items: [], reward: [{ reputation: 1 }] }] }
        """.trimIndent()
        for (file in listOf("vivianazveltara", "VivianAzveltara")) {
            val vivian = OldNpcConverter.convert(mapOf(file to yaml)).documents.entries.single { it.key.equals(file, ignoreCase = true) }
            assertEquals("VivianAzveltara", vivian.key)
            assertEquals("Vivian Azveltara", vivian.value.get("name").asString)
            val npc = NpcResolver(FakeThings(), LocalDate.of(2026, 12, 21)).resolve(vivian.key, NpcDocumentParser.parse(vivian.key, vivian.value.toString()).document!!).npc
            assertEquals("VivianAzveltara-one", npc.finished(npc.jobs.single()))
        }
    }

    @Test
    fun `files that can't be read are left out and named`() {
        assertEquals(setOf("NotYaml", "UnknownKey"), converted.leftOut.keys)
        assertEquals("rootMenu: unknown keys itemz", converted.leftOut["UnknownKey"])
    }

    @Test
    fun `every conversation of the jar reads without a remark, and keeps the order of its quests`() {
        assertEquals(File("src/main/resources/import/dialogue").list()!!.map { it.removeSuffix(".json") }.sorted(), JarContent.DIALOGUES.sorted())
        var jimmyQuests = 0
        for (file in JarContent.DIALOGUES) {
            val original = JarContent.dialogue(file).apply { remove("npc") }
            val asWritten = Dialogue.read("x", Fields(original, "dialogue", Findings()))
            val document = converted.documents.entries.first { it.key.equals(file, ignoreCase = true) }.value.getAsJsonObject("dialogue")
            val findings = Findings()
            // the database keeps no order of keys
            val read = Dialogue.read("x", Fields(JsonParser.parseString(TestDatabase.query("select ?::jsonb::text as d", listOf(document.toString())).join().single()["d"] as String).asJsonObject, "dialogue", findings))
            assertEquals(emptyList(), findings.errors + findings.remarks, file)
            assertEquals(asWritten.quests to asWritten.steps, read.quests to read.steps, file)
            if (file.startsWith("jimmy")) for (quest in read.quests) {
                jimmyQuests++
                assertTrue(quest.turnIn in read.nodes && quest.items.isNotEmpty() && quest.summary.isNotBlank(), "$file ${quest.id}")
            }
        }
        assertEquals(124, jimmyQuests)
    }

    // --- into the database

    @BeforeTest
    fun empty() {
        TestDatabase.clear()
    }

    private fun stored() = TestDatabase.query("select npc_id, editor from sneakynpcs.npc_revisions", listOf<Any>()).join()
    private val logged = Collections.synchronizedList(mutableListOf<String>())
    private fun import(db: SneakyDBApi = TestDatabase, from: File = folder, server: String? = "dev-main") = NpcImport(db, from, server, Logger.getAnonymousLogger().apply {
        useParentHandlers = false
        addHandler(object : Handler() {
            override fun publish(record: LogRecord) { logged += record.message }
            override fun flush() = Unit
            override fun close() = Unit
        })
    }).run()

    @Test
    fun `a server that isn't a main one says once that it leaves an empty database alone`() {
        import(server = null).join()
        assertEquals(0, stored().size)
        assertEquals(1, logged.count { "isn't a main server" in it })
        import().join()
        logged.clear()
        import(server = null).join()
        assertEquals(emptyList(), logged)
    }

    @Test
    fun `an empty database is filled once`() {
        import().join()
        assertEquals(converted.documents.keys, stored().map { it["npc_id"] }.toSet())
        assertEquals(setOf<Any?>("import"), stored().map { it["editor"] }.toSet())

        // an edit since, even a deletion of everything, isn't undone
        TestDatabase.execute("delete from sneakynpcs.npcs", listOf<Any>()).join()
        import().join()
        assertEquals(converted.documents.size, stored().size)
    }

    @Test
    fun `a server without files imports nothing`() {
        import(from = File(folder, "nothing")).join()
        assertEquals(0, stored().size)
    }

    @Test
    fun `a failure half way stores nothing`() {
        val breaks = object : SneakyDBApi by TestDatabase {
            override fun <T> transaction(work: Function<SneakyDBTransaction, T>): CompletableFuture<T> = TestDatabase.transaction { tx ->
                var saves = 0
                work.apply(object : SneakyDBTransaction by tx {
                    override fun query(sql: String, parameters: List<*>) = tx.query(sql, parameters).also { if ("save_npc" in sql && ++saves == 5) error("connection lost") }
                })
            }
        }
        assertFailsWith<CompletionException> { import(breaks).join() }
        assertEquals(0, stored().size)
        import().join()
        assertEquals(converted.documents.size, stored().size)
    }

    @Test
    fun `two servers that start together import once`() {
        CompletableFuture.allOf(*Array(4) { CompletableFuture.supplyAsync { import().join() } }).join()
        assertEquals(converted.documents.size, stored().size)
    }

    // --- a server's own files, with -PnpcFiles

    @Test
    fun `every file of a server becomes an NPC with nothing missing`() {
        val folders = System.getProperty("npcFiles").orEmpty().split(';').filter { it.isNotBlank() }.map(::File)
        assumeTrue(folders.isNotEmpty(), "no -PnpcFiles")
        for (folder in folders) {
            val converted = convert(folder)
            assertEquals(emptyMap(), converted.leftOut, "$folder")
            for ((id, document) in converted.documents) {
                val parsed = NpcDocumentParser.parse(id, document.toString())
                assertEquals(emptyList(), parsed.problems, id)
                assertEquals(emptyList(), NpcResolver(FakeThings(), LocalDate.of(2026, 12, 21)).resolve(id, assertNotNull(parsed.document)).problems, id)
            }
        }
    }
}
