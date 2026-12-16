package com.danidipp.sneakynpcs.screens3

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.NpcWalletConfig
import com.danidipp.sneakynpcs.menus.BankMenu
import com.danidipp.sneakynpcs.menus.CustomMenu
import com.danidipp.sneakynpcs.menus.ExternalMenu
import com.danidipp.sneakynpcs.menus.ExternalMenuAction
import com.danidipp.sneakynpcs.menus.NPCMenu
import com.danidipp.sneakynpcs.menus.SelectionMenu
import com.danidipp.sneakynpcs.menus.ShopMenu
import com.danidipp.sneakynpcs.menus.TaxesMenu
import org.bukkit.configuration.file.YamlConfiguration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class Npc3ConfigTest {
    private fun npc(id: String, root: NPCMenu) = NPC(id, id.lowercase(), false, NpcWalletConfig("gold", 10L, 60L, 1L), root)

    @Test
    fun `rows come from the root menu, custom and taxes rows are skipped and spare rows stay empty`() {
        val root = SelectionMenu("main", listOf(
            CustomMenu("alt"),
            TaxesMenu(),
            ExternalMenu(ExternalMenuAction.ConsoleCommand("nadiyaslots open %player_name%")),
            ExternalMenu(ExternalMenuAction.MagicSpell("npc-carlthekobold-gamblingMenu")),
        ))
        val config = Npc3Config.build(npc("JackTimbers", root), null)

        assertEquals("Jack Timbers", config.name)
        assertEquals(listOf("More", "Gambling"), config.options.map { it.label })
        assertIs<Npc3Action.Legacy>(config.options[0].action)
    }

    @Test
    fun `the table sets name, title and the second external row's label`() {
        val root = SelectionMenu("main", listOf(
            ExternalMenu(ExternalMenuAction.MagicSpell("npc-nadiya-slots")),
            ExternalMenu(ExternalMenuAction.MagicSpell("npc-nadiya-fenceMenu")),
        ))
        val entry = YamlConfiguration().apply {
            set("name", "Nadiya Azveltara")
            set("title", "Fence")
            set("labels.external2", "Fence")
            set("labels.external2_hint", "No questions asked")
        }
        val config = Npc3Config.build(npc("NadiyaAzveltara", root), entry)

        assertEquals("Nadiya Azveltara", config.name)
        assertEquals("Fence", config.title)
        assertEquals(listOf("Slots", "Fence"), config.options.map { it.label })
        assertEquals("No questions asked", config.options[1].hint)
    }

    @Test
    fun `Quests comes before the shops, which get the wares icon unless the table sets a crest`() {
        val root = SelectionMenu("main", listOf(ShopMenu(emptyList()), ShopMenu(emptyList())))
        val entry = YamlConfiguration().apply {
            set("labels.shop", "Deeds & Property")
            set("labels.shop2", "Brickton")
            set("icons.shop2", "lom:district_crest_brickton")
        }
        val config = Npc3Config.build(npc("ValerianVinisto", root), entry)

        assertEquals(listOf("Quests", "Deeds & Property", "Brickton"), config.options.map { it.label })
        assertEquals(Npc3Config.QUESTS_ICON, config.options[0].iconModel)
        assertEquals(Npc3Config.WARES_ICON, config.options[1].iconModel)
        assertEquals("lom:district_crest_brickton", config.options[2].iconModel)
        assertEquals(listOf("shop", "shop2"), config.options.mapNotNull { (it.action as? Npc3Action.Shop)?.key })
    }

    @Test
    fun `the bank row wears the 10k gold note`() {
        val bank = Npc3Config.build(npc("LionelBarringster", BankMenu()), null).options.single { it.action == Npc3Action.Bank }

        assertEquals("Banking", bank.label)
        assertEquals("lom:monica_note_engraved_gold_10k", bank.iconModel)
    }
}
