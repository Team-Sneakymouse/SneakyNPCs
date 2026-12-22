package legacy

import com.danidipp.sneakynpcs.RowAction
import com.danidipp.sneakynpcs.content.FakeThings
import com.danidipp.sneakynpcs.content.LoadReport
import com.danidipp.sneakynpcs.content.NpcContent
import com.danidipp.sneakynpcs.content.NpcSnapshot
import com.danidipp.sneakynpcs.content.NpcStore
import com.danidipp.sneakynpcs.content.TestDatabase
import com.danidipp.sneakynpcs.importer.NpcImport
import com.google.gson.JsonObject
import legacy.menus.QuestMenu
import legacy.menus.ShopMenuItem
import legacy.screens3.JarOffers
import legacy.screens3.Npc3Action
import legacy.screens3.Npc3Config
import legacy.talk.Dialogue
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import java.time.LocalDate
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.logging.Handler
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The old loader (this package: ConfigManager, Npc3Config, JarOffers and Dialogue as they were, only their server lookups
 * stubbed) against the importer and the new loader, through a real database, on the folders named by -PnpcFiles. The
 * full account is in build/npc-comparison.txt.
 */
class ComparisonTest {
    private val things = FakeThings(stack = 99)
    private val report = mutableListOf<String>()

    @Test
    fun `players see, pay and have saved the same`() {
        val folders = System.getProperty("npcFiles").orEmpty().split(';').filter { it.isNotBlank() }.map(::File)
        assumeTrue(folders.isNotEmpty(), "no -PnpcFiles")
        val differences = folders.flatMap { folder ->
            try {
                compare(folder)
            } finally {
                File("build/npc-comparison.txt").writeText(report.joinToString("\n") + "\n")
            }
        }
        assertEquals(emptyList(), differences)
    }

    private fun compare(folder: File): List<String> {
        JarOffers.things = things
        Dialogue.knowsUnit = things::hasUnit
        Npc3Config.loadTable(File("src/main/resources/import/screens.yml").inputStream())
        val sources = folder.listFiles()!!.filter { it.extension in setOf("yml", "yaml") }.sorted().associate { it.nameWithoutExtension to it.readText() }.toMutableMap()
        report += "== $folder: ${sources.size} files"
        for (id in ConfigManager.JAR_NPCS) if (sources.keys.none { it.equals(id, true) }) sources[id] = File("src/main/resources/import/npc/$id.yml").readText()

        TestDatabase.clear()
        val log = Logger.getAnonymousLogger().apply {
            useParentHandlers = false
            addHandler(object : Handler() {
                override fun publish(record: LogRecord) { report += "   import ${record.level}: ${record.message}" }
                override fun flush() = Unit
                override fun close() = Unit
            })
        }
        NpcImport(TestDatabase, folder, "test", log).run().join()

        val differences = mutableListOf<String>()
        fun check(what: String, old: Any?, new: Any?) {
            if (old.toString() == new.toString()) return
            differences += "$folder $what"
            report += "   DIFFERENT $what\n      old: ${old.toString().take(1500)}\n      new: ${new.toString().take(1500)}"
        }

        var offers = 0
        var jobs = 0
        var compared = 0
        val picks = LinkedHashMap<String, Pair<MutableSet<String>, MutableSet<String>>>()
        val drawn = sources.mapValues { (_, yaml) -> drawn(yaml) }
        for (day in 0L until DAYS) {
            val date = FIRST.plusDays(day)
            // every NPC for a week, then only those with random offers, until each of these had its turn
            val ids = if (day < 7) sources.keys else sources.keys.filter { drawn.getValue(it).isNotEmpty() }
            if (ids.isEmpty()) break
            val old = LinkedHashMap<String, NPC>()
            for (id in ids) {
                val (npc, errors) = ConfigManager(things).parseNPC(id, YamlConfiguration().apply { runCatching { loadFromString(sources.getValue(id)) } }, date)
                if (errors.isEmpty()) old[id] = npc
                else if (day == 0L) report += "   the old loader refuses $id: ${errors.take(3).joinToString { net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(it) }}"
            }
            val (new, loaded) = load(date)
            if (day == 0L) {
                compared = old.size
                loaded.statuses.filter { it.problems.isNotEmpty() || !it.loaded }.forEach { report += "   problems of ${it.id}: ${it.problems.take(5)}" }
                (new.ids - old.keys).forEach { report += "   only in the new one: $it, rows ${new[it]!!.rows.map { row -> row.label }}" }
                check("NPCs that are gone", emptySet<String>(), old.keys - new.ids)
                check("order of dialogues in the quest log", Dialogue.all().map { it.npcId }, new.dialogues.map { it.npcId })
                for (alias in listOf("posythistledown", "PosyThistledown")) check("old id $alias", ConfigManager.currentId(alias), new.find(alias)?.id)
            }
            for ((id, npc) in old) {
                val now = new[id] ?: continue
                val config = Npc3Config.of(npc)
                if (day == 0L) {
                    config.warnings.forEach { report += "   old warning of $id: $it" }
                    check("$id look", listOf(config.name, config.title, config.portraitName, config.wallet, npc.style, Npc3Config.nameOf(id)),
                        listOf(now.name, now.title, now.portrait, now.walletUnits, now.style, new.nameOf(id)))
                    check("$id till", npc.wallet, now.wallet)
                    check("$id rows", config.options.map { "${it.label}|${it.hint}|${it.icon}|${it.iconModel}|${kind(it.action)}" }, now.rows.map { "${it.label}|${it.hint}|${it.icon}|${it.iconModel}|${kind(it.action)}" })
                    val quests = npc.allMenus.filterIsInstance<QuestMenu>().flatMap { it.quests }
                    jobs += quests.size
                    check("$id jobs", quests, now.jobs)
                    dialogue(id, now.dialogue, ::check)
                }
                val shops = config.options.mapNotNull { it.action as? Npc3Action.Shop }
                check("$id shops", shops.map { it.key }, now.shops.map { it.id })
                for ((shop, nowShop) in shops.zip(now.shops)) {
                    val was = JarOffers.withFirst(id, shop.key, shop.menu.items).map { offer(it) }
                    val nows = nowShop.items.map { offer(it) }
                    val random = drawn.getValue(id)
                    fun isRandom(offer: List<Any?>) = offer[1] in random
                    if (day == 0L) offers += was.size
                    check("$id ${shop.key} on $date", was.filterNot(::isRandom), nows.filterNot(::isRandom))
                    check("$id ${shop.key} journal", shop === shops.first() && !id.equals("MrChapeau", true), nowShop === now.shops.first() && now.sellsJournal)
                    if (random.isEmpty()) continue
                    check("$id ${shop.key} number of random offers on $date", was.count(::isRandom), nows.count(::isRandom))
                    val (oldPicks, newPicks) = picks.getOrPut("$id ${shop.key}") { mutableSetOf<String>() to mutableSetOf() }
                    was.filter(::isRandom).mapTo(oldPicks) { it.toString() }
                    nows.filter(::isRandom).mapTo(newPicks) { it.toString() }
                }
            }
        }
        for ((shop, seen) in picks) {
            report += "   $shop: ${seen.first.size} different random offers in $DAYS days by the old loader, ${seen.second.size} by the new one"
            check("$shop random offers over $DAYS days", seen.first.sorted(), seen.second.sorted())
        }
        report += "   compared $compared NPCs, $offers offers on sale on $FIRST, $jobs jobs, ${Dialogue.all().size} dialogues: ${differences.size} differences"
        return differences
    }

    /** Items that a random group or a chance offers. */
    private fun drawn(yaml: String): Set<String> {
        val items = mutableSetOf<String>()
        fun visit(value: Any?) {
            when (value) {
                is ConfigurationSection -> visit(value.getValues(false))
                is Map<*, *> -> {
                    val availability = value["availability"] as? Map<*, *>
                    if (availability != null && ("randomGroup" in availability || "chance" in availability)) items += value["item"] as String
                    value.values.forEach(::visit)
                }
                is List<*> -> value.forEach(::visit)
            }
        }
        visit(YamlConfiguration().apply { runCatching { loadFromString(yaml) } })
        return items
    }

    private fun load(date: LocalDate): Pair<NpcSnapshot, LoadReport> {
        val main = LinkedBlockingQueue<() -> Unit>()
        var done: LoadReport? = null
        val content = NpcContent(NpcStore(TestDatabase), things, object : NpcContent.Host {
            override val reportsAs = null
            override fun onMain(task: () -> Unit) = main.put(task)
            override fun retryLater(task: () -> Unit) = Unit
            override fun catalogue() = JsonObject()
            override fun swapped() = Unit
            override fun loaded(report: LoadReport) { report.failure?.let { throw it } }
            override fun reportFailed(failure: Throwable) = throw failure
            override fun shopDate() = date
        })
        content.loadAll { done = it }
        while (done == null) main.poll(60, TimeUnit.SECONDS)!!()
        return content.snapshot to done!!
    }

    private fun offer(o: ShopMenuItem) = listOf(o.stockEntryId, o.itemId, things.idOf(o.magicItem), o.price, o.regularPrice, o.buyStacks, o.limits, o.requirements)
    private fun offer(o: com.danidipp.sneakynpcs.menus.ShopMenuItem) = listOf(o.stockEntryId, o.itemId, things.idOf(o.magicItem), o.price, o.regularPrice, o.buyStacks, o.limits, o.requirements)

    private fun kind(action: Npc3Action): String = when (action) {
        is Npc3Action.Shop -> "Shop ${action.key}"
        is Npc3Action.Legacy -> fields(action.menu)
        else -> action.javaClass.simpleName
    }

    private fun kind(action: RowAction): String = when (action) {
        is RowAction.Shop -> "Shop ${action.shop.id}"
        is RowAction.Menu -> fields(action.menu)
        else -> action.javaClass.simpleName
    }

    private fun fields(menu: Any) = menu.javaClass.simpleName + menu.javaClass.declaredFields.filter { it.name in setOf("shirt", "pants", "both", "action") }
        .onEach { it.isAccessible = true }.map { it.name to it.get(menu).toString() }

    private fun dialogue(id: String, now: com.danidipp.sneakynpcs.talk.Dialogue?, check: (String, Any?, Any?) -> Unit) {
        val was = Dialogue.of(id)
        check("$id has a dialogue", was != null, now != null)
        if (was == null || now == null) return
        fun plain(value: Any?) = value.toString().replace(Regex("Money\\(currency=\\w+, "), "Money(")
        check("$id dialogue id", was.npcId, now.npcId)
        check("$id dialogue look", listOf(was.label, was.hint, was.voice, was.speed, was.chat), listOf(now.label, now.hint, now.voice, now.speed, now.chat))
        check("$id dialogue entries", was.entries, now.entries)
        check("$id dialogue nodes", was.nodes.keys.sorted(), now.nodes.keys.sorted())
        for ((node, old) in was.nodes) check("$id dialogue node $node", plain(old), plain(now.nodes[node]))
        check("$id quests", was.quests, now.quests)
        check("$id steps", was.steps, now.steps)
        check("$id old dialogue warnings", emptyList<String>(), was.warnings)
    }

    private companion object {
        const val DAYS = 500L
        val FIRST: LocalDate = LocalDate.of(2026, 12, 21)
    }
}
