package com.danidipp.sneakynpcs.screens3

import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.menus.ShopMenuItem
import com.danidipp.sneakynpcs.shop.ShopPrice
import com.sneakyitems.api.SneakyItemsAPI
import com.sneakyitems.events.MagicItemClickEvent
import com.sneakyitems.util.magicitems.MagicItem
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack

/**
 * The Questing Journal (Rob, 2026-12-03): a 3D book (`lom:questing_journal` in craftengine-resources) that every NPC
 * sells at the end of their first shop, unless its document says `"journal": false`. Right-click opens [Npc3Journal], the book-style quest log. It's a SneakyItems
 * magic item ([KEY], registered from code, no file on disk), so the shop's normal purchase path gives it and clicks
 * come in through [MagicItemClickEvent].
 */
internal object QuestingJournal : Listener {
    const val KEY = "item-questing-journal"
    private const val PDC_NAMESPACE = "magicspells"
    private const val STOCK_ID = "questing_journal"
    /** 5 gold: cheap enough for anyone who has taken a quest */
    private val PRICE = ShopPrice("gold", 5)

    fun register(plugin: SneakyNPCs) {
        if (SneakyItemsAPI.registerFromStack(plugin, PDC_NAMESPACE, KEY, template()) == null) {
            plugin.logger.warning("Couldn't register the Questing Journal magic item ($KEY)")
        }
    }

    private fun template() = ItemStack(Material.PAPER).apply {
        editMeta { meta ->
            meta.itemModel = NamespacedKey("lom", "questing_journal")
            meta.displayName(Component.text("Questing Journal", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false))
            meta.lore(listOf("Every quest you've taken on,", "who gave it and what they need.", "", "Right-click to read it")
                .map { Component.text(it, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false) })
            meta.setMaxStackSize(1)
        }
    }

    /** Registered on enable; registers again if SneakyItems has lost it (e.g. after its own reload). */
    private fun magicItem(): MagicItem? =
        SneakyItemsAPI.getByInternalName(KEY) ?: run { register(SneakyNPCs.getInstance()); SneakyItemsAPI.getByInternalName(KEY) }

    /** The journal as a shop offer; null if SneakyItems doesn't know it (then the shop just doesn't show it). */
    fun offer(): ShopMenuItem? {
        val item = magicItem() ?: return null
        return ShopMenuItem(
            itemId = KEY,
            magicItem = item,
            stockEntryId = STOCK_ID,
            buyStacks = false,
            requirements = emptyList(),
            price = PRICE,
            limits = null,
        )
    }

    /** [offers] with the journal added at the end, unless the NPC already sells it. */
    fun withJournal(offers: List<ShopMenuItem>): List<ShopMenuItem> {
        if (offers.any { it.itemId.equals(KEY, ignoreCase = true) }) return offers
        return offer()?.let { offers + it } ?: offers
    }

    @EventHandler
    fun onClick(event: MagicItemClickEvent) {
        if (event.itemKey != KEY || !event.isRightClick) return
        // right-clicking an NPC keeps its own interaction (e.g. opening its hub)
        if (event.trigger == MagicItemClickEvent.Trigger.ENTITY) return
        if (event.hand == EquipmentSlot.OFF_HAND && SneakyItemsAPI.isItem(event.player.inventory.itemInMainHand, KEY)) return
        event.isCancelled = true
        Npc3Journal(SneakyNPCs.getInstance(), event.player).open()
    }
}
