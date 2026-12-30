package com.danidipp.sneakynpcs.talk

import com.danidipp.sneakynpcs.SneakyNPCs
import me.clip.placeholderapi.PlaceholderAPI
import org.bukkit.Bukkit
import org.bukkit.SoundCategory
import org.bukkit.entity.Player

/**
 * The Questing License (SneakyWishes license type `questing`, Rob 2026-12-04): without one carried, a character can't
 * pick Talk answers that start or hand in a quest, nor open an NPC's Quests row. Those show "[Need Questing License!]"
 * in red and play lom:fail_wrong when clicked. Read through PlaceholderAPI (`%sneakywishes_license_questing%`), so
 * there is no compile dependency; with SneakyWishes or PlaceholderAPI off, nobody is locked out.
 * The NPCs in [FREE] never ask for it.
 */
object QuestingLicense {
    const val TYPE = "questing"
    const val NEED = "[Need Questing License!]"
    /** NPCs whose quests need no license: Professor Oakley (Rob, 2026-12-30) */
    private val FREE = setOf("professoroakley")
    private const val FAIL_SOUND = "lom:fail_wrong"

    fun needed(npc: String): Boolean = npc.lowercase() !in FREE

    /** True when [player] may start and hand in quests at [npc]. */
    fun allows(player: Player, npc: String): Boolean = !needed(npc) || has(player)

    private fun has(player: Player): Boolean {
        val pm = Bukkit.getPluginManager()
        if (!pm.isPluginEnabled("SneakyWishes") || !pm.isPluginEnabled("PlaceholderAPI")) return true
        return PlaceholderAPI.setPlaceholders(player, "%sneakywishes_license_$TYPE%").trim().equals("true", ignoreCase = true)
    }

    fun refuse(player: Player) {
        player.playSound(player.location, FAIL_SOUND, SoundCategory.MASTER, 1f, 1f)
    }

    /** True when picking [o] starts a quest or hands one in: it sets one of any quest's taken or done flags. */
    fun questing(o: DialogueOption): Boolean {
        val sets = o.actions.map { if (it is Action.Once) it.action else it }.filterIsInstance<Action.SetFlag>()
            .filter { it.set }.map { it.flag.lowercase() }.toSet()
        if (sets.isEmpty()) return false
        return SneakyNPCs.getInstance().npcs.dialogues.any { d ->
            d.quests.any { q -> (q.takenFlags + q.doneFlags).any { it.lowercase() in sets } }
        }
    }
}
