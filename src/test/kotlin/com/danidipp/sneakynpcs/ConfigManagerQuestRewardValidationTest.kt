package com.danidipp.sneakynpcs

import com.danidipp.sneakynpcs.menus.NPCQuestCommandReward
import com.danidipp.sneakynpcs.menus.NPCQuestItemReward
import com.danidipp.sneakynpcs.menus.NPCQuestMappedReward
import com.danidipp.sneakynpcs.menus.NPCQuestMoneyReward
import com.danidipp.sneakynpcs.menus.NPCQuestReputationReward
import com.danidipp.sneakynpcs.menus.NPCQuestVariableOperation
import com.danidipp.sneakynpcs.menus.NPCQuestVariableReward
import com.danidipp.sneakynpcs.menus.applyQuestVariableOperation
import com.sneakyitems.util.magicitems.MagicItem
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConfigManagerQuestRewardValidationTest {
    private val serializer = PlainTextComponentSerializer.plainText()
    private val magicItem = MagicItem(null, null)

    @Test
    fun `quest rewards parse item reward successfully`() {
        val (rewards, errors) = parseRewards(
            listOf(mapOf("item" to "money-silver", "amount" to 100)),
        )

        assertTrue(errors.isEmpty())
        val reward = assertIs<NPCQuestItemReward>(rewards.single())
        assertEquals(magicItem, reward.magicItem)
        assertEquals(100, reward.amount)
    }

    @Test
    fun `quest rewards parse variable set reward successfully`() {
        val reward = parseSingleVariableReward("set")

        assertEquals("shop_lumberjack_unlocked", reward.variableName)
        assertEquals(NPCQuestVariableOperation.SET, reward.operation)
        assertEquals(1.0, reward.amount)
    }

    @Test
    fun `quest rewards parse variable add reward successfully`() {
        val reward = parseSingleVariableReward("add")

        assertEquals(NPCQuestVariableOperation.ADD, reward.operation)
    }

    @Test
    fun `quest rewards parse variable subtract reward successfully`() {
        val reward = parseSingleVariableReward("subtract")

        assertEquals(NPCQuestVariableOperation.SUBTRACT, reward.operation)
    }

    @Test
    fun `quest rewards parse reputation reward successfully`() {
        val (rewards, errors) = parseRewards(
            listOf(mapOf("reputation" to 12.5)),
        )

        assertTrue(errors.isEmpty())
        val reward = assertIs<NPCQuestReputationReward>(rewards.single())
        assertEquals(12.5, reward.amount)
    }

    @Test
    fun `quest rewards parse command reward as player by default`() {
        val (rewards, errors) = parseRewards(
            listOf(mapOf("command" to "say hello")),
        )

        assertTrue(errors.isEmpty())
        val reward = assertIs<NPCQuestCommandReward>(rewards.single())
        assertEquals("say hello", reward.command)
        assertEquals(false, reward.asConsole)
    }

    @Test
    fun `quest rewards parse command reward as console`() {
        val (rewards, errors) = parseRewards(
            listOf(mapOf("command" to "lp user %player_name% permission set sneakymail.access true", "asConsole" to true)),
        )

        assertTrue(errors.isEmpty())
        val reward = assertIs<NPCQuestCommandReward>(rewards.single())
        assertEquals("lp user %player_name% permission set sneakymail.access true", reward.command)
        assertEquals(true, reward.asConsole)
    }

    @Test
    fun `quest rewards reject omitted reward`() {
        val (rewards, errors) = parseRewards(null)

        assertTrue(rewards.isEmpty())
        assertEquals(listOf(" - rootMenu.quests[0].reward: Missing or invalid field"), errors.map(serializer::serialize))
    }

    @Test
    fun `quest rewards reject empty reward`() {
        val (rewards, errors) = parseRewards(emptyList<Any>())

        assertTrue(rewards.isEmpty())
        assertEquals(listOf(" - rootMenu.quests[0].reward: List is empty"), errors.map(serializer::serialize))
    }

    @Test
    fun `quest rewards reject non-list reward`() {
        val (rewards, errors) = parseRewards("money-silver")

        assertTrue(rewards.isEmpty())
        assertEquals(listOf(" - rootMenu.quests[0].reward: Missing or invalid field"), errors.map(serializer::serialize))
    }

    @Test
    fun `quest rewards reject reward entry that is not an object`() {
        val (rewards, errors) = parseRewards(listOf("money-silver"))

        assertTrue(rewards.isEmpty())
        assertEquals(
            listOf(" - rootMenu.quests[0].reward[0]: Reward must be an object, got String('money-silver')"),
            errors.map(serializer::serialize),
        )
    }

    @Test
    fun `quest rewards reject entries with both item and variable`() {
        val (reward, errors) = parseReward(mapOf("item" to "money-silver", "variable" to "shop_lumberjack_unlocked", "amount" to 1))

        assertNull(reward)
        assertEquals(
            listOf(" - rootMenu.quests[0].reward[0]: Reward must define exactly one of 'item', 'currency', 'variable', 'reputation', or 'command'"),
            errors.map(serializer::serialize),
        )
    }

    @Test
    fun `quest rewards reject entries with both item and reputation`() {
        val (reward, errors) = parseReward(mapOf("item" to "money-silver", "reputation" to 1.0, "amount" to 1))

        assertNull(reward)
        assertEquals(
            listOf(" - rootMenu.quests[0].reward[0]: Reward must define exactly one of 'item', 'currency', 'variable', 'reputation', or 'command'"),
            errors.map(serializer::serialize),
        )
    }

    @Test
    fun `quest rewards reject entries with both variable and reputation`() {
        val (reward, errors) = parseReward(mapOf("variable" to "shop_lumberjack_unlocked", "operation" to "set", "amount" to 1, "reputation" to 1.0))

        assertNull(reward)
        assertEquals(
            listOf(" - rootMenu.quests[0].reward[0]: Reward must define exactly one of 'item', 'currency', 'variable', 'reputation', or 'command'"),
            errors.map(serializer::serialize),
        )
    }

    @Test
    fun `quest rewards reject entries with item and command`() {
        val (reward, errors) = parseReward(mapOf("item" to "money-silver", "amount" to 1, "command" to "say hello"))

        assertNull(reward)
        assertEquals(
            listOf(" - rootMenu.quests[0].reward[0]: Reward must define exactly one of 'item', 'currency', 'variable', 'reputation', or 'command'"),
            errors.map(serializer::serialize),
        )
    }

    @Test
    fun `quest rewards reject entries with variable and command`() {
        val (reward, errors) = parseReward(mapOf("variable" to "shop_lumberjack_unlocked", "operation" to "set", "amount" to 1, "command" to "say hello"))

        assertNull(reward)
        assertEquals(
            listOf(" - rootMenu.quests[0].reward[0]: Reward must define exactly one of 'item', 'currency', 'variable', 'reputation', or 'command'"),
            errors.map(serializer::serialize),
        )
    }

    @Test
    fun `quest rewards reject entries with reputation and command`() {
        val (reward, errors) = parseReward(mapOf("reputation" to 1.0, "command" to "say hello"))

        assertNull(reward)
        assertEquals(
            listOf(" - rootMenu.quests[0].reward[0]: Reward must define exactly one of 'item', 'currency', 'variable', 'reputation', or 'command'"),
            errors.map(serializer::serialize),
        )
    }

    @Test
    fun `quest rewards reject entries with neither item nor variable`() {
        val (reward, errors) = parseReward(mapOf("amount" to 1))

        assertNull(reward)
        assertEquals(
            listOf(" - rootMenu.quests[0].reward[0]: Reward must define exactly one of 'item', 'currency', 'variable', 'reputation', or 'command'"),
            errors.map(serializer::serialize),
        )
    }

    @Test
    fun `quest rewards reject unknown item reward keys`() {
        val (reward, errors) = parseReward(mapOf("item" to "money-silver", "amount" to 1, "extra" to true))

        assertNull(reward)
        assertEquals(
            listOf(" - rootMenu.quests[0].reward[0]: Unknown quest reward item keys extra"),
            errors.map(serializer::serialize),
        )
    }

    @Test
    fun `quest rewards reject missing item amount`() {
        val (reward, errors) = parseReward(mapOf("item" to "money-silver"))

        assertNull(reward)
        assertEquals(
            listOf(" - rootMenu.quests[0].reward[0].amount: Missing or invalid field"),
            errors.map(serializer::serialize),
        )
    }

    @Test
    fun `quest rewards reject item amount less than one`() {
        val (reward, errors) = parseReward(mapOf("item" to "money-silver", "amount" to 0))

        assertNull(reward)
        assertEquals(
            listOf(" - rootMenu.quests[0].reward[0].amount: Must be > 0"),
            errors.map(serializer::serialize),
        )
    }

    @Test
    fun `quest rewards reject unknown magic item`() {
        val (reward, errors) = parseReward(mapOf("item" to "missing-item", "amount" to 1))

        assertNull(reward)
        assertEquals(
            listOf(" - rootMenu.quests[0].reward[0].item: Magic item 'missing-item' not found"),
            errors.map(serializer::serialize),
        )
    }

    @Test
    fun `quest rewards reject blank variable`() {
        val (reward, errors) = parseReward(mapOf("variable" to "", "operation" to "set", "amount" to 1))

        assertNull(reward)
        assertEquals(
            listOf(" - rootMenu.quests[0].reward[0].variable: Missing or invalid field"),
            errors.map(serializer::serialize),
        )
    }

    @Test
    fun `quest rewards reject unknown magic variable`() {
        val (reward, errors) = parseReward(mapOf("variable" to "missing_variable", "operation" to "set", "amount" to 1))

        assertNull(reward)
        assertEquals(
            listOf(" - rootMenu.quests[0].reward[0].variable: Unknown MagicVariable 'missing_variable'"),
            errors.map(serializer::serialize),
        )
    }

    @Test
    fun `quest rewards that add an old money variable load without SneakyVariables knowing it`() {
        val (reward, errors) = parseReward(mapOf("variable" to "bankDragonCoin", "operation" to "add", "amount" to 300))

        assertTrue(errors.isEmpty(), errors.joinToString())
        assertEquals("bankDragonCoin", assertIs<NPCQuestVariableReward>(reward).variableName)
    }

    @Test
    fun `a money variable reward that isn't a whole add is skipped, not an error`() {
        val (set, setErrors) = parseReward(mapOf("variable" to "bankGold", "operation" to "set", "amount" to 5))
        val (half, halfErrors) = parseReward(mapOf("variable" to "bankGold", "operation" to "add", "amount" to 1.5))

        assertTrue(setErrors.isEmpty() && halfErrors.isEmpty())
        assertNull(assertIs<NPCQuestMappedReward>(set).reward)
        assertNull(assertIs<NPCQuestMappedReward>(half).reward)
    }

    @Test
    fun `the typed money reward loads as a currency, a unit and an amount`() {
        val (gold, goldErrors) = parseReward(mapOf("currency" to "coin", "unit" to "gold", "amount" to 5))
        val (dragon, dragonErrors) = parseReward(mapOf("currency" to "dragoncoins", "amount" to 300))
        val (bad, badErrors) = parseReward(mapOf("currency" to "coin", "amount" to 5))

        assertTrue(goldErrors.isEmpty() && dragonErrors.isEmpty())
        assertEquals(NPCQuestMoneyReward("gold", 5), gold)
        assertEquals(NPCQuestMoneyReward("dragoncoins", 300), dragon)
        assertNull(bad)
        assertEquals(1, badErrors.size)
    }

    @Test
    fun `a command that adds old money becomes the economy reward instead of running`() {
        val (reward, errors) = parseReward(mapOf("command" to "ms variable modify bankDragonCoin %player_name% 300", "asConsole" to true))

        assertTrue(errors.isEmpty(), errors.joinToString())
        val mapped = assertIs<NPCQuestMappedReward>(reward)
        assertEquals(NPCQuestVariableReward("bankDragonCoin", NPCQuestVariableOperation.ADD, 300.0), mapped.reward)
    }

    @Test
    fun `a command that gives a cash item becomes an item reward issued by the economy`() {
        val (reward, _) = parseReward(mapOf("command" to "ms magicitem money-silver 5 %player_name%", "asConsole" to true))

        val mapped = assertIs<NPCQuestMappedReward>(reward)
        val item = assertIs<NPCQuestItemReward>(mapped.reward)
        assertEquals(5, item.amount)
    }

    @Test
    fun `a command that sets old money is skipped and any other command still runs`() {
        val (skipped, _) = parseReward(mapOf("command" to "ms variable modify bankGold %player_name% =0"))
        val (other, _) = parseReward(mapOf("command" to "ms cast as %player_name% npc-QuestReward-AllXP"))

        assertNull(assertIs<NPCQuestMappedReward>(skipped).reward)
        assertIs<NPCQuestCommandReward>(other)
    }

    @Test
    fun `quest rewards reject unknown operation`() {
        val (reward, errors) = parseReward(mapOf("variable" to "shop_lumberjack_unlocked", "operation" to "multiply", "amount" to 1))

        assertNull(reward)
        assertEquals(
            listOf(" - rootMenu.quests[0].reward[0].operation: Unknown variable operation 'multiply'. Expected one of: set, add, subtract"),
            errors.map(serializer::serialize),
        )
    }

    @Test
    fun `quest rewards reject substract as normal unknown operation`() {
        val (reward, errors) = parseReward(mapOf("variable" to "shop_lumberjack_unlocked", "operation" to "substract", "amount" to 1))

        assertNull(reward)
        assertEquals(
            listOf(" - rootMenu.quests[0].reward[0].operation: Unknown variable operation 'substract'. Expected one of: set, add, subtract"),
            errors.map(serializer::serialize),
        )
    }

    @Test
    fun `quest rewards parse zero reputation as noop reward`() {
        val (reward, errors) = parseReward(mapOf("reputation" to 0))

        assertTrue(errors.isEmpty())
        assertEquals(0.0, assertIs<NPCQuestReputationReward>(reward).amount)
    }

    @Test
    fun `quest rewards reject negative reputation`() {
        val (reward, errors) = parseReward(mapOf("reputation" to -1.5))

        assertNull(reward)
        assertEquals(
            listOf(" - rootMenu.quests[0].reward[0].reputation: Must be >= 0"),
            errors.map(serializer::serialize),
        )
    }

    @Test
    fun `quest rewards reject non number reputation`() {
        val (reward, errors) = parseReward(mapOf("reputation" to "much"))

        assertNull(reward)
        assertEquals(
            listOf(" - rootMenu.quests[0].reward[0].reputation: Missing or invalid field"),
            errors.map(serializer::serialize),
        )
    }

    @Test
    fun `quest rewards reject blank command`() {
        val (reward, errors) = parseReward(mapOf("command" to ""))

        assertNull(reward)
        assertEquals(
            listOf(" - rootMenu.quests[0].reward[0].command: Missing or invalid field"),
            errors.map(serializer::serialize),
        )
    }

    @Test
    fun `quest rewards reject non string command`() {
        val (reward, errors) = parseReward(mapOf("command" to 7))

        assertNull(reward)
        assertEquals(
            listOf(" - rootMenu.quests[0].reward[0].command: Missing or invalid field"),
            errors.map(serializer::serialize),
        )
    }

    @Test
    fun `quest rewards reject unknown command reward keys`() {
        val (reward, errors) = parseReward(mapOf("command" to "say hello", "extra" to true))

        assertNull(reward)
        assertEquals(
            listOf(" - rootMenu.quests[0].reward[0]: Unknown quest reward command keys extra"),
            errors.map(serializer::serialize),
        )
    }

    @Test
    fun `quest rewards reject non boolean asConsole`() {
        val (reward, errors) = parseReward(mapOf("command" to "say hello", "asConsole" to "true"))

        assertNull(reward)
        assertEquals(
            listOf(" - rootMenu.quests[0].reward[0].asConsole: Must be a boolean"),
            errors.map(serializer::serialize),
        )
    }

    @Test
    fun `quest variable operation math matches expected behavior`() {
        assertEquals(4.0, applyQuestVariableOperation(10.0, NPCQuestVariableOperation.SET, 4.0))
        assertEquals(14.0, applyQuestVariableOperation(10.0, NPCQuestVariableOperation.ADD, 4.0))
        assertEquals(6.0, applyQuestVariableOperation(10.0, NPCQuestVariableOperation.SUBTRACT, 4.0))
    }

    private fun parseSingleVariableReward(operation: String): NPCQuestVariableReward {
        val (rewards, errors) = parseRewards(
            listOf(mapOf("variable" to "shop_lumberjack_unlocked", "operation" to operation, "amount" to 1)),
        )

        assertTrue(errors.isEmpty())
        return assertIs<NPCQuestVariableReward>(rewards.single())
    }

    private fun parseRewards(rawRewards: Any?) = parseQuestMenuQuestRewardsConfig(
        rawRewards = rawRewards,
        path = "rootMenu.quests[0].reward",
        itemLookup = { itemId -> if (itemId == "money-silver") magicItem else null },
        hasVariable = { variableName -> variableName == "shop_lumberjack_unlocked" },
        isCash = { it.startsWith("money-") },
        knowsUnit = { currency, unit -> (currency == "coin" && unit in setOf("penny", "silver", "gold")) || (currency != "coin" && currency == unit) },
    )

    private fun parseReward(rewardYaml: Map<*, *>) = parseQuestMenuQuestRewardConfig(
        rewardYaml = rewardYaml,
        path = "rootMenu.quests[0].reward[0]",
        itemLookup = { itemId -> if (itemId == "money-silver") magicItem else null },
        hasVariable = { variableName -> variableName == "shop_lumberjack_unlocked" },
        isCash = { it.startsWith("money-") },
        knowsUnit = { currency, unit -> (currency == "coin" && unit in setOf("penny", "silver", "gold")) || (currency != "coin" && currency == unit) },
    )
}
