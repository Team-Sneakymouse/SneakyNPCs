package legacy.menus

import com.danidipp.sneakynpcs.ShopItemLimitConfig
import com.danidipp.sneakynpcs.menus.ExternalMenuAction
import com.danidipp.sneakynpcs.menus.NPCQuest
import com.danidipp.sneakynpcs.menus.TailorButtonConfig
import com.danidipp.sneakynpcs.shop.ShopItemRequirement
import com.danidipp.sneakynpcs.shop.ShopPrice
import com.sneakyitems.util.magicitems.MagicItem

// The old menus' data, without their chest windows.

enum class MenuType { SELECTION, QUEST, SHOP, CUSTOM, EXTERNAL, TAILOR, TAXES, BANK }

sealed class NPCMenu(val type: MenuType) {
    open fun childMenus(): List<NPCMenu> = emptyList()
}

class SelectionMenu(@Suppress("unused") private val guiId: String, private val options: List<NPCMenu>) : NPCMenu(MenuType.SELECTION) {
    override fun childMenus() = options
}
class QuestMenu(val quests: List<NPCQuest>) : NPCMenu(MenuType.QUEST)
class ShopMenu(val items: List<ShopMenuItem>) : NPCMenu(MenuType.SHOP)
class CustomMenu(val guiId: String) : NPCMenu(MenuType.CUSTOM)
class ExternalMenu(val action: ExternalMenuAction) : NPCMenu(MenuType.EXTERNAL)
class TailorMenu(val shirt: TailorButtonConfig, val pants: TailorButtonConfig, val both: TailorButtonConfig) : NPCMenu(MenuType.TAILOR)
class TaxesMenu : NPCMenu(MenuType.TAXES)
class BankMenu : NPCMenu(MenuType.BANK)

data class ShopMenuItem(
    val itemId: String,
    val magicItem: MagicItem,
    val stockEntryId: String,
    val buyStacks: Boolean,
    val requirements: List<ShopItemRequirement>,
    val price: ShopPrice,
    val regularPrice: ShopPrice? = null,
    val priceFromConfig: Boolean = false,
    val limits: ShopItemLimitConfig?,
)
