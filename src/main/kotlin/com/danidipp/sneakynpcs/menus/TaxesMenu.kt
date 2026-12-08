package com.danidipp.sneakynpcs.menus

import com.danidipp.sneakynpcs.NPCGui
import com.danidipp.sneakynpcs.PlayerData
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.entity.Player
import org.bukkit.event.inventory.InventoryClickEvent

/**
 * The tax counter. There is no tax in the first version of the economy (statement 66): nobody owes any, and the menu
 * only says that it is coming soon. Its old settings (`payments`, `reward`) still load and mean nothing.
 */
class TaxesMenu : NPCMenu(MenuType.TAXES) {
    override fun open(gui: NPCGui, player: Player, playerData: PlayerData?) {
        val inv = gui.inventory
        val npc = gui.npc
        val hideTooltip = shouldHideTooltip(player)
        inv.clear()
        inv.setItem(0, makeItem(npc.guiModelKey, "alt", hideTooltip))
        inv.setItem(1, makeItem(npc.guiModelKey, "taxes", hideTooltip))
        val notice = makeItem("lom:invisible").apply {
            editMeta { meta ->
                meta.displayName(Component.text("Taxes are coming soon", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false))
                meta.lore(listOf(Component.text("You don't owe the Order anything yet.", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)))
            }
        }
        inv.setItem(14, notice)
        inv.setItem(16, notice.clone())
    }

    override fun onClick(gui: NPCGui, event: InventoryClickEvent) {}
}
