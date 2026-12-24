package com.danidipp.sneakynpcs.talk

import com.danidipp.sneakynpcs.content.Fields
import com.danidipp.sneakynpcs.content.Findings
import com.google.gson.JsonParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** What a stranger can hear, with a made-up NPC. */
class PlainTalkTest {
    private fun talk(json: String) = PlainTalk.of(Dialogue.read("x", Fields(JsonParser.parseString(json).asJsonObject, "dialogue", Findings())))
    private val first: (Int) -> Int = { 0 }

    @Test
    fun `only plain words are left`() {
        val t = assertNotNull(talk("""{"entries":[
            {"node":"friend","if":[{"type":"flag","flag":"met"}]},{"node":"hello"}],"nodes":{
            "friend":{"text":"You again, and your secret."},
            "hello":{"text":"Hello {name}.","options":[
              {"text":"Give me a job","next":"job","do":[{"type":"flag","flag":"x_taken"}]},
              {"text":"Here is your fish","next":"job","if":[{"type":"has","item":"fish"}]},
              {"text":"A coin?","next":"job","once":true},
              {"text":"Another?","next":"job","daily":3},
              {"text":"Shop","next":"@hub"},
              {"text":"What does %player_name% weigh?","next":"job"},
              {"text":"Pay me","next":"gift"},
              {"text":"How is the sea?","next":"sea","do":[{"type":"sound","sound":"s"}]},
              {"text":"Bye"}]},
            "job":{"text":"Work."},
            "gift":{"text":"For you.","do":[{"type":"item","item":"goo"}]},
            "sea":{"text":"Wet.","options":[{"text":"Only for you","next":"job","if":[{"type":"permission","permission":"p"}]}]}}}"""))
        val hello = t.start(first)
        assertEquals("Hello {name}.", hello.text)
        assertEquals(listOf("How is the sea?", "Bye"), hello.answers)
        assertEquals(PlainTalk.Said("sea", "Wet.", emptyList()), t.answer("hello", 0, first))
        for (n in listOf(1, 2, -1, 99)) assertNull(t.answer("hello", n, first))
        assertNull(t.answer("nowhere", 0, first))
    }

    @Test
    fun `nothing for a stranger, no talk`() {
        assertNull(talk("""{"entries":[{"node":"a","if":[{"type":"noflag","flag":"met"}]}],"nodes":{"a":{"text":"hi"}}}"""))
        assertNull(talk("""{"entries":[{"node":"a"}],"nodes":{"a":{"text":"hi","do":[{"type":"command","command":"op %player%"}]}}}"""))
        assertNull(talk("""{"entries":[{"node":"a"}],"nodes":{"a":{"text":"You have %gold%"}}}"""))
        // One of its other ways to say it is filled in: then it's left out whole.
        assertNull(talk("""{"entries":[{"node":"a"}],"nodes":{"a":{"text":"hi","alt":["hi %player%"]}}}"""))
    }

    @Test
    fun `a chat is another one than the last`() {
        val t = assertNotNull(talk("""{"entries":[{"node":"a","also":["b","paid"]}],"chat":["c"],"nodes":{
            "a":{"text":"A","options":[{"text":"More","next":"@chat"}]},"b":{"text":"B"},"c":{"text":"C"},
            "paid":{"text":"P","do":[{"type":"money","currency":"coin","amount":1}]}}}"""))
        assertEquals(setOf("A", "B"), (0..1).map { n -> t.start { size -> n.coerceAtMost(size - 1) }.text }.toSet())
        assertEquals(setOf("B", "C"), (0..1).map { n -> t.answer("a", 0) { size -> n.coerceAtMost(size - 1) }!!.text }.toSet())
    }
}
