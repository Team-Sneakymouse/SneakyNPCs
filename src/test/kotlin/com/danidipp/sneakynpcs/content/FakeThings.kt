package com.danidipp.sneakynpcs.content

import com.danidipp.sneakynpcs.shop.ShopPrice
import com.sneakyitems.util.magicitems.MagicItem

/** A server that has every item, variable and spell but those named here. Items are worth 7 silver and stack to [stack]. */
internal class FakeThings(
    private val missing: Set<String> = emptySet(),
    private val worthless: Set<String> = emptySet(),
    private val stack: Int = 64,
) : ServerThings {
    private val items = HashMap<String, MagicItem>()
    fun idOf(item: MagicItem): String = items.entries.first { it.value === item }.key

    override fun item(id: String) = if (id in missing) null else items.getOrPut(id) { MagicItem(null, null) }
    override fun storedValue(item: MagicItem) = if (idOf(item) in worthless) null else ShopPrice("silver", 7)
    override fun maxStack(item: MagicItem) = stack
    override fun hasVariable(name: String) = name !in missing
    override fun hasSpell(id: String) = id !in missing
    override fun hasUnit(currency: String, unit: String) = unit in if (currency == "coin") COIN else setOf(currency).intersect(PLAYER)
    override fun hasUnit(unit: String) = unit in COIN + PLAYER
    override fun isCoinUnit(unit: String) = unit in COIN

    private companion object {
        val COIN = setOf("penny", "silver", "gold")
        val PLAYER = setOf("dragoncoins", "streetcred", "medals", "goldbar")
    }
}
