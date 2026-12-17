package com.hydrogen.ai.companion

import android.content.Context
import android.content.SharedPreferences
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PairingWritesTest {
    private val prefs get() = RuntimeEnvironment.getApplication()
        .getSharedPreferences("pairing-receipts", Context.MODE_PRIVATE)

    // Only non-sensitive display metadata: simulate a negative receipt *after* cache mutation.
    private fun record(name: String, afterWrite: () -> Boolean = { true }): PairingRecord {
        val real = prefs
        val wrapped = object : SharedPreferences by real {
            override fun edit(): SharedPreferences.Editor {
                val editor = real.edit()
                return object : SharedPreferences.Editor by editor {
                    override fun commit() = editor.commit() && afterWrite()
                }
            }
        }
        return PairingRecord(wrapped, mapOf("device" to name, "time" to 2L, "new" to "field"))
    }

    @Test fun negativeReceiptRestoresPriorValuesAndAbsencesBeforePropagatingFailure() = runBlocking {
        val caller = Thread.currentThread()
        check(prefs.edit().putString("device", "old").putLong("time", 1L).putString("other", "keep").commit())
        val before = prefs.all
        var writes = 0
        val failure = runCatching {
            PairingWrites().replace(
                prepare = { record("candidate") {
                    assertNotSame(caller, Thread.currentThread())
                    ++writes != 1
                } },
                clear = { error("Unexpected forget") },
                publish = { error("Published without a receipt") }
            )
        }.exceptionOrNull()
        assertTrue(failure is IOException)
        assertEquals(2, writes)
        assertEquals(before, prefs.all)
    }

    @Test fun cancellationDuringCommitRollsBackBeforeAnotherChoiceCanPublish() = runTest {
        val writer = PairingWrites(StandardTestDispatcher(testScheduler))
        check(prefs.edit().putString("device", "old").commit())
        lateinit var first: Job
        var writes = 0
        first = launch {
            writer.replace(
                { record("discard") { if (++writes == 1) first.cancel(); true } },
                { error("Unexpected forget") },
                { error("Published after cancellation") }
            )
        }
        val later = launch {
            assertTrue(writer.replace(
                {
                    assertEquals("old", prefs.getString("device", null))
                    record("selected")
                },
                { error("Unexpected forget") },
                { true }
            ))
        }
        later.join()
        assertTrue(first.isCancelled)
        assertEquals("selected", prefs.getString("device", null))
    }

    @Test fun privacyDeletionQueuesUntilCancelledReplacementHasRolledBack() = runTest {
        val writer = PairingWrites(StandardTestDispatcher(testScheduler))
        check(prefs.edit().putString("device", "old").commit())
        lateinit var pending: Job
        pending = launch {
            writer.replace(
                { record("discard") { pending.cancel(); true } },
                { error("Unexpected forget") },
                { error("Published during privacy deletion") }
            )
        }
        val erase = launch {
            writer.erase {
                assertEquals("old", prefs.getString("device", null))
                check(prefs.edit().clear().commit())
            }
        }
        erase.join()
        assertTrue(pending.isCancelled)
        assertTrue(prefs.all.isEmpty())
    }

    @Test fun refusedPublicationAndForgetDoNotReviveStaleValues() = runBlocking {
        val writer = PairingWrites()
        val caller = Thread.currentThread()
        check(prefs.edit().putString("device", "old").commit())
        val forget = { check(prefs.edit().clear().commit()) }
        assertFalse(writer.replace({ record("stale") }, forget) {
            assertSame(caller, Thread.currentThread())
            assertEquals("stale", prefs.getString("device", null))
            false
        })
        assertEquals("old", prefs.getString("device", null))
        assertFalse(writer.replace(
            { record("discard") { writer.forget(forget); true } }, forget,
            { error("Published after removal") }
        ))
        assertTrue(prefs.all.isEmpty())
    }
}
