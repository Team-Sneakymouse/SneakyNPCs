package com.danidipp.sneakynpcs.shop

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.menus.ShopMenuItem

/** An offer a player looked at a while ago, as it is now: an NPC's document may be saved, or a new day come, meanwhile. */
sealed class CurrentOffer {
    data class Same(val offer: ShopMenuItem) : CurrentOffer()
    data object Gone : CurrentOffer()
    data object OtherPrice : CurrentOffer()

    companion object {
        /** [shown] at [npc] as it is now (null: the NPC is gone). */
        fun of(npc: NPC?, shown: ShopMenuItem): CurrentOffer {
            val same = npc?.shops.orEmpty().flatMap { it.items }.filter { it.itemId == shown.itemId && it.stockEntryId == shown.stockEntryId }
            return when {
                same.isEmpty() -> Gone
                else -> same.firstOrNull { it.price == shown.price }?.let(::Same) ?: OtherPrice
            }
        }
    }
}
