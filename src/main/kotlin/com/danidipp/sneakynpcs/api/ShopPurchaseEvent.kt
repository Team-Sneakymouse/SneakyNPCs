package com.danidipp.sneakynpcs.api

import org.bukkit.entity.Player
import org.bukkit.event.HandlerList
import org.bukkit.event.player.PlayerEvent
import org.bukkit.inventory.ItemStack

/**
 * Public API: a player completed a purchase from an NPC shop and the bought items are in their inventory.
 *
 * Fired on the server thread, once per completed purchase, after the money was taken and the items were added to the
 * inventory. Not cancellable: the purchase is over. It is not fired when the purchase fails, nor when it is taken back
 * (a card purchase whose items didn't fit is undone and never reaches this event).
 *
 * If only part of the purchase fit, the rest was dropped on the ground at the player's feet before this event; the event
 * describes only what landed in the inventory ([quantity] and [slots] count nothing of the dropped rest). If none
 * of it landed in the inventory, the event is not fired.
 *
 * Where the items went: [slots] maps each player inventory slot (`PlayerInventory.getItem(slot)`, 0 to 35) that
 * received items to how many of the purchased items were added to it. The purchase may have been merged into a partial
 * stack the player already had: that slot is listed with only the amount this purchase added, while the stack in it
 * holds more (the player's earlier items of the same kind too, which are identical to the bought ones). Read the slot
 * for the stack itself; use the amount to know how much of it is new.
 *
 * Plugins compile against this class (`compileOnly`) and register a normal listener; SneakyNPCs doesn't depend on them.
 */
class ShopPurchaseEvent(
    player: Player,
    /** The id of the NPC whose shop sold it (the NPC's config id). */
    val npcId: String,
    /** The id of the shop item in that NPC's shop (the SneakyItems magic item's internal name; a strain's seed is `weed-seed-<strain>`). */
    val shopItemId: String,
    item: ItemStack,
    /** How many items were added to the player's inventory: the sum of [slots]. */
    val quantity: Int,
    slots: Map<Int, Int>,
) : PlayerEvent(player) {
    /** A copy of the item as the shop sells it, with an amount of 1. Use [quantity] for how many were bought. */
    val item: ItemStack = item.clone()
        get() = field.clone()

    /** Player inventory slot to the number of purchased items added to it, in slot order; unmodifiable. */
    val slots: Map<Int, Int> = java.util.Collections.unmodifiableMap(java.util.TreeMap(slots))

    override fun getHandlers(): HandlerList = HANDLERS

    companion object {
        private val HANDLERS = HandlerList()

        @JvmStatic
        fun getHandlerList(): HandlerList = HANDLERS
    }
}
