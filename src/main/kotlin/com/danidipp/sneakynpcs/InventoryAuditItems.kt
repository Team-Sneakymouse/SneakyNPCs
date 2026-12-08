package com.danidipp.sneakynpcs

import org.bukkit.inventory.ItemStack

object InventoryAuditItems {
    /** [amount] items of [template] as stacks for the transaction log: every item counted, none cut to a stack. */
    fun split(template: ItemStack, amount: Long): List<ItemStack> {
        if (template.type.isAir) return emptyList()
        return sizes(amount, template.maxStackSize).map { n -> template.clone().apply { this.amount = n } }
    }

    /** Stack sizes that add up to [amount], each at most [maxStack]. */
    fun sizes(amount: Long, maxStack: Int): List<Int> {
        if (amount <= 0L) return emptyList()
        val max = maxStack.coerceAtLeast(1).toLong()
        val out = ArrayList<Int>()
        var remaining = amount
        while (remaining > 0L) {
            val n = minOf(max, remaining)
            out += n.toInt()
            remaining -= n
        }
        return out
    }
}
