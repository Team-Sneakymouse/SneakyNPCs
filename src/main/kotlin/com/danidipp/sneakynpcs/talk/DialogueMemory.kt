package com.danidipp.sneakynpcs.talk

import com.danidipp.sneakynpcs.screens3.Npc3Memory
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.persistence.PersistentDataType

/**
 * What a character has been through in NPC conversations, kept on the player under one key per character
 * (`sneakynpcs:talk/<character uuid>`): flags set by dialogue (shared by every NPC), once-only options already picked
 * and once-only nodes already heard. Entries are `flag/<name>`, `once/<npc>/<option id>` and `node/<npc>/<node id>`.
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
    fun setFlag(player: Player, flag: String, on: Boolean) = set(player, "flag/${flag.lowercase()}", on)

    fun pickedOnce(player: Player, npcId: String, optionId: String) = has(player, "once/${npc(npcId)}/$optionId")
    fun markPicked(player: Player, npcId: String, optionId: String) = set(player, "once/${npc(npcId)}/$optionId", true)

    fun heardNode(player: Player, npcId: String, nodeId: String) = has(player, "node/${npc(npcId)}/$nodeId")
    fun markHeard(player: Player, npcId: String, nodeId: String) = set(player, "node/${npc(npcId)}/$nodeId", true)

    /** Forgets the current character's talk memory: everything, or only what concerns one NPC (flags stay then). */
    fun reset(player: Player, npcId: String? = null): Int {
        val entries = read(player)
        val gone = if (npcId == null) entries.toSet() else entries.filter { it.startsWith("once/${npc(npcId)}/") || it.startsWith("node/${npc(npcId)}/") }.toSet()
        write(player, entries - gone)
        return gone.size
    }
}
