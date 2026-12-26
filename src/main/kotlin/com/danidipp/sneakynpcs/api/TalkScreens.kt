package com.danidipp.sneakynpcs.api

import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.content.NpcSnapshot
import com.danidipp.sneakynpcs.talk.PlainTalk
import org.bukkit.plugin.java.JavaPlugin
import kotlin.random.Random

/**
 * Talks for people who aren't players here, like visitors of a website: only the words that every newcomer can hear
 * ([PlainTalk]). Nothing is given, taken, counted, remembered or fired. Main thread only. docs/integrations.md.
 */
class TalkScreens internal constructor(private val npcs: () -> NpcSnapshot, private val pick: (Int) -> Int = Random::nextInt) {
    data class Speaker(val id: String, val name: String, val title: String)

    /** [node] is for the next [answer] and nobody else's eyes. [text] may have a `{name}` in it: whom it is said to. No [answers]: the talk is over. */
    data class Said(val node: String, val text: String, val answers: List<String>)

    private var from: NpcSnapshot? = null
    private var talks: Map<String, PlainTalk> = emptyMap()

    private fun talks(): Map<String, PlainTalk> {
        val now = npcs()
        if (now !== from) {
            talks = now.all.mapNotNull { npc -> npc.dialogue?.let(PlainTalk::of)?.let { npc.id to it } }.toMap()
            from = now
        }
        return talks
    }

    /** Everybody who has something to say to a stranger. */
    fun speakers(): List<Speaker> = talks().keys.filter(ClosedNpcs::allowsAll).mapNotNull { id -> npcs()[id]?.let { Speaker(id, it.name, it.title) } }

    /** How a talk with [npc] begins, or null when they have nothing to say to a stranger. */
    fun start(npc: String): Said? = open(npc)?.start(pick)?.told()

    /** What follows [answer] (0 is the first) to [node], or null when that ends the talk, or isn't there any more. */
    fun answer(npc: String, node: String, answer: Int): Said? = open(npc)?.answer(node, answer, pick)?.told()

    private fun open(npc: String) = talks()[npc]?.takeIf { ClosedNpcs.allowsAll(npc) }

    private fun PlainTalk.Said.told() = Said(node, text, answers)

    companion object {
        /** Null while SneakyNPCs isn't running. */
        @JvmStatic
        fun get(): TalkScreens? = JavaPlugin.getPlugin(SneakyNPCs::class.java).takeIf { it.isEnabled }?.talkScreens
    }
}
