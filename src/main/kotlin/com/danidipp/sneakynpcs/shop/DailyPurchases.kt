package com.danidipp.sneakynpcs.shop

import com.danidipp.sneakynpcs.currentShopDate
import com.sneakyvariables.api.Scope
import com.sneakyvariables.api.VariableDefinition
import com.sneakyvariables.api.VariableOwner
import java.time.LocalDate
import org.bukkit.entity.Player

/** At most [max] a day for each account, over every offer of the NPC with the same [of]: the plural players read ("eggs"). */
data class DailyLimit(val max: Int, val of: String) {
    val reached get() = "You've bought your $max $of for today."
}

/**
 * What an account bought today of the offers with a [DailyLimit]. The day is the Shop Date. Kept for the account, not
 * the character, so another character doesn't buy more. [account] is null when that can't be kept.
 */
class DailyPurchases(
    private val today: () -> LocalDate = ::currentShopDate,
    private val account: (Player) -> VariableOwner?,
) {
    /** How many of [limit] the account may still buy today at the NPC; null while that can't be read. */
    fun left(player: Player, npcId: String, limit: DailyLimit): Int? =
        counts(player)?.let { (limit.max - (it[key(npcId, limit)] ?: 0)).coerceAtLeast(0) }

    fun add(player: Player, npcId: String, limit: DailyLimit, count: Int) {
        val counts = counts(player) ?: return
        val key = key(npcId, limit)
        val now = counts + (key to (counts[key] ?: 0) + count)
        account(player)?.setString(VARIABLE, "${today()}|" + now.entries.joinToString(",") { "${it.key}=${it.value}" })
    }

    private fun key(npcId: String, limit: DailyLimit) = "$npcId/${limit.of}"

    private fun counts(player: Player): Map<String, Int>? {
        val kept = account(player)?.takeIf { it.isLoaded }?.getString(VARIABLE) ?: return null
        if (kept.substringBefore('|') != today().toString()) return emptyMap()
        return kept.substringAfter('|').split(',').filter { '=' in it }.associate { it.substringBefore('=') to (it.substringAfter('=').toIntOrNull() ?: 0) }
    }

    companion object {
        /** "2026-12-25|professoroakley/eggs=3": the day, and what was bought on it. */
        const val VARIABLE = "sneakynpcs_bought_today"
        const val UNREADABLE = "What you bought today can't be read yet. Try again in a moment."
        val DEFINITION: VariableDefinition = VariableDefinition.string(VARIABLE, Scope.PLAYER).build()
    }
}
