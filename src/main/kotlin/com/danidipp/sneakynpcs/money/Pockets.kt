package com.danidipp.sneakynpcs.money

import com.sneakyitems.util.magicitems.MagicItemBehaviorKeys
import com.sneakyitems.util.magicitems.MagicItems
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

/**
 * Cash items in a player's inventory, counted where SneakyEconomy's counter takes them from (statement 54): the
 * storage slots, hotbar included, and the off-hand. Not armor, the cursor or containers.
 */
object Pockets {
    /** How many of cash item [itemId] [player] carries where the counter can take them. */
    fun count(player: Player, itemId: String): Int {
        val inv = player.inventory
        return (inv.storageContents.asList() + inv.itemInOffHand).sumOf { stack ->
            if (stack != null && !stack.type.isAir && MagicItemBehaviorKeys.readMagicItemName(stack) == itemId) stack.amount else 0
        }
    }

    /** [player]'s carried count of each of [itemIds] that they carry at all. */
    fun counts(player: Player, itemIds: Collection<String>): Map<String, Int> =
        itemIds.associateWith { count(player, it) }.filterValues { it > 0 }

    /**
     * Hands over cash items the economy issued: into the inventory, and what doesn't fit drops at their feet, as coins
     * do. Returns the stacks given, for the transaction log; an item SneakyItems doesn't know is logged and skipped.
     */
    fun give(player: Player, items: Map<String, Int>): List<ItemStack> {
        val given = ArrayList<ItemStack>()
        for ((id, amount) in items) {
            if (amount <= 0) continue
            val magic = MagicItems.getMagicItemFromString(id) ?: run {
                player.server.logger.severe("SneakyNPCs: issued cash item '$id' x$amount for ${player.name} doesn't exist; it was not handed over")
                null
            } ?: continue
            val template = magic.createFor(player, amount)
            val max = template.maxStackSize.coerceAtLeast(1)
            var remaining = amount
            while (remaining > 0) {
                val stack = template.clone().apply { this.amount = minOf(max, remaining) }
                remaining -= stack.amount
                given += stack.clone()
                player.inventory.addItem(stack).values.forEach { player.world.dropItemNaturally(player.location, it) }
            }
        }
        return given
    }

    /** How many copies of [itemId], up to [limit], fit in [player]'s storage slots. */
    fun room(player: Player, itemId: String, limit: Long): Long {
        if (limit <= 0L) return 0L
        val item = MagicItems.getMagicItemFromString(itemId)?.createFor(player, 1) ?: return 0L
        val maxStack = item.maxStackSize.coerceAtLeast(1).toLong()
        var space = 0L
        for (stack in player.inventory.storageContents) {
            space += when {
                stack == null || stack.type.isAir -> maxStack
                stack.isSimilar(item) -> (stack.maxStackSize - stack.amount).coerceAtLeast(0).toLong()
                else -> 0L
            }
            if (space >= limit) return limit
        }
        return space
    }
}
