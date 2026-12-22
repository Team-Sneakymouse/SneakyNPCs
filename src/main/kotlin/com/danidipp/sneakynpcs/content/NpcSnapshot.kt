package com.danidipp.sneakynpcs.content

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.talk.Dialogue

/** Every NPC of the server at one moment. Never changes; a load makes the next one. */
class NpcSnapshot(npcs: Collection<NPC>) {
    /** by id, in the order of their lower-case ids */
    private val byId: Map<String, NPC> = npcs.sortedBy { it.id.lowercase() }.associateBy { it.id }
    private val byAnyCase: Map<String, NPC> =
        npcs.flatMap { npc -> npc.aliases.map { it.lowercase() to npc } }.toMap() + npcs.associateBy { it.id.lowercase() }
    private val sharedNames: Set<String> = npcs.groupingBy { it.name }.eachCount().filterValues { it > 1 }.keys

    val ids: Set<String> get() = byId.keys
    val all: Collection<NPC> get() = byId.values

    /** Every NPC's dialogue, in the order the quest log lists them. */
    val dialogues: List<Dialogue> = all.mapNotNull { it.dialogue }

    operator fun get(id: String): NPC? = byId[id]

    /** The NPC with [id] in any case, or the one that had it before it was renamed. */
    fun find(id: String): NPC? = byAnyCase[id.lowercase()]

    /**
     * The NPC's name for lists like the quest log, with its title in front when other NPCs share the name ("Royal
     * Jimmy", Rob 2026-12-03).
     */
    fun nameOf(id: String): String {
        val npc = find(id) ?: return spacedName(id)
        return if (npc.name in sharedNames && npc.title.isNotBlank()) "${npc.title} ${npc.name}" else npc.name
    }

    companion object {
        val EMPTY = NpcSnapshot(emptyList())
    }
}
