package com.danidipp.sneakynpcs

import com.danidipp.sneakynpcs.menus.NPCMenu
import com.danidipp.sneakynpcs.menus.ShopMenu
import com.danidipp.sneakynpcs.talk.Dialogue
import org.bukkit.Material

/** One NPC, ready to use: its document (docs/npc-content.md) with every item and currency looked up. */
data class NPC(
    /** Player data (reputation, stock, till, finished jobs) is saved under it. */
    val id: String,
    val name: String,
    /** the line under the name; may be empty */
    val title: String = "",
    /** a portrait of the interface font */
    val portrait: String = DEFAULT_PORTRAIT,
    val style: String,
    /** currency units shown under "Your Wallet" on the hub, in order */
    val walletUnits: List<String> = DEFAULT_WALLET,
    /** the till */
    val wallet: NpcWalletConfig = NpcWalletConfig.NONE,
    /** false: the first shop doesn't carry the Questing Journal */
    val sellsJournal: Boolean = true,
    /** true: an underworld NPC, which buys contraband like anything else; the others refuse it */
    val buysContraband: Boolean = false,
    /** the hub's rows from the top */
    val rows: List<HubRow> = emptyList(),
    /** the ids of the old ordered quests, reached by command and placeholder */
    val jobs: List<String> = emptyList(),
    val dialogue: Dialogue? = null,
) {
    val shops: List<ShopMenu> get() = rows.mapNotNull { (it.action as? RowAction.Shop)?.shop }

    val guiModelKey: String
        get() = "lom:npcs/gui-$style"

    /** What a finished [job] is saved as in the player's data. */
    fun finished(job: String): String = "$id-$job"

    companion object {
        const val DEFAULT_PORTRAIT = "default"
        val DEFAULT_WALLET = listOf("penny", "silver", "gold")
    }
}

/** A row of the hub. [iconModel]: an item_model id shown on a PAPER icon instead of [icon]. */
data class HubRow(val label: String, val hint: String, val icon: Material, val action: RowAction, val iconModel: String? = null)

/** What a hub row does when it's clicked. */
sealed interface RowAction {
    /** opens the NPC's dialogue on the talk screen */
    data object Talk : RowAction
    /** the quest log; if this NPC has a quest the character can hand in right now, their talk at its turn-in instead */
    data object Quests : RowAction
    data class Shop(val shop: ShopMenu) : RowAction
    /** the bank page, which returns to the hub on Esc */
    data object Bank : RowAction
    /** tailor and external rows: a chest menu, which returns to the hub on Esc */
    data class Menu(val menu: NPCMenu) : RowAction
}
