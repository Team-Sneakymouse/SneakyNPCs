package com.danidipp.sneakynpcs.shop

import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

/** Counting, removing and fitting items in a player's inventory. Money is SneakyEconomy's ([com.danidipp.sneakynpcs.money.NpcMoney]). */
class BalanceService {
    private val magicItemKey = NamespacedKey("magicspells", "magicitem")

    private fun matchesCurrency(stack: ItemStack?, itemId: String): Boolean {
        return stack?.itemMeta?.persistentDataContainer
            ?.get(magicItemKey, PersistentDataType.STRING) == itemId
    }

    /** Removes [amount] items with MagicItem id [itemId], or nothing if the player has fewer. */
    fun removeItems(player: Player, itemId: String, amount: Long): Boolean {
        if (amount <= 0L) return true
        val inventory = player.inventory
        val removable = mutableListOf<Pair<Int, Int>>()
        var remaining = amount

        for (slot in 0 until inventory.size) {
            val stack = inventory.getItem(slot) ?: continue
            if (!matchesCurrency(stack, itemId)) continue
            val take = minOf(stack.amount.toLong(), remaining).toInt()
            if (take <= 0) continue
            removable.add(slot to take)
            remaining -= take.toLong()
            if (remaining <= 0L) break
        }

        if (remaining > 0L) return false

        for ((slot, take) in removable) {
            val stack = inventory.getItem(slot) ?: continue
            if (stack.amount <= take) inventory.setItem(slot, null)
            else {
                val updated = stack.clone()
                updated.amount = stack.amount - take
                inventory.setItem(slot, updated)
            }
        }
        return true
    }

    fun canFitItem(inventory: Inventory, item: ItemStack, amount: Int): Boolean {
        if (amount <= 0) return true

        var remaining = amount
        for (stack in inventory.storageContents) {
            if (stack == null || stack.type.isAir) {
                remaining -= item.maxStackSize
            } else if (stack.isSimilar(item)) {
                remaining -= (stack.maxStackSize - stack.amount)
            }
            if (remaining <= 0) return true
        }
        return false
    }
}
