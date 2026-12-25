package com.danidipp.sneakynpcs.shop

import com.danidipp.sneakynpcs.Variables
import org.bukkit.entity.Player

class RequirementService(
    private val readVariable: (Player, String) -> Double = { player, name -> Variables.getNumber(player, name) },
) {
    fun requirementsMet(requirements: List<ShopItemRequirement>, evaluation: ShopRequirementEvaluation): Boolean {
        if (requirements.isEmpty()) return true
        for (requirement in requirements) {
            if (!requirementMet(requirement, evaluation)) return false
        }
        return true
    }

    fun offerVisible(requirements: List<ShopItemRequirement>, evaluation: ShopRequirementEvaluation): Boolean {
        for (requirement in requirements) {
            if (requirement.hideOffer && !requirementMet(requirement, evaluation)) return false
        }
        return true
    }

    /** The most reputation that [requirements] ask for and the player hasn't got, null when none does. */
    fun missingReputation(requirements: List<ShopItemRequirement>, evaluation: ShopRequirementEvaluation): ReputationGap? =
        requirements.filterIsInstance<ReputationShopRequirement>().filterNot { requirementMet(it, evaluation) }
            .maxOfOrNull { it.minimum }?.let { ReputationGap(it, evaluation.owningNpcReputation) }

    private fun requirementMet(requirement: ShopItemRequirement, evaluation: ShopRequirementEvaluation): Boolean {
        return when (requirement) {
            is VariableShopRequirement -> {
                // as a Long: a bank balance in pennies passes Int.MAX_VALUE; NaN (a balance not loaded yet) meets nothing
                val value = readVariable(evaluation.player, requirement.variableName)
                !value.isNaN() && value.toLong() >= requirement.min.toLong()
            }
            is ReputationShopRequirement -> evaluation.owningNpcReputation >= requirement.minimum
        }
    }
}
