package com.hydrogen.ai.data

import com.hydrogen.ai.model.RelayConfig
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Independent adversarial coverage for deletion sequencing and recovery. Uses synthetic data only. */
class CredentialPrivacyRecoveryReviewTest {
    private val config = RelayConfig(baseUrl = "https://api.openai.com", modelId = "synthetic")

    @Test fun overlapping_wipe_cannot_release_the_first_wipes_fence() = runTest {
        val memory = InMemoryRelayCredentialStore()
        val backing = InMemoryRelayCredentialStore()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var diskCalls = 0
        val disk = object : RelayCredentialStore by backing {
            override suspend fun clearAllTokensForPrivacy() {
                diskCalls++
                entered.complete(Unit)
                release.await()
                backing.clearAllTokens()
            }
        }
        val store = CompositeRelayCredentialStore(memory, disk, persistEnabled = true)
        store.setToken(config, "synthetic-before-wipe")
        val first = launch { store.clearAllTokensForPrivacy() }
        entered.await()
        val secondFailure = try {
            store.clearAllTokensForPrivacy()
            null
        } catch (error: IllegalStateException) { error }
        assertTrue(secondFailure is IllegalStateException)
        assertEquals(1, diskCalls)
        store.persistEnabled = true
        store.setToken(config, "synthetic-during-wipe")
        assertFalse(store.persistEnabled)
        assertNull(store.getToken(config))
        assertNull(memory.getToken(config))
        release.complete(Unit)
        first.join()
        assertNull(backing.getToken(config))
        store.persistEnabled = true
        store.setToken(config, "synthetic-after-wipe")
        assertEquals("synthetic-after-wipe", backing.getToken(config))
    }

    @Test fun all_cleanup_steps_run_and_distinct_failures_are_preserved_before_retry() = runTest {
        val memoryBacking = InMemoryRelayCredentialStore()
        val diskBacking = InMemoryRelayCredentialStore()
        val firstMemoryFailure = IOException("synthetic first memory failure")
        val diskFailure = IOException("synthetic disk failure")
        val finalMemoryFailure = IOException("synthetic final memory failure")
        var failing = true
        var memoryCalls = 0
        var diskCalls = 0
        val memory = object : RelayCredentialStore by memoryBacking {
            override fun clearAllTokens() {
                memoryCalls++
                if (failing) throw if (memoryCalls == 1) firstMemoryFailure else finalMemoryFailure
                memoryBacking.clearAllTokens()
            }
        }
        val disk = object : RelayCredentialStore by diskBacking {
            override suspend fun clearAllTokensForPrivacy() {
                diskCalls++
                if (failing) throw diskFailure
                diskBacking.clearAllTokens()
            }
        }
        val store = CompositeRelayCredentialStore(memory, disk, persistEnabled = true)
        store.setToken(config, "synthetic-before-failure")
        val failure = try { store.clearAllTokensForPrivacy(); null }
            catch (error: IOException) { error }
        assertSame(firstMemoryFailure, failure)
        assertEquals(listOf(diskFailure, finalMemoryFailure), failure!!.suppressed.toList())
        assertEquals(2, memoryCalls)
        assertEquals(1, diskCalls)
        assertEquals("synthetic-before-failure", diskBacking.getToken(config))
        store.persistEnabled = true
        store.setToken(config, "synthetic-blocked")
        store.setBackupTokens(config, listOf("synthetic-blocked-backup"))
        assertFalse(store.persistEnabled)
        assertNull(store.getToken(config))
        assertTrue(store.getBackupTokens(config).isEmpty())
        assertEquals("synthetic-before-failure", diskBacking.getToken(config))
        failing = false
        store.clearAllTokensForPrivacy()
        assertEquals(4, memoryCalls)
        assertEquals(2, diskCalls)
        assertNull(memoryBacking.getToken(config))
        assertNull(diskBacking.getToken(config))
        store.persistEnabled = true
        store.setToken(config, "synthetic-after-retry")
        assertEquals("synthetic-after-retry", diskBacking.getToken(config))
    }
}
