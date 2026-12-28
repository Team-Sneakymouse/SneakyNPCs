package com.danidipp.sneakynpcs.shop

import com.danidipp.sneakynpcs.currentShopDate
import com.sneakydrugs.api.SneakyDrugsApi
import com.sneakyvariables.api.Scope
import com.sneakyvariables.api.SneakyVariables
import com.sneakyvariables.api.VariableDefinition
import com.sneakyvariables.api.VariableOwner
import java.security.MessageDigest
import java.time.LocalDate
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

/** A strain's [seed] and what it costs, in whole gold. */
class PricedSeed(val seed: ItemStack, val gold: Int)

/** One seed of every strain that may be sold, by strain id: SneakyDrugs decides which (never one that has to be bred) and for how much. */
fun interface OrdinarySeeds {
    fun all(): Map<String, PricedSeed>
}

/**
 * SneakyDrugs' [SneakyDrugsApi.ordinarySeeds] and [SneakyDrugsApi.beanPrices] (strain id to pennies, more than an Int holds); the plugin is
 * optional: no seeds without it. A strain without a price isn't sold: with a SneakyDrugs from before `beanPrices`, none is.
 */
class SneakyDrugsOrdinarySeeds : OrdinarySeeds {
    private val api = OptionalApi("SneakyDrugs")

    override fun all(): Map<String, PricedSeed> = priced(
        api.call("ordinarySeeds") { SneakyDrugsApi.ordinarySeeds() },
        api.call("beanPrices") { SneakyDrugsApi.beanPrices() },
    )

    companion object {
        private const val PENNIES_PER_GOLD = 2500L

        /** The [seeds] with their [prices] in pennies, which are asked in whole gold, rounded up. */
        fun priced(seeds: Map<String, ItemStack>?, prices: Map<String, Long>?): Map<String, PricedSeed> = buildMap {
            if (seeds == null || prices == null) return@buildMap
            for ((id, seed) in seeds) {
                val price = prices[id]?.takeIf { it > 0 } ?: continue
                val gold = Math.ceilDiv(price, PENNIES_PER_GOLD)
                if (gold <= Int.MAX_VALUE) put(id, PricedSeed(seed, gold.toInt()))
            }
        }
    }
}

/**
 * The weed seeds Nadiya sells (Rob, 2026-12-24): [STRAINS_A_DAY] strains drawn for the Shop Date, the same for everyone,
 * each at SneakyDrugs' price for it. A character buys [SEEDS_A_DAY] of them. [bought] keeps what was bought today, by whoever the limit counts for ([limitOf]).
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

    override val soldOutText get() = "One bean a day. Come back tomorrow."

    override fun sold(ware: LiveWare) {
        val day = today()
        bought()?.setString(VARIABLE, "$day|" + (boughtOn(day).orEmpty() + ware.id).joinToString(","))
    }

    private fun wares(): List<LiveWare> {
        val day = today()
        val priced = seeds.all()
        val had = boughtOn(day)
        return draw(priced.keys, day).map { id ->
            val ware = priced.getValue(id)
            LiveWare(id, ware.seed, ShopPrice("gold", ware.gold), soldOut = had == null || had.size >= SEEDS_A_DAY || id in had)
        }
    }

    /** The strains bought on [day]; null while that can't be read (no character worn, or theirs is still loading). */
    private fun boughtOn(day: LocalDate): List<String>? {
        val kept = bought()?.takeIf { it.isLoaded }?.getString(VARIABLE) ?: return null
        return if (kept.substringBefore('|') == day.toString()) kept.substringAfter('|').split(',').filter { it.isNotEmpty() } else emptyList()
    }

    companion object {
        const val STRAINS_A_DAY = 5

        // The limit, all of it: SEEDS_A_DAY in all (Rob, 2026-12-24) and one of each strain, for each character. For each account
        // instead: Scope.PLAYER and player(player). For the whole shop: Scope.GLOBAL and global().
        const val SEEDS_A_DAY = 1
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
