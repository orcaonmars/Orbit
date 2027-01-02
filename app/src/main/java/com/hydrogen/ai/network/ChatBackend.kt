package com.hydrogen.ai.network

import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.HydrogenDefaults
import com.hydrogen.ai.model.PhotoCoverage
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.ToolCallRecord
import com.hydrogen.ai.model.WebSearch

data class ChatDispatchRequest(
    val correlationId: String,
    val modelId: String = HydrogenDefaults.PRIMARY_MODEL_ID,
    val messages: List<ChatMessage>,
    val attachments: List<AttachmentManifestItem>,
    val omittedAttachmentIds: Set<String> = emptySet(),
    val stream: Boolean = true,
    internal val reasoningEffort: String? = null,
    internal val openRouterReasoningEffort: String? = null,
    /** The most tokens the reply may use. Null leaves it to the service, or to Pagoda's own limit for it. */
    internal val completionTokenBudget: Int? = null,
    internal val hostedSearch: WebSearch? = null,
    /** Attachment ID to the photo numbers it shows, when they differ from its place in its message. */
    internal val photoLabels: Map<String, String> = emptyMap(),
    /** False when the caller sends a refused request again itself, so two layers never both do. */
    internal val resendWhenBusy: Boolean = true,
    /** Tools offered with this request. Pagoda runs none of them here; a reply only says which it wants. */
    internal val tools: List<ModelTool> = emptyList(),
    /** Steps of this same reply that already used tools. They follow the last message. */
    internal val toolRounds: List<ToolRound> = emptyList(),
    /** The tools are only named so earlier steps make sense. The model must answer now. */
    internal val toolsClosed: Boolean = false
) {
    /**
     * The text sent right before an image, so the model cites the person's own photo numbers instead of counting
     * images. Null for a photo sent alone. Photos left out of the request still hold their number.
     */
    internal fun photoLabel(message: ChatMessage, attachment: AttachmentManifestItem): String? =
        photoLabels[attachment.id] ?: if (message.attachments.size < 2) null
        else "Photo ${message.attachments.indexOf(attachment) + 1}:"

    /** Recheck the actual request, including backend calls made outside the chat view model. */
    internal fun searchFor(config: RelayConfig): WebSearch? {
        if (!config.webSearchEnabled || attachments.isNotEmpty() || messages.any { it.attachments.isNotEmpty() }) return null
        if (modelId.isNotBlank() && modelId.trim() != config.modelId.trim()) return null
        return WebSearch.supportedBy(config)
    }
}

data class StreamDelta(
    val textDelta: String = "",
    val thinkingDelta: String = "",
    val thoughtSignature: String? = null,
    val toolCalls: List<ToolCallRecord> = emptyList(),
    val finishReason: String? = null,
    /** A short status while nothing is streaming, such as a wait before retrying. Never part of the reply. */
    val notice: String? = null,
    /** Saved with the first text so a stopped answer keeps its unconfirmed photo numbers. */
    val photoCoverage: PhotoCoverage? = null
)

sealed interface RelayHealthResult {
    data class Reachable(
        val authenticated: Boolean,
        val detail: String
    ) : RelayHealthResult

    data class Failure(val error: ProviderError) : RelayHealthResult
}

/** Token counts a server reported for one reply. Null fields were not reported. */
data class TokenUsage(
    val inputTokens: Int? = null,
    val outputTokens: Int? = null,
    val reasoningTokens: Int? = null,
    val cachedInputTokens: Int? = null,
    val cacheWriteTokens: Int? = null,
    /** Null when the server didn't split cache writes by lifetime. */
    val extendedWriteTokens: Int? = null,
    /** Only meaningful at the exact gateway that documents this unit. */
    val reportedNanoCredits: Long? = null,
    val standardTier: Boolean = true
)

sealed interface ChatDispatchResult {
    data class Success(
        val assistantText: String,
        val modelId: String,
        val turnMetadata: GeminiTurnMetadata? = null,
        val usedVision: Boolean = false,
        val wasStreamed: Boolean = false,
        /** Last reported totals for this successful request, if available. */
        val usage: TokenUsage? = null,
        val photoCoverage: PhotoCoverage? = null,
        /** For [ToolRound.native] when the reply asks for tools. */
        internal val toolReply: kotlinx.serialization.json.JsonArray? = null
    ) : ChatDispatchResult

    /**
     * A failed stream can have started a tool or hidden work without an emitted text delta ([unsafeToRepeat]).
     * [started] says the service had accepted the request (a 2xx status) before it failed, so it may charge for it,
     * even when the error inside the reply says it was busy.
     * [mayBeCharged] says the whole request went out to a hosted service that didn't clearly refuse it.
     */
    data class Failure(
        val error: ProviderError,
        internal val unsafeToRepeat: Boolean,
        internal val started: Boolean = false,
        internal val mayBeCharged: Boolean = false,
        /** The model did reply, but reached the length limit before it wrote anything. */
        internal val cutShort: Boolean = false
    ) : ChatDispatchResult {
        constructor(error: ProviderError) : this(error, false)
    }
}

sealed interface ModelListResult {
    data class Success(val modelIds: List<String>, val reasoningModelIds: Set<String>? = null) : ModelListResult
    data class Failure(val message: String) : ModelListResult
}

interface ChatBackend {
    suspend fun checkHealth(config: RelayConfig, bearerToken: String?): RelayHealthResult

    /** Lists model ids the configured server offers. Providers without a model list report it as unsupported. */
    suspend fun listModels(config: RelayConfig, bearerToken: String?): ModelListResult =
        ModelListResult.Failure("This provider doesn't list its models. Type the model name instead.")

    suspend fun sendChat(
        request: ChatDispatchRequest,
        config: RelayConfig,
        bearerToken: String?,
        onStreamDelta: suspend (StreamDelta) -> Unit = {}
    ): ChatDispatchResult
}

