package com.danidipp.sneakynpcs.shop

import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

/** The value stamped on an item: its price where a shop offer names none, and what an NPC pays for it. */
object StoredValue {
    private val currencyKey = NamespacedKey("magicspells", "magicspellpermanentdata_store_value_currency")
    private val amountKey = NamespacedKey("magicspells", "magicspellpermanentdata_store_value_amount")

    fun of(stack: ItemStack): ShopPrice? {
        val pdc = stack.persistentDataContainer // a view: reading it copies nothing
        val currencyId = pdc.get(currencyKey, PersistentDataType.STRING)?.takeIf { it.isNotBlank() } ?: return null
        val amount = pdc.get(amountKey, PersistentDataType.STRING)?.toIntOrNull() ?: return null
        if (amount < 0) return null
        return ShopPrice(currencyId = currencyId, amount = amount)
    }
}
