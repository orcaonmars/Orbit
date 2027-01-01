package com.hydrogen.ai.network

import com.hydrogen.ai.model.LocalServerPresets
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// Socket read timeouts alone don't bound a stream of keep-alive events or an upload. An attempt ends after
// ten minutes without new output, so a long reply that keeps streaming isn't cut off, and after an hour in any case.
internal const val CHAT_IDLE_LIMIT_MS = 10 * 60 * 1_000L
internal const val CHAT_ATTEMPT_CEILING_MS = 60 * 60 * 1_000L

private fun StreamDelta.showsProgress() = textDelta.isNotEmpty() || thinkingDelta.isNotEmpty() || toolCalls.isNotEmpty()

/** Runs [block] until it returns. Null when it goes [idleMs] without calling progress, or runs past [ceilingMs]. */
internal suspend fun <T : Any> withProgressTimeoutOrNull(
    idleMs: Long,
    ceilingMs: Long,
    block: suspend (progress: () -> Unit) -> T
): T? = withTimeoutOrNull(ceilingMs) {
    coroutineScope {
        val ticks = AtomicLong()
        var idle = false
        val work = async { block { ticks.incrementAndGet() } }
        val watchdog = launch {
            val step = idleMs / 10
            var seen = ticks.get()
            var quiet = 0L
            while (true) {
                delay(step)
                val now = ticks.get()
                if (now != seen) {
                    seen = now
                    quiet = 0
                } else if (++quiet * step >= idleMs) {
                    idle = true
                    work.cancel()
                    return@launch
                }
            }
        }
        try {
            work.await()
        } catch (stopped: CancellationException) {
            // Only the watchdog's own cancellation is a timeout. Stop from the caller stays a cancellation.
            if (idle && isActive) null else throw stopped
        } finally {
            watchdog.cancel()
        }
    }
}

/**
 * Sends each request to the backend for the connection's format: OpenAI-compatible, Google, or Anthropic.
 * Every failure leaving here has the key that was sent hidden, whatever its shape: a failure is kept with its chat,
 * shown under "How to fix" and copied by "Copy details", and a server may echo a key the patterns don't know.
 *
 * A chat the provider turns away as busy or rate-limited (429, 503, 529) before any reply arrives is sent once more
 * after a short wait, on every route alike ([sendWithOverloadRetry], [RetryAfterPolicy]). [retryPause] is the wait.
 * Parts of a large photo set are left to [PhotoBatchReader], which sends a refused part again itself.
 */
class RoutingChatBackend(
    private val relayBackend: ChatBackend,
    private val googleAiStudioBackend: ChatBackend,
    private val anthropicBackend: ChatBackend = HttpAnthropicMessagesBackend(),
    private val localBackend: ChatBackend? = null,
    private val pcBackend: ChatBackend? = null,
    private val retryPause: suspend (millis: Long) -> Unit = { delay(it) }
) : ChatBackend {

    override suspend fun checkHealth(config: RelayConfig, bearerToken: String?): RelayHealthResult {
        val result = when (config.route) {
            ProviderRoute.GEMINI_HYDROGEN_RELAY -> relayBackend.checkHealth(config, bearerToken)
            ProviderRoute.GOOGLE_AI_STUDIO_DIRECT -> googleAiStudioBackend.checkHealth(config, bearerToken)
            ProviderRoute.ANTHROPIC_MESSAGES -> anthropicBackend.checkHealth(config, bearerToken)
            ProviderRoute.LOCAL_OFFLINE -> localBackend?.checkHealth(config, null) ?: RelayHealthResult.Failure(localUnavailableError())
            ProviderRoute.PC_MODEL -> pcBackend?.checkHealth(config, null) ?: RelayHealthResult.Failure(pcUnavailableError())
        }
        return when (result) {
            is RelayHealthResult.Failure -> RelayHealthResult.Failure(result.error.hiding(bearerToken))
            is RelayHealthResult.Reachable -> result.copy(detail = hideKey(result.detail, bearerToken))
        }
    }

    override suspend fun listModels(config: RelayConfig, bearerToken: String?): ModelListResult {
        val result = when (config.route) {
            ProviderRoute.GEMINI_HYDROGEN_RELAY -> relayBackend.listModels(config, bearerToken)
            ProviderRoute.GOOGLE_AI_STUDIO_DIRECT -> googleAiStudioBackend.listModels(config, bearerToken)
            ProviderRoute.ANTHROPIC_MESSAGES -> anthropicBackend.listModels(config, bearerToken)
            ProviderRoute.LOCAL_OFFLINE -> localBackend?.listModels(config, null) ?: ModelListResult.Failure(localUnavailableError().userMessage)
            ProviderRoute.PC_MODEL -> pcBackend?.listModels(config, null) ?: ModelListResult.Failure(pcUnavailableError().userMessage)
        }
        return if (result is ModelListResult.Failure) ModelListResult.Failure(hideKey(result.message, bearerToken)) else result
    }

    override suspend fun sendChat(
        request: ChatDispatchRequest,
        config: RelayConfig,
        bearerToken: String?,
        onStreamDelta: suspend (StreamDelta) -> Unit
    ): ChatDispatchResult {
        val backend = when (config.route) {
            ProviderRoute.GEMINI_HYDROGEN_RELAY -> relayBackend
            ProviderRoute.GOOGLE_AI_STUDIO_DIRECT -> googleAiStudioBackend
            ProviderRoute.ANTHROPIC_MESSAGES -> anthropicBackend
            ProviderRoute.LOCAL_OFFLINE -> return localBackend?.sendChat(request, config, null, onStreamDelta)
                ?: ChatDispatchResult.Failure(localUnavailableError())
            ProviderRoute.PC_MODEL -> pcBackend ?: return ChatDispatchResult.Failure(pcUnavailableError())
        }
        val result = run {
            val ownServer = config.route == ProviderRoute.PC_MODEL ||
                (config.route == ProviderRoute.GEMINI_HYDROGEN_RELAY && LocalServerPresets.isPrivateServer(config.effectiveBaseUrl))
            sendWithOverloadRetry(onStreamDelta, retryPause, ownServer, request.resendWhenBusy) { deltas ->
                // Each attempt (including a photo round) has its own limits. A parent cancellation
                // is still Stop, not a timeout; the transport's cancellation handler closes the socket.
                val steps = RequestSteps()
                withProgressTimeoutOrNull(CHAT_IDLE_LIMIT_MS, CHAT_ATTEMPT_CEILING_MS) { progress ->
                    withContext(steps) {
                        val attempt = currentCoroutineContext()
                        backend.sendChat(request, config, bearerToken) { delta ->
                            // A buffered callback can arrive while the expired socket is closing.
                            if (attempt.isActive) {
                                if (delta.showsProgress()) progress()
                                if (delta.carriesOutput()) steps.wrote = true
                                deltas(delta)
                            }
                        }
                    }
                } ?: ChatDispatchResult.Failure(ProviderError(
                    category = ProviderErrorCategory.NETWORK_TIMEOUT,
                    userMessage = "The provider took too long to finish. Tap Try again or try a smaller model.",
                    sourceLayer = NetworkErrorClassifier.TIMEOUT,
                    lastStep = steps.last
                ), unsafeToRepeat = false, mayBeCharged = steps.mayBeCharged())
            }
        }
        return if (result is ChatDispatchResult.Failure) result.copy(error = result.error.hiding(bearerToken)) else result
    }

    private fun ProviderError.hiding(key: String?): ProviderError {
        if (key.isNullOrBlank()) return this
        return copy(
            userMessage = hideKey(userMessage, key),
            technicalDetail = SecretRedactor.redact(technicalDetail, listOf(key)),
            sourceLayer = hideKey(sourceLayer, key)
        )
    }

    // Always return the scrubbed text, including when a pattern and the sent value
    // produce exactly the same replacement.
    private fun hideKey(text: String, key: String?): String =
        if (key.isNullOrBlank()) text else SecretRedactor.redact(text, listOf(key))

    private fun pcUnavailableError(): ProviderError = ProviderError(
        category = ProviderErrorCategory.UNSUPPORTED_CAPABILITY,
        userMessage = "Models on your PC can't be used here. Pick another model.",
        sourceLayer = ProviderError.PC_LINK
    )

    private fun localUnavailableError(): ProviderError = ProviderError(
        category = ProviderErrorCategory.UNSUPPORTED_CAPABILITY,
        userMessage = "The on-device model isn't installed yet. Pick another way to run your AI in Set up.",
        sourceLayer = "local_model"
    )
}
