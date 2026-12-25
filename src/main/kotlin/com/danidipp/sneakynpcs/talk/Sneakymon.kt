package com.danidipp.sneakynpcs.talk

import com.danidipp.sneakynpcs.shop.OptionalApi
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

    var source: Source = ReflectiveSneakymon()

    /** The species [item] asks for, or null when it's an item. */
    fun speciesOf(item: String): String? = if (item.startsWith(PREFIX)) item.removePrefix(PREFIX) else null
}

/** SneakySneakymon's `SneakymonApi`, by reflection, so the plugin stays optional: nobody has a Sneakymon without it. */
private class ReflectiveSneakymon : Sneakymon.Source {
    private val api = OptionalApi("SneakySneakymon", "com.sneakymouse.sneakysneakymon.SneakymonApi")
    private val id = listOf(String::class.java)

    override fun species() = (api.call("species") as? List<*>)?.filterIsInstance<String>().orEmpty()
    override fun owns(player: Player, species: String) = api.call("owns", listOf(Player::class.java, String::class.java), player, species) == true
    override fun name(species: String) = api.call("speciesName", id, species) as? String
    override fun icon(species: String) = api.call("speciesIcon", id, species) as? ItemStack
}
