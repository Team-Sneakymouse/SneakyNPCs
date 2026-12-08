package com.danidipp.sneakynpcs

import net.kyori.adventure.text.Component
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConfigManagerWalletValidationTest {
    private val isCoinUnit: (String) -> Boolean = { it in setOf("penny", "silver", "gold") }

    private fun parse(currency: String): Triple<NpcWalletConfig?, ValidationErrors, List<Component>> {
        val errors = ValidationErrors()
        val warnings = mutableListOf<Component>()
        val wallet = parseWalletConfig(
            mapOf("currency" to currency, "max" to 100, "restockInterval" to 60, "restockAmount" to 1),
            errors, warnings, isCoinUnit,
        )
        return Triple(wallet, errors, warnings)
    }

    @Test
    fun `a till in coin buys from players`() {
        val (wallet, errors, warnings) = parse("gold")
        assertTrue(errors.isEmpty() && warnings.isEmpty())
        assertTrue(wallet!!.buys)
    }

    @Test
    fun `a till that isn't coin loads with buying off and one warning`() {
        val (wallet, errors, warnings) = parse("red_gems")
        assertTrue(errors.isEmpty(), errors.joinToString())
        assertEquals(1, warnings.size)
        assertFalse(wallet!!.buys)
    }
}
