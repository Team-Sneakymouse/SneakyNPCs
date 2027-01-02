package com.danidipp.sneakynpcs.talk

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.api.ClosedNpcs
import com.danidipp.sneakynpcs.content.Fields
import com.danidipp.sneakynpcs.content.Findings
import com.danidipp.sneakynpcs.content.NpcSnapshot
import com.danidipp.sneakynpcs.talk.QuestTracker.Answer
import com.google.gson.JsonParser
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.bukkit.inventory.ItemStack
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import org.mockbukkit.mockbukkit.entity.PlayerMock

class QuestTrackerTest {
    /** [count] quests of one NPC that ask for [item], with the ids `<id>_q_1` and on. */
    private fun npc(id: String, count: Int, item: String = "sneakymon/goo"): NPC {
        val quests = (1..count).map { "${id}_q_$it" }
        val json = """{"entries": [${quests.joinToString { """{"node": "tin", "if": [{"type": "flag", "flag": "${it}_taken"}, {"type": "has", "item": "$item"}]}""" }}, {"node": "hi"}],
            "nodes": {"tin": {"text": "Is that goo?"}, "hi": {"text": "Hi", "do": [${quests.joinToString { """{"type": "flag", "flag": "${it}_taken"}""" }}]}}}"""
        return NPC(id, id, style = "x", dialogue = Dialogue.read(id, Fields(JsonParser.parseString(json).asJsonObject, "dialogue", Findings())))
    }

    private lateinit var server: ServerMock
    private lateinit var player: PlayerMock
    private lateinit var tracker: QuestTracker
    private var npcs = NpcSnapshot(listOf(npc("Brickton", 7), npc("Slums", 2)))
    private var character = "jimmy"
    private val sent = ArrayList<List<TrackedQuest>>()
    private val owned = HashSet<String>()
    /** How often the tracker looked at the NPCs: it hasn't worked anything out without. */
    private var looks = 0
    private val before = Sneakymon.source

    @BeforeTest
    fun setUp() {
        server = MockBukkit.mock()
        player = server.addPlayer()
        val plugin = MockBukkit.createMockPlugin()
        tracker = QuestTracker(plugin, { looks++; npcs }, { it.removePrefix(Sneakymon.PREFIX) }, { character }) { _, quests -> sent.add(quests) }
        DialogueMemory.changed = tracker::refreshSoon
        ClosedNpcs.changed = tracker::refreshAll
        Sneakymon.source = object : Sneakymon.Source {
            override fun species() = listOf("goo")
            override fun owns(player: org.bukkit.entity.Player, species: String) = species in owned
            override fun name(species: String) = species
            override fun icon(species: String): ItemStack? = null
        }
        for (i in 1..7) take("Brickton_q_$i")
        take("Slums_q_1")
        tick()
    }

    @AfterTest
    fun tearDown() {
        ClosedNpcs.open("Slums")
        DialogueMemory.changed = {}
        ClosedNpcs.changed = {}
        Sneakymon.source = before
        MockBukkit.unmock()
    }

    private fun take(id: String) = DialogueMemory.setFlag(player, "${id}_taken", true)
    private fun tick() = server.scheduler.performOneTick()

    @Test
    fun `five can be tracked, a sixth is refused, and pressing again stops`() {
        for (i in listOf(3, 1, 5, 2, 7)) assertEquals(Answer.TRACKED, tracker.toggle(player, "Brickton/Brickton_q_$i"))
        assertEquals(Answer.FULL, tracker.toggle(player, "Brickton/Brickton_q_4"))
        assertEquals(listOf(3, 1, 5, 2, 7).map { "Brickton/Brickton_q_$it" }, tracker.tracked(player), "in the order they were chosen")

        assertEquals(Answer.STOPPED, tracker.toggle(player, "Brickton/Brickton_q_1"))
        assertEquals(Answer.TRACKED, tracker.toggle(player, "Brickton/Brickton_q_4"))
        assertEquals(listOf(3, 5, 2, 7, 4).map { "Brickton/Brickton_q_$it" }, tracker.tracked(player))
        assertEquals(Answer.STOPPED, tracker.toggle(player, "Brickton/Brickton_q_3"))
        assertEquals(Answer.GONE, tracker.toggle(player, "no_such_quest"))
    }

    @Test
    fun `a handed in quest and a dropped one leave for good`() {
        listOf("Brickton/Brickton_q_1", "Brickton/Brickton_q_2", "Brickton/Brickton_q_3").forEach { tracker.toggle(player, it) }
        DialogueMemory.setFlag(player, "Brickton_q_1_done", true)
        DialogueMemory.setFlag(player, "Brickton_q_2_taken", false)
        tick()
        assertEquals(1, sent.last().size)
        assertEquals(listOf("Brickton/Brickton_q_3"), tracker.tracked(player))

        take("Brickton_q_2") // taken again later: not tracked by itself
        tick()
        assertEquals(listOf("Brickton/Brickton_q_3"), tracker.tracked(player))

        DialogueMemory.reset(player)
        tick()
        assertEquals(emptyList(), sent.last())
    }

    @Test
    fun `quests of an NPC that's shut, or not loaded yet, wait`() {
        tracker.toggle(player, "Slums/Slums_q_1")
        tracker.toggle(player, "Brickton/Brickton_q_1")
        tick()
        assertEquals(2, sent.last().size)

        ClosedNpcs.close("Slums") { false }
        tick()
        assertEquals(1, sent.last().size)
        ClosedNpcs.open("Slums")
        tick()
        assertEquals(listOf("Slums/Slums_q_1", "Brickton/Brickton_q_1"), tracker.tracked(player))

        val loaded = npcs
        npcs = NpcSnapshot.EMPTY
        tracker.refreshAll(); tick()
        assertEquals(0, sent.last().size)
        npcs = loaded
        tracker.refreshAll(); tick()
        assertEquals(2, sent.last().size)
    }

    @Test
    fun `an NPC that opens again pushes nobody off the list`() {
        val five = (1..5).map { "Brickton/Brickton_q_$it" }
        tracker.toggle(player, "Slums/Slums_q_1")
        ClosedNpcs.close("Slums") { false }
        for (id in five) assertEquals(Answer.TRACKED, tracker.toggle(player, id))
        tick()
        ClosedNpcs.open("Slums")
        tick()
        assertEquals(five, tracker.tracked(player))

        tracker.toggle(player, five[0])
        assertEquals(five.drop(1) + "Slums/Slums_q_1", tracker.tracked(player), "it gets the free place")
    }

    @Test
    fun `while everything tracked waits the empty list is sent once`() {
        tracker.toggle(player, "Slums/Slums_q_1")
        tick()
        ClosedNpcs.close("Slums") { false }
        repeat(3) { tracker.refreshSoon(player); tick() }
        assertEquals(listOf(1, 0), sent.map { it.size })
    }

    @Test
    fun `two NPCs' steps with the same id are two quests`() {
        fun step(npc: String) = NPC(npc, npc, style = "x", dialogue = Dialogue.read(npc, Fields(JsonParser.parseString(
            """{"entries": [{"node": "hi"}], "nodes": {"hi": {"text": "Hi"}},
                "quests": {"xq_book": {"title": "Book of $npc", "summary": "Read it.", "taken": "${npc}_book", "done": "${npc}_read"}}}""").asJsonObject, "dialogue", Findings())))
        npcs = NpcSnapshot(listOf(step("Brickton"), step("Slums")))
        listOf("Brickton", "Slums").forEach { DialogueMemory.setFlag(player, "${it}_book", true) }
        tracker.toggle(player, "Slums/xq_book")
        tick()
        assertEquals("Book of Slums", sent.last().single().name)
        DialogueMemory.setFlag(player, "Slums_read", true)
        tick()
        assertEquals(emptyList(), sent.last())
    }

    @Test
    fun `a step for an NPC that's missing waits instead of sending the player to the giver`() {
        val giver = NPC("Brickton", "Brickton", style = "x", dialogue = Dialogue.read("Brickton", Fields(JsonParser.parseString(
            """{"entries": [{"node": "hi"}], "nodes": {"hi": {"text": "Hi"}},
                "quests": {"xq_book": {"title": "Book", "summary": "Bring it.", "taken": "book", "done": "read", "at": "Slums"}}}""").asJsonObject, "dialogue", Findings())))
        npcs = NpcSnapshot(listOf(giver, npc("Slums", 1)))
        DialogueMemory.setFlag(player, "book", true)
        assertEquals(Answer.TRACKED, tracker.toggle(player, "Brickton/xq_book"))
        tick()
        assertEquals("Talk to Slums", sent.last().single().goals.single().text)

        npcs = NpcSnapshot(listOf(giver))
        tracker.refreshAll(); tick()
        assertEquals(emptyList(), sent.last())
        npcs = NpcSnapshot(listOf(giver, npc("Slums", 1)))
        tracker.refreshAll(); tick()
        assertEquals(1, sent.last().size)
    }

    @Test
    fun `the list is sent once per tick and only when it changed`() {
        assertEquals(0, sent.size, "nothing for somebody who tracks nothing")
        tracker.toggle(player, "Brickton/Brickton_q_1")
        tracker.toggle(player, "Brickton/Brickton_q_2")
        tick()
        assertEquals(1, sent.size)
        repeat(3) { tracker.refreshSoon(player); tick() }
        assertEquals(1, sent.size)

        owned += "goo"
        tracker.sneakymonCheck()
        tick()
        assertEquals(2, sent.size)
        assertTrue(sent.last().all { it.ready })
        assertEquals("Return to Brickton", sent.last().first().goals.single().text)

        owned -= "goo" // traded away
        tracker.sneakymonCheck()
        tick()
        assertTrue(sent.last().none { it.ready })

        tracker.stop()
        assertEquals(emptyList(), sent.last())
    }

    @Test
    fun `a carried item is looked at only by those whose list counts it`() {
        npcs = NpcSnapshot(listOf(npc("Brickton", 1, "item-goo")))
        fun carried(item: String): Int {
            val before = looks
            tracker.onCarried(com.sneakyitems.events.CarriedItemChangeEvent(player, item, 0, 1))
            tick()
            return looks - before
        }
        assertEquals(0, carried("item-goo"), "tracks nothing")
        tracker.toggle(player, "Brickton/Brickton_q_1")
        tick()
        assertEquals(0, carried("item-brick"))
        assertTrue(carried("item-goo") > 0)
    }

    @Test
    fun `each character of an account tracks their own`() {
        tracker.toggle(player, "Brickton/Brickton_q_1")
        character = "cheetoh"
        assertEquals(emptyList(), tracker.tracked(player))
        tracker.toggle(player, "Brickton/Brickton_q_2")
        assertEquals(listOf("Brickton/Brickton_q_2"), tracker.tracked(player))
        character = "jimmy"
        assertEquals(listOf("Brickton/Brickton_q_1"), tracker.tracked(player))
    }

    @Test
    fun `goals are what it asks for with the count carried, then who to return to`() {
        fun active(quest: Quest) = QuestBook.Active("McDonald", npcs.dialogues.first(), quest)
        val farm = Quest("farm", "Old McDonald's Farm", "Find his animals.", "tin", listOf("pig" to 5, "goat" to 3).map { (i, n) -> Condition.Has(i, n) })
        val carried = hashMapOf("pig" to 9, "goat" to 1)
        fun lines(q: Quest) = TrackedQuest.of(active(q), "Old McDonald", { it.replaceFirstChar(Char::uppercase) + "s" }) { carried[it] ?: 0 }

        assertEquals(TrackedQuest("Old McDonald's Farm", listOf(TrackedQuest.Goal("Pigs", 5, 5), TrackedQuest.Goal("Goats", 1, 3))), lines(farm))
        carried["goat"] = 3
        assertEquals(TrackedQuest("Old McDonald's Farm", listOf(TrackedQuest.Goal("Return to Old McDonald")), ready = true), lines(farm))
        // a step that asks for nothing, and a quest nobody can say the goal of
        assertEquals(TrackedQuest(farm.title, listOf(TrackedQuest.Goal("Talk to Old McDonald")), ready = true), lines(farm.copy(items = emptyList(), step = true)))
        assertEquals(listOf(TrackedQuest.Goal("Find his animals.")), lines(farm.copy(items = emptyList())).goals)
    }
}
