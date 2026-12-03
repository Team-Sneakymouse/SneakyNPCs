package com.danidipp.sneakynpcs.talk

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DialogueQuestsTest {
    private val dir = File("src/main/resources/dialogue")

    @Test
    fun `every Jimmy quest has a title, a turn-in node and items`() {
        val files = dir.listFiles { f -> f.name.startsWith("jimmy") && f.name.endsWith(".json") }!!.sorted()
        assertEquals(11, files.size)
        var total = 0
        for (f in files) {
            val d = Dialogue.parse(f.nameWithoutExtension, f.inputStream())
            assertTrue(d.quests.isNotEmpty(), "${f.name} has no quests")
            for (q in d.quests) {
                total++
                assertNotNull(q.turnIn, "${f.name} ${q.id} has no turn-in")
                assertTrue(q.turnIn in d.nodes, "${f.name} ${q.id} turn-in ${q.turnIn} is missing")
                assertTrue(q.items.isNotEmpty(), "${f.name} ${q.id} asks for nothing")
                assertTrue(q.title != Quest.fallbackTitle(q.id) || q.summary.isNotBlank(), "${f.name} ${q.id} has no title")
                assertTrue(q.summary.isNotBlank(), "${f.name} ${q.id} has no summary")
            }
            assertTrue(d.warnings.none { it.contains("quests block") }, d.warnings.joinToString())
        }
        assertEquals(124, total)
    }

    @Test
    fun `quest recipes load and lead to their ingredients`() {
        assertTrue(QuestRecipes.all.size >= 30)
        val flare = QuestRecipes.forItem("item-emergencyflare")
        assertEquals("item-emergencyflare", flare.first().make)
        assertTrue(flare.any { it.make == "item-torch" })
    }
}
