package com.danidipp.sneakynpcs.talk

import com.danidipp.sneakynpcs.content.Fields
import com.danidipp.sneakynpcs.content.Findings
import com.google.gson.JsonParser
import kotlin.test.Test
import kotlin.test.assertEquals

class TalkMenuTest {
    private val d = Dialogue.read("Fox", Fields(JsonParser.parseString("""{
        "entries": [{"node": "crab", "if": [{"type": "chance", "percent": 6}]}, {"node": "hi"}],
        "nodes": {
          "crab": {"text": "The crab. Follow the crab.", "options": [{"id": "snap", "text": "Snap out of it!", "once": true, "next": "hi"}]},
          "hi": {"text": "Hi", "options": [{"id": "work", "text": "Work?", "next": "jobs"}, {"id": "quick", "text": "Ask Bob?", "next": "bob"}]},
          "jobs": {"text": "Bones or soap", "options": [{"id": "bones", "text": "Bones", "next": "bones"}, {"id": "soap", "text": "Soap", "next": "soap"}]},
          "bones": {"text": "Four bones", "options": [
            {"id": "bones_ok", "text": "Yes", "do": [{"type": "flag", "flag": "f_q_bones_taken"}], "next": "hi"},
            {"id": "bones_why", "text": "Why?", "next": "bones_why"}, {"id": "bones_no", "text": "No", "next": "jobs"}]},
          "bones_why": {"text": "They fall off", "options": [{"id": "bones_ok2", "text": "Yes", "do": [{"type": "flag", "flag": "f_q_bones_taken"}], "next": "hi"}]},
          "soap": {"text": "Two soap", "options": [{"id": "soap_ok", "text": "Yes", "do": [{"type": "flag", "flag": "f_q_soap_taken"}], "next": "hi"}, {"id": "soap_no", "text": "No", "next": "hi"}]},
          "bob": {"text": "Bob is far away", "options": [{"id": "bob_ok", "text": "I'll go", "do": [{"type": "flag", "flag": "f_q_bob_taken"}], "next": "hi"}, {"id": "bob_talk", "text": "Who is he?", "next": "bob_who"}]},
          "bob_who": {"text": "A gnome", "options": [{"id": "bob_back", "text": "I see", "next": "bob"}]},
          "paid": {"text": "Bones!", "options": [{"id": "pay", "text": "Here", "once": true, "do": [{"type": "take", "item": "bone"}, {"type": "flag", "flag": "f_q_bones_done"}]}]}
        }}""").asJsonObject, "dialogue", Findings()))

    private fun answers(node: String, vararg flags: String, hidden: Set<String> = emptySet()) =
        TalkMenu.visible(d, d.nodes.getValue(node), { it in flags }) { it.id !in hidden }.map { it.id }

    @Test
    fun `a taken quest leaves the menu it was offered in, and its offer can't be taken again`() {
        assertEquals(listOf("bones", "soap"), answers("jobs"))
        assertEquals(listOf("soap"), answers("jobs", "f_q_bones_taken"))
        assertEquals(listOf("bones_why", "bones_no"), answers("bones", "f_q_bones_taken"))
    }

    @Test
    fun `a line that says more than its quest stays`() {
        assertEquals(listOf("work", "quick"), answers("hi", "f_q_bob_taken"))
        assertEquals(listOf("bob_talk"), answers("bob", "f_q_bob_taken"))
    }

    @Test
    fun `a line whose answers are all gone leads back to the main menu, but a paid hand-in and the main menu stay as they are`() {
        assertEquals(listOf(TalkMenu.BACK), answers("jobs", "f_q_bones_taken", "f_q_soap_taken"))
        assertEquals(listOf(TalkMenu.BACK), answers("crab", hidden = setOf("snap")))
        assertEquals(emptyList(), answers("paid", hidden = setOf("pay")))
        assertEquals(emptyList(), answers("hi", hidden = setOf("work", "quick")))
    }

    @Test
    fun `a scene that opens by chance opens once a day, whatever its roll says after that`() {
        val seen = mutableSetOf<String>()
        fun start() = TalkMenu.start(d, { true }, seen::add)?.node
        assertEquals(listOf("crab", "hi", "hi"), listOf(start(), start(), start()))
        seen.clear()
        assertEquals("crab", start())
        assertEquals("hi", TalkMenu.start(d, { it.node == "hi" }, { error("the main menu has no daily limit") })?.node)
    }
}
