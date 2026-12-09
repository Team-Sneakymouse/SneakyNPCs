package com.danidipp.sneakynpcs.bank

/** A WorldGuard region, written `<world>:<region>` in config. */
data class BankRegion(
    val world: String,
    val region: String,
)

data class BankMenuConfig(
    val noteDepositRegion: BankRegion? = DEFAULT_NOTE_DEPOSIT_REGION,
) {
    companion object {
        val DEFAULT_NOTE_DEPOSIT_REGION = BankRegion("world", "bank")
    }
}
