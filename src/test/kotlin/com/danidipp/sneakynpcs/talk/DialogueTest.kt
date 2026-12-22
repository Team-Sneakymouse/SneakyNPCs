package com.danidipp.sneakynpcs.talk

import com.danidipp.sneakynpcs.content.Fields
import com.danidipp.sneakynpcs.content.Findings
import com.danidipp.sneakynpcs.screens3.Npc3TalkLayout
import com.danidipp.sneakynpcs.screens3.Npc3Text
import com.google.gson.JsonParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DialogueTest {
    private val findings = Findings()
    private fun read(json: String) = Dialogue.read("x", Fields(JsonParser.parseString(json).asJsonObject, "dialogue", findings))

    @Test
    fun `turn-ins parse has and take, and chance rolls get a spot each`() {
        val d = read("""{"entries":[{"node":"a","if":[{"type":"chance","percent":25}]}],"nodes":{"a":{"text":"hi","options":[
            {"id":"give","text":"Here.","once":true,"if":[{"type":"has","item":"item-goo","amount":3},{"type":"chance","percent":50}],
             "do":[{"type":"take","item":"item-goo","amount":3}]}]}}}""")
        val o = d.nodes["a"]!!.options.single()
        assertEquals(Condition.Has("item-goo", 3), o.conditions[0])
        assertEquals(Action.TakeItem("item-goo", 3), o.actions.single())
        val spots = listOf((d.entries.single().conditions.single() as Condition.Chance).key, (o.conditions[1] as Condition.Chance).key)
        assertEquals(listOf("entry/a#0", "opt/a/give#1"), spots) // saved on the player: never changes
        assertEquals(emptyList(), findings.errors + findings.remarks)
    }

    @Test
    fun `missing links, too many options and unknown keys are remarked on`() {
        read("""{"entries":[{"node":"a"}],"nodes":{"a":{"text":"hi","mood":"sad","options":[{"text":"1","next":"nope"},{"text":"2"},{"text":"3"},{"text":"4"}]}}}""")
        assertEquals(
            listOf("dialogue.nodes.a.mood: unknown key, ignored", "dialogue.nodes.a: has 4 options; at most 3 show at once", "dialogue.nodes.a: option 'a.0' leads to missing node 'nope'"),
            findings.remarks.map { it.toString() },
        )
        assertEquals(emptyList(), findings.errors)
    }

    @Test
    fun `a condition or action the game doesn't know is an error, not a talk that skips it`() {
        read("""{"entries":[{"node":"a","if":[{"type":"flagg","flag":"x"}]}],"nodes":{"a":{"text":"hi","do":[{"type":"gift"},{"type":"take","amount":0,"item":"i"},{"type":"flag"}]}}}""")
        assertEquals(
            listOf("dialogue.nodes.a.do[0].type: is not an action", "dialogue.nodes.a.do[1].amount: must be at least 1, not 0", "dialogue.nodes.a.do[2].flag: is required", "dialogue.entries[0].if[0].type: is not a condition"),
            findings.errors.map { it.toString() },
        )
    }

    @Test
    fun `quests and steps follow questOrder, the rest come after`() {
        fun quest(id: String) = """{"type":"flag","flag":"${id}_taken"}"""
        val d = read("""{"entries":[{"node":"a"}],"questOrder":["c","s2","a"],"nodes":{"a":{"text":"hi","do":[${quest("a")},${quest("b")},${quest("c")}]}},
            "quests":{"a":{"title":"A"},"b":{"title":"B"},"c":{"title":"C"},"s1":{"title":"S1","taken":"x","at":"Y"},"s2":{"title":"S2","taken":["x","y"],"at":"Y"}}}""")
        assertEquals(listOf("c", "a", "b"), d.quests.map { it.id })
        assertEquals(listOf("s2", "s1"), d.steps.map { it.id })
        assertEquals(emptyList(), findings.errors + findings.remarks)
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
