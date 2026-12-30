package com.danidipp.sneakynpcs.talk

import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.Test

class QuestingLicenseTest {
    @Test
    fun `Professor Oakley's quests need no license, other NPCs' do`() {
        assertFalse(QuestingLicense.needed("professoroakley"))
        assertFalse(QuestingLicense.needed("ProfessorOakley"))
        assertTrue(QuestingLicense.needed("jacques"))
    }
}
