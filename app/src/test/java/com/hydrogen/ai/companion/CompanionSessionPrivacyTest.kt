package com.hydrogen.ai.companion

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class CompanionSessionPrivacyTest {
    private val configured = CompanionConfig("http://127.0.0.1:18997", "Synthetic phone")

    @Test
    fun privacyDeletionForgetsAddressAndPhoneName() = runTest {
        val store = InMemoryCompanionSessionStore(initialConfig = configured)
        store.clearSessionForPrivacy()
        assertEquals(CompanionConfig(), store.loadConfig())
    }

    @Test
    fun ordinaryUnpairKeepsAddressAndPhoneName() {
        val store = InMemoryCompanionSessionStore(initialConfig = configured)
        store.clearSession()
        assertEquals(configured, store.loadConfig())
    }
}
