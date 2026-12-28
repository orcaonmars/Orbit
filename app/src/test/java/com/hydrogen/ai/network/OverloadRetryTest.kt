package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
/** A provider that is busy before replying is asked once more; one that fails mid-reply never is. */
class OverloadRetryTest {

    /** Plays one scripted reply per send, the way an HTTP backend would turn the server's answer into a result. */
    private class ScriptedTransport(private vararg val replies: suspend (suspend (StreamDelta) -> Unit) -> ChatDispatchResult) :
        ChatBackend {
        var sends = 0
        override suspend fun checkHealth(config: RelayConfig, bearerToken: String?): RelayHealthResult =
            RelayHealthResult.Reachable(authenticated = true, detail = "ok")
        override suspend fun sendChat(
            request: ChatDispatchRequest,
            config: RelayConfig,
            bearerToken: String?,
            onStreamDelta: suspend (StreamDelta) -> Unit
        ): ChatDispatchResult = replies[sends++](onStreamDelta)
    }

    private fun httpFailure(status: Int, body: String, retryAfter: String?) = ChatDispatchResult.Failure(
        RelayErrorClassifier.classifyHttpError(status, body, retryAfter, ProviderRoute.ANTHROPIC_MESSAGES, "Anthropic")
    )

    private val overloaded = """{"type":"error","error":{"type":"overloaded_error","message":"Overloaded"}}"""
    private val rateLimited = """{"error":{"type":"rate_limit_error","message":"Rate limit: too many requests per minute"}}"""
    private val request = ChatDispatchRequest(correlationId = "c1", messages = emptyList(), attachments = emptyList())
    private val routes = listOf(ProviderRoute.GEMINI_HYDROGEN_RELAY, ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, ProviderRoute.ANTHROPIC_MESSAGES)

    @Test
    fun aRateLimitBeforeOutputIsRetriedOnceAfterRetryAfterOnEveryRoute() = runTest {
        for (route in routes) {
            val transport = ScriptedTransport(
                { httpFailure(429, rateLimited, "3") },
                { deltas ->
                    deltas(StreamDelta(textDelta = "Hello"))
                    ChatDispatchResult.Success("Hello", "m", wasStreamed = true)
                }
            )
            val waits = mutableListOf<Long>()
            val shown = mutableListOf<String>()
            val notices = mutableListOf<String>()
            val router = RoutingChatBackend(transport, transport, transport) { waits += it }
            val result = router.sendChat(request, RelayConfig(route = route), "key") { delta ->
                delta.notice?.let { notices += it } ?: run { shown += delta.textDelta }
            }

            assertTrue(route.name, result is ChatDispatchResult.Success)
            assertEquals(route.name, 2, transport.sends)
            assertEquals(route.name, listOf(3_000L), waits)
            assertEquals(route.name, listOf("Hello"), shown)
            // The quiet wait is explained in place of Thinking, never added to the reply.
            assertEquals(route.name, listOf("The provider is busy. Trying again in 3 seconds."), notices)
        }
    }

    @Test
    fun noRetryAfterHeaderWaitsTwoSecondsAndASecondFailureIsReturned() = runTest {
        val transport = ScriptedTransport(
            { httpFailure(529, overloaded, null) },
            { httpFailure(529, overloaded, null) }
        )
        val waits = mutableListOf<Long>()
        val router = RoutingChatBackend(transport, transport, transport) { waits += it }
        val result = router.sendChat(request, RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES), "key") { }

        val failure = result as ChatDispatchResult.Failure
        assertEquals(2, transport.sends)
        assertEquals(listOf(2_000L), waits)
        assertEquals(ProviderErrorCategory.OVERLOADED, failure.error.category)
        assertTrue(failure.error.technicalDetail, failure.error.technicalDetail.contains("Retried once after 2s."))
    }

    @Test
    fun aFailureAfterPartialOutputIsNeverRetried() = runTest {
        val transport = ScriptedTransport(
            { deltas ->
                deltas(StreamDelta(textDelta = "The first half"))
                httpFailure(529, overloaded, "1")
            },
            { error("a second request must not be sent") }
        )
        val waits = mutableListOf<Long>()
        val shown = mutableListOf<String>()
        val router = RoutingChatBackend(transport, transport, transport) { waits += it }
        val result = router.sendChat(request, RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES), "key") {
            shown += it.textDelta
        }

        assertTrue(result is ChatDispatchResult.Failure)
        assertEquals(1, transport.sends)
        assertTrue(waits.isEmpty())
        assertEquals(listOf("The first half"), shown)
    }

    @Test
    fun aWaitLongerThanTwentySecondsIsShownInsteadOfRetried() = runTest {
        val transport = ScriptedTransport(
            { httpFailure(529, overloaded, "120") },
            { error("a second request must not be sent") }
        )
        val waits = mutableListOf<Long>()
        val router = RoutingChatBackend(transport, transport, transport) { waits += it }
        val failure = router.sendChat(request, RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES), "key") { }
            as ChatDispatchResult.Failure

        assertEquals(1, transport.sends)
        assertTrue(waits.isEmpty())
        assertEquals(120, failure.error.retryAfterSeconds)
        assertTrue(failure.error.userMessage, failure.error.userMessage.contains("wait about 2 minutes"))
    }

    @Test
    fun stopDuringTheWaitSendsNothingMore() = runTest {
        val transport = ScriptedTransport(
            { httpFailure(503, """{"error":{"message":"high demand"}}""", "10") },
            { error("a second request must not be sent") }
        )
        val router = RoutingChatBackend(transport, transport, transport)   // the real, cancellable delay
        val job = launch { router.sendChat(request, RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES), "key") { } }
        runCurrent()
        advanceTimeBy(5_000)
        job.cancel()
        advanceUntilIdle()

        assertTrue(job.isCancelled)
        assertEquals(1, transport.sends)
    }

    @Test
    fun aStreamThatNeverFinishesIsCancelledWithoutReplayingItsOutput() = runTest {
        for (route in routes) {
            var closed = false
            val transport = ScriptedTransport({ emit ->
                try {
                    emit(StreamDelta("Partial answer"))
                    // A heartbeat can keep a socket alive indefinitely without completing a reply.
                    repeat(40) { delay(30_000) }
                    ChatDispatchResult.Success("Too late", "m")
                } finally {
                    closed = true
                    // A buffered callback may run synchronously as the cancelled connection closes.
                    emit(StreamDelta("Expired output"))
                }
            })
            val output = mutableListOf<String>()
            val result = RoutingChatBackend(transport, transport, transport).sendChat(
                request, RelayConfig(route = route), null
            ) { output += it.textDelta }
            assertTrue(route.name, closed)
            assertEquals(listOf("Partial answer"), output)
            assertEquals(1, transport.sends)
            val failure = result as ChatDispatchResult.Failure
            assertEquals(ProviderErrorCategory.NETWORK_TIMEOUT, failure.error.category)
            assertTrue(failure.error.userMessage.contains("Try again"))
        }
    }

    @Test
    fun aLongReplyThatKeepsStreamingIsNotCutOff() = runTest {
        val transport = ScriptedTransport({ emit ->
            // Fifteen minutes of steady thinking and text, longer than the idle limit.
            repeat(15) { minute ->
                delay(60_000)
                emit(if (minute % 2 == 0) StreamDelta(thinkingDelta = "step $minute") else StreamDelta("part $minute "))
            }
            ChatDispatchResult.Success("Done", "m")
        })
        val result = RoutingChatBackend(transport, transport, transport).sendChat(request, RelayConfig(), null) { }
        assertTrue(result is ChatDispatchResult.Success)
        assertEquals(1, transport.sends)
    }

    @Test
    fun aReplyThatOnlyTricklesStillEndsAtTheCeiling() = runTest {
        var closed = false
        val transport = ScriptedTransport({ emit ->
            try {
                // One character a minute for far longer than the ceiling.
                repeat(1_000) { delay(60_000); emit(StreamDelta(".")) }
                ChatDispatchResult.Success("Never", "m")
            } finally {
                closed = true
            }
        })
        val result = RoutingChatBackend(transport, transport, transport).sendChat(request, RelayConfig(), null) { }
        assertTrue(closed)
        assertEquals(ProviderErrorCategory.NETWORK_TIMEOUT, (result as ChatDispatchResult.Failure).error.category)
        assertTrue(testScheduler.currentTime >= CHAT_ATTEMPT_CEILING_MS)
    }

    @Test
    fun stopBeforeTheDeadlineIsStillCancellation() = runTest {
        var closed = false
        val transport = ScriptedTransport({ try { awaitCancellation() } finally { closed = true } })
        val job = launch {
            RoutingChatBackend(transport, transport, transport).sendChat(request, RelayConfig(), null) { }
            error("Stop must not be reported as a timeout")
        }
        runCurrent()
        job.cancel()
        runCurrent()
        assertTrue(closed)
        assertTrue(job.isCancelled)
        assertEquals(1, transport.sends)
    }
}
