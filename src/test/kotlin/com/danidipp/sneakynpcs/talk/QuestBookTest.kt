package com.danidipp.sneakynpcs.talk

import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.bukkit.entity.Player
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.entity.PlayerMock

class QuestBookTest {
    private val dialogues = File("src/main/resources/dialogue").listFiles { f -> f.name.endsWith(".json") }!!.sorted()
        .map { Dialogue.parse(it.nameWithoutExtension, it.inputStream()) }
    private lateinit var player: PlayerMock

    @BeforeTest
    fun setUp() {
        player = MockBukkit.mock().addPlayer()
    }

    @AfterTest
    fun tearDown() = MockBukkit.unmock()

    @Test
    fun `active quests are the accepted ones that aren't finished`() {
        val (open, finished) = dialogues.first { it.quests.size >= 2 }.quests
        for (flag in open.takenFlags + finished.takenFlags + finished.doneFlags) DialogueMemory.setFlag(player, flag, true)

        val active = QuestBook.active(player, dialogues).map { it.quest.id }

        assertTrue(open.id in active)
        assertTrue(finished.id !in active)
    }

    @Test
    fun `listing the active quests reads the talk memory once`() {
        var reads = 0
        val counting = object : Player by player {
            override fun getPersistentDataContainer() = this@QuestBookTest.player.persistentDataContainer.also { reads++ }
        }
        assertTrue(dialogues.sumOf { it.quests.size + it.steps.size } > 100)

        QuestBook.active(counting, dialogues)

        assertEquals(1, reads)
    }
}
