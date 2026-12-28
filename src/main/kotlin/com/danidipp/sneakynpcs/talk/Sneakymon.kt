package com.danidipp.sneakynpcs.talk

import com.danidipp.sneakynpcs.shop.OptionalApi
import com.sneakymouse.sneakysneakymon.SneakymonApi
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

/**
 * A `has` check for `sneakymon/<species>` asks for a Sneakymon of that species in the player's device, in any form. The
 * player only shows it: it isn't an item, so it can't be given or taken.
 */
object Sneakymon {
    const val PREFIX = "sneakymon/"

    interface Source {
        fun species(): List<String>
        fun owns(player: Player, species: String): Boolean
        fun name(species: String): String?
        fun icon(species: String): ItemStack?
    }

    var source: Source = SneakySneakymonSource()

    /** The species [item] asks for, or null when it's an item. */
    fun speciesOf(item: String): String? = if (item.startsWith(PREFIX)) item.removePrefix(PREFIX) else null
}

/** SneakySneakymon's [SneakymonApi]; the plugin is optional: nobody has a Sneakymon without it. */
private class SneakySneakymonSource : Sneakymon.Source {
    private val api = OptionalApi("SneakySneakymon")

    override fun species() = api.call("species") { SneakymonApi.species() }.orEmpty()
    override fun owns(player: Player, species: String) = api.call("owns") { SneakymonApi.owns(player, species) } == true
    override fun name(species: String): String? = api.call("speciesName") { SneakymonApi.speciesName(species) }
    override fun icon(species: String): ItemStack? = api.call("speciesIcon") { SneakymonApi.speciesIcon(species) }
}
