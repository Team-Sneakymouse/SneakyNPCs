package com.danidipp.sneakynpcs.talk

import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.api.ClosedNpcs
import com.danidipp.sneakynpcs.content.NpcSnapshot
import com.danidipp.sneakynpcs.money.Pockets
import com.sneakyitems.util.magicitems.MagicItemBehaviorKeys
import com.sneakyitems.util.magicitems.MagicItems
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

/**
 * The quests a character has on the go, read from the NPCs' dialogues ([Dialogue.quests]) and their talk memory
 * ([DialogueMemory]): accepted (`<quest>_taken`) and not finished (`<quest>_done`). Also the item counting and taking
 * the talk screen and the quest log share.
 */
object QuestBook {
    /** [npcId]: the NPC it's handed in at, [dialogue]: that NPC's, [from]: the NPC whose dialogue has the quest */
    data class Active(val npcId: String, val dialogue: Dialogue, val quest: Quest, val from: String = npcId) {
        /** Names this quest among everybody's: two NPCs may each have a step with the same id. */
        val key get() = "$from/${quest.id}"
    }

    /** Which item ids are cash of SneakyEconomy; set on enable. */
    var isCash: (String) -> Boolean = { false }

    private fun taken(flags: DialogueMemory.Flags, quest: Quest) = quest.takenFlags.isNotEmpty() && quest.takenFlags.all(flags::has)
    private fun done(flags: DialogueMemory.Flags, quest: Quest) = quest.doneFlags.any(flags::has)

    /** Every quest the current character accepted and hasn't handed in, NPC by NPC; none from or for an NPC that's shut ([ClosedNpcs]), or for one that's missing. */
    fun active(player: Player, npcs: NpcSnapshot = SneakyNPCs.getInstance().npcs): List<Active> {
        val flags = DialogueMemory.flags(player)
        return npcs.dialogues.filter { ClosedNpcs.allows(it.npcId, player) }
            .flatMap { d -> (d.quests + d.steps).filter { taken(flags, it) && !done(flags, it) }.mapNotNull { at(flags, npcs, d, it) } }
            .filter { ClosedNpcs.allows(it.npcId, player) }
    }

    /** Whether the character's flags say quest [key] ([Active.key]) is over: handed in, or not theirs any more. One no NPC has now isn't. */
    fun over(player: Player, key: String, npcs: NpcSnapshot): Boolean {
        val quests = npcs.dialogues.filter { key.startsWith(it.npcId + "/") }.flatMap { d -> (d.quests + d.steps).filter { "${d.npcId}/${it.id}" == key } }
        if (quests.isEmpty()) return false
        val flags = DialogueMemory.flags(player)
        return quests.none { taken(flags, it) && !done(flags, it) }
    }

    /**
     * Where [quest] (from [giver]) is handed in: a cross-NPC step goes to its `at` NPC, at the first of its
     * hand-in nodes whose entry flags pass for this character (a node that isn't an entry always counts), with that
     * entry's `has` checks as its items. Null while that NPC isn't there.
     */
    private fun at(flags: DialogueMemory.Flags, npcs: NpcSnapshot, giver: Dialogue, quest: Quest): Active? {
        if (!quest.step) return Active(giver.npcId, giver, quest)
        val target = if (quest.at == null) giver else npcs.find(quest.at)?.dialogue ?: return null
        val candidates = quest.nodes.ifEmpty {
            target.entries.filter { e -> quest.takenFlags.all { Condition.Flag(it, true) in e.conditions } }.map { it.node }
        }.filter { it in target.nodes }
        fun entry(node: String) = target.entries.firstOrNull { it.node == node }
        fun flagsPass(e: Dialogue.Entry) = e.conditions.filterIsInstance<Condition.Flag>().all { flags.has(it.flag) == it.set }
        val node = candidates.firstOrNull { n -> entry(n)?.let(::flagsPass) ?: true } ?: candidates.firstOrNull()
        val items = node?.let(::entry)?.conditions?.filterIsInstance<Condition.Has>().orEmpty()
        return Active(target.npcId, target, quest.copy(turnIn = node, items = items), giver.npcId)
    }

    /** Carries everything [quest] asks for (and it has a turn-in to go to); a cross-NPC step that asks for nothing is always ready. */
    fun ready(player: Player, quest: Quest) =
        quest.turnIn != null && (quest.items.isNotEmpty() || quest.step) && quest.items.all { carried(player, it.item) >= it.amount }

    /** The first quest this NPC's character can hand in right now, or null. */
    fun readyAt(player: Player, npcId: String): Active? =
        active(player).firstOrNull { it.npcId.equals(npcId, ignoreCase = true) && ready(player, it.quest) }

    /**
     * How many of MagicItem [item] the player carries; for a species ([Sneakymon]) 1 if they have one. Cash (coins, notes, gold bars) counts only where the economy's
     * counter takes it from (storage slots and the off-hand), so a step is never offered that the counter then refuses.
     */
    fun carried(player: Player, item: String): Int {
        if (isCash(item)) return Pockets.count(player, item)
        Sneakymon.speciesOf(item)?.let { return if (Sneakymon.source.owns(player, it)) 1 else 0 }
        return player.inventory.contents.sumOf { s -> if (s != null && MagicItemBehaviorKeys.readMagicItemName(s) == item) s.amount else 0 }
    }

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
    fun give(player: Player, item: String, amount: Int): ItemStack? = make(player, item, amount)?.also { hand(player, it) }

    /** Makes [amount] of MagicItem [item] for [player] without giving it to them (as one stack, however big); null if it doesn't exist. */
    fun make(player: Player, item: String, amount: Int): ItemStack? =
        MagicItems.getMagicItemFromString(item)?.createFor(player, amount)?.also { it.amount = amount }

    /** Hands over [items] in stacks of the item's size; what doesn't fit drops at [player]'s feet. */
    fun hand(player: Player, items: ItemStack) {
        val max = items.maxStackSize.coerceAtLeast(1)
        var remaining = items.amount
        while (remaining > 0) {
            val stack = items.clone().apply { this.amount = minOf(max, remaining) }
            remaining -= stack.amount
            player.inventory.addItem(stack).values.forEach { player.world.dropItemNaturally(player.location, it) }
        }
    }

    /** A picture of MagicItem [item] for a screen ([amount] capped to a stack), or null if it doesn't exist. */
    fun icon(player: Player, item: String, amount: Int = 1): ItemStack? {
        Sneakymon.speciesOf(item)?.let { return Sneakymon.source.icon(it) }
        val magic = MagicItems.getMagicItemFromString(item) ?: return null
        return magic.createFor(player, 1).apply { this.amount = amount.coerceIn(1, maxStackSize.coerceAtLeast(1)) }
    }
}
