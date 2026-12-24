package com.danidipp.sneakynpcs.shop

import com.danidipp.sneakynpcs.currentShopDate
import com.sneakyvariables.api.Scope
import com.sneakyvariables.api.SneakyVariables
import com.sneakyvariables.api.VariableDefinition
import com.sneakyvariables.api.VariableOwner
import java.security.MessageDigest
import java.time.LocalDate
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

/** One seed of every strain that may be sold, by strain id: SneakyDrugs decides which (never one that has to be bred). */
fun interface OrdinarySeeds {
    fun all(): Map<String, ItemStack>
}

/** SneakyDrugs' `SneakyDrugsApi.ordinarySeeds`, by reflection, so the plugin stays optional. */
class ReflectiveOrdinarySeeds : OrdinarySeeds {
    private val api = OptionalApi("SneakyDrugs", "com.sneakydrugs.api.SneakyDrugsApi")

    override fun all(): Map<String, ItemStack> = buildMap {
        for ((id, seed) in api.call("ordinarySeeds") as? Map<*, *> ?: return@buildMap) if (id is String && seed is ItemStack) put(id, seed)
    }
}

/**
 * The weed seeds Nadiya sells (Rob, 2026-12-24): [STRAINS_A_DAY] strains drawn for the Shop Date, the same for everyone,
 * each at its stored value. [bought] keeps what was bought today, by whoever the limit counts for ([limitOf]).
 */
class DailySeeds(
    private val seeds: OrdinarySeeds,
    private val today: () -> LocalDate = ::currentShopDate,
    private val bought: () -> VariableOwner?,
) : LiveWares {
    override fun count() = wares().size
    override fun page(from: Int, count: Int) = wares().drop(from).take(count)
    override fun find(id: String) = wares().find { it.id == id }
    override fun itemId(ware: LiveWare) = "weed-seed-${ware.id}"

    override fun sold(ware: LiveWare) {
        val day = today()
        bought()?.setString(VARIABLE, "$day|" + (boughtOn(day).orEmpty() + ware.id).joinToString(","))
    }

    private fun wares(): List<LiveWare> {
        val day = today()
        // a seed without a price isn't sold, so it doesn't take one of the places either
        val priced = seeds.all().mapNotNull { (id, seed) -> StoredValue.of(seed)?.takeIf { it.amount > 0 }?.let { id to LiveWare(id, seed, it, false) } }.toMap()
        val had = boughtOn(day)
        return draw(priced.keys, day).map { id ->
            val ware = priced.getValue(id)
            LiveWare(id, ware.item, ware.price, soldOut = had == null || had.size >= SEEDS_A_DAY || id in had)
        }
    }

    /** The strains bought on [day]; null while that can't be read (no character worn, or theirs is still loading). */
    private fun boughtOn(day: LocalDate): List<String>? {
        val kept = bought()?.takeIf { it.isLoaded }?.getString(VARIABLE) ?: return null
        return if (kept.substringBefore('|') == day.toString()) kept.substringAfter('|').split(',').filter { it.isNotEmpty() } else emptyList()
    }

    companion object {
        const val STRAINS_A_DAY = 5

        // The limit, all of it: one seed of each strain and SEEDS_A_DAY in all, for each character. For each account
        // instead: Scope.PLAYER and player(player). For the whole shop: Scope.GLOBAL and global().
        const val SEEDS_A_DAY = 5
        private val LIMIT_SCOPE = Scope.CHARACTER
        fun limitOf(player: Player): VariableOwner? = SneakyVariables.api().character(player)

        /** "2026-12-24|ogcloud,slumskunk": the day, and what was bought on it. */
        const val VARIABLE = "sneakynpcs_weed_seeds_bought"
        val DEFINITION: VariableDefinition = VariableDefinition.string(VARIABLE, LIMIT_SCOPE).build()

        /**
         * The strains sold on [day], out of [strains]. Nothing is saved: every strain gets a number from the day and its
         * own id, and the lowest are sold. So a restart changes nothing, and a strain that SneakyDrugs adds or drops
         * during the day changes at most one of them.
         */
        fun draw(strains: Collection<String>, day: LocalDate): List<String> =
            strains.toSet().sortedBy { number(day, it) }.take(STRAINS_A_DAY)

        private fun number(day: LocalDate, strain: String): String =
            MessageDigest.getInstance("SHA-256").digest("weed-seeds|$day|$strain".toByteArray()).toHexString()
    }
}
