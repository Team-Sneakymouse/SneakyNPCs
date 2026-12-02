package com.danidipp.sneakynpcs.talk

import com.danidipp.sneakynpcs.screens3.Npc3TalkLayout
import com.danidipp.sneakynpcs.screens3.Npc3Text
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DialogueTest {
    /** every dialogue file in the jar */
    private val resources = java.io.File(javaClass.getResource("/dialogue")!!.toURI()).listFiles()!!
        .filter { it.name.endsWith(".json") }.map { it.name.removeSuffix(".json") }

    @Test
    fun `bundled dialogues parse without warnings`() {
        for (id in resources) {
            val d = Dialogue.parse(id, javaClass.getResourceAsStream("/dialogue/$id.json")!!)
            assertEquals(emptyList(), d.warnings, "$id warnings")
            assertTrue(d.entries.isNotEmpty() && d.nodes.isNotEmpty())
        }
    }

    @Test
    fun `turn-ins parse has and take, and chance rolls get a spot each`() {
        val json = """{"entries":[{"node":"a","if":[{"type":"chance","percent":25}]}],"nodes":{"a":{"text":"hi","options":[
            {"id":"give","text":"Here.","once":true,"if":[{"type":"has","item":"item-goo","amount":3},{"type":"chance","percent":50}],
             "do":[{"type":"take","item":"item-goo","amount":3}]}]}}}"""
        val d = Dialogue.parse("x", json.byteInputStream())
        val o = d.nodes["a"]!!.options.single()
        assertEquals(Condition.Has("item-goo", 3), o.conditions[0])
        assertEquals(Action.TakeItem("item-goo", 3), o.actions.single())
        val spots = listOf((d.entries.single().conditions.single() as Condition.Chance).key, (o.conditions[1] as Condition.Chance).key)
        assertEquals(2, spots.toSet().size, spots.toString())
    }

    @Test
    fun `missing links and too many options are warned about`() {
        val json = """{"nodes":{"a":{"text":"hi","options":[{"text":"1","next":"nope"},{"text":"2"},{"text":"3"},{"text":"4"}]}}}"""
        val d = Dialogue.parse("x", json.byteInputStream())
        assertEquals(2, d.warnings.size, d.warnings.toString())
        assertEquals("a", d.entries.single().node)
    }

    @Test
    fun `speech wraps inside the talk area and pages after ten lines`() {
        val text = (1..120).joinToString(" ") { "word$it" }
        val pages = Npc3TalkLayout.wrap(text)
        assertTrue(pages.size > 1)
        for (page in pages) {
            assertTrue(page.size <= Npc3TalkLayout.LINES)
            page.forEachIndexed { i, line -> assertTrue(Npc3Text.width(line) <= Npc3TalkLayout.RIGHT - Npc3TalkLayout.lineX(i), line) }
        }
        assertEquals(text.replace(" ", ""), pages.flatten().joinToString("").replace(" ", ""))
    }
}
