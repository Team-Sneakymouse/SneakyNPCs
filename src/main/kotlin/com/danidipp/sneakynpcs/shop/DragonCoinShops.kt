package com.danidipp.sneakynpcs.shop

import com.sneakyvariables.api.Scope
import com.sneakyvariables.api.VariableDefinition
import com.sneakyvariables.api.VariableOwner

/**
 * The switch that closes every Dragon Coin shop at once (`/sneakynpcs dragoncoinshops`): while it's off, nothing priced
 * in Dragon Coins is sold, whichever NPC offers it. An offer in any other money goes on. The switch is a global
 * variable of SneakyVariables, so it survives restarts, and the servers on one database share it: Dev and Live each
 * have their own. Main thread only.
 */
class DragonCoinShops(private val globals: () -> VariableOwner) {
    val open: Boolean get() = globals().getNumber(VARIABLE) == 0.0

    /** Opens or closes the shops; false when SneakyVariables didn't take it. */
    fun set(open: Boolean): Boolean {
        globals().setNumber(VARIABLE, if (open) 0.0 else 1.0)
        return this.open == open
    }

    /** Whether something at [price] can't be bought now. */
    fun closes(price: ShopPrice): Boolean = price.currencyId == UNIT && !open

    companion object {
        /** SneakyEconomy's one unit of Dragon Coins. */
        private const val UNIT = "dragoncoins"
        /** 1 while the shops are closed. A stable id: renaming it opens them. */
        const val VARIABLE = "sneakynpcs_dragoncoin_shops_closed"
        val DEFINITION: VariableDefinition = VariableDefinition.number(VARIABLE, Scope.GLOBAL).min(0.0).max(1.0).build()

        const val CLOSED = "The Dragon Coin shop is closed for now."
        /** [CLOSED] where there's little room. */
        const val SIGN = "Closed for now"
    }
}
