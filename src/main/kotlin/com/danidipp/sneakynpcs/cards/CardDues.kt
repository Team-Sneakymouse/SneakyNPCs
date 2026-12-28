package com.danidipp.sneakynpcs.cards

import com.danidipp.sneakynpcs.money.NpcMoney
import com.sneakyeconomy.api.money.Money
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.persistence.PersistentDataType

/** Every [Due] of an account, in the player's own data under [key], and how they are settled with [money]. */
internal class CardDues(private val money: NpcMoney, private val key: NamespacedKey) {
    fun of(p: Player): List<Due> = Due.read(p.persistentDataContainer.get(key, PersistentDataType.STRING))

    fun add(p: Player, due: Due) = keep(p, of(p) + due)

    private fun keep(p: Player, dues: List<Due>) {
        if (dues.isEmpty()) p.persistentDataContainer.remove(key) else p.persistentDataContainer.set(key, PersistentDataType.STRING, Due.write(dues))
    }

    /**
     * Settles what is due and says what moved. What the economy doesn't take now stays and is tried again in ten minutes.
     * The bill of a character who isn't played stays as it is, so it's paid as soon as they are. What staff [ended] is
     * over: nobody pays a tab, and [back] is what a promised find still gives.
     */
    fun settle(p: Player, now: Long, ended: (Due) -> Boolean, back: Money): List<Pair<Due, Money>> {
        val worn = money.payingCharacter(p.uniqueId)
        val (ready, later) = of(p).partition { it.isReady(now, worn) || ended(it) }
        if (ready.isEmpty()) return emptyList()
        keep(p, later)
        val moved = ArrayList<Pair<Due, Money>>()
        for (due in ready) {
            if (due.owed && ended(due)) continue
            val amount = if (ended(due)) back else money.price("gold", due.gold) ?: money.coin.zero()
            val answer = if (due.owed) money.cardDebt(p.uniqueId, amount) else money.cardPay(p.uniqueId, amount)
            if (answer is NpcMoney.Answer.Done) moved += due to amount else add(p, due.copy(due = now + RETRY))
        }
        return moved
    }

    companion object {
        const val RETRY = 10 * 60_000L
    }
}
