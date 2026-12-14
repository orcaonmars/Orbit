package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import kotlinx.coroutines.delay

/**
 * Sends each request to the backend for the connection's format: OpenAI-compatible, Google, or Anthropic.
 * Every failure leaving here has the key that was sent hidden, whatever its shape: a failure is kept with its chat,
 * shown under "How to fix" and copied by "Copy details", and a server may echo a key the patterns don't know.
 *
 * A chat the provider turns away as busy or rate-limited (429, 503, 529) before any reply arrives is sent once more
 * after a short wait, on every route alike ([sendWithOverloadRetry], [RetryAfterPolicy]). [retryPause] is the wait.
 */
class RoutingChatBackend(
    private val relayBackend: ChatBackend,
    private val googleAiStudioBackend: ChatBackend,
    private val anthropicBackend: ChatBackend = HttpAnthropicMessagesBackend(),
    private val retryPause: suspend (millis: Long) -> Unit = { delay(it) }
) : ChatBackend {

    override suspend fun checkHealth(config: RelayConfig, bearerToken: String?): RelayHealthResult {
        val result = when (config.route) {
            ProviderRoute.GEMINI_HYDROGEN_RELAY -> relayBackend.checkHealth(config, bearerToken)
            ProviderRoute.GOOGLE_AI_STUDIO_DIRECT -> googleAiStudioBackend.checkHealth(config, bearerToken)
            ProviderRoute.ANTHROPIC_MESSAGES -> anthropicBackend.checkHealth(config, bearerToken)
            ProviderRoute.LOCAL_OFFLINE -> RelayHealthResult.Failure(localUnavailableError())
        }
        return if (result is RelayHealthResult.Failure) RelayHealthResult.Failure(result.error.hiding(bearerToken)) else result
    }

    override suspend fun listModels(config: RelayConfig, bearerToken: String?): ModelListResult {
        val result = when (config.route) {
            ProviderRoute.GEMINI_HYDROGEN_RELAY -> relayBackend.listModels(config, bearerToken)
            ProviderRoute.GOOGLE_AI_STUDIO_DIRECT -> googleAiStudioBackend.listModels(config, bearerToken)
            ProviderRoute.ANTHROPIC_MESSAGES -> anthropicBackend.listModels(config, bearerToken)
            ProviderRoute.LOCAL_OFFLINE -> ModelListResult.Failure(localUnavailableError().userMessage)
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
            ProviderRoute.LOCAL_OFFLINE -> null
        }
        val result = if (backend == null) {
            ChatDispatchResult.Failure(localUnavailableError())
        } else {
            sendWithOverloadRetry(onStreamDelta, retryPause) { deltas ->
                backend.sendChat(request, config, bearerToken, deltas)
            }
        }
        return if (result is ChatDispatchResult.Failure) ChatDispatchResult.Failure(result.error.hiding(bearerToken)) else result
    }

    private fun ProviderError.hiding(key: String?): ProviderError {
        if (key.isNullOrBlank()) return this
        return copy(
            userMessage = hideKey(userMessage, key),
            technicalDetail = SecretRedactor.redact(technicalDetail, listOf(key))
        )
    }

    /** Plain-language text is only touched when it actually holds the key, so its wording stays as written. */
    private fun hideKey(text: String, key: String?): String {
        val clean = key?.trim().orEmpty()
        if (clean.length < 6 || text.isEmpty()) return text
        val redacted = SecretRedactor.redact(text, listOf(clean))
        val unchangedByPatterns = SecretRedactor.redact(text)
        return if (redacted == unchangedByPatterns) text else redacted
    }

    private fun localUnavailableError(): ProviderError = ProviderError(
        category = ProviderErrorCategory.UNSUPPORTED_CAPABILITY,
        userMessage = "The on-device model isn't installed yet. Pick another way to run your AI in Set up.",
        sourceLayer = "local_model"
    )
}
