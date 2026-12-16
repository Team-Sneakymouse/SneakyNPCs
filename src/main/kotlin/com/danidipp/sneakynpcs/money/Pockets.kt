package com.danidipp.sneakynpcs.money

import com.danidipp.sneakynpcs.bank.BankRules
import com.danidipp.sneakynpcs.bank.Stack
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

    /**
     * Whether all of [items] fit into [player]'s storage slots at once, as [give] would put them there. An item
     * SneakyItems doesn't know never fits.
     */
    fun fits(player: Player, items: Map<String, Int>): Boolean {
        val templates = items.keys.associateWith { MagicItems.getMagicItemFromString(it)?.createFor(player, 1) ?: return false }
        return BankRules.fits(slots(player, templates), items, templates.mapValues { it.value.maxStackSize })
    }

    /** How many of [itemId], worth [face] each, a shift-click takes out of [funds] ([BankRules.stackSize]). */
    fun stackSize(player: Player, itemId: String, funds: Long, face: Long): Int {
        val template = MagicItems.getMagicItemFromString(itemId)?.createFor(player, 1) ?: return 1
        return BankRules.stackSize(itemId, funds, face, slots(player, mapOf(itemId to template)), template.maxStackSize)
    }

    private fun slots(player: Player, templates: Map<String, ItemStack>): List<Stack?> = player.inventory.storageContents.map { stack ->
        if (stack == null || stack.type.isAir) null
        else Stack(templates.entries.firstOrNull { stack.isSimilar(it.value) }?.key, stack.amount)
    }
}
