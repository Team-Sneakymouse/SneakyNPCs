package com.danidipp.sneakynpcs.content

import com.danidipp.sneakynpcs.Variables
import com.danidipp.sneakynpcs.money.MoneyVariables
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.screens3.Npc3Layout
import com.danidipp.sneakynpcs.shop.ShopPrice
import com.danidipp.sneakynpcs.shop.ShopPrices
import com.danidipp.sneakynpcs.shop.StoredValue
import com.nisovin.magicspells.MagicSpells
import com.sneakyitems.util.magicitems.MagicItem
import com.sneakyitems.util.magicitems.MagicItems

/** What this server has of the things an NPC document names. */
interface ServerThings {
    fun item(id: String): MagicItem?
    /** The price stamped on an item, or null when it has none. */
    fun storedValue(item: MagicItem): ShopPrice?
    fun maxStack(item: MagicItem): Int
    fun hasVariable(name: String): Boolean
    fun hasSpell(id: String): Boolean
    /** Whether economy currency [currency] has unit [unit] (`coin`/`gold`, `dragoncoins`/`dragoncoins`). */
    fun hasUnit(currency: String, unit: String): Boolean
    /** Whether [unit] is a unit of any economy currency. */
    fun hasUnit(unit: String): Boolean
    fun isCoinUnit(unit: String): Boolean
    /** Whether a shop can charge it: a unit of the economy, or an item price outside it (Holy Writ). */
    fun isShopCurrency(id: String): Boolean = hasUnit(id) || id in ShopPrices.ITEM_PRICES
    fun hasPortrait(name: String): Boolean = name in Npc3Layout.portraits
}

/** The running server's. Main thread. */
class LiveServerThings(private val money: NpcMoney) : ServerThings {
    override fun item(id: String): MagicItem? = MagicItems.getMagicItemFromString(id)
    override fun storedValue(item: MagicItem): ShopPrice? = item.itemStack?.let(StoredValue::of)
    override fun maxStack(item: MagicItem): Int = item.itemStack?.maxStackSize ?: 1
    override fun hasVariable(name: String) = MoneyVariables.isMoney(name) || Variables.defined(name)
    override fun hasSpell(id: String) = MagicSpells.getSpellByInternalName(id) != null
    override fun hasUnit(currency: String, unit: String) = money.currency(currency)?.unit(unit)?.isPresent == true
    override fun hasUnit(unit: String) = money.knowsUnit(unit)
    override fun isCoinUnit(unit: String) = money.isCoinUnit(unit)
}
