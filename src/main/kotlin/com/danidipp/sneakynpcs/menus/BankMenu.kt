package com.danidipp.sneakynpcs.menus

import com.danidipp.sneakynpcs.NPCGui
import com.danidipp.sneakynpcs.PlayerData
import org.bukkit.entity.Player
import org.bukkit.event.inventory.InventoryClickEvent

/**
 * The bank counter (`type: bank`), data only: its hub row opens the bank page (screens3/Npc3Money.kt). It has no
 * settings.
 */
class BankMenu : NPCMenu(MenuType.BANK) {
    override fun open(gui: NPCGui, player: Player, playerData: PlayerData?) {}
    override fun onClick(gui: NPCGui, event: InventoryClickEvent) {}
}
