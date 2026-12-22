package com.danidipp.sneakynpcs.screens3

import com.danidipp.sneakynpcs.menus.ShopMenuItem
import com.danidipp.sneakynpcs.shop.ShopPrice
import com.sneakyitems.api.SneakyItemsAPI

/**
 * Offers hard-coded here instead of in the server's npc/<id>.yml, so they ship to dev and live with the jar. Each one
 * leads its shop; the yml's own offers keep their order behind it. Shops are named like the rows in npc3/screens.yml
 * (shop, shop2, shop3).
 */
internal object JarOffers {
    data class JarOffer(val npcId: String, val shopKey: String, val itemId: String, val price: ShopPrice)

    val FIRST = listOf(
        // Mr. Chapeau's Christmas Supplies open with the Christmas feast (Rob, 2026-12-20): turkey, plate, then the dishes,
        // each at its own value (SneakyChristmas feast/service/Feast.kt)
        JarOffer("MrChapeau", "shop2", "item-sneakychristmas-feast-turkey", ShopPrice("gold", 1255)),
        JarOffer("MrChapeau", "shop2", "item-sneakychristmas-feast-plate", ShopPrice("gold", 65)),
        JarOffer("MrChapeau", "shop2", "item-sneakychristmas-feast-cranberry", ShopPrice("gold", 85)),
        JarOffer("MrChapeau", "shop2", "item-sneakychristmas-feast-gravy", ShopPrice("gold", 85)),
        JarOffer("MrChapeau", "shop2", "item-sneakychristmas-feast-mash", ShopPrice("gold", 95)),
        JarOffer("MrChapeau", "shop2", "item-sneakychristmas-feast-peas", ShopPrice("gold", 75)),
        JarOffer("MrChapeau", "shop2", "item-sneakychristmas-feast-carrots", ShopPrice("gold", 75)),
        JarOffer("MrChapeau", "shop2", "item-sneakychristmas-feast-stuffing", ShopPrice("gold", 115)),
        JarOffer("MrChapeau", "shop2", "item-sneakychristmas-feast-roast_potatoes", ShopPrice("gold", 105)),
        JarOffer("MrChapeau", "shop2", "item-sneakychristmas-feast-sprouts", ShopPrice("gold", 75)),
        JarOffer("MrChapeau", "shop2", "item-sneakychristmas-feast-pigs_in_blankets", ShopPrice("gold", 125)),
        JarOffer("MrChapeau", "shop2", "item-sneakychristmas-feast-yorkshire_puddings", ShopPrice("gold", 105)),
        JarOffer("MrChapeau", "shop2", "item-sneakychristmas-feast-sweet_potato", ShopPrice("gold", 105)),
        JarOffer("MrChapeau", "shop2", "item-sneakychristmas-feast-green_beans", ShopPrice("gold", 95)),
        JarOffer("MrChapeau", "shop2", "item-sneakychristmas-feast-rolls", ShopPrice("gold", 65)),
        // then the Home Yule Log (Rob, 2026-12-15), SneakyChristmas's placeable
        // log at its own value (its yule/item/ItemPrices.kt)
        JarOffer("MrChapeau", "shop2", "item-sneakyyule-home-log", ShopPrice("gold", 1555)),
        // Mr. Chapeau's Magical Goods open with the Clicky Pen, the first Dragon Coin item (Rob, 2026-12-18): 2,500 Dragon
        // Coins unlock it for the account with one working copy, or it goes as a gift (shop/DragonCoinItems.kt)
        JarOffer("MrChapeau", "shop", "item-sneakytoys-stim_clicky_pen", ShopPrice("dragoncoins", 2500)),
        // the Pop-It Pad is a Dragon Coin item too, same terms (Rob, 2026-12-18)
        JarOffer("MrChapeau", "shop", "item-sneakytoys-stim_pop_it", ShopPrice("dragoncoins", 2500)),
        // the Slinky is a Dragon Coin item too, at 4,500 (Rob, 2026-12-18)
        JarOffer("MrChapeau", "shop", "item-sneakytoys-stim_slinky", ShopPrice("dragoncoins", 4500)),
        // the Parachute Army Man is a Dragon Coin item too, at 4,000 (Rob, 2026-12-21)
        JarOffer("MrChapeau", "shop", "item-sneakytoys-army_man", ShopPrice("dragoncoins", 4000)),
        // the Paper Airplane Kit at 3,000 (Rob, 2026-12-21)
        JarOffer("MrChapeau", "shop", "item-sneakytoys-plane_kit", ShopPrice("dragoncoins", 3000)),
        // the ten macro keyboards are Dragon Coin items at 1,000 to 4,000, the big blue Dip at 18,000 (Rob, 2026-12-21);
        // SneakyKeyboards' service/Keyboard.kt has the same prices
        JarOffer("MrChapeau", "shop", "item-sneakykeyboards-office", ShopPrice("dragoncoins", 1000)),
        JarOffer("MrChapeau", "shop", "item-sneakykeyboards-beige", ShopPrice("dragoncoins", 1250)),
        JarOffer("MrChapeau", "shop", "item-sneakykeyboards-ghost", ShopPrice("dragoncoins", 1500)),
        JarOffer("MrChapeau", "shop", "item-sneakykeyboards-shadow", ShopPrice("dragoncoins", 1800)),
        JarOffer("MrChapeau", "shop", "item-sneakykeyboards-neon", ShopPrice("dragoncoins", 2200)),
        JarOffer("MrChapeau", "shop", "item-sneakykeyboards-carbon", ShopPrice("dragoncoins", 2500)),
        JarOffer("MrChapeau", "shop", "item-sneakykeyboards-midnight", ShopPrice("dragoncoins", 3000)),
        JarOffer("MrChapeau", "shop", "item-sneakykeyboards-rgb", ShopPrice("dragoncoins", 3500)),
        JarOffer("MrChapeau", "shop", "item-sneakykeyboards-obsidian", ShopPrice("dragoncoins", 4000)),
        JarOffer("MrChapeau", "shop", "item-sneakykeyboards-dip", ShopPrice("dragoncoins", 18000)),
        // the eight flip-top lighters are Dragon Coin items at 1,500 to 5,500 (Rob, 2026-12-22); SneakyDrugs'
        // weed/LighterDesign.kt has the same prices
        JarOffer("MrChapeau", "shop", "item-sneakydrugs-lighter-waves", ShopPrice("dragoncoins", 1500)),
        JarOffer("MrChapeau", "shop", "item-sneakydrugs-lighter-leopard", ShopPrice("dragoncoins", 2000)),
        JarOffer("MrChapeau", "shop", "item-sneakydrugs-lighter-flames", ShopPrice("dragoncoins", 2500)),
        JarOffer("MrChapeau", "shop", "item-sneakydrugs-lighter-kiss", ShopPrice("dragoncoins", 3000)),
        JarOffer("MrChapeau", "shop", "item-sneakydrugs-lighter-lacka", ShopPrice("dragoncoins", 3500)),
        JarOffer("MrChapeau", "shop", "item-sneakydrugs-lighter-ace", ShopPrice("dragoncoins", 4000)),
        JarOffer("MrChapeau", "shop", "item-sneakydrugs-lighter-ankh", ShopPrice("dragoncoins", 4500)),
        JarOffer("MrChapeau", "shop", "item-sneakydrugs-lighter-arcane", ShopPrice("dragoncoins", 5500)),
        // the Dynamite Slingshot is a Dragon Coin item at 12,000 (Rob, 2026-12-22); SneakyChristmas' SlingshotItem.kt has the
        // same price. The dynamite isn't included.
        JarOffer("MrChapeau", "shop", "item-sneakychristmas-dynamite_slingshot", ShopPrice("dragoncoins", 12000)),
        // Unlimited Breadsticks is a Dragon Coin item at 500 (Rob, 2026-12-22); SneakyWishes' BreadstickBasket.java has the
        // same price. The single breadstick isn't sold.
        JarOffer("MrChapeau", "shop", "item-breadstickBasket", ShopPrice("dragoncoins", 500)),
        // the Princess Flip (SneakyMobile's pink flip phone) is a Dragon Coin item at 55,555 (Rob, 2026-12-18)
        JarOffer("MrChapeau", "shop", "item-princessFlip", ShopPrice("dragoncoins", 55555)),
        // Jessebelle's garden goods, SneakyGardening's items (prices Rob, 2026-12-15). They carry no stored value, so no NPC
        // buys them back.
        JarOffer("JessebelleBellini", "shop", "item-gardenPlotSmall", ShopPrice("gold", 500)),
        JarOffer("JessebelleBellini", "shop", "item-gardenPlotMedium", ShopPrice("gold", 12000)),
        JarOffer("JessebelleBellini", "shop", "item-gardenPlotLarge", ShopPrice("gold", 87000)),
        JarOffer("JessebelleBellini", "shop", "item-wateringCan", ShopPrice("gold", 300)),
        JarOffer("JessebelleBellini", "shop", "item-scythe", ShopPrice("gold", 1000)),
        // the Gardening Guide book; like her other goods it has no stored value, so no NPC buys it back
        JarOffer("JessebelleBellini", "shop", "item-gardeningGuide", ShopPrice("silver", 10)),
        // Ursa's kegs, SneakyBrewing's items (prices Rob, 2026-12-15; its service/KegSize.kt has the same values). Far
        // over the 555 gold an NPC pays for one item, so none buys them back.
        JarOffer("UrsaArkadios", "shop", "item-kegSmall", ShopPrice("gold", 15_000)),
        JarOffer("UrsaArkadios", "shop", "item-kegMedium", ShopPrice("gold", 150_000)),
        JarOffer("UrsaArkadios", "shop", "item-kegLarge", ShopPrice("gold", 1_500_000)),
        // the Brewing Guide book, at its stored value (SneakyBrewing BrewItems.GUIDE_VALUE), so selling it back gains nothing
        JarOffer("UrsaArkadios", "shop", "item-brewingGuide", ShopPrice("silver", 10)),
    )

    /**
     * Items that stay at the very front of a shop, ahead of the jar offers above (npc id lowercase to shop key). Mr.
     * Chapeau's Magical Goods open with the Character Crystal, then the Prototype Kit (Rob, 2026-12-21).
     */
    private val FRONT = mapOf(("mrchapeau" to "shop") to listOf("item-characterCrystal", "item-prototypekit"))

    fun firstIn(npcId: String, shopKey: String?): List<JarOffer> =
        FIRST.filter { it.npcId.equals(npcId, ignoreCase = true) && it.shopKey == shopKey }

    /** [offers] led by this shop's jar offers. One whose item SneakyItems doesn't know (its plugin is off) isn't shown. */
    fun withFirst(npcId: String, shopKey: String?, offers: List<ShopMenuItem>): List<ShopMenuItem> {
        val led = firstIn(npcId, shopKey).asReversed().fold(offers) { list, jar ->
            lead(list, { it.itemId.equals(jar.itemId, ignoreCase = true) }) { offer(jar) }
        }
        return FRONT[npcId.lowercase() to shopKey].orEmpty().asReversed().fold(led) { list, id ->
            lead(list, { it.itemId.equals(id, ignoreCase = true) }) { null }
        }
    }

    /** [items] with the one that [matches] moved to the front (the yml's own entry wins), else [make]'s put there. */
    fun <T : Any> lead(items: List<T>, matches: (T) -> Boolean, make: () -> T?): List<T> {
        val first = items.firstOrNull(matches) ?: make() ?: return items
        return listOf(first) + items.filterNot(matches)
    }

    private fun offer(jar: JarOffer): ShopMenuItem? {
        val item = SneakyItemsAPI.getByInternalName(jar.itemId) ?: return null
        return ShopMenuItem(
            itemId = jar.itemId,
            magicItem = item,
            stockEntryId = "jar_" + jar.itemId,
            buyStacks = false,
            requirements = emptyList(),
            price = jar.price,
            priceFromConfig = true,
            limits = null,
        )
    }
}
