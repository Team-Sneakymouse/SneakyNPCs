package com.danidipp.sneakynpcs.talk

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.api.ClosedNpcs
import com.danidipp.sneakynpcs.content.Fields
import com.danidipp.sneakynpcs.content.Findings
import com.danidipp.sneakynpcs.content.NpcSnapshot
import com.google.gson.JsonParser
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.entity.PlayerMock

class QuestBookTest {
    /** [count] quests of one NPC, taken by talking to them and handed in with an item. */
    private fun npc(id: String, count: Int): NPC {
        val quests = (1..count).map { "${id}_q_$it" }
        val json = """{"entries": [${quests.joinToString { """{"node": "tin", "if": [{"type": "flag", "flag": "${it}_taken"}, {"type": "has", "item": "item-goo"}]}""" }}, {"node": "hi"}],
            "nodes": {"tin": {"text": "Is that goo?"}, "hi": {"text": "Hi", "do": [${quests.joinToString { """{"type": "flag", "flag": "${it}_taken"}""" }}]}}}"""
        val dialogue = Dialogue.read(id, Fields(JsonParser.parseString(json).asJsonObject, "dialogue", Findings()))
        return NPC(id, id, style = "x", dialogue = dialogue)
    }
    private val npcs = NpcSnapshot(listOf(npc("Brickton", 60), npc("Slums", 60)))
    private lateinit var player: PlayerMock

    @BeforeTest
    fun setUp() {
        player = MockBukkit.mock().addPlayer()
    }

    @AfterTest
    fun tearDown() {
        ClosedNpcs.open("Slums")
        MockBukkit.unmock()
    }

    @Test
    fun `quests of an NPC that's shut are hidden until it opens, and none is forgotten`() {
        for (d in npcs.dialogues) for (flag in d.quests.first().takenFlags) DialogueMemory.setFlag(player, flag, true)
        val before = QuestBook.active(player, npcs).map { it.quest.id }
        val other = "Brickton_q_1"

        ClosedNpcs.close("slums") { it.name == "somebody else" }
        assertEquals(listOf(other), QuestBook.active(player, npcs).map { it.quest.id })

        ClosedNpcs.close("Slums") { it == player }
        assertEquals(before, QuestBook.active(player, npcs).map { it.quest.id })

        ClosedNpcs.close("slums") { false }
        ClosedNpcs.open("SLUMS")
        assertEquals(before, QuestBook.active(player, npcs).map { it.quest.id })
    }

    @Test
    fun `active quests are the accepted ones that aren't finished`() {
        val (open, finished) = npcs.dialogues.first().quests
        for (flag in open.takenFlags + finished.takenFlags + finished.doneFlags) DialogueMemory.setFlag(player, flag, true)

        val active = QuestBook.active(player, npcs).map { it.quest.id }

        assertTrue(open.id in active)
        assertTrue(finished.id !in active)
    }

    @Test
    fun `what an account dialogue remembers counts for every character`() {
        val character = NamespacedKey("sneakynpcs", "talk/${player.uniqueId}")
        val quest = npcs.dialogues.first().quests.first()
        DialogueMemory.setFlag(player, "own", true)
        for (flag in quest.takenFlags) DialogueMemory.setFlag(player, flag, true, account = true)
        DialogueMemory.markPicked(player, "Oakley", true, "gift")
        DialogueMemory.markPickedToday(player, "Oakley", true, "tip", 5)

        player.persistentDataContainer.remove(character) // another character: nothing of their own yet
        assertFalse(DialogueMemory.hasFlag(player, "own"))
        assertEquals(listOf(quest.id), QuestBook.active(player, npcs).map { it.quest.id })
        assertTrue(DialogueMemory.pickedOnce(player, "oakley", true, "gift"))
        assertEquals(1, DialogueMemory.pickedToday(player, "oakley", true, "tip", 5))
        assertFalse(DialogueMemory.pickedOnce(player, "oakley", false, "gift"), "other dialogues remember each character")

        for (flag in quest.doneFlags) DialogueMemory.setFlag(player, flag, true, account = true)
        assertTrue(QuestBook.active(player, npcs).isEmpty())
        DialogueMemory.setFlag(player, quest.doneFlags.first(), false)
        assertFalse(DialogueMemory.hasFlag(player, quest.doneFlags.first()), "taken away from both")
        DialogueMemory.reset(player)
        assertFalse(DialogueMemory.hasFlag(player, quest.takenFlags.first()))
    }

    @Test
    fun `a dialogue is for each character unless it says account`() {
        fun read(json: String) = Findings().let { found -> Dialogue.read("Oakley", Fields(JsonParser.parseString(json).asJsonObject, "dialogue", found)) }
        assertFalse(read("{\"nodes\": {\"hi\": {\"text\": \"Hi\"}}}").account)
        assertTrue(read("{\"account\": true, \"nodes\": {\"hi\": {\"text\": \"Hi\"}}}").account)
    }

    @Test
    fun `a quest for a Sneakymon is ready once the player has one, and takes nothing`() {
        val owned = mutableSetOf<String>()
        val json = """{"entries": [{"node": "tin", "if": [{"type": "flag", "flag": "oak_q_1_taken"}, {"type": "has", "item": "sneakymon/rarlbelar"}]}, {"node": "hi"}],
            "nodes": {"tin": {"text": "Is that one?"}, "hi": {"text": "Hi", "do": [{"type": "flag", "flag": "oak_q_1_taken"}]}}}"""
        val quest = Dialogue.read("Oakley", Fields(JsonParser.parseString(json).asJsonObject, "dialogue", Findings())).quests.single()

        assertFalse(QuestBook.ready(player, quest), "without SneakySneakymon")
        val without = Sneakymon.source
        Sneakymon.source = object : Sneakymon.Source {
            override fun species() = listOf("rarlbelar")
            override fun owns(player: Player, species: String) = species in owned
            override fun name(species: String): String? = null
            override fun icon(species: String): ItemStack? = null
        }
        try {
            assertFalse(QuestBook.ready(player, quest))
            owned += "rarlbelar"
            assertTrue(QuestBook.ready(player, quest))
            assertTrue(QuestBook.take(player, "sneakymon/rarlbelar", 1).isEmpty())
        } finally {
            Sneakymon.source = without
        }
    }

    @Test
    fun `listing the active quests reads the character's and the account's talk memory once`() {
        var reads = 0
        val counting = object : Player by player {
            override fun getPersistentDataContainer() = this@QuestBookTest.player.persistentDataContainer.also { reads++ }
        }

        QuestBook.active(counting, npcs)

        assertEquals(2, reads)
    }
}
