package com.danidipp.sneakynpcs.api

import com.danidipp.sneakynpcs.NPCGui
import com.danidipp.sneakynpcs.screens3.Npc3Journal
import com.danidipp.sneakynpcs.screens3.Npc3Papers
import com.danidipp.sneakynpcs.screens3.Npc3QuestLog
import com.danidipp.sneakynpcs.screens3.Npc3Screen
import com.danidipp.sneakynpcs.screens3.Npc3Talk
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import java.util.concurrent.ConcurrentHashMap
import java.util.function.Predicate

/**
 * NPCs another plugin has shut for now: nothing of theirs opens (hub, shop, talk), and their quests are in no quest log
 * or journal and remind nobody. Nothing is forgotten: [open] brings it all back as it was. Only the plugin that shuts one
 * says so, each time SneakyNPCs starts; nothing is saved here. Main thread only. docs/integrations.md.
 */
object ClosedNpcs {
    /** Told after an NPC is shut or opened; set on enable. */
    internal var changed: () -> Unit = {}

    private val closed = ConcurrentHashMap<String, Predicate<Player>>()

    /** Shuts [npc] (any case) for everybody but whom [still] lets in, windows that are open now included. */
    @JvmStatic
    fun close(npc: String, still: Predicate<Player>) {
        closed[npc.lowercase()] = still
        for (player in Bukkit.getOnlinePlayers()) {
            val shut = when (val holder = (player.openInventory.topInventory as Inventory?)?.getHolder(false)) {
                is Npc3Screen -> !allows(holder.npcId, player)
                is Npc3Talk -> !allows(holder.npcId, player)
                is NPCGui -> !allows(holder.npc.id, player)
                // these don't know whose they show: a list of quests was made when it opened
                is Npc3Papers, is Npc3QuestLog, is Npc3Journal -> !still.test(player)
                else -> false
            }
            if (shut) player.closeInventory()
        }
        changed()
    }

    @JvmStatic
    fun open(npc: String) {
        closed.remove(npc.lowercase())
        changed()
    }

    /** Whether [player] gets anything from [npc] now. */
    @JvmStatic
    fun allows(npc: String, player: Player): Boolean = closed[npc.lowercase()]?.test(player) ?: true

    /** Whether [npc] is open for everybody, also for people who aren't players here. */
    internal fun allowsAll(npc: String): Boolean = !closed.containsKey(npc.lowercase())
}
