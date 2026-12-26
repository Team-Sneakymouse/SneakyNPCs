package com.danidipp.sneakynpcs.shop

/** What an NPC thinks of a character, by the names players see. Reputation has no ceiling: Confidant is the highest name. */
enum class Standing(val title: String, val from: Int) {
    STRANGER("Stranger", 0), FAMILIAR("Familiar", 10), FRIEND("Friend", 50), CONFIDANT("Confidant", 100);

    companion object {
        fun of(reputation: Double): Standing = entries.last { reputation >= it.from || it == STRANGER }
        fun after(reputation: Double): Standing? = entries.firstOrNull { it.from > reputation }
    }
}

/**
 * Why an offer that needs [needed] reputation isn't sold at [has]. By name where a name starts at exactly that much; any
 * other amount (an NPC may ask for 300, far into Confidant) only by its number, as the name would promise too much.
 */
class ReputationGap(private val needed: Double, private val has: Double) {
    private val standing = Standing.entries.firstOrNull { it.from.toDouble() == needed }

    /** "You need Friend reputation (50) with Mr. Chapeau. You're at Familiar (12)." */
    fun sentence(npcName: String) =
        (if (standing != null) "You need ${standing.title} reputation ($amount) with $npcName." else "You need $amount reputation with $npcName.") + " $now."

    /** The same on the offer, whose shop says already with whom. */
    fun lines() = listOf(if (standing != null) "Needs ${standing.title} reputation ($amount)" else "Needs $amount reputation", now)

    private val amount get() = if (needed % 1.0 == 0.0) "%,d".format(java.util.Locale.US, needed.toLong()) else needed.toString()

    // rounded down, like the hub: never as much as is needed while it isn't
    private val now get() = "%,d".format(java.util.Locale.US, has.toLong()).let { if (standing != null) "You're at ${Standing.of(has).title} ($it)" else "You have $it" }
}
