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
 * `daily/<npc>/<option id>=<day>:<count>` (picks today of an answer with a `daily` limit), `day/<npc>=<day>` (the last
 * day they talked) and `scene/<npc>/<node id>=<day>` (the last day a scene that opens by chance opened the talk).
 *
 * What an NPC with an [Dialogue.account] dialogue remembers is under `sneakynpcs:talk/account` instead, for all of the
 * account's characters. A flag set there counts for each of them, whichever NPC asks.
 */
object DialogueMemory {
    /** Told after a player's flags may have changed; set on enable ([QuestTracker]). */
    internal var changed: (Player) -> Unit = {}

    private fun key(player: Player, account: Boolean) =
        NamespacedKey("sneakynpcs", if (account) "talk/account" else "talk/${Npc3Memory.characterId(player)}")

    private fun read(player: Player, account: Boolean): MutableSet<String> =
        player.persistentDataContainer.get(key(player, account), PersistentDataType.STRING)
            ?.split('\n')?.filter { it.isNotBlank() }?.toMutableSet() ?: mutableSetOf()

    private fun write(player: Player, account: Boolean, entries: Set<String>) {
        if (entries.isEmpty()) player.persistentDataContainer.remove(key(player, account))
        else player.persistentDataContainer.set(key(player, account), PersistentDataType.STRING, entries.sorted().joinToString("\n"))
    }

    private fun has(player: Player, account: Boolean, entry: String) = entry in read(player, account)

    private fun set(player: Player, account: Boolean, entry: String, on: Boolean) {
        val entries = read(player, account)
        if (if (on) entries.add(entry) else entries.remove(entry)) write(player, account, entries)
    }

    private fun npc(id: String) = id.lowercase()

    fun hasFlag(player: Player, flag: String) = flags(player).has(flag)

    /** The current character's flags and the account's, read once: for checking many of them in one go. */
    fun flags(player: Player): Flags = Flags(read(player, false) + read(player, true))

    class Flags internal constructor(private val entries: Set<String>) {
        fun has(flag: String) = "flag/${flag.lowercase()}" in entries
    }

    /** [account]: the dialogue that says so is remembered for the whole account. A flag taken away is gone from both. */
    fun setFlag(player: Player, flag: String, on: Boolean, account: Boolean = false) {
        set(player, account, "flag/${flag.lowercase()}", on)
        if (!on) set(player, !account, "flag/${flag.lowercase()}", false)
        changed(player)
    }

    fun pickedOnce(player: Player, npcId: String, account: Boolean, optionId: String) = has(player, account, "once/${npc(npcId)}/$optionId")
    fun markPicked(player: Player, npcId: String, account: Boolean, optionId: String) = set(player, account, "once/${npc(npcId)}/$optionId", true)

    fun heardNode(player: Player, npcId: String, account: Boolean, nodeId: String) = has(player, account, "node/${npc(npcId)}/$nodeId")
    fun markHeard(player: Player, npcId: String, account: Boolean, nodeId: String) = set(player, account, "node/${npc(npcId)}/$nodeId", true)

    /**
     * The chance roll for [spot] on [day] (epoch day): rolled once per character, NPC, spot and day, then kept, so
     * closing and reopening the talk doesn't re-roll it. [roll] makes a fresh one.
     */
    fun roll(player: Player, npcId: String, account: Boolean, spot: String, day: Long, roll: () -> Boolean): Boolean {
        val prefix = "roll/${npc(npcId)}/$spot="
        val entries = read(player, account)
        val old = entries.firstOrNull { it.startsWith(prefix) }
        val parts = old?.removePrefix(prefix)?.split(':')
        if (parts != null && parts.getOrNull(0)?.toLongOrNull() == day) return parts.getOrNull(1) == "1"
        val hit = roll()
        if (old != null) entries.remove(old)
        entries.add("$prefix$day:${if (hit) 1 else 0}")
        write(player, account, entries)
        return hit
    }

    /** How often this character picked [optionId] of [npcId] on epoch [day] (for answers with a `daily` limit). */
    fun pickedToday(player: Player, npcId: String, account: Boolean, optionId: String, day: Long): Int {
        val prefix = "daily/${npc(npcId)}/$optionId="
        val parts = read(player, account).firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix)?.split(':')
        return if (parts?.getOrNull(0)?.toLongOrNull() == day) parts.getOrNull(1)?.toIntOrNull() ?: 0 else 0
    }

    /** Counts one more pick of [optionId] today; a new day starts the count over. */
    fun markPickedToday(player: Player, npcId: String, account: Boolean, optionId: String, day: Long) {
        val prefix = "daily/${npc(npcId)}/$optionId="
        val count = pickedToday(player, npcId, account, optionId, day) + 1
        val entries = read(player, account)
        entries.removeIf { it.startsWith(prefix) }
        entries.add("$prefix$day:$count")
        write(player, account, entries)
    }

    /** True the first time today (epoch [day]) this character talks to [npcId]; then remembers it. */
    fun firstTalkToday(player: Player, npcId: String, account: Boolean, day: Long): Boolean = firstToday(player, account, "day/${npc(npcId)}=", day)

    /** True the first time today (epoch [day]) [npcId] opens a talk with scene [node]; then remembers it. */
    fun firstTimeToday(player: Player, npcId: String, account: Boolean, node: String, day: Long): Boolean =
        firstToday(player, account, "scene/${npc(npcId)}/$node=", day)

    private fun firstToday(player: Player, account: Boolean, prefix: String, day: Long): Boolean {
        val entries = read(player, account)
        val old = entries.firstOrNull { it.startsWith(prefix) }
        if (old == "$prefix$day") return false
        if (old != null) entries.remove(old)
        entries.add("$prefix$day")
        write(player, account, entries)
        return true
    }

    /** Forgets the current character's talk memory and the account's: everything, or only what concerns one NPC (flags stay then). */
    fun reset(player: Player, npcId: String? = null): Int = (reset(player, npcId, false) + reset(player, npcId, true)).also { changed(player) }

    private fun reset(player: Player, npcId: String?, account: Boolean): Int {
        val entries = read(player, account)
        val gone = if (npcId == null) entries.toSet() else entries.filter { it.startsWith("once/${npc(npcId)}/") || it.startsWith("node/${npc(npcId)}/") || it.startsWith("roll/${npc(npcId)}/") || it.startsWith("daily/${npc(npcId)}/") || it.startsWith("scene/${npc(npcId)}/") || it.startsWith("day/${npc(npcId)}=") }.toSet()
        write(player, account, entries - gone)
        return gone.size
    }
}
