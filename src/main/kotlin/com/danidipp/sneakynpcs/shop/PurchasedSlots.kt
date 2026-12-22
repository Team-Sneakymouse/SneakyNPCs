package com.danidipp.sneakynpcs.shop

import org.bukkit.inventory.ItemStack

/**
 * Which inventory slots a delivery filled. `Inventory.addItem` doesn't say, and it merges into partial stacks, so the
 * delivery snapshots the slot amounts before and after and takes the difference. `addItem` only ever raises the amount of
 * a slot (it fills a similar partial stack or an empty slot), so the difference per slot is what the purchase added.
 */
internal object PurchasedSlots {
    /** The amount in each slot of [contents]; an empty slot is 0. */
    fun amounts(contents: Array<ItemStack?>): IntArray =
        IntArray(contents.size) { contents[it]?.takeUnless { stack -> stack.type.isAir }?.amount ?: 0 }

    /** Slot to the amount it gained between [before] and [after], in slot order; slots that did not gain are left out. */
    fun added(before: IntArray, after: IntArray): Map<Int, Int> {
        val gained = LinkedHashMap<Int, Int>()
        for (slot in 0 until minOf(before.size, after.size)) {
            if (after[slot] > before[slot]) gained[slot] = after[slot] - before[slot]
        }
        return gained
    }
}
