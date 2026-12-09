package com.danidipp.sneakynpcs.shop

/** A price as config and item data write it: a unit id (`gold`, `dragoncoins`, or the item price `holywrit`) and a count. */
data class ShopPrice(
    val currencyId: String,
    val amount: Int,
)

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
