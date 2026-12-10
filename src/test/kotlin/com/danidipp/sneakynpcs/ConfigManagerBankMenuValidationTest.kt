package com.danidipp.sneakynpcs

import com.danidipp.sneakynpcs.menus.BankMenu
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConfigManagerBankMenuValidationTest {
    private val serializer = PlainTextComponentSerializer.plainText()

    @Test
    fun `a bank menu needs no settings`() {
        val (menu, errors) = parse(mapOf("type" to "bank"))

        assertTrue(errors.isEmpty(), errors.joinToString())
        assertIs<BankMenu>(menu)
    }

    @Test
    fun `old bank keys still load, whatever they hold`() {
        val (menu, errors) = parse(mapOf(
            "type" to "bank",
            "gates" to mapOf("notes" to false, "loans" to "customLoanFlag"),
            "noteDepositRegion" to "bank",
        ))
        assertTrue(errors.isEmpty(), errors.joinToString())
        assertIs<BankMenu>(menu)

        val (off, offErrors) = parse(mapOf("type" to "bank", "noteDepositRegion" to false))
        assertTrue(offErrors.isEmpty(), offErrors.joinToString())
        assertIs<BankMenu>(off)
    }

    @Test
    fun `bank menu rejects keys it never had`() {
        val (menu, errors) = parse(mapOf("type" to "bank", "gui" to "main"))

        assertNull(menu)
        assertEquals(listOf(" - rootMenu: Unknown bank menu keys gui"), errors.map(serializer::serialize))
    }

    private fun parse(menuYaml: Map<String, Any>) = parseBankMenuSettings(menuYaml = menuYaml, path = "rootMenu")
}
