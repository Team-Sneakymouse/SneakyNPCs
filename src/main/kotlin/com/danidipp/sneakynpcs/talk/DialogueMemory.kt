package com.danidipp.sneakynpcs.talk

import com.danidipp.sneakynpcs.screens3.Npc3Memory
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.persistence.PersistentDataType

/**
 * What a character has been through in NPC conversations, kept on the player under one key per character
 * (`sneakynpcs:talk/<character uuid>`): flags set by dialogue (shared by every NPC), once-only options already picked
 * once-only nodes already heard and today's chance rolls. Entries are `flag/<name>`, `once/<npc>/<option id>`,
 * `node/<npc>/<node id>`, `roll/<npc>/<spot>=<day>:<0|1>` (one per spot; a new day replaces it) and
 * `daily/<npc>/<option id>=<day>:<count>` (picks today of an answer with a `daily` limit).
 */
object DialogueMemory {
    private fun key(player: Player) = NamespacedKey("sneakynpcs", "talk/${Npc3Memory.characterId(player)}")

    private fun read(player: Player): MutableSet<String> =
        player.persistentDataContainer.get(key(player), PersistentDataType.STRING)
            ?.split('\n')?.filter { it.isNotBlank() }?.toMutableSet() ?: mutableSetOf()

    private fun write(player: Player, entries: Set<String>) {
        if (entries.isEmpty()) player.persistentDataContainer.remove(key(player))
        else player.persistentDataContainer.set(key(player), PersistentDataType.STRING, entries.sorted().joinToString("\n"))
    }

    private fun has(player: Player, entry: String) = entry in read(player)

    private fun set(player: Player, entry: String, on: Boolean) {
        val entries = read(player)
        if (if (on) entries.add(entry) else entries.remove(entry)) write(player, entries)
    }

    private fun npc(id: String) = id.lowercase()

    fun hasFlag(player: Player, flag: String) = has(player, "flag/${flag.lowercase()}")

    /** The current character's flags, read once: for checking many of them in one go. */
    fun flags(player: Player): Flags = Flags(read(player))

    class Flags internal constructor(private val entries: Set<String>) {
        fun has(flag: String) = "flag/${flag.lowercase()}" in entries
    }

    fun setFlag(player: Player, flag: String, on: Boolean) = set(player, "flag/${flag.lowercase()}", on)

    fun pickedOnce(player: Player, npcId: String, optionId: String) = has(player, "once/${npc(npcId)}/$optionId")
    fun markPicked(player: Player, npcId: String, optionId: String) = set(player, "once/${npc(npcId)}/$optionId", true)

    fun heardNode(player: Player, npcId: String, nodeId: String) = has(player, "node/${npc(npcId)}/$nodeId")
    fun markHeard(player: Player, npcId: String, nodeId: String) = set(player, "node/${npc(npcId)}/$nodeId", true)

    /**
     * The chance roll for [spot] on [day] (epoch day): rolled once per character, NPC, spot and day, then kept, so
     * closing and reopening the talk doesn't re-roll it. [roll] makes a fresh one.
     */
    fun roll(player: Player, npcId: String, spot: String, day: Long, roll: () -> Boolean): Boolean {
        val prefix = "roll/${npc(npcId)}/$spot="
        val entries = read(player)
        val old = entries.firstOrNull { it.startsWith(prefix) }
        val parts = old?.removePrefix(prefix)?.split(':')
        if (parts != null && parts.getOrNull(0)?.toLongOrNull() == day) return parts.getOrNull(1) == "1"
        val hit = roll()
        if (old != null) entries.remove(old)
        entries.add("$prefix$day:${if (hit) 1 else 0}")
        write(player, entries)
        return hit
    }

    /** How often this character picked [optionId] of [npcId] on epoch [day] (for answers with a `daily` limit). */
    fun pickedToday(player: Player, npcId: String, optionId: String, day: Long): Int {
        val prefix = "daily/${npc(npcId)}/$optionId="
        val parts = read(player).firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix)?.split(':')
        return if (parts?.getOrNull(0)?.toLongOrNull() == day) parts.getOrNull(1)?.toIntOrNull() ?: 0 else 0
    }

    /** Counts one more pick of [optionId] today; a new day starts the count over. */
    fun markPickedToday(player: Player, npcId: String, optionId: String, day: Long) {
        val prefix = "daily/${npc(npcId)}/$optionId="
        val count = pickedToday(player, npcId, optionId, day) + 1
        val entries = read(player)
        entries.removeIf { it.startsWith(prefix) }
        entries.add("$prefix$day:$count")
        write(player, entries)
    }

    /** True the first time today (epoch [day]) this character talks to [npcId]; then remembers it. */
    fun firstTalkToday(player: Player, npcId: String, day: Long): Boolean {
        val prefix = "day/${npc(npcId)}="
        val entries = read(player)
        val old = entries.firstOrNull { it.startsWith(prefix) }
        if (old == "$prefix$day") return false
        if (old != null) entries.remove(old)
        entries.add("$prefix$day")
        write(player, entries)
        return true
    }

    /** Forgets the current character's talk memory: everything, or only what concerns one NPC (flags stay then). */
    fun reset(player: Player, npcId: String? = null): Int {
        val entries = read(player)
        val gone = if (npcId == null) entries.toSet() else entries.filter { it.startsWith("once/${npc(npcId)}/") || it.startsWith("node/${npc(npcId)}/") || it.startsWith("roll/${npc(npcId)}/") || it.startsWith("daily/${npc(npcId)}/") || it.startsWith("day/${npc(npcId)}=") }.toSet()
        write(player, entries - gone)
        return gone.size
    }
}
