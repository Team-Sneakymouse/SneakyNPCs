package com.danidipp.sneakynpcs

import com.danidipp.sneakynpcs.menus.NPCQuestCommandReward
import com.danidipp.sneakynpcs.menus.NPCQuestItemReward
import com.danidipp.sneakynpcs.menus.NPCQuestVariableOperation
import com.danidipp.sneakynpcs.menus.NPCQuestVariableReward
import com.danidipp.sneakynpcs.menus.TaxesMenu
import com.danidipp.sneakynpcs.money.FakeEconomy
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.DRAGON_COINS
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.GOLD
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.MEDALS
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.STREET_CRED
import com.danidipp.sneakynpcs.money.MoneyVariables
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.money.NpcMoney.Answer
import com.danidipp.sneakynpcs.shop.VariableShopRequirement
import com.sneakyeconomy.api.Account
import com.sneakyitems.util.magicitems.MagicItem
import net.kyori.adventure.text.Component
import org.bukkit.configuration.file.YamlConfiguration
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The forms the live server's NPC files use, as YAML snippets shaped like them: each loads without an error and does
 * what it did before the economy, with money going through the economy.
 */
class ConfigManagerLiveFormsValidationTest {
    private val eco = FakeEconomy()
    private val money = NpcMoney(eco, eco, eco)
    private val player = UUID.randomUUID()
    private val character = UUID.randomUUID()
    private val bank = Account.bank(player)

    init {
        eco.online(player, character)
    }

    private fun yaml(text: String) = YamlConfiguration().apply { loadFromString(text.trimIndent()) }

    private fun rewards(text: String) = parseQuestMenuQuestRewardsConfig(
        rawRewards = yaml(text).getList("reward"),
        path = "rootMenu.quests[0].reward",
        itemLookup = { MagicItem(null, null) },
        // what SneakyVariables knows on live, besides the old money variables ConfigManager lets through
        hasVariable = { it == "bankBounty" },
    )

    @Test
    fun `an old money variable in a quest reward pays into the bank`() {
        val (rewards, errors) = rewards("""
            reward:
              - variable: bankDragonCoin
                operation: add
                amount: 300
              - variable: leaderboardMedals
                operation: add
                amount: 2
              - variable: bankStreetCred
                operation: add
                amount: 25
        """)

        assertTrue(errors.isEmpty(), errors.joinToString())
        assertEquals(3, rewards.count(::paysOldMoney))
        for (reward in rewards.map { assertIs<NPCQuestVariableReward>(it) }) {
            assertEquals(NPCQuestVariableOperation.ADD, reward.operation)
            assertIs<Answer.Done>(money.questVariableReward(player, reward.variableName, reward.amount.toLong()))
        }
        assertEquals(300, eco.get(bank, DRAGON_COINS))
        assertEquals(2, eco.get(bank, MEDALS))
        assertEquals(25, eco.get(bank, STREET_CRED))
    }

    @Test
    fun `the reload says once how many rewards still name an old money variable and how to write them`() {
        assertEquals(
            "311 quest rewards in 40 NPC files still name an old money variable; they are paid through the economy " +
                "(coins into the wallet, the rest into the bank). The typed form is `{currency: dragoncoins, amount: 300}`, " +
                "for coin `{currency: coin, unit: gold, amount: 5}`.",
            oldMoneyRewardsNote(311, 40),
        )
    }

    @Test
    fun `bankBounty is a score, not money, and stays a plain variable change`() {
        val (rewards, errors) = rewards("""
            reward:
              - variable: bankBounty
                operation: add
                amount: 50
        """)

        assertTrue(errors.isEmpty(), errors.joinToString())
        assertEquals(NPCQuestVariableReward("bankBounty", NPCQuestVariableOperation.ADD, 50.0), rewards.single())
        // neither counted as old money nor skipped with a warning
        assertFalse(paysOldMoney(rewards.single()))
        assertNull(money.questVariableReward(player, "bankBounty", 50))
    }

    @Test
    fun `a shop requirement on bankGold reads the bank's coin balance in whole gold`() {
        val entry = yaml("""
            requirements:
              - variable: bankGold
                min: 1
        """).getList("requirements")!!.single() as Map<*, *>
        val (requirement, errors) = parseShopRequirementConfig(entry, "rootMenu.items[0].requirements[0]", MoneyVariables::isMoney)

        assertTrue(errors.isEmpty(), errors.joinToString())
        assertEquals(VariableShopRequirement("bankGold", 1), requirement)
        eco.set(bank, GOLD - 1)
        assertEquals(0.0, money.moneyVariableValue(player, "bankGold"))
        eco.set(bank, 2 * GOLD + 49 * 50)
        assertEquals(2.0, money.moneyVariableValue(player, "bankGold"))
    }

    @Test
    fun `a cash item as a quest reward is issued through the economy`() {
        val (rewards, errors) = rewards("""
            reward:
              - item: money-silver
                amount: 5
        """)

        assertTrue(errors.isEmpty(), errors.joinToString())
        assertEquals(5, assertIs<NPCQuestItemReward>(rewards.single()).amount)
        assertTrue(money.isCash("money-silver"))
        assertEquals(mapOf("money-silver" to 5), assertIs<Answer.Done>(money.questCash(player, mapOf("money-silver" to 5))).items)
    }

    @Test
    fun `money a quest asks for is a cash cost taken through the economy`() {
        val items = yaml("""
            items:
              - item: money-penny
                amount: 10
              - item: money-silver
                amount: 3
              - item: money-gold
                amount: 2
              - item: item-goldbar
                amount: 1
              - item: item-pennyNote1m
                amount: 99
        """).getList("items")!!

        assertTrue(validateQuestItemCount(items, "rootMenu.quests[0].items").isEmpty())
        val asked = items.associate { (it as Map<*, *>)["item"] as String to it["amount"] as Int }
        // every one is cash, so QuestMenu hands them to questCost (takeCash), not to the inventory removal
        assertTrue(asked.keys.all(money::isCash))
        asked.forEach { (id, n) -> eco.give(player, id, n) }
        assertIs<Answer.Done>(money.questCost(player, asked))
        assertTrue(eco.cashOf(player).values.all { it == 0 }, eco.cashOf(player).toString())
    }

    @Test
    fun `an NPC whose till is in dragoncoins loads with one warning and buys nothing`() {
        val errors = ValidationErrors()
        val warnings = mutableListOf<Component>()
        val wallet = parseWalletConfig(
            yaml("""
                wallet:
                  currency: dragoncoins
                  max: 1000
                  restockInterval: 3600
                  restockAmount: 10
            """).get("wallet"),
            errors, warnings, money::isCoinUnit,
        )

        assertTrue(errors.isEmpty(), errors.joinToString())
        assertEquals(1, warnings.size)
        assertFalse(wallet!!.buys)
    }

    @Test
    fun `a taxes menu that still has a payments block loads and the block is ignored`() {
        val menu = yaml("""
            rootMenu:
              type: taxes
              payments:
                slot14:
                  currency: gold
                  taxValue: 10
                slot16:
                  currency: goldbar
                  taxValue: 1
        """).getConfigurationSection("rootMenu")!!
        assertEquals("taxes", menu.getString("type"))

        val (taxes, errors) = parseTaxesMenuConfig()
        assertTrue(errors.isEmpty())
        assertIs<TaxesMenu>(taxes)
    }

    @Test
    fun `a console command reward stays a console command`() {
        val (rewards, errors) = rewards("""
            reward:
              - command: ms cast as %player_name% npc-QuestReward-MiningXP
                asConsole: true
        """)

        assertTrue(errors.isEmpty(), errors.joinToString())
        assertEquals(NPCQuestCommandReward("ms cast as %player_name% npc-QuestReward-MiningXP", true), rewards.single())
    }
}
