package com.danidipp.sneakynpcs.shop

import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.lang.reflect.Method

/**
 * Dragon Coin items at a merchant (Rob, 2026-12-18). SneakyDragonCoins owns them: an item marked
 * `pdc-permanent.dragon_coin_item` belongs to the accounts that unlocked it and is swept from everyone else at a reset.
 * The first purchase costs the shop price and unlocks it for the account; after that the merchant hands it out for
 * free, [DragonCoinMerchant.DAILY] a day ([DragonCoinMerchant.plan]).
 */
interface DragonCoinUnlocks {
    /** Whether SneakyDragonCoins is here to keep unlocks; without it marked items aren't handed out at all. */
    val available: Boolean
    fun has(player: Player, itemId: String): Boolean
    fun unlock(player: Player, itemId: String)
    fun left(player: Player, itemId: String): Int
    fun take(player: Player, itemId: String, count: Int): Int

    companion object {
        const val MARKER = "magicspellpermanentdata_dragon_coin_item"

        /** Whether [stack] is marked as a Dragon Coin item (any PDC namespace, as SneakyItems' namespace may vary). */
        fun isMarked(stack: ItemStack?): Boolean =
            stack != null && !stack.isEmpty && stack.persistentDataContainer.keys.any { it.key == MARKER }
    }
}

object NoDragonCoinUnlocks : DragonCoinUnlocks {
    override val available = false
    override fun has(player: Player, itemId: String) = false
    override fun unlock(player: Player, itemId: String) = Unit
    override fun left(player: Player, itemId: String) = 0
    override fun take(player: Player, itemId: String, count: Int) = 0
}

/** SneakyDragonCoins' `DragonCoinsApi`, looked up by reflection when it is used, so the plugin stays optional. */
class ReflectiveDragonCoinUnlocks : DragonCoinUnlocks {
    private var methods: Map<String, Method>? = null

    private fun api(): Map<String, Method>? {
        methods?.let { return it }
        val plugin = Bukkit.getPluginManager().getPlugin("SneakyDragonCoins")?.takeIf { it.isEnabled } ?: return null
        val found = runCatching {
            val c = plugin.javaClass.classLoader.loadClass("com.sneakydragoncoins.api.DragonCoinsApi")
            val p = Player::class.java
            val s = String::class.java
            mapOf(
                "has" to c.getMethod("hasUnlock", p, s),
                "unlock" to c.getMethod("unlock", p, s),
                "left" to c.getMethod("withdrawLeft", p, s),
                "take" to c.getMethod("withdraw", p, s, Int::class.javaPrimitiveType),
            )
        }.onFailure { Bukkit.getLogger().warning("[SneakyNPCs] SneakyDragonCoins has no Dragon Coin item API: ${it.message}") }
            .getOrNull()
        methods = found
        return found
    }

    override val available: Boolean get() = api() != null
    override fun has(player: Player, itemId: String) = api()?.get("has")?.invoke(null, player, itemId) as? Boolean ?: false
    override fun unlock(player: Player, itemId: String) { api()?.get("unlock")?.invoke(null, player, itemId) }
    override fun left(player: Player, itemId: String) = api()?.get("left")?.invoke(null, player, itemId) as? Int ?: 0
    override fun take(player: Player, itemId: String, count: Int) = api()?.get("take")?.invoke(null, player, itemId, count) as? Int ?: 0
}

/** What the merchant does when a Dragon Coin item is clicked. Pure, for tests. */
object DragonCoinMerchant {
    const val DAILY = 5

    /** The merchant's refusal past the daily five. */
    const val CAP_LINE = "\"That's five of those from me today. If you lost them all, you'll need to come back tomorrow.\""
    const val UNAVAILABLE = "Dragon Coin items can't be handed out right now. Please tell the admins."

    sealed class Plan {
        /** Pay the shop price for one: it unlocks the item for the account. */
        data object Buy : Plan()
        /** Already unlocked: [count] for free. */
        data class Free(val count: Int) : Plan()
        /** Unlocked and today's five are gone (the unlocking purchase counts as one). */
        data object Capped : Plan()
    }

    fun plan(unlocked: Boolean, leftToday: Int, requested: Int): Plan = when {
        leftToday <= 0 -> Plan.Capped
        !unlocked -> Plan.Buy
        else -> Plan.Free(requested.coerceIn(1, leftToday))
    }
}
