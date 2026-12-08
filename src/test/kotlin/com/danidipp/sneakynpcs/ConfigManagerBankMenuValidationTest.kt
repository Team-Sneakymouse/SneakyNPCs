package com.danidipp.sneakynpcs

import com.danidipp.sneakynpcs.bank.BankMenuConfig
import com.danidipp.sneakynpcs.bank.BankRegion
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConfigManagerBankMenuValidationTest {
    private val serializer = PlainTextComponentSerializer.plainText()

    @Test
    fun `bank menu deposits notes in the bank region by default`() {
        val (config, errors) = parse(mapOf("type" to "bank"))

        assertTrue(errors.isEmpty(), errors.joinToString())
        assertEquals(BankMenuConfig(), config)
        assertEquals(BankRegion("world", "bank"), config?.noteDepositRegion)
    }

    @Test
    fun `old gates still load and the region can be changed or turned off`() {
        val (config, errors) = parse(mapOf(
            "type" to "bank",
            "gates" to mapOf("notes" to false, "loans" to "customLoanFlag"),
            "noteDepositRegion" to "world:royal_bank",
        ))
        assertTrue(errors.isEmpty(), errors.joinToString())
        assertEquals(BankRegion("world", "royal_bank"), config?.noteDepositRegion)

        val (off, offErrors) = parse(mapOf("type" to "bank", "noteDepositRegion" to false))
        assertTrue(offErrors.isEmpty(), offErrors.joinToString())
        assertNull(off?.noteDepositRegion)
    }

    @Test
    fun `bank menu rejects bad keys and regions`() {
        val (config, errors) = parse(mapOf("type" to "bank", "gui" to "main", "noteDepositRegion" to "bank"))

        assertNull(config)
        assertEquals(
            listOf(
                " - rootMenu: Unknown bank menu keys gui",
                " - rootMenu.noteDepositRegion: Invalid field. Expected '<world>:<region>' or false, got String('bank')",
            ),
            errors.map(serializer::serialize),
        )
    }

    private fun parse(menuYaml: Map<String, Any>) = parseBankMenuSettings(menuYaml = menuYaml, path = "rootMenu")
}
