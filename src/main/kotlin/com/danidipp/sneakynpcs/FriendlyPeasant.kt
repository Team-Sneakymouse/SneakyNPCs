package com.danidipp.sneakynpcs

import com.danidipp.sneakynpcs.shop.OptionalApi
import org.bukkit.entity.Player

/**
 * The Charisma perk Friendly Neighborhood Peasant (Rob, 2026-12-25): each of its ranks makes every reputation gain 1%
 * bigger. Reputation is the character's, the rank the account's. Losses, and reputation an admin sets, stay as they are.
 */
object FriendlyPeasant {
    /** What a change of [amount] comes to at this [rank], which is only asked for when it's a gain. */
    fun gain(amount: Double, rank: () -> Int): Double =
        if (amount > 0) amount + amount * (rank().coerceIn(0, 100) / 100.0) else amount
}

/** A player's rank in Friendly Neighborhood Peasant. */
fun interface FriendlyPeasantRank {
    fun of(player: Player): Int
}

/** SneakyLeveling's `SneakyLevelingApi.nodeRank`, by reflection, so the plugin stays optional: 0 without it. */
class ReflectiveFriendlyPeasantRank : FriendlyPeasantRank {
    private val api = OptionalApi("SneakyLeveling", "com.sneakyleveling.api.SneakyLevelingApi")

    override fun of(player: Player): Int =
        api.call("nodeRank", listOf(Player::class.java, String::class.java, String::class.java), player, "charisma", "friendly_neighborhood_peasant") as? Int ?: 0
}
