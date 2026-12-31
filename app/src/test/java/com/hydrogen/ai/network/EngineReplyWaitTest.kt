package com.hydrogen.ai.network

import com.orbit.engine.EngineWire
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EngineReplyWaitTest {
    @Test fun coldLoadAndFirstOutputMayTakeMoreThanTwoMinutes() = runTest {
        for (op in listOf(EngineWire.LOAD, EngineWire.GENERATE)) {
            val result = awaitEngineReply(op, hasOutput = false) { delay(180_000); "ready" }
            assertEquals("ready", result)
        }
    }

    @Test fun coldStartStillExpiresAndUnrelatedRepliesDoNotRestartItsClock() = runTest {
        for (op in listOf(EngineWire.LOAD, EngineWire.GENERATE)) {
            val start = currentTime
            var discarded = 0
            val result = awaitEngineReply<String>(op, hasOutput = false) {
                delay(200_001)
                discarded++
                null
            }
            assertNull(result)
            assertEquals(2, discarded)
            assertEquals(600_000L, currentTime - start)
        }
    }

    @Test fun streamedOutputAndShortCommandsKeepTheTwoMinuteIdleLimit() = runTest {
        for ((op, hasOutput) in listOf(EngineWire.GENERATE to true, EngineWire.METADATA to false,
            EngineWire.COUNT to false, EngineWire.RENDER to false)) {
            val start = currentTime
            assertNull(awaitEngineReply(op, hasOutput) { delay(120_001); "late" })
            assertEquals(120_000L, currentTime - start)
        }
    }

    @Test fun stopAndDisconnectDoNotWaitForTheStartupDeadline() = runTest {
        val waiting = async { awaitEngineReply<Unit>(EngineWire.GENERATE, false) { awaitCancellation() } }
        runCurrent()
        waiting.cancelAndJoin()
        assertTrue(waiting.isCancelled)
        val died = PhoneFailure(PhoneIssue.DIED)
        val error = runCatching { awaitEngineReply<Unit>(EngineWire.LOAD, false) { throw died } }.exceptionOrNull()
        assertSame(died, error)
        assertEquals(0L, currentTime)
    }
}
