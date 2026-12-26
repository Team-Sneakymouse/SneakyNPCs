package com.danidipp.sneakynpcs.shop

import com.danidipp.sneakynpcs.InventoryAuditItems
import com.danidipp.sneakynpcs.InventoryTransactionLogger
import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.PlayerData
import com.danidipp.sneakynpcs.api.ShopPurchaseEvent
import com.danidipp.sneakynpcs.cards.CardRules
import com.danidipp.sneakynpcs.cards.NoShopCards
import com.danidipp.sneakynpcs.cards.ShopCards
import com.danidipp.sneakynpcs.menus.ShopMenuItem
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.money.NpcMoney.Answer
import com.danidipp.sneakynpcs.money.Pockets
import com.sneakyeconomy.api.Charge
import com.sneakyeconomy.api.ShortfallText
import com.sneakyeconomy.api.money.Money
import com.sneakyeconomy.api.money.MoneyText
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import com.sneakyitems.util.magicitems.MagicItems
import java.math.BigInteger
import org.bukkit.Bukkit
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.Damageable
import org.bukkit.persistence.PersistentDataType

/**
 * Shop Menu purchases, sell payouts, and the tailor's charge. The money goes through SneakyEconomy ([NpcMoney]):
 * buying is a charge into `world/sneakynpcs:buy` (carried cash, then the worn character's wallet; never the bank; or a
 * payer of the economy in their place),
 * selling is new money from `world/sneakynpcs:sell` into the wallet, at most what the NPC's till allows. A price in
 * Holy Writ (or, on Dev, Red Gems) stays an item price outside the economy ([ShopPrices.ITEM_PRICES]). Purchases update
 * Stock and sells lower the till here; callers own offered-item removal and messages.
 */
class ShopTransactionService(
    private val money: NpcMoney,
    private val balanceService: BalanceService,
    private val requirementService: RequirementService,
    private val npcWalletService: NpcWalletService,
    private val shopItemStockService: ShopItemStockService,
    private val inventoryTransactionLogger: InventoryTransactionLogger,
    private val creditCards: CreditCardPayments = NoCreditCards,
    private val dragonCoinItems: DragonCoinUnlocks = NoDragonCoinUnlocks,
    private val giftWrap: GiftWrap = NoGiftWrap,
    private val contraband: Contraband = SneakyItemsContraband,
    /** Whether nothing at this price is sold now ([DragonCoinShops.closes]). */
    private val isClosed: (ShopPrice) -> Boolean = { false },
    private val cards: ShopCards = NoShopCards,
    private val dailyPurchases: DailyPurchases = DailyPurchases { null },
) {
    private val expiresAtKey = NamespacedKey("magicspells", "expires_at")

    sealed class PurchaseResult {
        data class Success(
            val deliveredQuantity: Int,
            /** Set when a pony credit card paid it all. */
            val card: CardCharge? = null,
            /** On Monica's tab: nothing was paid. */
            val onTab: Boolean = false,
            /** What cards took off the price shown, in words. */
            val cut: String? = null,
        ) : PurchaseResult()
        /** [message] in words; [lines], when the economy said more (statement 95), are what the player is shown instead. */
        data class Failure(val message: String, val lines: List<Component> = emptyList()) : PurchaseResult()
    }

    /** [gold] charged as debt to the card [cardName]. */
    data class CardCharge(val cardId: String, val cardName: String, val gold: Long)

    sealed class SellResult {
        /** [payoutAmount] of the item's stored-value unit [currencyId], as main said it ("5 Gold"). */
        data class Success(val currencyId: String, val payoutAmount: Long, /** what cards added */ val extra: Money? = null) : SellResult()
        data class Failure(val message: String) : SellResult()
    }

    /** The tailor's charge: paid when [failure] is null, otherwise why not (main's wording where main had the case). */
    data class ChargeResult(val failure: String? = null, val lines: List<Component> = emptyList())

    /**
     * The tailor's price: carried cash, then the worn character's wallet, into `world/sneakynpcs:buy`. [bought] says who
     * sells what, for a payer of the economy that pays in their place.
     */
    fun charge(player: Player, price: ShopPrice, bought: Charge.Purchase): ChargeResult {
        SaleNames.say(player, "Tailor")
        if (!money.knowsUnit(price.currencyId)) return ChargeResult("This action has an invalid currency.")
        if (price.amount < 0) return ChargeResult("Invalid configured price.")
        if (isClosed(price)) return ChargeResult(DragonCoinShops.CLOSED)
        val amount = money.price(price.currencyId, price.amount.toLong())
            ?: return ChargeResult("This action has an invalid currency.")
        if (!amount.isPositive) return ChargeResult()
        val answer = money.charge(player.uniqueId, amount, bought = bought)
        val (message, lines) = moneyFailure(player, amount, answer) ?: return ChargeResult()
        return ChargeResult(message, lines)
    }

    /**
     * Why a payment didn't go through, null when it did not fail here: when short, what is missing, what the player
     * carries and what their wallet holds and where the bank could cover it (the economy's words, statement 95); else
     * the economy's reason.
     */
    private fun moneyFailure(player: Player, price: Money, answer: Answer): Pair<String, List<Component>>? {
        if (answer is Answer.Short) {
            val shortfall = money.shortfall(player.uniqueId, price)
                ?: return (NpcMoney.message(answer) ?: "You don't have enough money.") to emptyList()
            return ShortfallText.lineStrings(shortfall).joinToString(" ") to ShortfallText.lines(shortfall)
        }
        return NpcMoney.message(answer)?.let { it to emptyList() }
    }

    fun purchase(
        player: Player,
        playerData: PlayerData,
        npc: NPC,
        shopItem: ShopMenuItem,
        quantity: Int,
        onTab: Boolean = false,
    ): PurchaseResult {
        if (quantity <= 0) return PurchaseResult.Failure("Invalid quantity.")
        refusal(player, playerData, npc, shopItem)?.let { return it }
        val wanted = minOf(quantity, shopItem.daily?.let { dailyPurchases.left(player, npc.id, it) } ?: quantity)
        val landed = Landed()
        val result = if (DragonCoinUnlocks.isMarked(shopItem.magicItem.itemStack)) {
            purchaseDragonCoinItem(player, playerData, npc, shopItem, landed)
        } else {
            purchasePaid(player, playerData, npc, shopItem, wanted, landed, onTab)
        }
        // only a purchase that went through, after its own bookkeeping, and only for what is in the inventory
        if (result is PurchaseResult.Success && landed.slots.isNotEmpty()) {
            val item = shopItem.magicItem.itemStack.clone().apply { amount = 1 }
            Bukkit.getPluginManager().callEvent(ShopPurchaseEvent(player, npc.id, shopItem.itemId, item, landed.slots.values.sum(), landed.slots))
        }
        return result
    }

    /** Why [shopItem] isn't for this player now, whatever they can pay: reputation first, then the rest. */
    private fun refusal(player: Player, playerData: PlayerData, npc: NPC, shopItem: ShopMenuItem): PurchaseResult.Failure? {
        val evaluation = ShopRequirementEvaluation(player, cards.reputation(player, npc.id, playerData.getReputation(npc.id)))
        requirementService.missingReputation(shopItem.requirements, evaluation)?.let { return PurchaseResult.Failure(it.sentence(npc.name)) }
        if (!requirementService.requirementsMet(shopItem.requirements, evaluation)) return PurchaseResult.Failure("You do not meet the requirements.")
        val daily = shopItem.daily ?: return null
        val left = dailyPurchases.left(player, npc.id, daily) ?: return PurchaseResult.Failure(DailyPurchases.UNREADABLE)
        return if (left <= 0) PurchaseResult.Failure(daily.reached) else null
    }

    /** Where the items of one purchase landed in the inventory ([PurchasedSlots]); stays empty until [deliver] handed them over. */
    private class Landed {
        var slots: Map<Int, Int> = emptyMap()
    }

    /**
     * A Dragon Coin item (SneakyDragonCoins): the shop price unlocks it for the account, once, and SneakyDragonCoins
     * hands over the working copy. The unlock is what is sold, so a full inventory is no reason to refuse.
     */
    private fun purchaseDragonCoinItem(player: Player, playerData: PlayerData, npc: NPC, shopItem: ShopMenuItem, landed: Landed): PurchaseResult {
        val dc = dragonCoinItems
        if (!dc.available) return PurchaseResult.Failure(DragonCoinUnlocks.UNAVAILABLE)
        if (dc.has(player, shopItem.itemId)) return PurchaseResult.Failure(DragonCoinUnlocks.OWNED)
        resolveEffectivePurchaseQuantity(playerData, npc.id, shopItem.stockEntryId, shopItem.limits, 1)
            ?: return PurchaseResult.Failure("This item is sold out.")
        return pay(player, npc, shopItem.price, shopItem.magicItem.itemStack, 1) {
            val before = PurchasedSlots.amounts(player.inventory.storageContents)
            if (!dc.unlock(player, shopItem.itemId)) return@pay DragonCoinUnlocks.UNAVAILABLE
            countStock(player, playerData, npc, shopItem)
            landed.slots = PurchasedSlots.added(before, PurchasedSlots.amounts(player.inventory.storageContents))
            inventoryTransactionLogger.log(player = player, addedItems = listOf(shopItem.magicItem.itemStack.clone().apply { amount = 1 }))
            null
        }
    }

    /**
     * A Dragon Coin item bought as a gift: a sealed present in the paper and with the names of [tag]. It unlocks
     * nothing for the buyer; whoever unwraps it gets the item. The present exists before anything is paid.
     */
    fun purchaseGift(player: Player, playerData: PlayerData, npc: NPC, shopItem: ShopMenuItem, tag: GiftTag): PurchaseResult {
        // asked here too, not only in pay, so no present is made for nothing
        if (isClosed(shopItem.price)) return PurchaseResult.Failure(DragonCoinShops.CLOSED)
        val dc = dragonCoinItems
        if (!DragonCoinUnlocks.isMarked(shopItem.magicItem.itemStack)) return PurchaseResult.Failure("That can't be bought as a gift.")
        refusal(player, playerData, npc, shopItem)?.let { return it }
        if (!dc.available) return PurchaseResult.Failure(DragonCoinUnlocks.UNAVAILABLE)
        if (player.inventory.storageContents.none { it == null || it.isEmpty }) return PurchaseResult.Failure("Not enough inventory space.")
        resolveEffectivePurchaseQuantity(playerData, npc.id, shopItem.stockEntryId, shopItem.limits, 1)
            ?: return PurchaseResult.Failure("This item is sold out.")
        val giftId = dc.newGift(player, shopItem.itemId) ?: return PurchaseResult.Failure(DragonCoinUnlocks.UNAVAILABLE)
        var handedOver = false
        try {
            val present = giftWrap.wrap(player, shopItem.magicItem.itemStack.clone().apply { amount = 1 }, tag, giftId)
                ?: return PurchaseResult.Failure(DragonCoinUnlocks.NO_GIFTS)
            return pay(player, npc, shopItem.price, shopItem.magicItem.itemStack, 1) {
                handedOver = true
                player.inventory.addItem(present.clone()).values.forEach { drop(player, it) }
                countStock(player, playerData, npc, shopItem)
                inventoryTransactionLogger.log(player = player, addedItems = listOf(present))
                null
            }
        } finally {
            if (!handedOver) dc.cancelGift(giftId)
        }
    }

    /**
     * One of [shown] out of [wares] at the [npc]'s counter. Whether it is still sold, sold out and costs what the player
     * saw is asked again now: a new issue or a new day may have come since the page was drawn.
     */
    fun purchaseLive(player: Player, npc: NPC, wares: LiveWares, shown: LiveWare): PurchaseResult {
        val ware = wares.find(shown.id) ?: return PurchaseResult.Failure("That isn't for sale any more.")
        if (ware.soldOut) return PurchaseResult.Failure(wares.soldOutText)
        if (ware.price != shown.price) return PurchaseResult.Failure("The price has changed. Look again.")
        val copy = ware.item.clone().apply { amount = 1 }
        if (!balanceService.canFitItem(player.inventory, copy, 1)) return PurchaseResult.Failure("Not enough inventory space.")
        var slots = emptyMap<Int, Int>()
        val result = pay(player, npc, ware.price, copy, 1) { onCard ->
            val before = PurchasedSlots.amounts(player.inventory.storageContents)
            val left = player.inventory.addItem(copy.clone()).values
            if (onCard && left.isNotEmpty()) return@pay "Not enough inventory space."
            // paid in cash, whose change may have taken the free slot
            left.forEach { drop(player, it) }
            wares.sold(ware)
            slots = PurchasedSlots.added(before, PurchasedSlots.amounts(player.inventory.storageContents))
            inventoryTransactionLogger.log(player = player, addedItems = listOf(copy.clone()))
            null
        }
        if (result is PurchaseResult.Success && slots.isNotEmpty()) {
            Bukkit.getPluginManager().callEvent(ShopPurchaseEvent(player, npc.id, wares.itemId(ware), copy, slots.values.sum(), slots))
        }
        return result
    }

    /** Counts one sold [shopItem] against the Stock, which was checked before it was paid. */
    private fun countStock(player: Player, playerData: PlayerData, npc: NPC, shopItem: ShopMenuItem) {
        shopItemStockService.consumeForPurchase(playerData, npc.id, shopItem.stockEntryId, shopItem.limits, 1)
        shopItem.daily?.let { dailyPurchases.add(player, npc.id, it, 1) }
    }

    /** A purchase for money (or Holy Writ), after the requirements were checked. */
    private fun purchasePaid(player: Player, playerData: PlayerData, npc: NPC, shopItem: ShopMenuItem, quantity: Int, landed: Landed, onTab: Boolean): PurchaseResult {
        val effectiveQuantity = resolveEffectivePurchaseQuantity(
            playerData = playerData,
            npcId = npc.id,
            stockEntryId = shopItem.stockEntryId,
            limits = shopItem.limits,
            requestedQuantity = quantity,
        ) ?: return PurchaseResult.Failure("This item is sold out.")

        val purchasableStack = shopItem.magicItem.itemStack.clone().apply { amount = effectiveQuantity }
        if (!balanceService.canFitItem(player.inventory, purchasableStack, effectiveQuantity)) {
            return PurchaseResult.Failure("Not enough inventory space.")
        }
        // null when handed over, otherwise why not; a purchase on a card takes back what arrived, any other drops what doesn't fit
        return pay(player, npc, shopItem.price, shopItem.magicItem.itemStack, effectiveQuantity, onTab) { onCard ->
            deliver(player, playerData, npc, shopItem, purchasableStack, effectiveQuantity, takeBack = onCard, landed)
        }
    }

    /**
     * Takes [unitPrice] for each of [effectiveQuantity] of [ware] (named on the receipt) and hands them over with [deliver] (told whether a card paid):
     * null when handed over, otherwise why not. Every purchase comes through here, so a closed shop is refused here.
     */
    private fun pay(
        player: Player,
        npc: NPC,
        unitPrice: ShopPrice,
        ware: ItemStack,
        effectiveQuantity: Int,
        onTab: Boolean = false,
        deliver: (Boolean) -> String?,
    ): PurchaseResult {
        if (isClosed(unitPrice)) return PurchaseResult.Failure(DragonCoinShops.CLOSED)
        val totalAmount = unitPrice.amount.toLong() * effectiveQuantity.toLong()
        if (totalAmount < 0L) return PurchaseResult.Failure("Invalid configured price.")

        if (totalAmount == 0L) {
            return deliver(false)?.let { PurchaseResult.Failure(it) } ?: PurchaseResult.Success(effectiveQuantity)
        }

        if (onTab && unitPrice.currencyId in ShopPrices.ITEM_PRICES) return PurchaseResult.Failure("That can't go on the tab.")
        ShopPrices.ITEM_PRICES[unitPrice.currencyId]?.let { itemId ->
            return payInItems(player, itemId, totalAmount, effectiveQuantity) { deliver(false) }
        }

        val full = money.price(unitPrice.currencyId, totalAmount)
            ?: return PurchaseResult.Failure("This item has an invalid currency.")
        if (onTab) {
            if (!cards.tabTakes(player, full)) return PurchaseResult.Failure("That can't go on the tab.")
            // like a purchase on a credit card: what doesn't fit is taken back
            deliver(true)?.let { return PurchaseResult.Failure(it) }
            cards.onTab(player, full)
            return PurchaseResult.Success(effectiveQuantity, onTab = true)
        }
        val cut = cards.cut(player, full)
        val price = if (cut == null) full else full.minus(cut)
        val creditCard = object : NpcMoney.Cards {
            override fun charge(gold: Long): String? = creditCards.charge(player, gold)
            override fun credit(card: String, gold: Long) = creditCards.refund(player, card, gold)
        }
        var undelivered = "Not enough inventory space."
        val name = PlainTextComponentSerializer.plainText().serialize(ware.effectiveName())
        val bought = Charge.Purchase(npc.name, "$name x$effectiveQuantity")
        SaleNames.say(player, npc.name)
        val answer = money.buy(player.uniqueId, price, creditCard, bought) { onCard -> deliver(onCard)?.also { undelivered = it } == null }
        if (cut != null && (answer is Answer.Done || answer is Answer.OnCard)) cards.bought(player, cut)
        return when (answer) {
            is Answer.Done -> PurchaseResult.Success(effectiveQuantity, cut = cut?.let(MoneyText::fullString))
            is Answer.OnCard -> PurchaseResult.Success(effectiveQuantity, CardCharge(answer.card, creditCards.cardName(answer.card), answer.gold), cut = cut?.let(MoneyText::fullString))
            // paid and not handed over: the card's charge was credited back, cash and wallet money are kept (as on main)
            Answer.Undelivered -> PurchaseResult.Failure(undelivered)
            else -> moneyFailure(player, price, answer)?.let { (message, lines) -> PurchaseResult.Failure(message, lines) }
                ?: PurchaseResult.Failure("Your payment didn't go through.")
        }
    }

    /**
     * Hands the purchase over and counts it against the Stock; null when both worked, otherwise the message for the
     * player. With [takeBack] (a purchase on a card, whose charge is then credited back) what arrived is taken back when
     * not all of it fits. Any other purchase is already paid, and the change of a broken coin may have taken the slot it
     * needed: what doesn't fit drops at the player's feet.
     */
    private fun deliver(
        player: Player,
        playerData: PlayerData,
        npc: NPC,
        shopItem: ShopMenuItem,
        purchasableStack: ItemStack,
        quantity: Int,
        takeBack: Boolean,
        landed: Landed,
    ): String? {
        val before = PurchasedSlots.amounts(player.inventory.storageContents)
        val leftovers = player.inventory.addItem(purchasableStack.clone())
        val placed = PurchasedSlots.added(before, PurchasedSlots.amounts(player.inventory.storageContents))
        val delivered = quantity - leftovers.values.sumOf { it.amount }
        val giveBack = { if (takeBack && delivered > 0) player.inventory.removeItem(purchasableStack.clone().apply { amount = delivered }) }
        if (takeBack && leftovers.isNotEmpty()) {
            giveBack()
            return "Not enough inventory space."
        }
        when (val stock = shopItemStockService.consumeForPurchase(playerData, npc.id, shopItem.stockEntryId, shopItem.limits, quantity)) {
            is ShopItemStockService.ConsumeResult.Failure -> {
                giveBack()
                return stock.message
            }
            is ShopItemStockService.ConsumeResult.Success -> Unit
        }
        shopItem.daily?.let { dailyPurchases.add(player, npc.id, it, quantity) }
        leftovers.values.forEach { drop(player, it) }
        landed.slots = placed
        inventoryTransactionLogger.log(player = player, addedItems = listOf(purchasableStack.clone()))
        return null
    }

    /** Drops [stack] at [player]'s feet, in stacks of a legal size. */
    private fun drop(player: Player, stack: ItemStack) {
        val max = stack.maxStackSize.coerceAtLeast(1)
        var remaining = stack.amount
        while (remaining > 0) {
            val part = stack.clone().apply { amount = minOf(max, remaining) }
            remaining -= part.amount
            player.world.dropItemNaturally(player.location, part)
        }
    }

    /**
     * A price in items outside the economy (Holy Writ): the shop takes exactly those items, as before, and keeps them
     * when the purchase can't be handed over ([deliver]: null when handed over, otherwise why not), as on main.
     */
    private fun payInItems(player: Player, itemId: String, count: Long, quantity: Int, deliver: () -> String?): PurchaseResult {
        if (count > Int.MAX_VALUE || Pockets.count(player, itemId) < count) return PurchaseResult.Failure("You don't have enough money.")
        if (!balanceService.removeItems(player, itemId, count)) return PurchaseResult.Failure("Failed to remove currency items from inventory.")
        deliver()?.let { return PurchaseResult.Failure(it) }
        MagicItems.getMagicItemByInternalName(itemId)?.itemStack?.let { template ->
            inventoryTransactionLogger.log(player, removedItems = InventoryAuditItems.split(template, count))
        }
        return PurchaseResult.Success(quantity)
    }

    internal fun resolveEffectivePurchaseQuantity(
        playerData: PlayerData,
        npcId: String,
        stockEntryId: String,
        limits: com.danidipp.sneakynpcs.ShopItemLimitConfig?,
        requestedQuantity: Int,
        nowMillis: Long = System.currentTimeMillis(),
    ): Int? {
        if (requestedQuantity <= 0) return null
        val remainingQuantity = shopItemStockService.getRemainingQuantity(
            playerData = playerData,
            npcId = npcId,
            stockEntryId = stockEntryId,
            limits = limits,
            nowMillis = nowMillis,
        )
        if (remainingQuantity <= 0) return null
        return minOf(requestedQuantity, remainingQuantity)
    }

    /**
     * The NPC buys [offeredStack] for its stored value (less wear) in coin. The economy pays the worn character's wallet
     * first; only then does [take] remove the item and the till go down, in the same tick (statement 67).
     */
    fun sell(player: Player, playerData: PlayerData, npc: NPC, offeredStack: ItemStack, take: () -> Unit): SellResult {
        if (offeredStack.type.isAir || offeredStack.amount <= 0) return SellResult.Failure("There is nothing to sell.")
        if (hasExpirySellBlock(offeredStack)) return SellResult.Failure("This item cannot be sold.")

        val storedValue = StoredValue.of(offeredStack) ?: return SellResult.Failure("This item has no sell value.")
        if (!money.knowsUnit(storedValue.currencyId) && storedValue.currencyId !in ShopPrices.ITEM_PRICES) {
            return SellResult.Failure("This item has an invalid currency.")
        }
        // Only coin is paid out for a sale: an item priced in anything else (Dragon Coins, Holy Writ) can't be sold.
        val unitValue = money.coinUnitValue(storedValue.currencyId) ?: return SellResult.Failure("This item cannot be sold.")
        // an NPC whose till isn't in coin (red_gems) can't pay for a coin-priced item
        if (!npc.wallet.buys) return SellResult.Failure("This NPC cannot buy that item.")
        // Rob, 2026-12-24: contraband, also inside a bag or a box, is only for the underworld
        if (!npc.buysContraband) contraband.within(offeredStack)?.let { found ->
            return SellResult.Failure(contrabandRefusal(npc.name.substringBefore(' '), found.takeIf { it !== offeredStack }?.let(::plainName)))
        }
        // Rob, 2026-12-11: no single item worth more than 555 gold can be sold (full value, before wear; stacks are fine).
        val goldValue = money.coinUnitValue("gold")
        if (goldValue != null && exceedsSellCap(storedValue.amount.toLong(), unitValue, goldValue)) {
            return SellResult.Failure(SELL_CAP_MESSAGE)
        }

        val unitsPerItem = calculateSellUnitsPerItem(storedValue.amount.toLong(), offeredStack)
        val totalBase = try {
            Math.multiplyExact(Math.multiplyExact(unitsPerItem, offeredStack.amount.toLong()), unitValue)
        } catch (_: ArithmeticException) {
            return SellResult.Failure("This item has an invalid sell value.")
        }
        if (totalBase < 0L) return SellResult.Failure("This item has an invalid sell value.")
        if (totalBase == 0L) {
            take()
            return SellResult.Success(storedValue.currencyId, 0L)
        }

        if (cards.paysNothing(player)) {
            take()
            cards.paidNothing(player)
            return SellResult.Success(storedValue.currencyId, 0L)
        }
        val till = npcWalletService.available(playerData, npc)
        SaleNames.say(player, npc.name)
        val extra = CardRules.saleExtra(totalBase, cards.salePercent(player), till)
        val payout = money.coin.amount(totalBase + extra)
        val answer = money.sell(player.uniqueId, payout, till) {
            take()
            npcWalletService.spendForSale(playerData, npc, totalBase + extra)
        }
        return when (answer) {
            is Answer.Done -> SellResult.Success(storedValue.currencyId, unitsPerItem * offeredStack.amount, money.coin.amount(extra).takeIf { it.isPositive })
            else -> SellResult.Failure(NpcMoney.message(answer) ?: "This NPC can't buy that.")
        }
    }

    private fun hasExpirySellBlock(stack: ItemStack): Boolean {
        val pdc = stack.itemMeta?.persistentDataContainer ?: return false
        return pdc.has(expiresAtKey, PersistentDataType.LONG) ||
            pdc.has(expiresAtKey, PersistentDataType.INTEGER) ||
            pdc.has(expiresAtKey, PersistentDataType.STRING)
    }

    /** Whether one item priced [amount] × [unitValue] base units is worth more than [SELL_CAP_GOLD] gold. */
    internal fun exceedsSellCap(amount: Long, unitValue: Long, goldValue: Long): Boolean {
        val worth = BigInteger.valueOf(amount).multiply(BigInteger.valueOf(unitValue))
        return worth > BigInteger.valueOf(SELL_CAP_GOLD).multiply(BigInteger.valueOf(goldValue))
    }

    private fun plainName(stack: ItemStack) = PlainTextComponentSerializer.plainText().serialize(stack.effectiveName())

    companion object {
        /** What a regular NPC says to contraband, or to an item that has some [inside]. */
        fun contrabandRefusal(seller: String, inside: String?): String =
            if (inside == null) "$seller doesn't buy contraband." else "There's contraband inside ($inside). $seller doesn't buy contraband."

        /** The most one item may be worth, in gold, and still be sold to an NPC (Rob, 2026-12-11). */
        const val SELL_CAP_GOLD = 555L
        const val SELL_CAP_MESSAGE = "The Grand Paladin Order forbids the sale of items worth more than 555 gold"
    }

    internal fun calculateSellUnitsPerItem(baseUnits: Long, stack: ItemStack): Long {
        if (baseUnits <= 0L) return 0L
        val maxDurability = stack.type.maxDurability.toLong()
        if (maxDurability <= 0L) return baseUnits
        val damageable = stack.itemMeta as? Damageable ?: return baseUnits
        return calculateDurabilityAdjustedUnits(baseUnits, maxDurability, damageable.damage.toLong())
    }

    internal fun calculateDurabilityAdjustedUnits(baseUnits: Long, maxDurability: Long, damage: Long): Long {
        if (baseUnits <= 0L) return 0L
        if (maxDurability <= 0L) return baseUnits
        val clampedDamage = damage.coerceIn(0L, maxDurability)
        val remainingDurability = maxDurability - clampedDamage
        return (baseUnits * remainingDurability) / maxDurability
    }
}

/** Prices a shop takes that are not money of the economy. */
object ShopPrices {
    /**
     * Price currencies outside the economy, taken as items: Holy Writ (statement 6) and, on Dev, SneakySneakymon's Red
     * Gems. The shop takes exactly these items, never a balance.
     */
    val ITEM_PRICES = mapOf("holywrit" to "item-holyWrit", "red_gems" to "item-sneakymon-gem")

    fun name(itemId: String): String = when (itemId) {
        "item-holyWrit" -> "Holy Writs"
        "item-sneakymon-gem" -> "Red Gems"
        else -> itemId
    }
}
