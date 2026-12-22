package com.danidipp.sneakynpcs.content

import com.danidipp.sneakynpcs.money.MoneyVariables
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.screens3.Npc3Layout
import com.danidipp.sneakynpcs.shop.ShopPrices
import com.danidipp.sneakynpcs.shop.StoredValue
import com.google.gson.JsonObject
import com.google.gson.JsonArray
import com.sneakyitems.util.magicitems.MagicItems
import com.sneakyvariables.api.SneakyVariables
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer

/** What NPC documents can name on this server, for the editors (docs/npc-content.md has the format). Main thread. */
object Catalogue {
    fun build(money: NpcMoney): JsonObject = JsonObject().apply {
        add("items", items())
        add("currencies", list(money.currencies.all().sortedBy { it.id() }) { currency ->
            add(JsonObject().apply {
                addProperty("id", currency.id())
                add("units", list(currency.units()) { add(it.id()) })
            })
        })
        add("shopCurrencies", list(money.currencies.all().flatMap { it.units() }.map { it.id() } + ShopPrices.ITEM_PRICES.keys) { add(it) })
        add("portraits", list(Npc3Layout.portraits) { add(it) })
        add("variables", list((SneakyVariables.api().definitionNames() + MoneyVariables.names).distinct().sorted()) { add(it) })
    }

    private fun items() = JsonObject().apply {
        for ((id, item) in MagicItems.getMagicItems().toSortedMap()) {
            val stack = item?.itemStack ?: continue
            add(id, JsonObject().apply {
                addProperty("name", PlainTextComponentSerializer.plainText().serialize(stack.effectiveName()))
                addProperty("maxStack", stack.maxStackSize)
                StoredValue.of(stack)?.let { value ->
                    add("value", JsonObject().apply {
                        addProperty("currency", value.currencyId)
                        addProperty("amount", value.amount)
                    })
                }
            })
        }
    }

    private fun <T> list(entries: Iterable<T>, add: JsonArray.(T) -> Unit) = JsonArray().apply { entries.forEach { add(it) } }
}
