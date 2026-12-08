package com.danidipp.sneakynpcs.shop

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor

object ShopMessageFormatter {
    /** What the tailor tells the player it took, in main's wording ("Total Spent: 5 Gold"); null for a free price. */
    fun buildSpentTotalsMessage(price: ShopPrice): Component? {
        if (price.amount <= 0) return null
        return Component.text("Total Spent: ", NamedTextColor.YELLOW)
            .append(Component.text("${price.amount} ${formatCurrencyId(price.currencyId)}", NamedTextColor.GOLD))
    }

    /** A price unit id for players: `gold` -> "Gold", `red_gems` -> "Red Gems". */
    fun formatCurrencyId(currencyId: String): String {
        return currencyId.split('_', '-', ' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { part ->
                part.lowercase().replaceFirstChar { char ->
                    if (char.isLowerCase()) char.titlecase() else char.toString()
                }
            }
    }
}
