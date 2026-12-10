package com.danidipp.sneakynpcs.shop

/** A price as config and item data write it: a unit id (`gold`, `dragoncoins`, or the item price `holywrit`) and a count. */
data class ShopPrice(
    val currencyId: String,
    val amount: Int,
)

/** A shop offer's sale: either a percent off its regular price or a set sale price in the same currency. */
sealed interface ShopSale {
    /** [percent] off, 1..100 (100 makes the item free). */
    data class PercentOff(val percent: Int) : ShopSale

    /** A fixed sale [amount] in the regular price's currency, below the regular amount. */
    data class FixedPrice(val amount: Int) : ShopSale
}

/**
 * The price [regular] comes to with [sale]. A percent rounds to the nearest whole unit (halves round down, in the
 * buyer's favour), but never down to 0 unless the sale is 100% off.
 */
fun ShopSale.applyTo(regular: ShopPrice): ShopPrice = when (this) {
    is ShopSale.PercentOff -> {
        val raw = regular.amount.toLong() * (100 - percent)
        val rounded = ((raw + 49) / 100).toInt()
        val amount = if (percent < 100 && regular.amount > 0) rounded.coerceAtLeast(1) else rounded
        regular.copy(amount = amount)
    }
    is ShopSale.FixedPrice -> regular.copy(amount = amount)
}

/** The whole percent a sale takes off, for the tooltip's "-25%" tag; null when the regular price is free. */
fun salePercentOff(regular: ShopPrice, sale: ShopPrice): Int? {
    if (regular.amount <= 0) return null
    return (((regular.amount - sale.amount).toLong() * 100 + regular.amount / 2) / regular.amount).toInt()
}

sealed interface ShopItemRequirement {
    val hideOffer: Boolean
}

data class VariableShopRequirement(
    val variableName: String,
    val min: Int,
    override val hideOffer: Boolean = false,
) : ShopItemRequirement

data class ReputationShopRequirement(
    val minimum: Double,
    override val hideOffer: Boolean = false,
) : ShopItemRequirement

data class ShopRequirementEvaluation(
    val player: org.bukkit.entity.Player,
    val owningNpcReputation: Double,
)
