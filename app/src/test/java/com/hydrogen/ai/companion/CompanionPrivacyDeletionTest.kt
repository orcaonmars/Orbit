package com.hydrogen.ai.companion

import java.io.IOException
import java.security.KeyStoreException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionPrivacyDeletionTest {
    private fun failureOf(block: () -> Unit): Exception? = try { block(); null }
        catch (error: Exception) { error }

    @Test fun privacy_clear_revokes_key_before_removing_encrypted_session() {
        val calls = mutableListOf<String>()
        clearCompanionSessionForPrivacy(
            revokeKey = { calls += "key" },
            clearPreferences = { calls += "preferences"; true }
        )
        assertEquals(listOf("key", "preferences"), calls)
    }

    @Test fun key_revocation_failure_is_reported_after_preferences_are_still_removed() {
        val expected = KeyStoreException("synthetic revocation failure")
        var preferencesAttempted = false
        val failure = failureOf {
            clearCompanionSessionForPrivacy(
                revokeKey = { throw expected },
                clearPreferences = { preferencesAttempted = true; true }
            )
        }
        assertTrue(preferencesAttempted)
        assertSame(expected, failure)
    }

    @Test fun failed_preference_commit_does_not_skip_key_revocation() {
        var keyRevoked = false
        val failure = failureOf {
            clearCompanionSessionForPrivacy(
                revokeKey = { keyRevoked = true }, clearPreferences = { false }
            )
        }
        assertTrue(keyRevoked)
        assertTrue(failure is IOException)
    }

    @Test fun independent_key_and_preference_failures_are_both_preserved() {
        val keyFailure = KeyStoreException("synthetic key failure")
        val preferenceFailure = SecurityException("synthetic preference failure")
        val failure = failureOf {
            clearCompanionSessionForPrivacy(
                revokeKey = { throw keyFailure }, clearPreferences = { throw preferenceFailure }
            )
        }
        assertSame(keyFailure, failure)
        assertEquals(listOf(preferenceFailure), failure!!.suppressed.toList())
    }

    @Test fun repeated_identical_failure_is_not_self_suppressed() {
        val expected = SecurityException("synthetic shared service failure")
        val failure = failureOf {
            clearCompanionSessionForPrivacy(
                revokeKey = { throw expected }, clearPreferences = { throw expected }
            )
        }
        assertSame(expected, failure)
        assertTrue(failure!!.suppressed.isEmpty())
    }
}
