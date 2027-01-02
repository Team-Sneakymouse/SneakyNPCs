package com.danidipp.sneakynpcs.shop

import com.sneakychristmas.wrapping.api.SneakyWrappingPaperApi
import com.sneakydragoncoins.api.DragonCoinsApi
import com.danidipp.sneakynpcs.menus.ShopMenuItem
import org.bukkit.Bukkit
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import java.util.logging.Level

/**
 * Dragon Coin items at a merchant (Rob, 2026-12-18 and 2026-12-22). SneakyDragonCoins owns them: an item marked
 * `pdc-permanent.dragon_coin_item` belongs to the accounts that unlocked it, each with one working copy. Buying one
 * unlocks it for the account and hands over the copy; bought as a gift it goes into a sealed present ([GiftWrap]) that
 * unlocks it for whoever opens it.
 */
interface DragonCoinUnlocks {
    /** Whether [offer], one of [isUnlock]'s, can be sold now. */
    fun sells(offer: ShopMenuItem): Boolean = available && (!isToy(offer) || isAccountItem(offer.itemId))

    /** Whether SneakyDragonCoins is here and can read its unlocks; if not, marked items aren't sold at all. */
    val available: Boolean
    /** Whether [itemId] is an unmarked account item (a toy) that can be unlocked now. */
    fun isAccountItem(itemId: String): Boolean = false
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

        /** A toy for Dragon Coins (Rob, 2027-01-02): SneakyInventoryUtils keeps it, without a mark or a working copy. */
        fun isToy(offer: ShopMenuItem): Boolean = offer.price.currencyId == DragonCoinShops.UNIT &&
            offer.itemId.startsWith("toy-") && !isMarked(offer.magicItem.itemStack)

        /** Whether [offer] is sold once per account. A toy always is, also when nobody can unlock it: then it isn't sold. */
        fun isUnlock(offer: ShopMenuItem): Boolean = isMarked(offer.magicItem.itemStack) || isToy(offer)

        /** [stack] for a present: marked, so that the present gives away the unlock and not [stack] too. */
        fun marked(stack: ItemStack): ItemStack = stack.clone().apply {
            amount = 1
            if (!isMarked(this)) editPersistentDataContainer { it.set(NamespacedKey("magicspells", MARKER), PersistentDataType.STRING, "true") }
        }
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

/** The API of the optional plugin [plugin]: its classes are only touched while it is enabled. Failed calls answer null. */
internal class OptionalApi(private val plugin: String) {
    /** What [ask] answers; [name] is what the log calls it when it fails. */
    fun <T> call(name: String, ask: () -> T): T? {
        if (!Bukkit.getPluginManager().isPluginEnabled(plugin)) return null
        return runCatching(ask)
            .onFailure { Bukkit.getLogger().log(Level.WARNING, "[SneakyNPCs] $plugin: $name failed", it) }.getOrNull()
    }
}

/** SneakyDragonCoins' [DragonCoinsApi]; the plugin is optional: nothing is sold without it. */
class SneakyDragonCoinsUnlocks : DragonCoinUnlocks {
    private val api = OptionalApi("SneakyDragonCoins")

    override val available: Boolean get() = api.call("itemsAvailable") { DragonCoinsApi.itemsAvailable() } == true
    override fun isAccountItem(itemId: String) = api.call("isAccountItem") { DragonCoinsApi.isAccountItem(itemId) } == true
    override fun has(player: Player, itemId: String) = api.call("hasUnlock") { DragonCoinsApi.hasUnlock(player, itemId) } == true
    override fun unlock(player: Player, itemId: String) = api.call("unlock") { DragonCoinsApi.unlock(player, itemId) } == true
    override fun openItems(player: Player) { api.call("openItems") { DragonCoinsApi.openItems(player) } }
    override fun newGift(buyer: Player, itemId: String) = api.call("newGift") { DragonCoinsApi.newGift(buyer, itemId) }
    override fun cancelGift(giftId: String) { api.call("cancelGift") { DragonCoinsApi.cancelGift(giftId) } }
}

/** SneakyChristmas' [SneakyWrappingPaperApi]; the plugin is optional: no gifts without it. */
class SneakyChristmasGiftWrap : GiftWrap {
    private val api = OptionalApi("SneakyChristmas")

    override fun papers() = api.call("papers") { SneakyWrappingPaperApi.papers() }.orEmpty()
    override fun paperName(paper: String) = api.call("paperName") { SneakyWrappingPaperApi.paperName(paper) }
    override fun paperIcon(paper: String) = api.call("paperIcon") { SneakyWrappingPaperApi.paperIcon(paper) }
    override fun wrap(buyer: Player, item: ItemStack, tag: GiftTag, giftId: String) =
        api.call("dragonCoinGift") { SneakyWrappingPaperApi.dragonCoinGift(buyer, item, tag.paper, tag.to, tag.from, giftId) }
}
