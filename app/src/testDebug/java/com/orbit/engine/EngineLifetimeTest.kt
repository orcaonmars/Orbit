package com.orbit.engine

import java.util.ArrayDeque
import java.util.concurrent.Executor
import org.junit.Assert.*
import org.junit.Test

class EngineLifetimeTest {
    private val queue = ArrayDeque<Runnable>()
    private val seen = mutableListOf<String>()
    private val runtime = EngineLifetime(Executor { queue.addLast(it) },
        { seen += "cancel" }, { seen += "unload" })
    private fun next() { queue.removeFirst().run() }

    @Test fun cancelUnbindAndImmediatelyBindAgainSerializesNativeCleanup() {
        val before = runtime.open()
        assertEquals(EngineLifetime.Submission.ACCEPTED, runtime.submit(before, 1, "old-peer") { old ->
            assertTrue(runtime.begin(old) { seen += "old-reset" })
            seen += "old-work"
            // Simulate a cancellation while a native call is still running. The service is recreated
            // immediately in the same process; the old executor's cleanup has not executed yet.
            runtime.cancel(before, 1, "other-peer")
            assertTrue(runtime.canReply(old))
            runtime.cancel(before, 1, "old-peer")
            runtime.retire(before)
            val after = runtime.open()
            assertFalse(runtime.canReply(old))
            assertEquals(EngineLifetime.Submission.ACCEPTED, runtime.submit(after, 1, "new-peer") { fresh ->
                assertTrue(runtime.begin(fresh) { seen += "new-reset" })
                // Stale destroy, old binding, and a different peer with the same request ID.
                runtime.retire(before)
                runtime.cancel(before, 1, "old-peer")
                runtime.cancel(after, 1, "old-peer")
                assertTrue(runtime.canReply(fresh))
                seen += "new-work"
                assertFalse(runtime.finish(fresh))
            })
            assertEquals(EngineLifetime.Submission.RETIRED, runtime.submit(before, 2, "old-peer") { fail("Retired operation") })
            assertTrue(runtime.finish(old))
            seen += "old-finished"
        })
        next()
        assertEquals(listOf("old-reset", "old-work", "cancel", "old-finished"), seen)
        next()
        assertEquals("unload", seen.last())
        next()
        assertEquals(listOf("old-reset", "old-work", "cancel", "old-finished", "unload", "new-reset", "new-work"), seen)
        assertTrue(queue.isEmpty())
    }

    @Test fun queuedWorkFromRetiredBindingNeverResetsOrTouchesNativeRuntime() {
        val before = runtime.open()
        runtime.submit(before, 1, "peer") { old ->
            assertFalse(runtime.begin(old) { fail("Old queued request touched native runtime") })
            assertTrue(runtime.finish(old))
        }
        runtime.retire(before)
        val after = runtime.open()
        assertEquals(EngineLifetime.Submission.ACCEPTED, runtime.submit(after, 1, "peer") { fresh ->
            assertTrue(runtime.begin(fresh) { seen += "new-reset" })
            assertFalse(runtime.finish(fresh))
        })
        next(); next(); next()
        assertEquals(listOf("unload", "new-reset"), seen)
    }

    @Test fun oneBindingStillRejectsOverlappingWorkAndCancelMatchesItsOwnId() {
        val lease = runtime.open()
        runtime.submit(lease, 7, "peer") { job ->
            assertTrue(runtime.begin(job) { seen += "reset" })
            runtime.cancel(lease, 8, "peer")
            assertTrue(runtime.canReply(job))
            runtime.cancel(lease, 7, "wrong-peer")
            assertTrue(runtime.canReply(job))
            runtime.cancel(lease, 7, "peer")
            assertTrue(runtime.finish(job))
        }
        assertEquals(EngineLifetime.Submission.BUSY, runtime.submit(lease, 8, "peer") { fail("Parallel operation") })
        next()
        assertEquals(listOf("reset", "cancel"), seen)
    }
}
