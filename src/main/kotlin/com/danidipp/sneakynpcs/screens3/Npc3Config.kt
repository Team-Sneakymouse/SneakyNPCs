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
    /** opens the Screens 3 shop on this shop menu */
    data class Shop(val menu: ShopMenu) : Npc3Action
    /**
     * the quest log; if this NPC has a quest the character can hand in right now, their talk at its turn-in instead.
     * It took Sell's place (Rob, 2026-12-03): selling works in Browse wares.
     */
    data object Quests : Npc3Action
    data object Leave : Npc3Action
    /** talk to the NPC: their dialogue tree (talk/Dialogue.kt) on the talk screen */
    data class Talk(val dialogue: com.danidipp.sneakynpcs.talk.Dialogue) : Npc3Action
    /** quest, tailor, taxes, bank and external menus: the old chest menu, which returns to the hub on Esc */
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

            val options = mutableListOf<Npc3Option>()
            // an NPC with a dialogue file gets Talk as its first row (Rob, 2026-11-30)
            com.danidipp.sneakynpcs.talk.Dialogue.of(npc.id)?.let { d ->
                options += Npc3Option(labels?.getString("talk") ?: d.label, d.hint, Material.WRITABLE_BOOK, Npc3Action.Talk(d), icons?.getString("talk"))
            }
            val lastShop = roots.lastOrNull { it is ShopMenu }
            var shopIndex = 0
            val typeCounts = mutableMapOf<MenuType, Int>()
            for (menu in roots) {
                if (menu is CustomMenu || menu is SelectionMenu) continue
                val n = typeCounts.merge(menu.type, 1, Int::plus)!!
                val key = menu.type.name.lowercase() + if (n > 1) n else ""
                val custom = labels?.getString(key)
                options += when (menu) {
                    is ShopMenu -> {
                        shopIndex++
                        Npc3Option(custom ?: if (roots.count { it is ShopMenu } > 1) "Wares $shopIndex" else "Browse wares", "See what's for sale", Material.CHEST, Npc3Action.Shop(menu), icons?.getString(key))
                    }
                    is ExternalMenu -> Npc3Option(custom ?: externalLabel(menu), labels?.getString("${key}_hint") ?: "Step this way", Material.ENDER_EYE, Npc3Action.Legacy(menu))
                    else -> legacy(menu, custom)
                }
                // the quests row follows the last shop, where Sell goods was (Rob, 2026-12-03)
                if (menu === lastShop) options += questsRow(labels)
            }
            // an NPC with quests in its dialogue but no shop still gets the row, after Talk
            if (lastShop == null && com.danidipp.sneakynpcs.talk.Dialogue.of(npc.id)?.quests?.isNotEmpty() == true) {
                options.add(minOf(1, options.size), questsRow(labels))
            }
            if (options.size > MAX_OPTIONS) {
                warnings += "has ${options.size} options; showing the first $MAX_OPTIONS: ${options.drop(MAX_OPTIONS).joinToString { it.label }} left out"
            }
            val shown = options.take(MAX_OPTIONS).toMutableList()
            if (shown.size < MAX_OPTIONS) shown += Npc3Option("Farewell", "Be on your way", Material.OAK_DOOR, Npc3Action.Leave)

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

        private fun questsRow(labels: ConfigurationSection?) =
            Npc3Option(labels?.getString("quests") ?: "Quests", "Quests you've taken on", Material.WRITABLE_BOOK, Npc3Action.Quests)

        /** The NPC's display name from the jar table, or its id spaced out ("JimmyBrickton" -> "Jimmy Brickton"). */
        fun nameOf(npcId: String): String = table?.getConfigurationSection(tableKey(npcId))?.getString("name") ?: spaced(npcId)

        private fun legacy(menu: NPCMenu, custom: String?): Npc3Option {
            val (label, hint, icon) = when (menu.type) {
                MenuType.QUEST -> Triple("Work", "Any jobs going?", Material.WRITABLE_BOOK)
                MenuType.TAILOR -> Triple("Tailoring", "Pack up an outfit", Material.LEATHER_CHESTPLATE)
                MenuType.TAXES -> Triple("Pay taxes", "Settle up with the city", Material.PAPER)
                MenuType.BANK -> Triple("Banking", "Your account and notes", Material.GOLD_INGOT)
                else -> Triple(spaced(menu.type.name.lowercase()), "", Material.BOOK)
            }
            return Npc3Option(custom ?: label, hint, icon, Npc3Action.Legacy(menu))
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
