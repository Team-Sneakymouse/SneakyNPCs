package com.danidipp.sneakynpcs.shop

import com.sneakyitems.api.SneakyItemsAPI
import org.bukkit.inventory.ItemStack

/** What only underworld NPCs buy ([com.danidipp.sneakynpcs.NPC.buysContraband]). */
fun interface Contraband {
    /** The first contraband in [stack]: [stack] itself or something packed in it; null without any. */
    fun within(stack: ItemStack): ItemStack?
}

/** SneakyItems decides what is contraband. */
object SneakyItemsContraband : Contraband {
    override fun within(stack: ItemStack): ItemStack? = SneakyItemsAPI.contrabandIn(stack)
}
