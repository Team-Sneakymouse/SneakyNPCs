package com.danidipp.sneakynpcs.shop

import com.sneakyitems.api.SneakyItemsAPI
import java.lang.invoke.MethodHandle
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

/** What only underworld NPCs buy ([com.danidipp.sneakynpcs.NPC.buysContraband]). */
fun interface Contraband {
    /** The first contraband in [stack]: [stack] itself or something packed in it; null without any. */
    fun within(stack: ItemStack): ItemStack?
}

/**
 * SneakyItems decides what is contraband. Found by name, so this version also runs beside a SneakyItems from before
 * `contrabandIn`. Only what carries the mark itself is contraband there: new weed marks itself, so it is never sold to a
 * regular NPC because SneakyItems wasn't updated. Call it directly once the build uses a version that has it.
 */
object SneakyItemsContraband : Contraband {
    private val contrabandIn: MethodHandle? by lazy {
        try {
            MethodHandles.publicLookup().findStatic(
                SneakyItemsAPI::class.java, "contrabandIn", MethodType.methodType(ItemStack::class.java, ItemStack::class.java),
            )
        } catch (_: NoSuchMethodException) {
            null
        }
    }

    private val mark = NamespacedKey("magicspells", "magicspellpermanentdata_contraband")

    override fun within(stack: ItemStack): ItemStack? {
        val check = contrabandIn ?: return stack.takeIf { it.persistentDataContainer.get(mark, PersistentDataType.STRING) == "true" }
        return check.invokeWithArguments(stack) as ItemStack?
    }
}
