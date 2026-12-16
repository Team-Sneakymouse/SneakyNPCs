package com.danidipp.sneakynpcs.screens3

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.menus.CustomMenu
import com.danidipp.sneakynpcs.menus.ExternalMenu
import com.danidipp.sneakynpcs.menus.ExternalMenuAction
import com.danidipp.sneakynpcs.menus.MenuType
import com.danidipp.sneakynpcs.menus.NPCMenu
import com.danidipp.sneakynpcs.menus.SelectionMenu
import com.danidipp.sneakynpcs.menus.ShopMenu
import org.bukkit.Material
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import java.io.InputStream
import java.io.InputStreamReader

/** What a hub row does when it's clicked. */
internal sealed interface Npc3Action {
    /** opens the Screens 3 shop on this shop menu; [key] is its screens.yml name (shop, shop2, shop3) */
    data class Shop(val menu: ShopMenu, val key: String) : Npc3Action
    /**
     * the quest log; if this NPC has a quest the character can hand in right now, their talk at its turn-in instead.
     * It took Sell's place (Rob, 2026-12-03): selling works in Browse wares.
     */
    data object Quests : Npc3Action
    data object Leave : Npc3Action
    /** talk to the NPC: their dialogue tree (talk/Dialogue.kt) on the talk screen */
    data class Talk(val dialogue: com.danidipp.sneakynpcs.talk.Dialogue) : Npc3Action
    /** the bank page (Npc3Money), which returns to the hub on Esc */
    data object Bank : Npc3Action
    /** quest, tailor and external menus: the old chest menu, which returns to the hub on Esc */
    data class Legacy(val menu: NPCMenu) : Npc3Action
}

/** [iconModel]: an item_model id (e.g. lom:district_crest_moonbay) shown on a PAPER icon instead of [icon]. */
internal data class Npc3Option(val label: String, val hint: String, val icon: Material, val action: Npc3Action, val iconModel: String? = null)

/**
 * One NPC's Screens 3 window. Every loaded NPC has one: the hub rows come from the NPC's own root menu (npc/<id>.yml),
 * and the name, title, portrait, row labels and row icons from the table bundled in the jar (npc3/screens.yml), so no NPC needs
 * a file on the server.
 */
internal data class Npc3Config(
    val npcId: String,
    val name: String,
    val title: String,
    val portraitName: String,
    /** currency ids shown under "Your Wallet" on the hub, in order (at most [MAX_WALLET]) */
    val wallet: List<String>,
    val options: List<Npc3Option>,
    val warnings: List<String>,
) {
    companion object {
        const val MAX_OPTIONS = 4
        const val MAX_WALLET = 3
        /** "Your Wallet" on most NPCs: Penny, Silver, Gold (Rob, 2026-12-03); screens.yml `wallet:` overrides it per NPC */
        val DEFAULT_WALLET = listOf("penny", "silver", "gold")

        private var table: YamlConfiguration? = null

        /** Reads npc3/screens.yml from the jar once. */
        fun loadTable(stream: InputStream?) {
            table = stream?.use { YamlConfiguration.loadConfiguration(InputStreamReader(it, Charsets.UTF_8)) }
        }

        fun of(npc: NPC): Npc3Config = build(npc, table?.getConfigurationSection(tableKey(npc.id)))

        private fun tableKey(id: String) = table?.getKeys(false)?.firstOrNull { it.equals(id, ignoreCase = true) } ?: id

        fun build(npc: NPC, entry: ConfigurationSection?): Npc3Config {
            val warnings = mutableListOf<String>()
            val labels = entry?.getConfigurationSection("labels")
            val icons = entry?.getConfigurationSection("icons")
            val roots = (npc.rootMenu as? SelectionMenu)?.childMenus() ?: listOf(npc.rootMenu)

            // hub order (Rob, 2026-12-03): Talk, Quests, the shops, then tailor/bank/external rows. The old "Work"
            // (quest menu) row and "Pay taxes" (there is no tax, Rob 2026-12-16) are gone and spare rows stay empty: no Farewell (the X closes the window).
            val options = mutableListOf<Npc3Option>()
            val dialogue = com.danidipp.sneakynpcs.talk.Dialogue.of(npc.id)
            dialogue?.let { d ->
                options += Npc3Option(labels?.getString("talk") ?: d.label, d.hint, Material.WRITABLE_BOOK, Npc3Action.Talk(d), icons?.getString("talk") ?: TALK_ICON)
            }
            val shops = roots.filterIsInstance<ShopMenu>()
            if (shops.isNotEmpty() || dialogue?.quests?.isNotEmpty() == true) {
                options += Npc3Option(labels?.getString("quests") ?: "Quests", "Quests you've taken on", Material.WRITABLE_BOOK, Npc3Action.Quests, icons?.getString("quests") ?: QUESTS_ICON)
            }
            var shopIndex = 0
            val typeCounts = mutableMapOf<MenuType, Int>()
            val others = mutableListOf<Npc3Option>()
            for (menu in roots) {
                if (menu is CustomMenu || menu is SelectionMenu || menu.type == MenuType.QUEST || menu.type == MenuType.TAXES) continue
                val n = typeCounts.merge(menu.type, 1, Int::plus)!!
                val key = menu.type.name.lowercase() + if (n > 1) n else ""
                val custom = labels?.getString(key)
                when (menu) {
                    is ShopMenu -> {
                        shopIndex++
                        options += Npc3Option(custom ?: if (shops.size > 1) "Wares $shopIndex" else "Browse wares", "See what's for sale", Material.CHEST, Npc3Action.Shop(menu, key), icons?.getString(key) ?: WARES_ICON)
                    }
                    is ExternalMenu -> others += Npc3Option(custom ?: externalLabel(menu), labels?.getString("${key}_hint") ?: "Step this way", Material.ENDER_EYE, Npc3Action.Legacy(menu))
                    else -> others += legacy(menu, custom)
                }
            }
            options += others
            if (options.size > MAX_OPTIONS) {
                warnings += "has ${options.size} options; showing the first $MAX_OPTIONS: ${options.drop(MAX_OPTIONS).joinToString { it.label }} left out"
            }
            val shown = options.take(MAX_OPTIONS)

            val wallet = entry?.getStringList("wallet")?.map { it.trim().lowercase() }?.filter { it.isNotEmpty() }
                ?.takeIf { it.isNotEmpty() } ?: DEFAULT_WALLET
            if (wallet.size > MAX_WALLET) warnings += "wallet lists ${wallet.size} currencies; showing the first $MAX_WALLET"
            return Npc3Config(
                npcId = npc.id,
                name = entry?.getString("name") ?: spaced(npc.id),
                title = entry?.getString("title") ?: "",
                portraitName = entry?.getString("portrait")?.lowercase() ?: "default",
                wallet = wallet.take(MAX_WALLET),
                options = shown,
                warnings = warnings,
            )
        }

        /** the hub's own row icons (item models drawn by tools/npc3_art.py); screens.yml `icons` can still override */
        const val TALK_ICON = "lom:npc3_icon_talk"
        const val QUESTS_ICON = "lom:npc3_icon_quests"
        const val WARES_ICON = "lom:npc3_icon_wares"
        /** the 10,000 gold note, as SneakyEconomy's item-goldNote10k looks (Rob, 2026-12-16) */
        const val BANK_ICON = "lom:monica_note_engraved_gold_10k"

        /**
         * The NPC's name for lists like the quest log: the jar table's name, with its title in front when other NPCs
         * share the name ("Royal Jimmy", Rob 2026-12-03); its id spaced out when the table doesn't know it.
         */
        fun nameOf(npcId: String): String {
            val t = table ?: return spaced(npcId)
            val entry = t.getConfigurationSection(tableKey(npcId)) ?: return spaced(npcId)
            val name = entry.getString("name") ?: return spaced(npcId)
            val title = entry.getString("title")?.takeIf { it.isNotBlank() } ?: return name
            val shared = t.getKeys(false).count { t.getConfigurationSection(it)?.getString("name") == name } > 1
            return if (shared) "$title $name" else name
        }

        private fun legacy(menu: NPCMenu, custom: String?): Npc3Option {
            val (label, hint, icon) = when (menu.type) {
                MenuType.QUEST -> Triple("Work", "Any jobs going?", Material.WRITABLE_BOOK)
                MenuType.TAILOR -> Triple("Tailoring", "Pack up an outfit", Material.LEATHER_CHESTPLATE)
                MenuType.BANK -> Triple("Banking", "Your bank and wallet", Material.GOLD_INGOT)
                else -> Triple(spaced(menu.type.name.lowercase()), "", Material.BOOK)
            }
            return Npc3Option(custom ?: label, hint, icon, if (menu.type == MenuType.BANK) Npc3Action.Bank else Npc3Action.Legacy(menu),
                iconModel = if (menu.type == MenuType.BANK) BANK_ICON else null)
        }

        /** "npc-carlthekobold-gamblingMenu" -> "Gambling"; a command falls back to "More" */
        private fun externalLabel(menu: ExternalMenu): String {
            val spell = (menu.action as? ExternalMenuAction.MagicSpell)?.spellId ?: return "More"
            val word = spell.substringAfterLast('-').removeSuffix("Menu").removeSuffix("menu")
            return spaced(word).ifBlank { "More" }
        }

        /** "CarlTheKobold" -> "Carl The Kobold" */
        fun spaced(id: String): String =
            id.replace(Regex("(?<=[a-z])(?=[A-Z])"), " ").replaceFirstChar { it.uppercase() }
    }
}
