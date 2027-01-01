package com.hydrogen.ai.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

object HydrogenDefaults {
    const val PRIMARY_PROVIDER_ID = "gemini-hydrogen-relay"
    const val PRIMARY_MODEL_ID = "gemini-4-hydrogen"
    const val GOOGLE_AI_STUDIO_BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
    const val GOOGLE_AI_STUDIO_DEFAULT_MODEL = PRIMARY_MODEL_ID
    /** Anthropic's official Messages API host. Keys for the Anthropic card are only ever sent here. */
    const val ANTHROPIC_BASE_URL = "https://api.anthropic.com"
    const val DEFAULT_CONTEXT_BUDGET_TOKENS = 120_000
    /** The smallest context budget Orbit stores. Settings asks for at least this rather than raising a smaller entry. */
    const val MIN_CONTEXT_BUDGET_TOKENS = 4_000
    const val DEFAULT_MAX_IMAGES_PER_REQUEST = 8
    /** Photos are shrunk before sending, so this only rules out files too big to read; it matches import. */
    const val DEFAULT_MAX_IMAGE_BYTES = 20L * 1024L * 1024L
}

@Serializable
enum class ProviderRoute(val displayName: String) {
    GEMINI_HYDROGEN_RELAY("OpenAI-compatible server"),
    GOOGLE_AI_STUDIO_DIRECT("Google AI Studio (BYOK)"),
    LOCAL_OFFLINE("On this phone"),
    /** Anthropic's Messages API format: Anthropic itself, or another service that speaks the same format. */
    ANTHROPIC_MESSAGES("Anthropic Messages API"),
    /** A model in LM Studio or Ollama on the paired PC, reached only through the encrypted pairing. See [PcServer]. */
    PC_MODEL("On your PC")
}

/**
 * Which OpenAI-style endpoint an OpenAI-compatible server is called on. Chat Completions (POST /v1/chat/completions)
 * is the default and what every saved config before 0.3.5 used. Responses (POST /v1/responses) is opt-in per server.
 * Model discovery (GET /v1/models) is the same for both.
 */
@Serializable
enum class OpenAiProtocol(val label: String) {
    CHAT_COMPLETIONS("Chat Completions"),
    RESPONSES("Responses API");

    companion object {
        fun fromStored(value: String?): OpenAiProtocol = entries.firstOrNull { it.name == value } ?: CHAT_COMPLETIONS
    }
}

@Serializable
enum class VerificationState(val label: String) {
    UNKNOWN("Untested"),
    PASS("Verified"),
    FAIL("Failed"),
    UNAVAILABLE("Unavailable")
}

@Serializable
data class ProviderCapabilities(
    val supportsText: Boolean = true,
    val supportsVision: Boolean = true,
    val supportsStreaming: Boolean = true,
    val supportsToolUse: Boolean = false,
    val supportsThinking: Boolean = false,
    val maxContextTokens: Int = HydrogenDefaults.DEFAULT_CONTEXT_BUDGET_TOKENS,
    val maxImagesPerRequest: Int = HydrogenDefaults.DEFAULT_MAX_IMAGES_PER_REQUEST,
    val sharedQuotaNote: String = "Keys under the same Google project share one quota pool and do not multiply capacity."
)

@Serializable
data class ProviderReadiness(
    val configured: Boolean = false,
    val relayReachable: VerificationState = VerificationState.UNKNOWN,
    val authenticated: VerificationState = VerificationState.UNKNOWN,
    val textGeneration: VerificationState = VerificationState.UNKNOWN,
    val vision: VerificationState = VerificationState.UNKNOWN,
    val streaming: VerificationState = VerificationState.UNKNOWN,
    val tools: VerificationState = VerificationState.UNKNOWN,
    val workMode: VerificationState = VerificationState.UNAVAILABLE,
    val lastVerifiedAtEpochMs: Long? = null,
    val statusDetail: String = "Orbit isn't connected to an AI yet."
)

@Serializable
data class RelayConfig(
    val route: ProviderRoute = ProviderRoute.GEMINI_HYDROGEN_RELAY,
    val baseUrl: String = "",
    val modelId: String = HydrogenDefaults.PRIMARY_MODEL_ID,
    val maxContextTokensBudget: Int = HydrogenDefaults.DEFAULT_CONTEXT_BUDGET_TOKENS,
    /** 0 means automatic: the provider's own limit from [ImageLimits]. */
    val maxImagesPerRequest: Int = ImageLimits.AUTOMATIC,
    val maxImageBytes: Long = HydrogenDefaults.DEFAULT_MAX_IMAGE_BYTES,
    val streamingEnabled: Boolean = true,
    val rememberTokenInKeystore: Boolean = false,
    /** Opt-in for this provider and model. [WebSearch] checks support again before dispatch. */
    val webSearchEnabled: Boolean = false,
    val reasoningMode: ReasoningMode = ReasoningMode.AUTO,
    val openRouterReasoningModels: Set<String> = emptySet(),
    /** OpenAI-compatible route only: which endpoint chats are sent to. Ignored by the other routes. */
    val openAiProtocol: OpenAiProtocol = OpenAiProtocol.CHAT_COMPLETIONS
) {
    val effectiveBaseUrl: String
        get() = when (route) {
            ProviderRoute.GEMINI_HYDROGEN_RELAY -> baseUrl.trim().trimEnd('/')
            // Direct API keys must only be sent to Google's official HTTPS endpoint.
            // Never reuse a relay URL when the user switches provider routes.
            ProviderRoute.GOOGLE_AI_STUDIO_DIRECT -> HydrogenDefaults.GOOGLE_AI_STUDIO_BASE_URL
            ProviderRoute.LOCAL_OFFLINE -> ""
            // Names a program, not an address. Nothing can be dialled with it.
            ProviderRoute.PC_MODEL -> PcServer.ofUrl(baseUrl)?.url.orEmpty()
            // Blank means Anthropic itself; any other https address is a service using the same format.
            ProviderRoute.ANTHROPIC_MESSAGES ->
                baseUrl.trim().trimEnd('/').ifEmpty { HydrogenDefaults.ANTHROPIC_BASE_URL }
        }

    val isConfigured: Boolean
        get() = when (route) {
            ProviderRoute.GEMINI_HYDROGEN_RELAY -> baseUrl.isNotBlank() && modelId.isNotBlank()
            ProviderRoute.GOOGLE_AI_STUDIO_DIRECT -> modelId.isNotBlank()
            ProviderRoute.LOCAL_OFFLINE -> modelId == "nano" || Regex("gguf:[0-9a-f]{64}").matches(modelId)
            ProviderRoute.ANTHROPIC_MESSAGES -> modelId.isNotBlank()
            ProviderRoute.PC_MODEL -> PcServer.ofUrl(baseUrl) != null && modelId.isNotBlank()
        }

    fun capabilities(): ProviderCapabilities = when (route) {
        ProviderRoute.ANTHROPIC_MESSAGES -> ProviderCapabilities(
            supportsText = true,
            supportsVision = true,
            supportsStreaming = true,
            supportsToolUse = false,
            supportsThinking = true,
            maxContextTokens = maxContextTokensBudget,
            maxImagesPerRequest = ImageLimits.effectiveCap(this),
            sharedQuotaNote = "Limits and billing come from your account with this provider. Orbit never pays for anything."
        )
        ProviderRoute.GEMINI_HYDROGEN_RELAY -> ProviderCapabilities(
            supportsText = true,
            supportsVision = true,
            supportsStreaming = true,
            supportsToolUse = false,
            supportsThinking = true,
            maxContextTokens = maxContextTokensBudget,
            maxImagesPerRequest = ImageLimits.effectiveCap(this)
        )
        ProviderRoute.GOOGLE_AI_STUDIO_DIRECT -> ProviderCapabilities(
            supportsText = true,
            supportsVision = true,
            supportsStreaming = true,
            supportsToolUse = true,
            supportsThinking = true,
            maxContextTokens = maxContextTokensBudget,
            maxImagesPerRequest = ImageLimits.effectiveCap(this)
        )
        ProviderRoute.PC_MODEL -> ProviderCapabilities(
            supportsText = isConfigured,
            supportsVision = false,
            supportsStreaming = isConfigured,
            supportsToolUse = false,
            supportsThinking = true,
            maxContextTokens = maxContextTokensBudget,
            maxImagesPerRequest = 0,
            sharedQuotaNote = "" // The person's own PC. There is no quota.
        )
        ProviderRoute.LOCAL_OFFLINE -> ProviderCapabilities(
            supportsText = isConfigured,
            supportsVision = false,
            supportsStreaming = isConfigured,
            supportsToolUse = false,
            supportsThinking = false,
            maxContextTokens = if (isConfigured) minOf(maxContextTokensBudget, 4096) else 0,
            maxImagesPerRequest = 0,
            sharedQuotaNote = "" // A phone model has no external provider quota. The UI supplies localized model details.
        )
    }
}

@Serializable
enum class MessageRole {
    USER,
    ASSISTANT,
    SYSTEM
}

@Serializable
enum class MessageStatus(val label: String) {
    STAGED("Staged locally"),
    DISPATCHED("Waiting for relay"),
    STREAMING("Streaming"),
    COMPLETED("Completed"),
    FAILED("Failed"),
    CANCELLED("Cancelled")
}

@Serializable
data class AttachmentManifestItem(
    val id: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val localUri: String,
    val isFromToolResult: Boolean = false,
    val omittedFromRemote: Boolean = false,
    val omissionReason: String? = null
)

@Serializable
data class ToolCallRecord(
    val id: String,
    val name: String,
    val argumentsJson: String = "{}",
    val thoughtSignature: String? = null,
    /** Saved before a tool is started, so it means "ran, or may have run". */
    val executed: Boolean = false,
    /** Orbit gave the model an answer for this request, by running the tool or by saying no. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val answered: Boolean = false,
    /** The tool server's name when the tool was used. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val server: String? = null,
    /** Opaque fields for the current gateway loop only. Never export them with the chat. */
    @Transient internal val chatSignatures: Map<String, String> = emptyMap()
)

@Serializable
data class GeminiTurnMetadata(
    val thoughtSignature: String? = null,
    val thinkingSummary: String? = null,
    val toolCalls: List<ToolCallRecord> = emptyList(),
    val finishReason: String? = null,
    val isTruncated: Boolean = false,
    /** Kept outside assistant text so source links and titles are never replayed as instructions. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val webSearch: WebSearchResult? = null
)

/**
 * [title] is the plain-language heading shown on a failed message. Status codes and raw server text belong in
 * [ProviderError.httpStatus] / [ProviderError.technicalDetail], which the chat shows only under "Details".
 * Serialized by enum name, so titles can change freely.
 */
@Serializable
enum class ProviderErrorCategory(val title: String) {
    UNCONFIGURED("Not connected yet"),
    PREFLIGHT_BLOCKED("Can't send this"),
    UNSUPPORTED_CAPABILITY("Not supported by this model"),
    BAD_REQUEST_400("Request not accepted"),
    UNAUTHORIZED_RELAY_401("Key not accepted"),
    UNAUTHORIZED_UPSTREAM_401("API key not accepted"),
    FORBIDDEN_403("Access denied"),
    CONTENT_FILTERED("Blocked by a safety filter"),
    QUOTA_DAILY_429("Daily limit reached"),
    QUOTA_RATE_TPM_RPM_429("Too many requests"),
    SERVER_5XX("Server problem"),
    NETWORK_TIMEOUT("Can't reach the server"),
    CANCELLED("Stopped"),
    UNKNOWN_PROTOCOL("Unexpected reply"),
    OUT_OF_CREDITS("Out of credits"),
    PAYMENT_REQUIRED_402("Payment required"),
    BILLING_NOT_VERIFIED("Billing not verified"),
    MODEL_NOT_FOUND("Model not found"),
    CONTEXT_TOO_LONG("Chat too long for this model"),
    REQUEST_TOO_LARGE("Message too large"),
    OVERLOADED("Provider is busy"),
    REGION_UNAVAILABLE("Not available in your region"),
    INTERRUPTED("Reply cut off")
}

/** How far a request got before it failed. */
@Serializable
enum class RequestStep {
    /** No connection was made, so the request wasn't sent. */
    CONNECTING,
    /** Connected. It isn't known whether the whole request went out. */
    CONNECTED,
    /** The whole request went out and no reply had started. */
    SENT,
    /** The service had started to answer, if only with an error. */
    REPLY_STARTED
}

@Serializable
data class ProviderError(
    val category: ProviderErrorCategory,
    val httpStatus: Int? = null,
    val userMessage: String,
    val technicalDetail: String = "",
    val retryAfterSeconds: Int? = null,
    val sourceLayer: String = "client",
    /** Null when the step wasn't recorded; then nothing may be claimed about it. */
    val lastStep: RequestStep? = null
) {
    companion object {
        /** [sourceLayer] of a problem between this phone and the models on the paired PC. */
        const val PC_LINK = "pc_link"
    }
}

/** One-based photo numbers without a successful detailed read, split by evidence in the final request. */
@Serializable
data class PhotoCoverage(
    val missing: List<Int>,
    val overviewOnly: List<Int>,
    /** The service may have charged for a part whose notes never arrived. Older saved chats default to false. */
    val maybeCounted: Boolean = false
)

@Serializable
data class ChatMessage(
    val id: String,
    val correlationId: String,
    val role: MessageRole,
    val content: String,
    val createdAtEpochMs: Long,
    val modelId: String = HydrogenDefaults.PRIMARY_MODEL_ID,
    val status: MessageStatus = MessageStatus.COMPLETED,
    val attachments: List<AttachmentManifestItem> = emptyList(),
    val turnMetadata: GeminiTurnMetadata? = null,
    val hasSideEffectsInProgress: Boolean = false,
    val error: ProviderError? = null,
    /** Another model's answer to the same question, shown for comparison but never sent as context. */
    val comparison: Boolean = false,
    /**
     * How long the model thought before its first word, measured on this phone. Null when it didn't think, the
     * reply wasn't streamed, or the chat was saved before this existed.
     */
    val thinkingMs: Long? = null,
    /** How long this reply took from sending to its last word, measured on this phone. Null until it finishes. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val replyMs: Long? = null,
    /**
     * Earlier and later versions of the turn that starts with this message (an edit, or a regenerated reply), each
     * holding this spot and everything after it. Empty for almost every message. See [MessageVersions].
     */
    val otherVersions: List<MessageBranch> = emptyList(),
    /** Where this version sits among [otherVersions], from 0. */
    val versionIndex: Int = 0,
    val requestProfile: ReplyRequestProfile? = null,
    /** Device-local receipts for this reply and its successful photo reads. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val spend: List<SpendReceipt> = emptyList(),
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val photoCoverage: PhotoCoverage? = null,
    /**
     * Photos and files this message had before it came back from a backup, which holds only their names. Separate from
     * [attachments], so nothing can open, count or send them. A new backup lists them as attachments again.
     */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val missingFiles: List<AttachmentManifestItem> = emptyList(),
    /** Set on a reply from an image model. The picture itself is its attachment. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val picture: PictureJob? = null
)

@Serializable
data class Conversation(
    val id: String,
    val title: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val modelId: String = HydrogenDefaults.PRIMARY_MODEL_ID,
    val route: ProviderRoute = ProviderRoute.GEMINI_HYDROGEN_RELAY,
    val messages: List<ChatMessage> = emptyList(),
    /** Per-chat instructions sent as a leading SYSTEM message; blank means none. Older saved chats default to blank. */
    val systemPrompt: String = "",
    /** Pinned chats stay at the top of the list. Older saved chats default to unpinned. */
    val pinned: Boolean = false,
    /** Archived chats leave the list but stay on the device; sending a message brings one back. */
    val archived: Boolean = false,
    /** The project this chat belongs to (its instructions and files apply); null or an unknown id means none. */
    val projectId: String? = null,
    /**
     * A temporary chat lives only in memory: it is never written to storage or a backup, stays out of the chat list
     * and skips memory. Transient, so the flag itself can never be saved or read back from a file.
     */
    @Transient val temporary: Boolean = false,
    /** Device-local endpoint/model choice. Portable backups deliberately strip this field. */
    val preferredConnection: ChatConnectionPreference? = null,
    /** Ask before a send once this chat's estimated cost would reach this, in billionths of a USD; null means no cap. */
    val costCapNanoUsd: Long? = null,
    /** A phone copy kept when a sync would replace local edits. Renaming the copy clears the label. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val syncConflict: Boolean = false,
    /** Only lineage, never shared message state. Old chats have no known parent. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val forkOrigin: ConversationForkOrigin? = null
)
