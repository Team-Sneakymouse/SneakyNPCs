package com.danidipp.sneakynpcs.shop

import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.lang.reflect.Method
import java.util.logging.Level

/**
 * Dragon Coin items at a merchant (Rob, 2026-12-18 and 2026-12-22). SneakyDragonCoins owns them: an item marked
 * `pdc-permanent.dragon_coin_item` belongs to the accounts that unlocked it, each with one working copy. Buying one
 * unlocks it for the account and hands over the copy; bought as a gift it goes into a sealed present ([GiftWrap]) that
 * unlocks it for whoever opens it.
 */
interface DragonCoinUnlocks {
    /** Whether SneakyDragonCoins is here and can read its unlocks; if not, marked items aren't sold at all. */
    val available: Boolean
    fun has(player: Player, itemId: String): Boolean
    /** Unlocks [itemId] and hands [player] their copy (or keeps it in the Dragon Coin inventory when there's no room). */
    fun unlock(player: Player, itemId: String): Boolean
    /** Opens the Dragon Coin inventory. */
    fun openItems(player: Player)
    /** The id of a new gift of [itemId], or null when it can't be made. */
    fun newGift(buyer: Player, itemId: String): String?
    fun cancelGift(giftId: String)

    companion object {
        const val MARKER = "magicspellpermanentdata_dragon_coin_item"
        const val UNAVAILABLE = "Dragon Coin items can't be sold right now. Please tell the admins."
        const val OWNED = "You already have that one. Look in your Dragon Coin items (/dcitems)."
        const val NO_GIFTS = "Nobody can wrap presents right now. Please tell the admins."

        /** Whether [stack] is marked as a Dragon Coin item (any PDC namespace, as SneakyItems' namespace may vary). */
        fun isMarked(stack: ItemStack?): Boolean =
            stack != null && !stack.isEmpty && stack.persistentDataContainer.keys.any { it.key == MARKER }
    }
}

object NoDragonCoinUnlocks : DragonCoinUnlocks {
    override val available = false
    override fun has(player: Player, itemId: String) = false
    override fun unlock(player: Player, itemId: String) = false
    override fun openItems(player: Player) = Unit
    override fun newGift(buyer: Player, itemId: String): String? = null
    override fun cancelGift(giftId: String) = Unit
}

/** SneakyChristmas' presents, for Dragon Coin items bought as a gift. */
interface GiftWrap {
    /** The ids of the wrapping papers; empty without SneakyChristmas. */
    fun papers(): List<String>
    fun paperName(paper: String): String?
    fun paperIcon(paper: String): ItemStack?
    /** The sealed present of gift [giftId]; [item] is what shows when peeking. Null if it can't be made. */
    fun wrap(buyer: Player, item: ItemStack, tag: GiftTag, giftId: String): ItemStack?
}

/** What the buyer picked: the wrapping paper and the names on the tag (blank: no such line). */
data class GiftTag(val paper: String, val to: String, val from: String)

object NoGiftWrap : GiftWrap {
    override fun papers() = emptyList<String>()
    override fun paperName(paper: String): String? = null
    override fun paperIcon(paper: String): ItemStack? = null
    override fun wrap(buyer: Player, item: ItemStack, tag: GiftTag, giftId: String): ItemStack? = null
}

/** [className] of the optional plugin [plugin], whose static methods are looked up when used. Failed calls answer null. */
internal class OptionalApi(private val plugin: String, private val className: String) {
    private val methods = HashMap<String, Method>()

    fun call(name: String, types: List<Class<*>> = emptyList(), vararg args: Any?): Any? {
        val owner = Bukkit.getPluginManager().getPlugin(plugin)?.takeIf { it.isEnabled } ?: return null
        return runCatching {
            methods.getOrPut(name) { owner.javaClass.classLoader.loadClass(className).getMethod(name, *types.toTypedArray()) }.invoke(null, *args)
        }.onFailure { Bukkit.getLogger().log(Level.WARNING, "[SneakyNPCs] $plugin: $name failed", it) }.getOrNull()
    }
}

private val PLAYER = Player::class.java
private val STRING = String::class.java

/** SneakyDragonCoins' `DragonCoinsApi`, by reflection, so the plugin stays optional. */
class ReflectiveDragonCoinUnlocks : DragonCoinUnlocks {
    private val api = OptionalApi("SneakyDragonCoins", "com.sneakydragoncoins.api.DragonCoinsApi")

    override val available: Boolean get() = api.call("itemsAvailable") == true
    override fun has(player: Player, itemId: String) = api.call("hasUnlock", listOf(PLAYER, STRING), player, itemId) == true
    override fun unlock(player: Player, itemId: String) = api.call("unlock", listOf(PLAYER, STRING), player, itemId) == true
    override fun openItems(player: Player) { api.call("openItems", listOf(PLAYER), player) }
    override fun newGift(buyer: Player, itemId: String) = api.call("newGift", listOf(PLAYER, STRING), buyer, itemId) as? String
    override fun cancelGift(giftId: String) { api.call("cancelGift", listOf(STRING), giftId) }
}

/** SneakyChristmas' `SneakyWrappingPaperApi`, by reflection, so the plugin stays optional. */
class ReflectiveGiftWrap : GiftWrap {
    private val api = OptionalApi("SneakyChristmas", "com.sneakychristmas.wrapping.api.SneakyWrappingPaperApi")

    override fun papers() = (api.call("papers") as? List<*>)?.filterIsInstance<String>().orEmpty()
    override fun paperName(paper: String) = api.call("paperName", listOf(STRING), paper) as? String
    override fun paperIcon(paper: String) = api.call("paperIcon", listOf(STRING), paper) as? ItemStack
    override fun wrap(buyer: Player, item: ItemStack, tag: GiftTag, giftId: String) =
        api.call("dragonCoinGift", listOf(PLAYER, ItemStack::class.java, STRING, STRING, STRING, STRING),
            buyer, item, tag.paper, tag.to, tag.from, giftId) as? ItemStack
}
