package com.danidipp.sneakynpcs.talk

import com.google.gson.JsonParser
import java.io.InputStreamReader

/**
 * The craft screen's recipes for quest items, read from the jar (src/main/resources/quest-recipes.json; no file on the
 * server). One craft takes every [needs] item and makes [amount] of [make].
 */
data class QuestRecipe(val id: String, val make: String, val amount: Int, val needs: List<Pair<String, Int>>)

object QuestRecipes {
    val all: List<QuestRecipe> by lazy {
        runCatching {
            val stream = QuestRecipes::class.java.getResourceAsStream("/quest-recipes.json") ?: return@runCatching emptyList()
            val root = stream.use { JsonParser.parseReader(InputStreamReader(it, Charsets.UTF_8)).asJsonObject }
            root.getAsJsonArray("recipes").map { el ->
                val o = el.asJsonObject
                QuestRecipe(
                    id = o.get("id").asString,
                    make = o.get("make").asString,
                    amount = o.get("amount")?.asInt?.coerceAtLeast(1) ?: 1,
                    needs = o.getAsJsonArray("needs").map { n -> n.asJsonArray.let { it[0].asString to it[1].asInt.coerceAtLeast(1) } },
                )
            }
        }.onFailure { Dialogue.logger?.warning("quest-recipes.json couldn't be read: ${it.message}") }.getOrDefault(emptyList())
    }

    /** The recipe that makes MagicItem [item], or null. */
    fun making(item: String): QuestRecipe? = all.firstOrNull { it.make == item }

    /** [item]'s recipe first, then the recipes for its ingredients (one level down), for a craft screen opened for it. */
    fun forItem(item: String): List<QuestRecipe> {
        val main = making(item) ?: return emptyList()
        return (listOf(main) + main.needs.mapNotNull { making(it.first) }).distinct()
    }

    /** The recipes for everything [items] asks for and their ingredients. */
    fun forItems(items: List<String>): List<QuestRecipe> = items.flatMap { forItem(it) }.distinct()
}
