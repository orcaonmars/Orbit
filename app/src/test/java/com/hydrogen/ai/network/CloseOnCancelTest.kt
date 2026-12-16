package com.hydrogen.ai.network

import java.io.Closeable
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The guard behind [withCancellableCloseables]: it closes what was opened on Stop, and nothing on a normal finish. */
class CloseOnCancelTest {

    private class Tracked : Closeable {
        val closes = AtomicInteger(0)
        val closedLatch = CountDownLatch(1)

        override fun close() {
            closes.incrementAndGet()
            closedLatch.countDown()
        }

        fun awaitClosed(): Boolean = closedLatch.await(5, TimeUnit.SECONDS)
    }

    private class Exploding : Closeable {
        override fun close() {
            throw IOException("close failed")
        }
    }

    /** Close work runs on an IO thread; give any wrongly scheduled close a chance to show up before checking. */
    private fun settle() = Thread.sleep(300)

    @Test
    fun cancellingTheJobClosesEveryRegisteredResource() {
        val job = Job()
        val guard = CloseOnCancel(job)
        val first = Tracked()
        val second = Tracked()
        guard.register(first)
        guard.register(second)

        job.cancel()

        assertTrue(first.awaitClosed())
        assertTrue(second.awaitClosed())
        guard.dispose()
    }

    @Test
    fun aResourceThatFailsToCloseDoesNotKeepTheOthersOpen() {
        val job = Job()
        val guard = CloseOnCancel(job)
        val after = Tracked()
        guard.register(Exploding())
        guard.register(after)

        job.cancel()

        assertTrue(after.awaitClosed())
        guard.dispose()
    }

    @Test
    fun aGuardMadeForAnAlreadyCancelledJobClosesWhatIsRegisteredLater() {
        val job = Job()
        job.cancel()
        val guard = CloseOnCancel(job)
        val late = Tracked()

        guard.register(late)

        assertTrue(late.awaitClosed())
        guard.dispose()
    }

    @Test
    fun nothingIsClosedWhileTheJobIsStillActive() {
        val job = Job()
        val guard = CloseOnCancel(job)
        val resource = Tracked()
        guard.register(resource)

        settle()

        assertEquals(0, resource.closes.get())
        guard.dispose()
        job.cancel()
    }

    @Test
    fun aDisposedGuardIgnoresALaterCancellation() {
        val job = Job()
        val guard = CloseOnCancel(job)
        val resource = Tracked()
        guard.register(resource)

        guard.dispose()
        job.cancel()
        settle()

        assertEquals(0, resource.closes.get())
    }

    @Test
    fun aGuardWithoutAJobNeverCloses() {
        val guard = CloseOnCancel(null)
        val resource = Tracked()
        guard.register(resource)
        guard.dispose()

        settle()

        assertEquals(0, resource.closes.get())
    }

    @Test
    fun aNormalFinishReturnsTheValueAndLeavesResourcesOpenEvenIfTheCallerIsStoppedLater() = runBlocking {
        val resource = Tracked()
        val finished = CompletableDeferred<Int>()
        val job = launch(Dispatchers.Default) {
            val value = withCancellableCloseables { register ->
                register(resource)
                42
            }
            finished.complete(value)
            // Stay alive so the test can stop the caller after the block is done.
            CompletableDeferred<Unit>().await()
        }

        assertEquals(42, withTimeout(5_000) { finished.await() })
        withTimeout(5_000) {
            job.cancel()
            job.join()
        }
        settle()

        assertEquals(0, resource.closes.get())
    }

    @Test
    fun anIOExceptionAfterStopBecomesACancellationThatKeepsTheOriginalCause() = runBlocking {
        val original = IOException("Socket closed")
        var outcome: Throwable? = null
        val job = launch(Dispatchers.Default) {
            try {
                withCancellableCloseables<Unit> {
                    coroutineContext[Job]!!.cancel()
                    throw original
                }
            } catch (t: Throwable) {
                outcome = t
                throw t
            }
        }
        withTimeout(5_000) { job.join() }

        val caught = outcome
        assertTrue("expected CancellationException, got $caught", caught is CancellationException)
        assertSame(original, caught!!.cause)
    }

    @Test
    fun stopWhileFinishingCannotReturnALateResult() = runBlocking {
        var returned = false
        val job = launch {
            withCancellableCloseables {
                coroutineContext[Job]!!.cancel()
                42
            }
            returned = true
        }
        job.join()
        assertTrue(job.isCancelled)
        assertFalse(returned)
    }

    @Test
    fun anAlreadyStoppedCallerNeverRunsTheBlock() = runBlocking {
        var ran = false
        var outcome: Throwable? = null
        val job = launch(Dispatchers.Default) {
            coroutineContext[Job]!!.cancel()
            try {
                withCancellableCloseables { ran = true }
            } catch (t: Throwable) {
                outcome = t
                throw t
            }
        }
        withTimeout(5_000) { job.join() }

        assertFalse(ran)
        assertTrue("expected CancellationException, got $outcome", outcome is CancellationException)
    }

    @Test
    fun aNonIOFailureIsRethrownUnchanged() = runBlocking {
        val original = IllegalStateException("bad state")
        var outcome: Throwable? = null
        try {
            withCancellableCloseables<Unit> { throw original }
        } catch (t: Throwable) {
            outcome = t
        }
        assertSame(original, outcome)
    }
}
