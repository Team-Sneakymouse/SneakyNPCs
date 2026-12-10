package com.danidipp.sneakynpcs.shop

/** A price as config and item data write it: a unit id (`gold`, `dragoncoins`, or the item price `holywrit`) and a count. */
data class ShopPrice(
    val currencyId: String,
    val amount: Int,
)

/** A Shop Offer's discount: either a percent off its regular price or a set reduced price in the same currency. */
sealed interface ShopDiscount {
    /** [percent] off, 1..100 (100 makes the item free). */
    data class PercentOff(val percent: Int) : ShopDiscount

    /** A fixed reduced [amount] in the regular price's currency, below the regular amount. */
    data class FixedPrice(val amount: Int) : ShopDiscount
}

/**
 * The price [regular] comes to with this discount. A percent rounds to the nearest whole unit (halves round down, in
 * the buyer's favour), but never down to 0 unless the discount is 100% off.
 */
fun ShopDiscount.applyTo(regular: ShopPrice): ShopPrice = when (this) {
    is ShopDiscount.PercentOff -> {
        val raw = regular.amount.toLong() * (100 - percent)
        val rounded = ((raw + 49) / 100).toInt()
        val amount = if (percent < 100 && regular.amount > 0) rounded.coerceAtLeast(1) else rounded
        regular.copy(amount = amount)
    }
    is ShopDiscount.FixedPrice -> regular.copy(amount = amount)
}

/**
 * The whole percent a discount takes off, for the tooltip's "-25%" tag; null (no tag) when the regular price is free
 * or the percent rounds to 0, so a discount never shows "-0%".
 */
fun discountPercentOff(regular: ShopPrice, discounted: ShopPrice): Int? {
    if (regular.amount <= 0) return null
    val percent = (((regular.amount - discounted.amount).toLong() * 100 + regular.amount / 2) / regular.amount).toInt()
    return percent.takeIf { it > 0 }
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
