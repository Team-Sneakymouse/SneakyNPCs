package legacy

import com.danidipp.sneakynpcs.NpcWalletConfig
import com.danidipp.sneakynpcs.ShopItemLimitConfig

import legacy.menus.NPCMenu

data class NPC (
    val id: String,
    val style: String,
    val friendship: Boolean,
    val wallet: NpcWalletConfig,
    val rootMenu: NPCMenu,
) {
    val allMenus: List<NPCMenu> = flattenMenuTree(rootMenu)

    private fun flattenMenuTree(root: NPCMenu): List<NPCMenu> {
        val flattened = mutableListOf<NPCMenu>()

        fun visit(menu: NPCMenu) {
            flattened.add(menu)
            menu.childMenus().forEach(::visit)
        }

        visit(root)
        return flattened
    }

    val guiModelKey: String
        get() = "lom:npcs/gui-$style"

    val questModelKey: String
        get() = "lom:npcs/quest-$style"
}
