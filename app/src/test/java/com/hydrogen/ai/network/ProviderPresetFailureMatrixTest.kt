package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Exercises the shared dispatch/retry path for each actual Settings preset. No URLs are opened. */
class ProviderPresetFailureMatrixTest {
    private val request = ChatDispatchRequest("demo", "demo", emptyList(), emptyList())

    private class Trace(
        private val route: ProviderRoute,
        private val reply: suspend (Int, RelayConfig, suspend (StreamDelta) -> Unit) -> ChatDispatchResult
    ) : ChatBackend {
        var calls = 0
        override suspend fun checkHealth(config: RelayConfig, bearerToken: String?): RelayHealthResult = error("No health checks")
        override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
            onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
            assertEquals(route, config.route)
            assertEquals(null, bearerToken)
            return reply(++calls, config, onStreamDelta)
        }
    }

    private suspend fun check(
        preset: ProviderPreset, expectedCalls: Int,
        reply: suspend (Int, RelayConfig, suspend (StreamDelta) -> Unit) -> ChatDispatchResult
    ): Pair<ChatDispatchResult, List<String>> {
        val routes = listOf(ProviderRoute.GEMINI_HYDROGEN_RELAY, ProviderRoute.GOOGLE_AI_STUDIO_DIRECT,
            ProviderRoute.ANTHROPIC_MESSAGES).map { Trace(it, reply) }
        val router = RoutingChatBackend(routes[0], routes[1], routes[2]) { }
        val config = RelayConfig(route = preset.route, baseUrl = preset.defaultBaseUrl.ifBlank { "https://fixture.invalid" }, modelId = "demo")
        val output = mutableListOf<String>()
        val result = router.sendChat(request, config, null) { if (it.textDelta.isNotEmpty()) output += it.textDelta }
        assertEquals(preset.name, expectedCalls, routes.sumOf { it.calls })
        return result to output
    }

    @Test fun eachPresetExplainsDeniedOverloadedAndTimedOutRequests() = runTest {
        for (preset in ProviderPreset.entries) {
            val (unauthorized, _) = check(preset, 1) { _, config, _ ->
                ChatDispatchResult.Failure(RelayErrorClassifier.classifyHttpError(401, "{}", route = config.route))
            }
            assertTrue(preset.name, (unauthorized as ChatDispatchResult.Failure).error.category in setOf(
                ProviderErrorCategory.UNAUTHORIZED_RELAY_401, ProviderErrorCategory.UNAUTHORIZED_UPSTREAM_401))
            val (busy, _) = check(preset, 2) { _, config, _ ->
                ChatDispatchResult.Failure(RelayErrorClassifier.classifyHttpError(503, "{}", "1", config.route))
            }
            assertEquals(preset.name, 503, (busy as ChatDispatchResult.Failure).error.httpStatus)
            val (timeout, _) = check(preset, 1) { _, config, _ ->
                ChatDispatchResult.Failure(NetworkErrorClassifier.classify(SocketTimeoutException(), config.effectiveBaseUrl, null))
            }
            assertEquals(preset.name, NetworkErrorClassifier.TIMEOUT, (timeout as ChatDispatchResult.Failure).error.sourceLayer)
        }
    }

    @Test fun eachPresetRetriesABeforeTextLimitButNotAPartialReplyWhenTheNetworkChanges() = runTest {
        for (preset in ProviderPreset.entries) {
            val (recovered, once) = check(preset, 2) { attempt, config, emit ->
                if (attempt == 1) ChatDispatchResult.Failure(RelayErrorClassifier.classifyHttpError(
                    429, """{"error":"rate limit"}""", "1", config.route))
                else {
                    emit(StreamDelta(textDelta = "收到 🌙"))
                    ChatDispatchResult.Success("收到 🌙", "demo")
                }
            }
            assertTrue(preset.name, recovered is ChatDispatchResult.Success)
            assertEquals(preset.name, listOf("收到 🌙"), once)
            val (dropped, partial) = check(preset, 1) { _, config, emit ->
                emit(StreamDelta(textDelta = "第一段 🌙"))
                ChatDispatchResult.Failure(NetworkErrorClassifier.classify(NoRouteToHostException(), config.effectiveBaseUrl, null))
            }
            assertEquals(preset.name, NetworkErrorClassifier.UNREACHABLE, (dropped as ChatDispatchResult.Failure).error.sourceLayer)
            assertEquals(preset.name, listOf("第一段 🌙"), partial)
        }
    }
}
