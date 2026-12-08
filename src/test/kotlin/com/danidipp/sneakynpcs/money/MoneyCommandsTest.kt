package com.danidipp.sneakynpcs.money

import com.danidipp.sneakynpcs.money.MoneyCommands.Found
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class MoneyCommandsTest {
    private val isCash: (String) -> Boolean = { it.startsWith("money-") || it.contains("Note") }
    private fun of(command: String) = MoneyCommands.classify(command, isCash)

    @Test
    fun `a plain add to an old money variable is a payment`() {
        assertEquals(Found.Variable("bankGold", 500), of("ms variable modify bankGold %player_name% 500"))
        assertEquals(Found.Variable("leaderboardMedals", 1), of("/magicspells variable modify leaderboardMedals {player} +1"))
    }

    @Test
    fun `a give of a cash item is cash issued by the economy`() {
        assertEquals(Found.Cash("money-gold", 1), of("ms magicitem money-gold"))
        assertEquals(Found.Cash("item-goldNote1k", 2), of("ms magicitem item-goldNote1k 2 %player_name%"))
    }

    @Test
    fun `anything else that touches old money is skipped`() {
        assertIs<Found.Skip>(of("ms variable modify bankGold %player_name% =5"))
        assertIs<Found.Skip>(of("ms variable modify bankSilver %player_name% -5"))
        assertIs<Found.Skip>(of("ms variable set bankPenny %player_name% 5"))
        // a named player isn't the one talking: never paid to them
        assertIs<Found.Skip>(of("ms variable modify bankGold Bob 5"))
        assertIs<Found.Skip>(of("ms magicitem money-gold 5 Bob"))
    }

    @Test
    fun `the warning names the typed form for quests and for dialogue`() {
        val found = of("ms variable modify bankDragonCoin %player% 300")
        assertTrue("`{currency: dragoncoins, amount: 300}`" in MoneyCommands.howToWrite(found, json = false))
        assertTrue("{\"type\": \"money\", \"currency\": \"dragoncoins\", \"amount\": 300}" in MoneyCommands.howToWrite(found, json = true))
        assertTrue("`{currency: coin, unit: silver, amount: 2}`" in MoneyCommands.howToWrite(of("ms variable modify bankSilver %player% 2"), json = false))
    }

    @Test
    fun `other commands are not money`() {
        assertEquals(Found.NotMoney, of("ms magicitem item-holyWrit 5 %player_name%"))
        assertEquals(Found.NotMoney, of("ms variable modify bankBounty %player_name% 50"))
        assertEquals(Found.NotMoney, of("ms cast as %player_name% npc-QuestReward-AllXP"))
    }
}
