package com.danidipp.sneakynpcs.shop

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.NpcWalletState
import com.danidipp.sneakynpcs.PlayerData
import com.sneakyeconomy.api.money.Currency

/**
 * An NPC's till ("wallet" in config and on the hub): how much the NPC still pays this player for what they sell. It is
 * SneakyNPCs' own number, kept per player and NPC in the player file, not an account of the economy (statement 67): a
 * sale's money comes new from the world, at most what the till allows, and a restock creates no money. The till counts
 * in the economy's coin currency; its config (`wallet.currency`, `max`, `restockAmount`) names a coin unit, and the
 * player file keeps it split into units, native unit first, as before.
 */
class NpcWalletService(
    private val coin: Currency,
) {
    sealed class SpendResult {
        object Success : SpendResult()
        data class Failure(val message: String) : SpendResult()
    }

    /** What the till pays this player now, in base units of coin, after any restock. */
    fun available(playerData: PlayerData, npc: NPC, nowMillis: Long = System.currentTimeMillis()): Long =
        if (!npc.wallet.buys) 0L else total(getOrCreateRestockedWallet(playerData, npc, nowMillis))

    /** Lowers the till by [saleBase] base units of coin; fails (unchanged) if it doesn't hold that much. */
    fun spendForSale(
        playerData: PlayerData,
        npc: NPC,
        saleBase: Long,
        nowMillis: Long = System.currentTimeMillis(),
    ): SpendResult {
        if (saleBase <= 0L) return SpendResult.Failure("Invalid sale value.")
        val current = getOrCreateRestockedWallet(playerData, npc, nowMillis)
        val total = total(current)
        if (total < saleBase) return SpendResult.Failure("This NPC does not have enough money.")
        playerData.setNpcWalletState(npc.id, current.copy(balances = split(npc.wallet.currencyId, total - saleBase).toMutableMap()))
        return SpendResult.Success
    }

    fun getOrCreateRestockedWallet(
        playerData: PlayerData,
        npc: NPC,
        nowMillis: Long = System.currentTimeMillis(),
    ): NpcWalletState {
        val nativeCurrencyId = npc.wallet.currencyId
        // a till that isn't coin buys nothing and holds nothing
        if (!npc.wallet.buys) return NpcWalletState(nativeCurrencyId, nowMillis, mutableMapOf())
        val existingState = playerData.getNpcWalletState(npc.id)
        val startingState = when {
            existingState == null || existingState.nativeCurrencyId != nativeCurrencyId -> NpcWalletState(
                nativeCurrencyId = nativeCurrencyId,
                lastRestockAtEpochMillis = nowMillis,
                balances = mutableMapOf(nativeCurrencyId to npc.wallet.max)
            )
            else -> existingState
        }

        val normalizedState = restockAndNormalize(startingState, npc, nowMillis)
        if (existingState != normalizedState) {
            playerData.setNpcWalletState(npc.id, normalizedState)
        }
        return normalizedState
    }

    fun setNativeWalletAmount(
        playerData: PlayerData,
        npc: NPC,
        nativeAmount: Long,
        nowMillis: Long = System.currentTimeMillis(),
    ): NpcWalletState {
        val clampedAmount = nativeAmount.coerceIn(0L, npc.wallet.max)
        val state = NpcWalletState(
            nativeCurrencyId = npc.wallet.currencyId,
            lastRestockAtEpochMillis = nowMillis,
            balances = if (clampedAmount > 0L) mutableMapOf(npc.wallet.currencyId to clampedAmount) else mutableMapOf()
        )
        playerData.setNpcWalletState(npc.id, state)
        return state
    }

    /** How full npc's till is (0..1 of its max) and when it's full again (null when full or it never restocks). */
    fun fill(playerData: PlayerData, npc: NPC, nowMillis: Long = System.currentTimeMillis()): Pair<Double, Long?> {
        if (!npc.wallet.buys) return 0.0 to null
        val state = getOrCreateRestockedWallet(playerData, npc, nowMillis)
        val max = maxBase(npc)
        if (max <= 0L) return 1.0 to null
        val total = total(state).coerceAtMost(max)
        val fraction = total.toDouble() / max.toDouble()
        if (total >= max || npc.wallet.restockAmount <= 0L || npc.wallet.restockIntervalSeconds <= 0L) return fraction to null
        val perInterval = unitValue(npc.wallet.currencyId) * npc.wallet.restockAmount
        val intervals = (max - total + perInterval - 1) / perInterval
        return fraction to state.lastRestockAtEpochMillis + intervals * npc.wallet.restockIntervalSeconds * 1000L
    }

    private fun restockAndNormalize(state: NpcWalletState, npc: NPC, nowMillis: Long): NpcWalletState {
        val max = maxBase(npc)
        var total = total(state)
        var lastRestockAt = state.lastRestockAtEpochMillis

        if (total >= max) {
            total = max
            lastRestockAt = nowMillis
        } else if (npc.wallet.restockAmount > 0L && npc.wallet.restockIntervalSeconds > 0L) {
            val intervalMillis = npc.wallet.restockIntervalSeconds * 1000L
            val elapsedIntervals = (nowMillis - lastRestockAt).coerceAtLeast(0L) / intervalMillis
            if (elapsedIntervals > 0L) {
                val added = saturatingTimes(unitValue(npc.wallet.currencyId) * npc.wallet.restockAmount, elapsedIntervals)
                total = if (added >= max - total) max else total + added
                lastRestockAt = if (total >= max) nowMillis else lastRestockAt + elapsedIntervals * intervalMillis
            }
        }

        return NpcWalletState(
            nativeCurrencyId = npc.wallet.currencyId,
            lastRestockAtEpochMillis = lastRestockAt,
            balances = split(npc.wallet.currencyId, total).toMutableMap()
        )
    }

    /** The till's worth in base units; a unit that isn't one of the coin's (an old `diamond`) counts nothing. */
    private fun total(state: NpcWalletState): Long =
        state.balances.entries.sumOf { (unit, count) -> if (count <= 0L) 0L else saturatingTimes(unitValueOrZero(unit), count) }

    /** [total] base units as counts of coin units, the native unit first and then the others from largest down. */
    private fun split(nativeUnitId: String, total: Long): Map<String, Long> {
        if (total <= 0L) return emptyMap()
        var remaining = total
        val out = linkedMapOf<String, Long>()
        val order = listOf(nativeUnitId) + coin.units().map { it.id() }.filter { it != nativeUnitId }
        for (unit in order) {
            val value = unitValueOrZero(unit)
            if (value <= 0L) continue
            val count = remaining / value
            if (count > 0L) {
                out[unit] = count
                remaining %= value
            }
        }
        return out
    }

    private fun maxBase(npc: NPC): Long = saturatingTimes(unitValue(npc.wallet.currencyId), npc.wallet.max)

    private fun unitValueOrZero(unitId: String): Long = coin.unit(unitId).map { it.value() }.orElse(0L)

    private fun unitValue(unitId: String): Long =
        coin.unit(unitId).map { it.value() }.orElseThrow { IllegalStateException("Validated till unit '$unitId' is not a coin unit") }

    private fun saturatingTimes(a: Long, b: Long): Long = try {
        Math.multiplyExact(a, b)
    } catch (_: ArithmeticException) {
        Long.MAX_VALUE
    }
}
