package com.hydrogen.ai.network

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ReasoningMode
import com.hydrogen.ai.model.RelayConfig
import java.util.UUID
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Checks a saved key the way a chat uses it: one short message to the chosen model, with room for one token of reply.
 * A model list can answer for a key that can't chat, so it isn't asked here. Nothing from a chat is sent.
 */
internal object ModelTest {
    const val PROMPT = "Hi"
    const val TOKENS = 1
    /** The least some services accept. Used only after one of them has refused [TOKENS]. */
    const val FALLBACK_TOKENS = 16
    const val LIMIT_MS = 60_000L
    const val ANSWERED = "The model answered a test message."
    const val SLOW = "The model gave no answer within a minute. Test again, or pick another model."

    private val limitRefused = Regex("max_(?:completion_|output_)?tokens|maxOutputTokens")

    /** Null when the model took the message, otherwise what went wrong. */
    suspend fun run(backend: ChatBackend, config: RelayConfig, key: String?, now: Long): ProviderError? =
        withTimeoutOrNull(LIMIT_MS) {
            val first = failure(ask(backend, config, key, now, TOKENS))
            val tooLittle = first?.httpStatus == 400 && limitRefused.containsMatchIn(first.technicalDetail)
            Answer(if (tooLittle) failure(ask(backend, config, key, now, FALLBACK_TOKENS)) else first)
        }.let { if (it == null) slow() else it.problem }

    private class Answer(val problem: ProviderError?)

    /** A reply that ran out of room is a reply: a model that thinks first spends the token before it writes. */
    private fun failure(result: ChatDispatchResult): ProviderError? =
        (result as? ChatDispatchResult.Failure)?.takeUnless { it.cutShort }?.error

    private suspend fun ask(backend: ChatBackend, config: RelayConfig, key: String?, now: Long, tokens: Int): ChatDispatchResult {
        val id = UUID.randomUUID().toString()
        val plain = config.copy(streamingEnabled = false, webSearchEnabled = false, reasoningMode = ReasoningMode.AUTO)
        return backend.sendChat(
            ChatDispatchRequest(
                correlationId = id,
                modelId = config.modelId,
                messages = listOf(ChatMessage(id, id, MessageRole.USER, PROMPT, now, config.modelId)),
                attachments = emptyList(),
                stream = false,
                completionTokenBudget = tokens,
                resendWhenBusy = false
            ),
            plain, key
        )
    }

    private fun slow() = ProviderError(
        category = ProviderErrorCategory.NETWORK_TIMEOUT,
        userMessage = SLOW,
        technicalDetail = "no reply to the test message within ${LIMIT_MS / 1_000} s",
        sourceLayer = "client"
    )
}
