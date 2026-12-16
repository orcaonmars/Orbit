package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionResultNotesTest {

    private fun ready(
        reachable: VerificationState,
        auth: VerificationState,
        detail: String,
        configured: Boolean = true
    ) = ProviderReadiness(
        configured = configured,
        relayReachable = reachable,
        authenticated = auth,
        lastVerifiedAtEpochMs = 1L,
        statusDetail = detail
    )

    @Test
    fun successShowsDetailAndQuotaCaveatOnce() {
        val notes = ConnectionResultNotes.of(ready(VerificationState.PASS, VerificationState.PASS, "Connected."))
        assertEquals(listOf("Connected.", ConnectionResultNotes.QUOTA_CAVEAT), notes)
    }

    @Test
    fun failuresNeverShowTheCaveatAndLeaveDetailToTheStatusRow() {
        val failures = listOf(
            ready(VerificationState.FAIL, VerificationState.UNKNOWN, "Timed out."),
            ready(VerificationState.PASS, VerificationState.FAIL, "Key not accepted."),
            ready(VerificationState.PASS, VerificationState.PASS, "Limit reached.").copy(textGeneration = VerificationState.FAIL),
            ready(VerificationState.UNKNOWN, VerificationState.UNKNOWN, "Not set up.", configured = false)
        )
        for (r in failures) {
            val notes = ConnectionResultNotes.of(r)
            assertTrue(notes.none { it.contains("remaining generation quota") })
            assertTrue("detail repeated: $notes", notes.none { it == r.statusDetail })
            assertTrue(ConnectionResultNotes.statusRowShowsDetail(r))
        }
    }

    @Test
    fun reachableButUntestedKeyShowsDetailWithoutCaveat() {
        val r = ready(VerificationState.PASS, VerificationState.UNKNOWN, "Reachable.")
        assertEquals(listOf("Reachable."), ConnectionResultNotes.of(r))
    }

    @Test
    fun theTestHintIsNotRepeated() {
        val notes = ConnectionResultNotes.of(
            ready(VerificationState.PASS, VerificationState.PASS, "Key accepted. Send a message to test a reply.")
        )
        assertEquals(
            listOf("Key accepted. Send a message to test a reply.", "This checks access, not your remaining quota."),
            notes
        )
    }
}
