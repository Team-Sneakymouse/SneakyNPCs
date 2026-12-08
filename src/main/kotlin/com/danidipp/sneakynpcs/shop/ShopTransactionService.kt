package com.danidipp.sneakynpcs.shop

import com.danidipp.sneakynpcs.InventoryAuditItems
import com.danidipp.sneakynpcs.InventoryTransactionLogger
import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.PlayerData
import com.danidipp.sneakynpcs.menus.ShopMenuItem
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.money.NpcMoney.Answer
import com.danidipp.sneakynpcs.money.Pockets
import com.nisovin.magicspells.MagicSpells
import com.sneakyeconomy.api.money.Money
import com.sneakyitems.util.magicitems.MagicItems
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.Damageable
import org.bukkit.persistence.PersistentDataType
import java.util.logging.Logger

/**
 * Shop Menu purchases, sell payouts, and the tailor's charge. The money goes through SneakyEconomy ([NpcMoney]):
 * buying is a charge into `world/sneakynpcs:buy` (carried cash, then the worn character's wallet; never the bank),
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
    private val log: Logger? = null,
) {
    private val storeCurrencyKey by lazy(LazyThreadSafetyMode.NONE) {
        NamespacedKey(MagicSpells.getInstance(), "magicspellpermanentdata_store_value_currency")
    }
    private val storeAmountKey by lazy(LazyThreadSafetyMode.NONE) {
        NamespacedKey(MagicSpells.getInstance(), "magicspellpermanentdata_store_value_amount")
    }
    private val expiresAtKey by lazy(LazyThreadSafetyMode.NONE) {
        NamespacedKey(MagicSpells.getInstance(), "expires_at")
    }

    sealed class PurchaseResult {
        data class Success(
            val deliveredQuantity: Int,
            /** Set when a pony credit card paid it all. */
            val card: CardCharge? = null,
        ) : PurchaseResult()
        data class Failure(val message: String) : PurchaseResult()
    }

    /** [gold] charged as debt to the card [cardName]. */
    data class CardCharge(val cardId: String, val cardName: String, val gold: Long)

    sealed class SellResult {
        data class Success(val payout: Money) : SellResult()
        data class Failure(val message: String) : SellResult()
    }

    /** The tailor's price: carried cash, then the worn character's wallet, into `world/sneakynpcs:buy`. */
    fun charge(player: Player, price: ShopPrice): Answer {
        val amount = money.price(price.currencyId, price.amount.toLong())
            ?: return Answer.Failed(IllegalArgumentException("unknown currency '${price.currencyId}'"))
        if (!amount.isPositive) return Answer.Done()
        return money.charge(player.uniqueId, amount)
    }

    fun purchase(
        player: Player,
        playerData: PlayerData,
        npc: NPC,
        shopItem: ShopMenuItem,
        quantity: Int,
    ): PurchaseResult {
        if (quantity <= 0) return PurchaseResult.Failure("Invalid quantity.")
        val requirementEvaluation = ShopRequirementEvaluation(player, playerData.getReputation(npc.id))
        if (!requirementService.requirementsMet(shopItem.requirements, requirementEvaluation)) {
            return PurchaseResult.Failure("You do not meet the requirements.")
        }

        val effectiveQuantity = resolveEffectivePurchaseQuantity(
            playerData = playerData,
            npcId = npc.id,
            stockEntryId = shopItem.stockEntryId,
            limits = shopItem.limits,
            requestedQuantity = quantity,
        ) ?: return PurchaseResult.Failure("This item is sold out.")

        val totalAmount = shopItem.price.amount.toLong() * effectiveQuantity.toLong()
        if (totalAmount < 0L) return PurchaseResult.Failure("Invalid configured price.")

        val purchasableStack = shopItem.magicItem.itemStack.clone().apply { amount = effectiveQuantity }
        if (!balanceService.canFitItem(player.inventory, purchasableStack, effectiveQuantity)) {
            return PurchaseResult.Failure("Not enough inventory space.")
        }
        val deliver = { deliver(player, playerData, npc, shopItem, purchasableStack, effectiveQuantity) }

        if (totalAmount == 0L) {
            return if (deliver()) PurchaseResult.Success(effectiveQuantity) else PurchaseResult.Failure("Not enough inventory space.")
        }

        ShopPrices.ITEM_PRICES[shopItem.price.currencyId]?.let { itemId ->
            return payInItems(player, itemId, totalAmount, effectiveQuantity, deliver)
        }

        val price = money.price(shopItem.price.currencyId, totalAmount)
            ?: return PurchaseResult.Failure("This item has an invalid currency.")
        val cards = object : NpcMoney.Cards {
            override fun charge(gold: Long): String? = creditCards.charge(player, gold)
            override fun credit(card: String, gold: Long) = creditCards.refund(player, card, gold)
        }
        return when (val answer = money.buy(player.uniqueId, price, cards, deliver)) {
            is Answer.Done -> PurchaseResult.Success(effectiveQuantity)
            is Answer.OnCard -> PurchaseResult.Success(effectiveQuantity, CardCharge(answer.card, creditCards.cardName(answer.card), answer.gold))
            is Answer.Undelivered -> {
                val refund = answer.refund ?: return PurchaseResult.Failure("The purchase couldn't be handed over, so it was taken back off your card.")
                // the player hears that the money is back only once the economy answered
                refund.whenComplete { posted, error ->
                    if (error == null && posted.ok()) {
                        if (player.isOnline) player.sendMessage("You got your ${price.longForm()} back.")
                        return@whenComplete
                    }
                    log?.severe("SneakyNPCs: refunding $price to ${player.name} for an undelivered ${shopItem.itemId} failed: ${error ?: posted}")
                    if (player.isOnline) player.sendMessage("Your refund of ${price.longForm()} failed. Please tell Dani.")
                }
                PurchaseResult.Failure("The purchase couldn't be handed over; your money is on its way back.")
            }
            else -> PurchaseResult.Failure(NpcMoney.message(answer) ?: "You don't have enough money.")
        }
    }

    /** Hands the purchase over and counts it against the Stock; takes back what arrived if either fails. */
    private fun deliver(
        player: Player,
        playerData: PlayerData,
        npc: NPC,
        shopItem: ShopMenuItem,
        purchasableStack: ItemStack,
        quantity: Int,
    ): Boolean {
        val leftovers = player.inventory.addItem(purchasableStack.clone())
        val delivered = quantity - leftovers.values.sumOf { it.amount }
        val takeBack = { if (delivered > 0) player.inventory.removeItem(purchasableStack.clone().apply { amount = delivered }) }
        if (leftovers.isNotEmpty()) {
            takeBack()
            return false
        }
        when (shopItemStockService.consumeForPurchase(playerData, npc.id, shopItem.stockEntryId, shopItem.limits, quantity)) {
            is ShopItemStockService.ConsumeResult.Failure -> {
                takeBack()
                return false
            }
            is ShopItemStockService.ConsumeResult.Success -> Unit
        }
        inventoryTransactionLogger.log(player = player, addedItems = listOf(purchasableStack.clone()))
        return true
    }

    /** A price in items outside the economy (Holy Writ): the shop takes exactly those items, as before. */
    private fun payInItems(player: Player, itemId: String, count: Long, quantity: Int, deliver: () -> Boolean): PurchaseResult {
        if (count > Int.MAX_VALUE || Pockets.count(player, itemId) < count) return PurchaseResult.Failure("You don't have enough ${ShopPrices.name(itemId)}.")
        if (!balanceService.removeItems(player, itemId, count)) return PurchaseResult.Failure("You don't have enough ${ShopPrices.name(itemId)}.")
        val template = MagicItems.getMagicItemByInternalName(itemId)?.itemStack
        if (!deliver()) {
            if (template != null) Pockets.give(player, mapOf(itemId to count.toInt()))
            return PurchaseResult.Failure("Not enough inventory space.")
        }
        if (template != null) inventoryTransactionLogger.log(player, removedItems = InventoryAuditItems.split(template, count))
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
        if (!npc.wallet.buys) return SellResult.Failure("This NPC doesn't buy anything.")
        if (hasExpirySellBlock(offeredStack)) return SellResult.Failure("This item cannot be sold.")

        val storedValue = resolveStoredValue(offeredStack) ?: return SellResult.Failure("This item has no sell value.")
        // Only coin is paid out for a sale: an item priced in anything else (Dragon Coins, Holy Writ) can't be sold.
        val unitValue = money.coinUnitValue(storedValue.currencyId) ?: return SellResult.Failure("This item cannot be sold.")

        val unitsPerItem = calculateSellUnitsPerItem(storedValue.amount.toLong(), offeredStack)
        val totalBase = try {
            Math.multiplyExact(Math.multiplyExact(unitsPerItem, offeredStack.amount.toLong()), unitValue)
        } catch (_: ArithmeticException) {
            return SellResult.Failure("This item has an invalid sell value.")
        }
        if (totalBase < 0L) return SellResult.Failure("This item has an invalid sell value.")
        if (totalBase == 0L) {
            take()
            return SellResult.Success(money.coin.zero())
        }

        val payout = money.coin.amount(totalBase)
        val till = npcWalletService.available(playerData, npc)
        val answer = money.sell(player.uniqueId, payout, till) {
            take()
            npcWalletService.spendForSale(playerData, npc, totalBase)
        }
        return when (answer) {
            is Answer.Done -> SellResult.Success(payout)
            else -> SellResult.Failure(NpcMoney.message(answer) ?: "This NPC can't buy that.")
        }
    }

    private fun resolveStoredValue(stack: ItemStack): ShopPrice? {
        val itemMeta = stack.itemMeta ?: return null
        val pdc = itemMeta.persistentDataContainer
        val currencyId = pdc.get(storeCurrencyKey, PersistentDataType.STRING)?.takeIf { it.isNotBlank() } ?: return null
        val amount = pdc.get(storeAmountKey, PersistentDataType.STRING)?.toIntOrNull() ?: return null
        if (amount < 0) return null
        return ShopPrice(currencyId = currencyId, amount = amount)
    }

    private fun hasExpirySellBlock(stack: ItemStack): Boolean {
        val pdc = stack.itemMeta?.persistentDataContainer ?: return false
        return pdc.has(expiresAtKey, PersistentDataType.LONG) ||
            pdc.has(expiresAtKey, PersistentDataType.INTEGER) ||
            pdc.has(expiresAtKey, PersistentDataType.STRING)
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
