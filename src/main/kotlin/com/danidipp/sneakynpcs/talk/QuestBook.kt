package com.danidipp.sneakynpcs.talk

import com.sneakyitems.util.magicitems.MagicItemBehaviorKeys
import com.sneakyitems.util.magicitems.MagicItems
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

/**
 * The quests a character has on the go, read from the dialogue files ([Dialogue.quests]) and their talk memory
 * ([DialogueMemory]): accepted (`<quest>_taken`) and not finished (`<quest>_done`). Also the item counting and taking
 * the talk screen and the craft screen share.
 */
object QuestBook {
    /** [npcId]: the dialogue's NPC (as in npc/<id>.yml), [dialogue]: its file */
    data class Active(val npcId: String, val dialogue: Dialogue, val quest: Quest)

    fun taken(player: Player, quest: Quest) = DialogueMemory.hasFlag(player, quest.id + Dialogue.TAKEN)
    fun done(player: Player, quest: Quest) = DialogueMemory.hasFlag(player, quest.id + Dialogue.DONE)

    /** Every quest the current character accepted and hasn't handed in, NPC by NPC in file order. */
    fun active(player: Player): List<Active> = Dialogue.all().flatMap { d ->
        d.quests.filter { taken(player, it) && !done(player, it) }.map { Active(d.npcId, d, it) }
    }

    /** Carries everything [quest] asks for (and it has a turn-in to go to). */
    fun ready(player: Player, quest: Quest) =
        quest.turnIn != null && quest.items.isNotEmpty() && quest.items.all { carried(player, it.item) >= it.amount }

    /** The first quest this NPC's character can hand in right now, or null. */
    fun readyAt(player: Player, npcId: String): Active? =
        active(player).firstOrNull { it.npcId.equals(npcId, ignoreCase = true) && ready(player, it.quest) }

    /** How many of MagicItem [item] the player carries. */
    fun carried(player: Player, item: String): Int =
        player.inventory.contents.sumOf { s -> if (s != null && MagicItemBehaviorKeys.readMagicItemName(s) == item) s.amount else 0 }

    /** Removes up to [amount] of MagicItem [item]; returns what was taken (for the transaction log). */
    fun take(player: Player, item: String, amount: Int): List<ItemStack> {
        var remaining = amount
        val removed = mutableListOf<ItemStack>()
        val inv = player.inventory
        for (slot in 0 until inv.size) {
            if (remaining <= 0) break
            val stack = inv.getItem(slot) ?: continue
            if (MagicItemBehaviorKeys.readMagicItemName(stack) != item) continue
            val n = minOf(stack.amount, remaining)
            removed += stack.clone().apply { this.amount = n }
            remaining -= n
            if (stack.amount <= n) inv.setItem(slot, null) else inv.setItem(slot, stack.clone().apply { this.amount = stack.amount - n })
        }
        return removed
    }

    /** Gives [amount] of MagicItem [item] (what doesn't fit drops at their feet); null if the item doesn't exist. */
    fun give(player: Player, item: String, amount: Int): ItemStack? {
        val magic = MagicItems.getMagicItemFromString(item) ?: return null
        val template = magic.createFor(player, amount)
        var remaining = amount
        val max = template.maxStackSize.coerceAtLeast(1)
        while (remaining > 0) {
            val stack = template.clone().apply { this.amount = minOf(max, remaining) }
            remaining -= stack.amount
            player.inventory.addItem(stack).values.forEach { player.world.dropItemNaturally(player.location, it) }
        }
        return template.clone().apply { this.amount = amount }
    }

    /** A picture of MagicItem [item] for a screen ([amount] capped to a stack), or null if it doesn't exist. */
    fun icon(player: Player, item: String, amount: Int = 1): ItemStack? {
        val magic = MagicItems.getMagicItemFromString(item) ?: return null
        return magic.createFor(player, 1).apply { this.amount = amount.coerceIn(1, maxStackSize.coerceAtLeast(1)) }
    }
}
