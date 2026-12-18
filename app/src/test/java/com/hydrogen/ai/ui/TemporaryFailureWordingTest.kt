package com.hydrogen.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TemporaryFailureWordingTest {
    private val failure = "No internet connection. Your message is saved."

    @Test
    fun normalChatsKeepTheSavedWording() {
        assertEquals(failure, temporaryFailureWording(failure, temporary = false))
    }

    @Test
    fun temporaryChatsDoNotSayTheMessageIsSaved() {
        val line = temporaryFailureWording(failure, temporary = true)
        assertFalse(line.contains("saved"))
        assertTrue(line.startsWith("No internet connection. "))
        assertTrue(line.contains("until you leave it"))
    }

    @Test
    fun temporaryRetryHintsKeepTheirAction() {
        val line = temporaryFailureWording("The request failed. Your message is saved; tap Try again.", temporary = true)
        assertEquals("The request failed. Your message stays in this chat until you leave it; tap Try again.", line)
    }

    @Test
    fun temporaryPartialRepliesAreKeptOnlyInTheChat() {
        assertEquals(
            "Connection ended early. Partial reply kept in this chat.",
            temporaryFailureWording("Connection ended early. Partial reply saved.", temporary = true)
        )
    }
}
