@file:Suppress("UnstableApiUsage")
package com.danidipp.sneakynpcs.screens3

import com.danidipp.sneakynpcs.HubRow
import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.PlayerData
import com.danidipp.sneakynpcs.RowAction
import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.cards.CardRules
import com.danidipp.sneakynpcs.menus.ShopMenu
import com.danidipp.sneakynpcs.menus.ShopMenuItem
import com.danidipp.sneakynpcs.menus.formatBankDisplayAmount
import com.danidipp.sneakynpcs.menus.shopOfferPage
import com.danidipp.sneakynpcs.NPCGui
import com.danidipp.sneakynpcs.screens3.Npc3Layout.CREAM
import com.danidipp.sneakynpcs.screens3.Npc3Layout.GOLD
import com.danidipp.sneakynpcs.screens3.Npc3Layout.MUTED
import com.danidipp.sneakynpcs.shop.BulkPricing
import com.danidipp.sneakynpcs.shop.CurrentOffer
import com.danidipp.sneakynpcs.shop.DragonCoinShops
import com.danidipp.sneakynpcs.shop.DragonCoinUnlocks
import com.danidipp.sneakynpcs.shop.GiftTag
import com.danidipp.sneakynpcs.shop.LiveWare
import com.danidipp.sneakynpcs.shop.LiveWares
import com.danidipp.sneakynpcs.shop.ReputationBar
import com.danidipp.sneakynpcs.shop.ShopMessageFormatter
import com.danidipp.sneakynpcs.shop.ShopPrice
import com.danidipp.sneakynpcs.shop.ShopPrices
import com.danidipp.sneakynpcs.shop.ShopRequirementEvaluation
import com.danidipp.sneakynpcs.shop.ShopTransactionService
import com.danidipp.sneakynpcs.shop.Standing
import com.danidipp.sneakynpcs.shop.discountPercentOff
import com.sneakyeconomy.api.money.MoneyText
import com.sneakyutils.util.DisplayOnlyInventoryHolder
import com.sneakyutils.util.PlayerUtil
import io.papermc.paper.datacomponent.DataComponentTypes
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.InventoryAction
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.inventory.InventoryType
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import java.util.Locale

/**
 * NPC Screens 3 (/sneakynpcs opengui3): the hub and shop redrawn from the ground up in SneakyRoamin's style. The
 * whole window is art (tools/npc3_art.py): on the hub the player's inventory is hidden under a ledger of purse, till
 * and what you last bought ([Npc3Mask]); on the shop the player's items show in drawn sockets so they can sell.
 * Every NPC has one, with the hub rows its document lists. Shops open here, the bank row opens the bank
 * page ([Npc3Money]); tailor and external rows open the old chest menu, which comes back to this hub on
 * Esc. Esc or a click outside the window from the shop goes back to the hub.
 */
internal class Npc3Screen(
    private val plugin: SneakyNPCs,
    private val npc: NPC,
    private val player: Player,
) : DisplayOnlyInventoryHolder {
    enum class Page { HUB, SHOP }

    private var page = Page.HUB
    private var shopPage = 0
    private var inventory: Inventory = Bukkit.createInventory(this, 54, Component.empty())
    /** set while one screen replaces another, so the old one's close isn't taken as Esc */
    private var switching = false
    private val firstShop: ShopMenu? = npc.shops.firstOrNull()
    /** the shop the shop page shows (an NPC may have several) */
    private var shop: ShopMenu? = firstShop
    private var shopLabel = "Wares"
    private var shownOffers: List<ShopMenuItem> = emptyList()
    /** what the shop page shows instead of [shop]: Gossip Girl's past issues, or the seeds of the day */
    private var wares: LiveWares? = null
    private var shownWares: List<LiveWare> = emptyList()

    override fun getInventory() = inventory

    val npcId get() = npc.id

    /** Percent off for a shrug at the portrait, for as long as this window is open; null before one. */
    private var shrug: Int? = null

    fun open() {
        plugin.cards.greeted(player, npc, plugin.persistenceManager.dataCache[player.uniqueId]?.getReputation(npc.id) ?: 0.0)
        show(Page.HUB)
    }

    /** The shop page with [wares], called [label]; back and Esc lead to the hub as from any shop. */
    fun openWares(label: String, wares: LiveWares) {
        shop = null
        shopLabel = label
        shopPage = 0
        this.wares = wares
        show(Page.SHOP)
    }

    private fun show(next: Page) {
        if (!com.danidipp.sneakynpcs.api.ClosedNpcs.allows(npc.id, player)) return player.closeInventory()
        page = next
        val title = when (next) {
            Page.HUB -> hubTitle()
            Page.SHOP -> shopTitle()
        }
        val fresh = Bukkit.createInventory(this, 54, title)
        inventory = fresh
        switching = true
        when (next) {
            Page.HUB -> {
                fillHub(fresh)
                mask.opening(player, 54)
                player.openInventory(fresh)
                mask.opened(player)
                mask.show(player, hubLedgerItems())
                player.updateInventory()
            }
            Page.SHOP -> {
                fillShop(fresh)
                player.openInventory(fresh)
            }
        }
        switching = false
    }

    private fun header(art: Char) = Npc3Text().art(art).name(Npc3Layout.NAME_X, npc.name, GOLD)

    private fun firstName() = npc.name.substringBefore(' ')

    // --- the hub: portrait, standing, up to four option plaques, reputation; the ledger over the hidden inventory

    private fun hubTitle(): Component {
        readyQuest = if (npc.rows.any { it.action == RowAction.Quests }) com.danidipp.sneakynpcs.talk.QuestBook.readyAt(player, npc.id) else null
        questLicensed = npc.rows.none { it.action == RowAction.Quests } || com.danidipp.sneakynpcs.talk.QuestingLicense.allows(player, npc.id)
        val t = header(Npc3Layout.HUB_TOP)
        val nameEnd = Npc3Layout.NAME_X + Npc3Text.nameWidth(npc.name)
        if (npc.title.isNotBlank() && nameEnd + 8 + Npc3Text.width(npc.title) <= Npc3Layout.RIGHT) {
            t.right(Npc3Layout.RIGHT, 6, npc.title, MUTED)
        }
        t.art(Npc3Layout.HUB_BOTTOM, 0)
        t.art(Npc3Layout.portrait(npc.portrait), Npc3Layout.PORTRAIT_X)
        val rep = reputation()
        t.center(32, 77, standing(rep), GOLD)

        npc.rows.forEachIndexed { i, option ->
            val y = Npc3Layout.rowY(i)
            t.text(Npc3Layout.OPTION_TEXT_X, y, Npc3Text.fit(option.label, OPTION_WIDTH), CREAM)
            val ready = option.action == RowAction.Quests && readyQuest != null
            val locked = option.action == RowAction.Quests && !questLicensed
            val closed = isClosed(option)
            t.text(Npc3Layout.OPTION_TEXT_X, y + 8, Npc3Text.fit(if (locked) com.danidipp.sneakynpcs.talk.QuestingLicense.NEED else hint(option), OPTION_WIDTH),
                if (locked || closed) Npc3Layout.LOCKED_RED else if (ready) Npc3Layout.READY_GREEN else MUTED)
        }

        val standingBar = reputationBar(rep)
        t.text(Npc3Layout.PANEL_LEFT, 94, "Reputation", GOLD)
        t.right(Npc3Layout.PANEL_RIGHT, 94, standingBar.count, CREAM)
        bar(t, Npc3Layout.PANEL_LEFT, 104, Npc3Layout.BAR_SEGMENTS, standingBar.fill, GOLD)
        t.text(Npc3Layout.PANEL_LEFT, 114, standingBar.next ?: "${firstName()} counts you a confidant", MUTED)

        t.text(Npc3Layout.PANEL_LEFT, 141, "Your Wallet", GOLD)
        purse().take(3).forEachIndexed { i, (id, line) ->
            t.text(Npc3Layout.PANEL_LEFT, 151 + 9 * i, Npc3Text.fit(line, 74), COIN_COLOURS[id] ?: CREAM)
        }
        // the NPC's wallet is a bar that fills back up over time; the numbers are on its tooltip (Rob, 2026-11-02)
        t.text(Npc3Layout.WALLET_X, 141, Npc3Text.fit("${firstName()}'s Wallet", 74), GOLD)
        bar(t, Npc3Layout.WALLET_X, Npc3Layout.WALLET_BAR_Y, Npc3Layout.WALLET_SEGMENTS, walletFill().first, Npc3Layout.WALLET_GREEN)
        val last = Npc3Memory.lastPurchase(player, npc.id)
        t.center(88, 181, Npc3Text.fit(if (last != null) "You last bought $last here" else "Your first time at this counter", 154), MUTED)
        return t.build()
    }

    /** a quest of this NPC's the character can hand in now (worked out when the hub draws) */
    private var readyQuest: com.danidipp.sneakynpcs.talk.QuestBook.Active? = null

    /** carries a Questing License (worked out when the hub draws); without one the Quests row is locked */
    private var questLicensed = true

    /** Whether [option] is a shop with nothing but Dragon Coin offers while those are closed. */
    private fun isClosed(option: HubRow): Boolean = (option.action as? RowAction.Shop)?.let { allClosed(visibleOffers(it.shop)) } ?: false

    /** The row's second line; a closed shop says so, and the Quests row says what's ready or how many are on the go. */
    private fun hint(option: HubRow): String {
        if (option.action != RowAction.Quests) return if (isClosed(option)) DragonCoinShops.SIGN else option.hint
        readyQuest?.let { return "Hand in: ${it.quest.title}" }
        val n = com.danidipp.sneakynpcs.talk.QuestBook.active(player).size
        return if (n == 0) "None on the go" else "$n on the go"
    }

    /** The Quests row: straight to the turn-in if one of this NPC's quests is ready, else the quest log. */
    private fun openQuests() {
        if (!com.danidipp.sneakynpcs.talk.QuestingLicense.allows(player, npc.id)) return com.danidipp.sneakynpcs.talk.QuestingLicense.refuse(player)
        val ready = com.danidipp.sneakynpcs.talk.QuestBook.readyAt(player, npc.id)
        player.playSound(player.location, "lom:ui.button.click", 1f, 1f)
        if (ready != null && Npc3Talk(plugin, npc, player, ready.dialogue).open(ready.quest.turnIn)) return
        Npc3QuestLog(plugin, player, npc).open()
    }

    /** segments of [Npc3Text.BAR] from x: the first fraction of them in colour, the rest empty */
    private fun bar(t: Npc3Text, x: Int, y: Int, segments: Int, fraction: Double, colour: Int) {
        val filled = (fraction.coerceIn(0.0, 1.0) * segments).toInt().let { if (fraction > 0 && it == 0) 1 else it }
        val bar = Npc3Text.BAR.toString()
        if (filled > 0) t.text(x, y, bar.repeat(filled), colour)
        if (filled < segments) t.text(x + filled * Npc3Text.width(bar), y, bar.repeat(segments - filled), Npc3Layout.BAR_EMPTY)
    }

    private fun walletFill(): Pair<Double, Long?> {
        val playerData = plugin.persistenceManager.dataCache[player.uniqueId] ?: return 0.0 to null
        return plugin.npcWalletService.fill(playerData, npc)
    }

    private fun walletLore(): List<String> {
        val (fraction, fullAt) = walletFill()
        val refill = when {
            fraction >= 1.0 -> "Full"
            fullAt == null -> "Doesn't refill"
            else -> "Full again in ${duration(fullAt - System.currentTimeMillis())}"
        }
        return tillLines().ifEmpty { listOf("Empty") } + listOfNotNull(tillPerHour(), refill)
    }

    private fun reputation() = plugin.cards.reputation(player, npc.id, plugin.persistenceManager.dataCache[player.uniqueId]?.getReputation(npc.id) ?: 0.0)

    private fun reputationBar(rep: Double) = ReputationBar(rep, npc.shops.flatMap { shop -> shop.items.map { it.requirements } })

    private fun fillHub(inv: Inventory) {
        val portrait = button(npc.name, listOfNotNull(npc.title.takeIf { it.isNotBlank() }) + plugin.cards.portraitLines(player, npc))
        for (row in 0..3) for (col in 0..2) inv.setItem(Npc3Layout.slot(col, row), portrait)
        npc.rows.forEachIndexed { i, option ->
            inv.setItem(Npc3Layout.slot(3, i), optionIcon(option, if (isClosed(option)) DragonCoinShops.SIGN else option.hint))
            val label = button(option.label, listOf(hint(option)))
            for (col in 4..8) inv.setItem(Npc3Layout.slot(col, i), label)
        }
        val rep = reputation()
        val repItem = button("Reputation: ${rep.toInt()}", listOfNotNull(standing(rep), reputationBar(rep).next))
        for (slot in 36 until 54) inv.setItem(slot, repItem)
    }

    /** The 36 items shown over the hidden inventory: purse and till tooltips, and the close button. */
    private fun hubLedgerItems(): Array<ItemStack?> {
        val items = arrayOfNulls<ItemStack>(36)
        val purse = button("Your wallet", purseLines().ifEmpty { listOf("What you carry pays first") })
        val till = button("${firstName()}'s wallet", walletLore())
        for (row in 0..2) {
            for (col in 0..3) items[row * 9 + col] = purse
            for (col in 5..8) items[row * 9 + col] = till
        }
        items[HOTBAR + 4] = button("Close")
        return items
    }

    /**
     * (unit id, "Name: amount") for each of this NPC's wallet lines ([NPC.walletUnits]): a coin unit shows its part of
     * the worn character's wallet (gold, then silver, then pennies), a player currency (Dragon Coins) the player's bank.
     */
    private fun purse(): List<Pair<String, String>> {
        val money = plugin.money
        // a balance that isn't loaded yet shows as "?", never as 0
        var rest = money.walletBalance(player.uniqueId)?.amount()
        val coinParts: Map<String, Long?> = money.coin.units().associate { unit ->
            val r = rest ?: return@associate unit.id() to null
            rest = r % unit.value()
            unit.id() to r / unit.value()
        }
        return npc.walletUnits.mapNotNull { id ->
            val shown = when {
                id in coinParts -> coinParts[id]?.let(::formatBankDisplayAmount) ?: "?"
                else -> money.currency(id)?.takeIf(money::isPlayerCurrency)
                    ?.let { money.bankBalance(player.uniqueId, it)?.amount()?.let(::formatBankDisplayAmount) ?: "?" }
            }
            shown?.let { id to "${currencyName(id)}: $it" }
        }
    }

    private fun purseLines() = purse().map { it.second }

    private fun tillLines(): List<String> {
        val playerData = plugin.persistenceManager.dataCache[player.uniqueId] ?: return emptyList()
        val wallet = plugin.npcWalletService.getOrCreateRestockedWallet(playerData, npc)
        return wallet.balances.toSortedMap().map { (id, amount) -> "${currencyName(id)}: ${formatBankDisplayAmount(amount)}" }
    }

    /** "Gold per Hour: 2", from the NPC's wallet restock (restockAmount every restockInterval seconds) */
    private fun tillPerHour(): String? {
        val wallet = npc.wallet
        if (wallet.restockAmount <= 0L || wallet.restockIntervalSeconds <= 0L) return null
        val perHour = wallet.restockAmount * 3600.0 / wallet.restockIntervalSeconds
        val amount = if (perHour % 1.0 == 0.0) formatBankDisplayAmount(perHour.toLong()) else "%,.1f".format(Locale.US, perHour)
        return "${currencyName(wallet.currencyId)} per Hour: $amount"
    }

    // --- the shop: offers on the shelf, purse and till, back, pages and the sell box; the player's own items below

    private fun visibleOffers(shop: ShopMenu? = this.shop): List<ShopMenuItem> {
        if (shop == null) return emptyList()
        val evaluation = ShopRequirementEvaluation(player, reputation())
        val offers = CardRules.cheaper(BulkPricing.apply(shop.items.filter { plugin.requirementService.offerVisible(it.requirements, evaluation) }, shop.items) {
            plugin.bulkPricingRank.of(player)
        }, plugin.cards.percentOff(player, npc, shrug ?: 0))
        // every NPC sells the Questing Journal at the end of their first shop (Rob, 2026-12-03)
        return if (shop === firstShop && npc.sellsJournal) QuestingJournal.withJournal(offers) else offers
    }

    private fun isClosed(offer: ShopMenuItem) = plugin.dragonCoinShops.closes(offer.price)

    private fun allClosed(offers: List<ShopMenuItem>) = offers.isNotEmpty() && offers.all(::isClosed)

    private fun wareCount() = wares?.count() ?: visibleOffers().size

    private fun pageCount(offers: Int) = if (offers == 0) 1 else (offers - 1) / PRODUCT_SLOTS.size + 1

    private fun shopTitle(): Component {
        val offers = wareCount()
        shopPage = shopPage.coerceIn(0, pageCount(offers) - 1)
        val t = header(Npc3Layout.SHOP_TOP)
        if (allClosed(visibleOffers())) t.right(Npc3Layout.RIGHT, 6, DragonCoinShops.SIGN, Npc3Layout.LOCKED_RED)
        else t.right(Npc3Layout.RIGHT, 6, if (offers == 0) "Nothing for sale" else Npc3Text.fit(shopLabel, 80), MUTED)
        t.art(Npc3Layout.SHOP_BOTTOM, 0)

        val purse = plugin.money.walletBalance(player.uniqueId)?.shortForm() ?: "-"
        val till = tillLines().firstOrNull()?.let(::amountFirst) ?: "-"
        val left = Npc3Layout.PANEL_LEFT
        t.text(left, 94, "Wallet", GOLD)
        val purseX = left + Npc3Text.width("Wallet") + 4
        val half = (Npc3Layout.PANEL_RIGHT - left) / 2
        val tillText = Npc3Text.fit(till, half - Npc3Text.width("Till") - 8)
        val tillX = Npc3Layout.PANEL_RIGHT - Npc3Text.width(tillText) - 4 - Npc3Text.width("Till")
        // the purse may run all the way up to the till's label
        t.text(purseX, 94, Npc3Text.fit(purse, tillX - 6 - purseX), CREAM)
        t.right(Npc3Layout.PANEL_RIGHT, 94, tillText, CREAM)
        t.text(tillX, 94, "Till", GOLD)

        t.center(70, 112, "${shopPage + 1} / ${pageCount(offers)}", CREAM)
        t.right(147, 112, "Sell", GOLD)
        return t.build()
    }

    /** "Gold Coins: 125" -> "125 Gold Coins" */
    private fun amountFirst(line: String): String {
        val name = line.substringBefore(": ")
        val amount = line.substringAfter(": ", "")
        return if (amount.isEmpty()) line else "$amount $name"
    }

    private fun fillShop(inv: Inventory) {
        val offers = wareCount()
        val live = wares
        if (live != null) {
            shownWares = live.page(shopPage * PRODUCT_SLOTS.size, PRODUCT_SLOTS.size)
            shownWares.forEachIndexed { i, ware -> inv.setItem(PRODUCT_SLOTS[i], displayWare(live, ware)) }
        } else {
            val shown = shopOfferPage(visibleOffers(), shopPage, PRODUCT_SLOTS.size).offers
            shownOffers = shown
            val playerData = plugin.persistenceManager.dataCache[player.uniqueId]
            shown.forEachIndexed { i, offer -> inv.setItem(PRODUCT_SLOTS[i], displayItem(offer, playerData)) }
        }
        val purse = button("Your wallet", purseLines().ifEmpty { listOf("What you carry pays first") })
        val till = button("${firstName()}'s till", tillLines().ifEmpty { listOf("Empty") } + listOfNotNull(tillPerHour()))
        for (col in 0..4) inv.setItem(Npc3Layout.slot(col, 4), purse)
        for (col in 5..8) inv.setItem(Npc3Layout.slot(col, 4), till)
        inv.setItem(BACK_SLOT, button("Back"))
        if (pageCount(offers) > 1) {
            inv.setItem(PREV_SLOT, button("Previous page"))
            inv.setItem(NEXT_SLOT, button("Next page"))
        }
        inv.setItem(SELL_SLOT, sellButton())
    }

    /** The sell box; its first line is why the last sale was [refused]. */
    private fun sellButton(refused: String? = null): ItemStack {
        val button = button("Sell", listOf("Drop an item here to sell it", "Right-click drops one", "Or shift-click it in your inventory", "You are paid into your wallet",
            if (npc.buysContraband) "Contraband? No questions asked" else "No contraband") + plugin.cards.saleLines(player))
        if (refused != null) button.editMeta { meta ->
            val why = Component.text(refused, NamedTextColor.RED).decoration(TextDecoration.ITALIC, false)
            meta.lore(listOf(why) + meta.lore().orEmpty())
        }
        return button
    }

    /** One of the [wares]: the item itself, or the sold-out sign, with its own lore and its price either way. */
    private fun displayWare(from: LiveWares, ware: LiveWare): ItemStack = ware.item.clone().apply {
        if (ware.soldOut) setData(DataComponentTypes.ITEM_MODEL, NamespacedKey.minecraft("barrier"))
        editMeta { meta ->
            fun line(text: String, colour: NamedTextColor) = Component.text(text, colour).decoration(TextDecoration.ITALIC, false)
            // without the line on how to read or plant it (the pack's right-click symbol), which nobody can do in a shop
            val lore = meta.lore().orEmpty().filterNot { "\uE001" in PlainTextComponentSerializer.plainText().serialize(it) }.toMutableList()
            lore.add(Component.empty())
            lore.add(line("Price: ", NamedTextColor.GRAY).append(line(priceText(ware.price), NamedTextColor.GOLD)))
            if (ware.soldOut) lore.add(line(from.soldOutText, NamedTextColor.RED))
            meta.lore(lore)
        }
    }

    private fun displayItem(offer: ShopMenuItem, playerData: PlayerData?): ItemStack {
        val stack = offer.magicItem.itemStack.clone()
        val limits = offer.limits
        if (limits != null && playerData != null) {
            val left = plugin.shopItemStockService.getRemainingQuantity(playerData, npc.id, offer.stockEntryId, limits)
            if (left <= 0) {
                stack.setData(DataComponentTypes.ITEM_MODEL, NamespacedKey.minecraft("barrier"))
                stack.amount = 1
            } else {
                stack.amount = minOf(left, stack.maxStackSize.coerceAtLeast(1))
            }
        }
        val gap = reputationGap(offer)
        val dailyLeft = offer.daily?.let { plugin.dailyPurchases.left(player, npc.id, it) }
        if (dailyLeft == 0) {
            stack.setData(DataComponentTypes.ITEM_MODEL, NamespacedKey.minecraft("barrier"))
            stack.amount = 1
        }
        stack.editMeta { meta ->
            val lore = meta.lore()?.toMutableList() ?: mutableListOf()
            lore.add(Component.empty())
            lore.addAll(dragonCoinLines(offer) ?: listOf(priceLine(offer)))
            fun line(text: String, colour: NamedTextColor) = Component.text(text, colour).decoration(TextDecoration.ITALIC, false)
            gap?.lines()?.forEach { lore.add(line(it, NamedTextColor.RED)) }
            offer.daily?.let {
                if (dailyLeft == 0) lore.add(line(it.reached, NamedTextColor.RED))
                else if (dailyLeft != null) lore.add(line("$dailyLeft of ${it.max} ${it.of} left today", NamedTextColor.GRAY))
            }
            if (isClosed(offer)) lore.add(Component.text(DragonCoinShops.CLOSED, NamedTextColor.RED).decoration(TextDecoration.ITALIC, false))
            else {
                if (offer.buyStacks) lore.add(Component.text("Shift-click to buy a stack", NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false))
                if (!DragonCoinUnlocks.isUnlock(offer) && offer.price.currencyId !in ShopPrices.ITEM_PRICES && plugin.cards.hasTab(player)) lore.add(Component.text("Right-click to put it on Monica's tab", NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false))
                plugin.cards.keyHolder(player)?.let { lore.add(Component.text("5% off, courtesy of $it", NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false)) }
            }
            meta.lore(lore)
        }
        return stack
    }

    /** The reputation [offer] needs and the player hasn't got; null when it isn't that. */
    private fun reputationGap(offer: ShopMenuItem) =
        plugin.requirementService.missingReputation(offer.requirements, ShopRequirementEvaluation(player, reputation()))

    /** A Dragon Coin item's lines: its price, whether the account has it, and what the clicks do. Null for any other offer. */
    private fun dragonCoinLines(offer: ShopMenuItem): List<Component>? {
        if (!DragonCoinUnlocks.isUnlock(offer)) return null
        val toy = DragonCoinUnlocks.isToy(offer)
        val dc = plugin.dragonCoinItems
        fun line(text: String, colour: NamedTextColor) = Component.text(text, colour).decoration(TextDecoration.ITALIC, false)
        val owned = dc.sells(offer) && dc.has(player, offer.itemId)
        val closed = isClosed(offer)
        val gifts = !closed && plugin.giftWrap.papers().isNotEmpty()
        return buildList {
            add(priceLine(offer))
            if (owned) add(line("Unlocked: it's in your Dragon Coin items", NamedTextColor.GREEN))
            else {
                add(line(if (toy) "Unlocks it for your account. Take one" else "Unlocks it for your account, with one", NamedTextColor.GRAY))
                add(line(if (toy) "out of your Account Items any time." else "copy you can always call back.", NamedTextColor.GRAY))
            }
            // the pack's mouse button symbols
            if (owned || !closed) add(line("\uE000 ", NamedTextColor.WHITE).append(line(when {
                !gifts -> if (owned) "Your Dragon Coin items" else "Buy it"
                owned -> "Get your copy, or buy a gift"
                else -> "Buy it, for you or as a gift"
            }, NamedTextColor.GRAY)))
            if (gifts) add(line("\uE001 ", NamedTextColor.WHITE).append(line("Straight to buying it as a gift", NamedTextColor.GRAY)))
        }
    }

    /** Buys a Dragon Coin item, step by step ([DragonCoinFlow]); [asGift] skips the question whom it is for. */
    private fun buyDragonCoin(offer: ShopMenuItem, asGift: Boolean) {
        val dc = plugin.dragonCoinItems
        if (!dc.sells(offer)) return fail(DragonCoinUnlocks.UNAVAILABLE)
        val owned = dc.has(player, offer.itemId)
        val closed = isClosed(offer)
        if (closed && (asGift || !owned)) return refuseClosed()
        // before the questions, not after them; an item they have leads to its copy whatever they think of them here
        if (asGift || !owned) reputationGap(offer)?.let { return fail(it.sentence(npc.name)) }
        // while the shop is closed an item they have still leads to its copy
        val papers = if (closed) emptyList() else plugin.giftWrap.papers()
        if (asGift && papers.isEmpty()) return fail(DragonCoinUnlocks.NO_GIFTS)
        player.playSound(player.location, "lom:ui.button.click", 1f, 1f)
        val stack = offer.magicItem.itemStack
        val ui = DragonCoinScreens(plugin, player, plugin.giftWrap, stack, itemName(stack), priceWords(offer.price), object : DragonCoinScreens.Outcome {
            override fun buyMine() = confirmed(offer) { purchase(it, 1) }
            override fun buyGift(tag: GiftTag) = confirmed(offer) { purchaseGift(it, tag) }
            override fun openItems() = dc.openItems(player)
            override fun shop() = show(Page.SHOP)
        })
        val flow = DragonCoinFlow(ui, owned, papers, PlayerUtil.getCharacterName(player))
        leave { if (asGift) flow.startGift() else flow.start() }
    }

    /**
     * The final yes to [shown]: [buy] gets the offer as the NPC has it now. When it's gone or has another price, nothing
     * is bought, and the NPC opens as it is now.
     */
    private fun confirmed(shown: ShopMenuItem, buy: (ShopMenuItem) -> Unit) {
        val now = plugin.npcs[npc.id]
        val refused = when (val offer = CurrentOffer.of(now, shown)) {
            is CurrentOffer.Same -> {
                buy(offer.offer)
                // a refused purchase only says why: the shop was closed for the pop-ups
                if (player.openInventory.topInventory.holder !== this) show(Page.SHOP)
                return
            }
            CurrentOffer.Gone -> "That isn't for sale any more."
            CurrentOffer.OtherPrice -> "The price has changed. Look again."
        }
        fail(refused)
        if (now != null) Npc3Screen(plugin, now, player).open()
    }

    /** Says that the Dragon Coin shop is closed, and draws the page again: it may be from before. */
    private fun refuseClosed() {
        fail(DragonCoinShops.CLOSED)
        show(Page.SHOP)
    }

    private fun purchaseGift(offer: ShopMenuItem, tag: GiftTag) {
        val playerData = plugin.persistenceManager.dataCache[player.uniqueId] ?: return fail("Failed to fetch your data. Please tell Dani.")
        when (val result = plugin.shopTransactionService.purchaseGift(player, playerData, npc, offer, tag)) {
            is ShopTransactionService.PurchaseResult.Success -> {
                player.playSound(player.location, "lom:buy", 1f, 1f)
                player.sendMessage(Component.text("You bought the ${itemName(offer.magicItem.itemStack)} as a present for ${priceText(offer.price)}. Whoever unwraps it gets it.", NamedTextColor.GRAY))
            }
            is ShopTransactionService.PurchaseResult.Failure -> fail(result.message, result.lines)
        }
    }

    /** Closes the shop without going back to the hub, then runs [next] (not inside the click that asked for it). */
    private fun leave(next: () -> Unit) {
        Bukkit.getScheduler().runTask(plugin, Runnable {
            if (!player.isOnline || player.openInventory.topInventory.holder !== this) return@Runnable
            switching = true
            player.closeInventory()
            switching = false
            next()
        })
    }

    /** "Price: 75 Gold", or with a discount "Price: ~~100g~~ 75g -25%" with the regular price struck through. */
    private fun priceLine(offer: ShopMenuItem): Component {
        val line = Component.text("Price: ", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)
        val regular = offer.regularPrice
            ?: return line.append(Component.text("${offer.price.amount} ${ShopMessageFormatter.formatCurrencyId(offer.price.currencyId)}", NamedTextColor.GOLD))
        val discounted = if (offer.price.amount == 0) "Free" else priceText(offer.price)
        return line
            .append(Component.text(priceText(regular), NamedTextColor.DARK_GRAY).decoration(TextDecoration.STRIKETHROUGH, true))
            .append(Component.text(" "))
            .append(Component.text(discounted, NamedTextColor.GOLD))
            .append(Component.text(discountPercentOff(regular, offer.price)?.let { " -$it%" } ?: "", NamedTextColor.RED).decoration(TextDecoration.BOLD, true))
    }

    /**
     * [count] times [price] as players read a price: the economy's full form (`MoneyText`), or "N Holywrit" for an
     * item price that is not money of the economy.
     */
    private fun priceText(price: ShopPrice, count: Long = 1): String {
        val amount = price.amount.toLong() * count
        return plugin.money.price(price.currencyId, amount)?.let(MoneyText::fullString)
            ?: "$amount ${ShopMessageFormatter.formatCurrencyId(price.currencyId)}"
    }

    /** [priceText], with Dragon Coins by name instead of their symbol: "12,000 Dragon Coins". */
    private fun priceWords(price: ShopPrice): String = when {
        price.currencyId != DragonCoinShops.UNIT -> priceText(price)
        price.amount == 1 -> "1 Dragon Coin"
        else -> "${formatBankDisplayAmount(price.amount.toLong())} Dragon Coins"
    }

    private fun buy(index: Int, click: ClickType) {
        val offer = shownOffers.getOrNull(index) ?: return
        if (DragonCoinUnlocks.isUnlock(offer)) return buyDragonCoin(offer, asGift = false)
        if (isClosed(offer)) return refuseClosed()
        purchase(offer, if (offer.buyStacks && click == ClickType.SHIFT_LEFT) offer.magicItem.itemStack.maxStackSize.coerceAtLeast(1) else 1)
    }

    private fun buyWare(from: LiveWares, index: Int) {
        val ware = shownWares.getOrNull(index) ?: return
        when (val result = plugin.shopTransactionService.purchaseLive(player, npc, from, ware)) {
            is ShopTransactionService.PurchaseResult.Success -> {
                val name = itemName(ware.item)
                Npc3Memory.rememberPurchase(player, npc.id, name)
                player.playSound(player.location, "lom:buy", 1f, 1f)
                val paid = result.card?.let { " on your 💳 ${it.cardName} (${"%,d".format(it.gold)}g princess debt)" } ?: ""
                val less = result.cut?.let { ", less $it (Hostile Takeover)" } ?: ""
                player.sendMessage(Component.text("You bought $name for ${priceText(ware.price)}$less$paid", NamedTextColor.GRAY))
            }
            is ShopTransactionService.PurchaseResult.Failure -> fail(result.message, result.lines)
        }
        // also after a refusal: the shelf may have changed under it
        show(Page.SHOP)
    }

    private fun purchase(offer: ShopMenuItem, quantity: Int, onTab: Boolean = false) {
        val playerData = plugin.persistenceManager.dataCache[player.uniqueId] ?: return fail("Failed to fetch your data. Please tell Dani.")
        when (val result = plugin.shopTransactionService.purchase(player, playerData, npc, offer, quantity, onTab)) {
            is ShopTransactionService.PurchaseResult.Success -> {
                val name = itemName(offer.magicItem.itemStack)
                Npc3Memory.rememberPurchase(player, npc.id, name)
                player.playSound(player.location, "lom:buy", 1f, 1f)
                if (DragonCoinUnlocks.isUnlock(offer)) {
                    val later = if (DragonCoinUnlocks.isToy(offer)) "Take out another with /dcitems." else "If you lose it, call it back with /dcitems."
                    player.sendMessage(Component.text("You bought and unlocked the $name for ${priceText(offer.price)}. $later", NamedTextColor.GRAY))
                    return show(Page.SHOP)
                }
                val total = if (offer.regularPrice != null) priceText(offer.price, result.deliveredQuantity.toLong())
                else "${offer.price.amount.toLong() * result.deliveredQuantity} ${ShopMessageFormatter.formatCurrencyId(offer.price.currencyId)}"
                val paid = result.card?.let { " on your 💳 ${it.cardName} (${"%,d".format(it.gold)}g princess debt)" } ?: if (result.onTab) " on Monica's tab" else ""
                val less = result.cut?.let { ", less $it (Hostile Takeover)" } ?: ""
                val saved = offer.regularPrice?.let { " (discounted, was ${priceText(it, result.deliveredQuantity.toLong())})" } ?: ""
                player.sendMessage(Component.text("You bought ${result.deliveredQuantity}x $name for $total$saved$less$paid", NamedTextColor.GRAY))
                show(Page.SHOP)
            }
            is ShopTransactionService.PurchaseResult.Failure -> fail(result.message, result.lines)
        }
    }

    private fun sell(offered: ItemStack, onSuccess: () -> Unit) {
        val playerData = plugin.persistenceManager.dataCache[player.uniqueId] ?: return fail("Failed to fetch your data. Please tell Dani.")
        when (val result = plugin.shopTransactionService.sell(player, playerData, npc, offered, onSuccess)) {
            is ShopTransactionService.SellResult.Success -> {
                plugin.inventoryTransactionLogger.log(player = player, removedItems = listOf(offered.clone()))
                player.playSound(player.location, "lom:buy", 1f, 1f)
                player.sendMessage(Component.text("You sold ${offered.amount}x ${itemName(offered)} for ${result.payoutAmount} ${ShopMessageFormatter.formatCurrencyId(result.currencyId)}, paid into your wallet${result.extra?.let { ", and ${MoneyText.fullString(it)} on top" } ?: ""}", NamedTextColor.GRAY))
                show(Page.SHOP)
            }
            is ShopTransactionService.SellResult.Failure -> {
                fail(result.message)
                // also in the window, where chat is easily missed
                if (page == Page.SHOP) inventory.setItem(SELL_SLOT, sellButton(result.message))
            }
        }
    }

    /** [lines], when there are any, are the refusal in the economy's words, shown instead of [message]. */
    private fun fail(message: String, lines: List<Component> = emptyList()) {
        player.playSound(player.location, "lom:fail_wrong", 1f, 1f)
        if (lines.isEmpty()) return player.sendMessage(plugin.prefix.append(Component.text(message, NamedTextColor.RED)))
        lines.forEach { player.sendMessage(plugin.prefix.append(it.color(NamedTextColor.RED))) }
    }

    private fun navigate(next: Page) {
        player.playSound(player.location, "lom:ui.button.click", 1f, 1f)
        show(next)
    }

    private fun onClick(event: InventoryClickEvent) {
        val raw = event.rawSlot
        if (event.clickedInventory == null) {
            if (page == Page.SHOP) navigate(Page.HUB)
            return
        }
        when (page) {
            Page.HUB -> {
                if (raw == 54 + HOTBAR + 4) return player.closeInventory()
                if (raw < 36 && raw % 9 < 3) {
                    val got = plugin.cards.clickPortrait(player, npc, shrug != null)
                    if (got != null) shrug = got
                    return fillHub(inventory)
                }
                if (raw >= 54 || raw % 9 < 3) return
                val option = npc.rows.getOrNull(raw / 9) ?: return
                when (val action = option.action) {
                    is RowAction.Shop -> openShop(action.shop, option.label)
                    RowAction.Quests -> openQuests()
                    is RowAction.Menu -> openMenu(action.menu)
                    RowAction.Bank -> openBank()
                    RowAction.Talk -> npc.dialogue?.let(::openTalk)
                }
            }
            Page.SHOP -> {
                if (raw >= 54) {
                    if (event.isShiftClick) {
                        val offered = event.currentItem?.clone() ?: return
                        if (offered.type.isAir) return
                        sell(offered) { event.clickedInventory?.setItem(event.slot, null) }
                    }
                    return
                }
                when (raw) {
                    BACK_SLOT -> navigate(Page.HUB)
                    PREV_SLOT, NEXT_SLOT -> {
                        val pages = pageCount(wareCount())
                        if (pages <= 1) return
                        shopPage = (shopPage + (if (raw == NEXT_SLOT) 1 else -1) + pages) % pages
                        navigate(Page.SHOP)
                    }
                    SELL_SLOT -> sellFromCursor(event)
                    in PRODUCT_SLOTS -> wares?.let {
                        if (event.click == ClickType.LEFT || event.click == ClickType.SHIFT_LEFT) buyWare(it, PRODUCT_SLOTS.indexOf(raw))
                    } ?: when (event.click) {
                        ClickType.LEFT, ClickType.SHIFT_LEFT -> buy(PRODUCT_SLOTS.indexOf(raw), event.click)
                        ClickType.RIGHT, ClickType.SHIFT_RIGHT -> shownOffers.getOrNull(PRODUCT_SLOTS.indexOf(raw))
                            ?.let {
                                if (DragonCoinUnlocks.isUnlock(it)) buyDragonCoin(it, asGift = true)
                                else if (!isClosed(it) && plugin.cards.hasTab(player)) purchase(it, 1, onTab = true)
                            }
                        else -> Unit
                    }
                }
            }
        }
    }

    private fun openShop(menu: ShopMenu, label: String) {
        if (menu !== shop) shopPage = 0
        wares = null
        shop = menu
        shopLabel = label
        navigate(Page.SHOP)
    }

    /** The old chest menu for this row; Esc (or a click outside) at its first level comes back to this hub. */
    private fun openMenu(menu: com.danidipp.sneakynpcs.menus.NPCMenu) {
        player.playSound(player.location, "lom:ui.button.click", 1f, 1f)
        switching = true
        val gui = NPCGui(plugin, npc, player, menu) {
            if (player.isOnline) Npc3Screen(plugin, npc, player).open()
        }
        if (!gui.isDisposed()) player.openInventory(gui.inventory)
        switching = false
    }

    /** The bank page; Esc there comes back to this hub. */
    private fun openBank() {
        player.playSound(player.location, "lom:ui.button.click", 1f, 1f)
        switching = true
        Npc3Money(plugin, player, com.danidipp.sneakynpcs.money.NpcMoney.Place.BANK) { Npc3Screen(plugin, npc, player).open() }.open()
        switching = false
    }

    private fun openTalk(dialogue: com.danidipp.sneakynpcs.talk.Dialogue) {
        player.playSound(player.location, "lom:ui.button.click", 1f, 1f)
        if (!Npc3Talk(plugin, npc, player, dialogue).open()) fail("${firstName()} has nothing to say right now.")
    }

    private fun sellFromCursor(event: InventoryClickEvent) {
        val cursor = event.cursor
        if (cursor.type.isAir || cursor.amount <= 0) {
            if (event.click == ClickType.RIGHT && plugin.cards.sign(player)) inventory.setItem(SELL_SLOT, sellButton())
            return
        }
        val one = event.action == InventoryAction.PLACE_ONE || event.click == ClickType.RIGHT
        val offered = cursor.clone().apply { amount = if (one) 1 else cursor.amount }
        sell(offered) {
            val left = cursor.amount - offered.amount
            event.view.setCursor(if (left > 0) cursor.clone().apply { amount = left } else null)
        }
    }

    /** Sells the whole stack on the cursor (after it was dragged onto the sell box). */
    private fun sellWholeCursor() {
        val cursor = player.itemOnCursor
        if (cursor.type.isAir || cursor.amount <= 0) return
        sell(cursor.clone()) { player.setItemOnCursor(null) }
    }

    companion object Listener : org.bukkit.event.Listener {
        private const val HOTBAR = 27
        private const val OPTION_WIDTH = Npc3Layout.RIGHT - Npc3Layout.OPTION_TEXT_X - 4
        private val CURRENCY_NAMES = mapOf("dragoncoins" to "Dragon Coins")

        private fun currencyName(id: String) = CURRENCY_NAMES[id] ?: ShopMessageFormatter.formatCurrencyId(id)
        private val PRODUCT_SLOTS = (0 until 36).toList()
        private val BACK_SLOT = Npc3Layout.slot(0, 5)
        private val PREV_SLOT = Npc3Layout.slot(2, 5)
        private val NEXT_SLOT = Npc3Layout.slot(4, 5)
        private val SELL_SLOT = Npc3Layout.slot(8, 5)

        internal val mask by lazy { Npc3Mask(SneakyNPCs.getInstance()) }

        internal fun button(name: String, lore: List<String> = emptyList()) = item(Material.PAPER, name, lore).apply {
            setData(DataComponentTypes.ITEM_MODEL, NamespacedKey("lom", "invisible"))
        }

        private fun item(material: Material, name: String, lore: List<String> = emptyList()) = ItemStack(material).apply {
            editMeta { meta ->
                meta.displayName(Component.text(name, NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false))
                meta.lore(lore.map { Component.text(it, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false) })
            }
        }

        /** The row's icon: its material, or a PAPER item wearing the row's item_model (a district crest). */
        private fun optionIcon(option: HubRow, hint: String): ItemStack {
            val model = option.iconModel?.let { NamespacedKey.fromString(it) }
            return item(if (model != null) Material.PAPER else option.icon, option.label, listOf(hint)).apply {
                if (model != null) setData(DataComponentTypes.ITEM_MODEL, model)
            }
        }

        private fun itemName(stack: ItemStack): String =
            PlainTextComponentSerializer.plainText().serialize(stack.effectiveName())

        private val COIN_COLOURS = mapOf("penny" to 0xD9895B, "silver" to 0xD2D6DA, "gold" to 0xFFC93C, "dragoncoins" to 0xFF8A80)

        /** "3h 20m", "45m", "under a minute" */
        private fun duration(millis: Long): String {
            val minutes = (millis.coerceAtLeast(0L) + 59_999L) / 60_000L
            return when {
                minutes < 1 -> "under a minute"
                minutes < 60 -> "${minutes}m"
                else -> "${minutes / 60}h" + if (minutes % 60 > 0) " ${minutes % 60}m" else ""
            }
        }

        private fun standing(rep: Double) = Standing.of(rep).title

        @EventHandler
        fun onClick(event: InventoryClickEvent) {
            val screen = event.inventory.holder as? Npc3Screen ?: return
            // on the shop the player's own inventory works as normal (pick up, place, swap), so they can carry an item
            // to the sell box; shift-click sells and double-click could collect shop items, so those stay ours
            if (screen.page == Page.SHOP && event.clickedInventory != null && event.rawSlot >= event.view.topInventory.size &&
                !event.isShiftClick && event.click != ClickType.DOUBLE_CLICK && event.action != InventoryAction.COLLECT_TO_CURSOR
            ) return
            event.isCancelled = true
            if (event.click == ClickType.DOUBLE_CLICK || event.action == InventoryAction.COLLECT_TO_CURSOR) return
            screen.onClick(event)
        }

        @EventHandler
        fun onDrag(event: InventoryDragEvent) {
            val screen = event.inventory.holder as? Npc3Screen ?: return
            if (screen.page == Page.HUB || event.rawSlots.any { it < event.view.topInventory.size }) event.isCancelled = true
            // a drag that crosses the sell box sells the whole stack
            if (screen.page == Page.SHOP && SELL_SLOT in event.rawSlots) {
                Bukkit.getScheduler().runTask(screen.plugin, Runnable {
                    if (screen.player.openInventory.topInventory.holder === screen) screen.sellWholeCursor()
                })
            }
        }

        @EventHandler
        fun onClose(event: InventoryCloseEvent) {
            val screen = event.inventory.holder as? Npc3Screen ?: return
            val player = screen.player
            if (mask.closed(player)) Bukkit.getScheduler().runTask(screen.plugin, Runnable { if (player.isOnline) player.updateInventory() })
            if (screen.switching || screen.page == Page.HUB) return
            Bukkit.getScheduler().runTask(screen.plugin, Runnable {
                if (player.isOnline && player.openInventory.topInventory.type == InventoryType.CRAFTING) screen.navigate(Page.HUB)
            })
        }

        @EventHandler
        fun onQuit(event: PlayerQuitEvent) = mask.forget(event.player.uniqueId)
    }
}
