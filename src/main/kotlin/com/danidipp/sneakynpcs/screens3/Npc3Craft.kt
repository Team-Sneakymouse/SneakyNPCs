@file:Suppress("UnstableApiUsage")
package com.danidipp.sneakynpcs.screens3

import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.screens3.Npc3Layout.CREAM
import com.danidipp.sneakynpcs.screens3.Npc3Layout.GOLD
import com.danidipp.sneakynpcs.screens3.Npc3Layout.MUTED
import com.danidipp.sneakynpcs.screens3.Npc3QuestLog.Listener.button
import com.danidipp.sneakynpcs.screens3.Npc3QuestLog.Listener.item
import com.danidipp.sneakynpcs.screens3.Npc3QuestLog.Listener.itemName
import com.danidipp.sneakynpcs.talk.QuestBook
import com.danidipp.sneakynpcs.talk.QuestRecipe
import com.danidipp.sneakynpcs.talk.QuestRecipes
import com.sneakyutils.signals.ChronicleEvent
import com.sneakyutils.util.DisplayOnlyInventoryHolder
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.inventory.InventoryType
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack

/**
 * Crafting quest items ([QuestRecipes], from the jar), in the NPC window style: recipes on the top three rows, the
 * chosen one laid out below them (ingredients, arrow, result, how many you can make), Make 1 / Make all, pages and back.
 * The player's items show (as pictures) in the sockets below, so they can see their materials. Opened from the quest
 * log, for one quest's items ([forLabel]) or all recipes. Esc or Back runs [back].
 */
internal class Npc3Craft(
    private val plugin: SneakyNPCs,
    private val player: Player,
    private val recipes: List<QuestRecipe>,
    private val forLabel: String?,
    private val back: (() -> Unit)?,
) : DisplayOnlyInventoryHolder {
    private var inventory: Inventory = Bukkit.createInventory(this, 54, Component.empty())
    private var page = 0
    private var selected = 0
    private var switching = false
    private var ended = false

    override fun getInventory() = inventory

    fun open() = openWindow()

    private fun pages() = if (recipes.isEmpty()) 1 else (recipes.size - 1) / PER_PAGE + 1

    private fun recipe() = recipes.getOrNull(selected)

    /** how many times [r] can be made from what the player carries */
    private fun canMake(r: QuestRecipe) = r.needs.minOfOrNull { (item, n) -> QuestBook.carried(player, item) / n } ?: 0

    // --- drawing

    private fun title(): Component {
        val t = Npc3Text().art(Npc3Layout.CRAFT_TOP).name(Npc3Layout.NAME_X, "Crafting", GOLD)
        val right = forLabel?.let { "For: $it" } ?: "${recipes.size} recipes"
        t.right(Npc3Layout.RIGHT, 6, Npc3Text.fit(right, Npc3Layout.RIGHT - Npc3Layout.NAME_X - Npc3Text.nameWidth("Crafting") - 8), MUTED)
        t.art(Npc3Layout.CRAFT_BOTTOM, 0)
        if (recipes.isEmpty()) t.center(88, 40, "Nothing to make here.", MUTED)
        val r = recipe()
        val n = r?.let { canMake(it) } ?: 0
        if (r != null) {
            t.text(120, 72, "Can make", MUTED)
            t.text(120, 80, if (n > 0) "$n" else "None yet", if (n > 0) GOLD else MUTED)
        }
        t.center(43, 94, "Make 1", if (n > 0) CREAM else MUTED)
        t.center(133, 94, if (n > 1) "Make all (${minOf(n, MAX_BATCH)})" else "Make all", if (n > 0) CREAM else MUTED)
        t.center(70, 112, "${page + 1} / ${pages()}", CREAM)
        return t.build()
    }

    private fun fill(inv: Inventory) {
        inv.clear()
        for (i in 0 until PER_PAGE) {
            val index = page * PER_PAGE + i
            val r = recipes.getOrNull(index) ?: break
            inv.setItem(i, picture(r.make, r.amount, listOf(if (index == selected) "Chosen" else "Click to choose", "Needs:") +
                r.needs.map { (item, n) -> "  $n ${itemName(item)} (you have ${QuestBook.carried(player, item)})" }))
        }
        val r = recipe()
        if (r != null) {
            r.needs.take(4).forEachIndexed { i, (item, n) ->
                val have = QuestBook.carried(player, item)
                val sub = QuestRecipes.making(item)
                inv.setItem(Npc3Layout.slot(i, 3), picture(item, n, listOfNotNull("Needs $n, you have $have", if (sub != null && sub != r) "Click to see its recipe" else null), have >= n))
            }
            inv.setItem(Npc3Layout.slot(5, 3), picture(r.make, r.amount, listOf("One craft makes ${r.amount}")))
            val make1 = button("Make 1", listOf("Makes ${r.amount} ${itemName(r.make)}"))
            val makeAll = button("Make all", listOf("Makes as many as you can, up to $MAX_BATCH crafts"))
            for (col in 0..3) inv.setItem(Npc3Layout.slot(col, 4), make1)
            for (col in 5..8) inv.setItem(Npc3Layout.slot(col, 4), makeAll)
        }
        inv.setItem(BACK, button(if (back != null) "Back" else "Close"))
        if (pages() > 1) {
            inv.setItem(PREV, button("Previous page"))
            inv.setItem(NEXT, button("Next page"))
        }
    }

    private fun picture(item: String, amount: Int, lore: List<String>, good: Boolean? = null): ItemStack {
        val stack = QuestBook.icon(player, item, amount) ?: item(Material.BARRIER, item, listOf("Unknown item"))
        val colour = when (good) { true -> NamedTextColor.GREEN; false -> NamedTextColor.RED; null -> NamedTextColor.GRAY }
        stack.editMeta { meta ->
            val old = meta.lore() ?: emptyList()
            meta.lore(lore.map { Component.text(it, colour).decoration(TextDecoration.ITALIC, false) } +
                (if (old.isNotEmpty()) listOf(Component.empty()) + old else emptyList()))
        }
        return stack
    }

    /** the player's own items as pictures in the bottom sockets (main rows, then the hotbar) */
    private fun bottomItems(): Array<ItemStack?> {
        val storage = player.inventory.storageContents
        return Array(36) { i -> (if (i < 27) storage.getOrNull(9 + i) else storage.getOrNull(i - 27))?.clone() }
    }

    private fun openWindow() {
        val fresh = Bukkit.createInventory(this, 54, title())
        inventory = fresh
        fill(fresh)
        switching = true
        mask.opening(player, 54)
        player.openInventory(fresh)
        mask.opened(player)
        mask.show(player, bottomItems())
        player.updateInventory()
        switching = false
    }

    private fun redraw() {
        if (!mask.retitle(player, title())) return openWindow()
        fill(inventory)
        mask.show(player, bottomItems())
        player.updateInventory()
    }

    // --- clicks

    private fun onClick(event: InventoryClickEvent) {
        val raw = event.rawSlot
        if (raw !in 0 until 54) return
        val row = raw / 9
        val col = raw % 9
        when {
            raw == BACK -> goBack()
            raw == PREV || raw == NEXT -> {
                if (pages() <= 1) return
                page = (page + (if (raw == NEXT) 1 else -1) + pages()) % pages()
                selected = page * PER_PAGE
                click()
                redraw()
            }
            row < 3 -> {
                val index = page * PER_PAGE + raw
                if (index >= recipes.size) return
                selected = index
                click()
                redraw()
            }
            row == 3 && col < 4 -> {
                val item = recipe()?.needs?.getOrNull(col)?.first ?: return
                val index = recipes.indexOfFirst { it.make == item }
                if (index < 0) return
                selected = index
                page = index / PER_PAGE
                click()
                redraw()
            }
            row == 4 && col != 4 -> make(if (col < 4) 1 else MAX_BATCH)
        }
    }

    private fun make(times: Int) {
        val r = recipe() ?: return
        val n = minOf(times, canMake(r))
        if (n <= 0) {
            val missing = r.needs.filter { (item, k) -> QuestBook.carried(player, item) < k }
                .joinToString(", ") { (item, k) -> "${k - QuestBook.carried(player, item)} ${itemName(item)}" }
            player.playSound(player.location, "lom:fail_wrong", 1f, 1f)
            player.sendMessage(plugin.prefix.append(Component.text("You're missing $missing.", NamedTextColor.RED)))
            return
        }
        val removed = r.needs.flatMap { (item, k) -> QuestBook.take(player, item, k * n) }
        val made = QuestBook.give(player, r.make, r.amount * n)
        if (made == null) plugin.logger.warning("Quest recipe '${r.id}': item '${r.make}' doesn't exist; ${player.name} got nothing")
        plugin.inventoryTransactionLogger.log(player = player, removedItems = removed, addedItems = listOfNotNull(made))
        ChronicleEvent.of("sneakynpcs.craft").actor(player).detail("recipe", r.id).detail("item", r.make).detail("amount", r.amount * n).fire()
        player.playSound(player.location, "minecraft:block.smithing_table.use", 0.8f, 1.2f)
        player.sendMessage(Component.text("You made ${r.amount * n} ${itemName(r.make)}.", NamedTextColor.GRAY))
        redraw()
    }

    private fun click() = player.playSound(player.location, "lom:ui.button.click", 1f, 1f)

    private fun goBack() {
        ended = true
        click()
        if (back != null) back.invoke() else player.closeInventory()
    }

    companion object Listener : org.bukkit.event.Listener {
        private const val PER_PAGE = 27
        private const val MAX_BATCH = 16
        private val BACK = Npc3Layout.slot(0, 5)
        private val PREV = Npc3Layout.slot(2, 5)
        private val NEXT = Npc3Layout.slot(4, 5)

        private val mask get() = Npc3Screen.mask

        @EventHandler
        fun onClick(event: InventoryClickEvent) {
            val craft = event.inventory.holder as? Npc3Craft ?: return
            event.isCancelled = true
            craft.onClick(event)
        }

        @EventHandler
        fun onDrag(event: InventoryDragEvent) {
            if (event.inventory.holder is Npc3Craft) event.isCancelled = true
        }

        @EventHandler
        fun onClose(event: InventoryCloseEvent) {
            val craft = event.inventory.holder as? Npc3Craft ?: return
            val player = craft.player
            if (mask.closed(player)) Bukkit.getScheduler().runTask(craft.plugin, Runnable { if (player.isOnline) player.updateInventory() })
            if (craft.switching || craft.ended) return
            val back = craft.back ?: return
            Bukkit.getScheduler().runTask(craft.plugin, Runnable {
                if (player.isOnline && player.openInventory.topInventory.type == InventoryType.CRAFTING) back()
            })
        }
    }
}
