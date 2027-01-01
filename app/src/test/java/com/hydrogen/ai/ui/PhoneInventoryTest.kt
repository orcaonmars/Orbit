package com.hydrogen.ai.ui

import com.hydrogen.ai.model.offline.InstalledModel
import org.junit.Assert.*
import org.junit.Test

class PhoneInventoryTest {
    @Test fun localChoicesParticipateInEmptyAndSearchStates() {
        val files = (0..5).map { InstalledModel("test/repo", "model-$it.gguf", "%064x".format(it), 1024, "MIT", "F32", 8) }
        val index = PhoneInventory(files)
        assertEquals(6, index.matchCount(""))
        assertEquals(6, index.matchCount("TEST/"))
        assertEquals(1, index.matchCount("MODEL-4"))
        assertEquals(0, index.matchCount("missing"))
        assertEquals(1, index.copy(nanoPossible = true).matchCount("nano"))
        assertEquals(0, PhoneInventory().matchCount(""))
    }
}
