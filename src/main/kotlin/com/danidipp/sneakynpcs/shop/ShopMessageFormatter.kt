package com.danidipp.sneakynpcs.shop

object ShopMessageFormatter {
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
