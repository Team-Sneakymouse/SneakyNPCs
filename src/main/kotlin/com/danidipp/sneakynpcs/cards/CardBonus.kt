package com.danidipp.sneakynpcs.cards

import com.sneakycardgames.api.SneakyCardGamesApi
import org.bukkit.Bukkit
import org.bukkit.entity.Player

/** The Duel Disks' card bonuses (SneakyCardGames' docs/BONUSES.md), all per account. Without that plugin nothing is on. */
internal object CardBonus {
    private fun <T> ask(none: T, what: () -> T): T {
        if (Bukkit.getServer() == null || !Bukkit.getPluginManager().isPluginEnabled("SneakyCardGames")) return none
        return try {
            what()
        } catch (_: LinkageError) {
            none
        }
    }

    fun on(p: Player, id: String) = ask(false) { SneakyCardGamesApi.bonusActive(p, id) }

    /** Takes one of an active bonus's [perDay] uses of [what]. */
    fun use(p: Player, id: String, what: String, perDay: Int) = ask(false) { SneakyCardGamesApi.bonusUse(p, id, what, perDay) }

    fun used(p: Player, id: String, what: String) = ask(0) { SneakyCardGamesApi.bonusUsed(p, id, what) }

    /** Starts an active bonus's wait; false while it still runs. */
    fun ready(p: Player, id: String, millis: Long) = ask(false) { SneakyCardGamesApi.bonusReady(p, id, millis) }

    /** Whether staff switched it off for the whole server. */
    fun switchedOff(id: String) = ask(false) { SneakyCardGamesApi.bonusSwitchedOff(id) }

    /** Everybody online with this bonus on. */
    fun holders(id: String): List<Player> = ask(emptyList()) { SneakyCardGamesApi.bonusHolders(id) }
}
