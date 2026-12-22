package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ProviderCapabilityFixtures.OneByteInput
import com.hydrogen.ai.network.ProviderCapabilityFixtures.Wire
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Android client contracts. This suite does not establish a live model's capabilities. */
class ProviderCapabilityContractTest {
    private val fixtures = ProviderCapabilityFixtures
    private val request = ChatDispatchRequest("capabilities", fixtures.model, emptyList(), emptyList())

    private suspend fun read(
        wire: Wire, input: OneByteInput, onDelta: suspend (StreamDelta) -> Unit,
    ): ChatDispatchResult = when (wire) {
        Wire.MESSAGES -> HttpAnthropicMessagesBackend.readEventStream(input, null, onDelta)
            .toResult(200, fixtures.model, usedVision = false, wasStreamed = true, service = null)
        Wire.COMPLETIONS, Wire.GENERATE -> SseStreamReader.handleSuccessBody(
            code = 200,
            contentType = "text/event-stream",
            openBody = { input },
            useStream = true,
            model = fixtures.model,
            usedVision = false,
            sourceLayer = "fixture",
            onStreamDelta = onDelta,
            route = wire.route,
        )
    }

    @Test fun everySettingsPresetHasAnExplicitFixtureRoute() {
        assertEquals(ProviderPreset.entries.toSet(), fixtures.routes.keys)
        for ((preset, wire) in fixtures.routes) assertEquals(preset.name, wire.route, preset.route)
    }

    @Test fun everyPresetStreamsSplitUtf8AndDistinguishesFinalUsageFromNoReceipt() = runTest {
        for ((preset, expected) in fixtures.routes) for (reportsUsage in listOf(true, false)) {
            val input = fixtures.completion(expected, reportsUsage)
            val calls = mutableListOf<Wire>()
            fun backend(wire: Wire): ChatBackend = object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                    error("The contract never contacts a model server")

                override suspend fun sendChat(
                    request: ChatDispatchRequest,
                    config: RelayConfig,
                    bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit,
                ): ChatDispatchResult {
                    calls += wire
                    assertEquals(preset.name, expected.route, config.route)
                    assertEquals(preset.name, null, bearerToken)
                    assertEquals(preset.name, fixtures.model, request.modelId)
                    return read(wire, input, onStreamDelta)
                }
            }
            val router = RoutingChatBackend(backend(Wire.COMPLETIONS), backend(Wire.GENERATE), backend(Wire.MESSAGES)) {
                error("A successful synthetic response must not retry")
            }
            val seen = mutableListOf<String>()
            val config = RelayConfig(route = preset.route, baseUrl = "https://fixture.invalid", modelId = fixtures.model)
            val result = router.sendChat(request, config, null) { if (it.textDelta.isNotEmpty()) seen += it.textDelta }
            assertTrue(preset.name, result is ChatDispatchResult.Success)
            val reply = result as ChatDispatchResult.Success
            assertEquals(preset.name, listOf(expected), calls)
            assertEquals(preset.name, listOf(fixtures.first, fixtures.second), seen)
            assertEquals(preset.name, fixtures.first + fixtures.second, reply.assistantText)
            assertTrue(preset.name, reply.wasStreamed && input.closed)
            assertEquals(preset.name, if (reportsUsage) TokenUsage(9, 4) else null, reply.usage)
        }
    }

    @Test fun eachWireClosesItsInputOnStopWithoutCompletingOrEmittingLateText() = runTest {
        for (wire in Wire.entries) {
            val input = fixtures.completion(wire, reportsUsage = true)
            val seen = mutableListOf<String>()
            var completed = false
            val job = launch {
                read(wire, input) { delta ->
                    if (delta.textDelta.isNotEmpty()) {
                        seen += delta.textDelta
                        currentCoroutineContext().cancel()
                    }
                }
                completed = true
            }
            job.join()
            assertTrue(wire.name, job.isCancelled && input.closed)
            assertFalse(wire.name, completed)
            assertEquals(wire.name, listOf(fixtures.first), seen)
        }
    }

    @Test fun eachWireKeepsTheDeliveredPrefixAndReportsAnInBandRateLimit() = runTest {
        for (wire in Wire.entries) {
            val input = fixtures.rateLimitAfterText(wire)
            val seen = mutableListOf<String>()
            val result = read(wire, input) { if (it.textDelta.isNotEmpty()) seen += it.textDelta }
            assertTrue(wire.name, result is ChatDispatchResult.Failure)
            val error = (result as ChatDispatchResult.Failure).error
            assertEquals(wire.name, 429, error.httpStatus)
            assertEquals(wire.name, ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429, error.category)
            assertEquals(wire.name, if (wire == Wire.GENERATE) 3 else null, error.retryAfterSeconds)
            assertEquals(wire.name, listOf(fixtures.first), seen)
            assertTrue(wire.name, input.closed)
        }
    }
}
