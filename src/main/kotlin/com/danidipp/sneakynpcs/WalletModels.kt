package com.danidipp.sneakynpcs

data class NpcWalletConfig(
    val currencyId: String,
    val max: Long,
    val restockIntervalSeconds: Long,
    val restockAmount: Long,
    /** False for a till in a currency that isn't coin: the NPC buys nothing from players. */
    val buys: Boolean = true,
) {
    companion object {
        /** An NPC without a till buys nothing. */
        val NONE = NpcWalletConfig("gold", 0L, 0L, 0L, buys = false)
    }
}

data class NpcWalletState(
    val nativeCurrencyId: String,
    val lastRestockAtEpochMillis: Long,
    val balances: MutableMap<String, Long>,
) {
    fun deepCopy(): NpcWalletState = copy(balances = balances.toMutableMap())
}
