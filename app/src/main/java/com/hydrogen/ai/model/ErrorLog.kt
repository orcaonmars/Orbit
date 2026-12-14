package com.hydrogen.ai.model

import com.hydrogen.ai.network.SecretRedactor
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray

/**
 * One failed request, as kept in Settings → Error log. It holds what went wrong and where, never the chat text,
 * attachments or keys: [detail] and [message] pass through [SecretRedactor] before they are stored.
 */
@Serializable
data class ErrorLogEntry(
    val id: String,
    val atEpochMs: Long,
    val category: ProviderErrorCategory,
    val httpStatus: Int? = null,
    /** "Anthropic", "OpenAI", "Google"... or null for your own server. */
    val service: String? = null,
    /** The server address for your own server; blank for a named service. */
    val serverHost: String = "",
    val modelId: String = "",
    val message: String,
    val detail: String = "",
    val sourceLayer: String = "client",
    val retryAfterSeconds: Int? = null
) {
    val title: String get() = category.title
}

object ErrorLog {
    const val MAX_ENTRIES = 200
    const val MAX_ID_LENGTH = 120
    const val MAX_SERVICE_LENGTH = 80
    const val MAX_SERVER_HOST_LENGTH = 255
    const val MAX_MODEL_ID_LENGTH = 120
    const val MAX_MESSAGE_LENGTH = 600
    const val MAX_DETAIL_LENGTH = 1_200
    const val MAX_SOURCE_LAYER_LENGTH = 64

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val serializer = ListSerializer(ErrorLogEntry.serializer())
    private val chronologicalOrder =
        compareByDescending<ErrorLogEntry> { it.atEpochMs }.thenByDescending { it.id }

    /** Stopping a reply isn't a problem, so it never goes in the log. */
    fun shouldRecord(error: ProviderError): Boolean = error.category != ProviderErrorCategory.CANCELLED

    fun entryFor(
        id: String,
        error: ProviderError,
        atEpochMs: Long,
        service: String?,
        baseUrl: String,
        modelId: String,
        knownSecrets: Collection<String?> = emptyList()
    ): ErrorLogEntry {
        val cleanService = service?.trim()?.takeIf { it.isNotEmpty() }?.let { takeWhole(it, MAX_SERVICE_LENGTH) }
        return ErrorLogEntry(
            id = id.trim().take(MAX_ID_LENGTH),
            atEpochMs = atEpochMs,
            category = error.category,
            httpStatus = error.httpStatus,
            service = cleanService,
            serverHost = if (cleanService == null) hostOf(baseUrl).take(MAX_SERVER_HOST_LENGTH) else "",
            modelId = modelId.trim().take(MAX_MODEL_ID_LENGTH),
            message = takeWhole(SecretRedactor.redact(error.userMessage, knownSecrets), MAX_MESSAGE_LENGTH),
            detail = takeWhole(SecretRedactor.redact(error.technicalDetail, knownSecrets), MAX_DETAIL_LENGTH),
            sourceLayer = takeWhole(error.sourceLayer.trim(), MAX_SOURCE_LAYER_LENGTH),
            retryAfterSeconds = error.retryAfterSeconds
        )
    }

    /** Newest first, at most [MAX_ENTRIES]. */
    fun add(entries: List<ErrorLogEntry>, entry: ErrorLogEntry): List<ErrorLogEntry> =
        canonicalize(listOf(entry) + entries.filterNot { it.id == entry.id })

    fun sanitize(entries: List<ErrorLogEntry>): List<ErrorLogEntry> = canonicalize(entries)

    fun encode(entries: List<ErrorLogEntry>): String =
        json.encodeToString(serializer, canonicalize(entries))

    fun decode(text: String): List<ErrorLogEntry> {
        val array = runCatching { json.parseToJsonElement(text) as? JsonArray }.getOrNull() ?: return emptyList()
        val decoded = array.mapNotNull { element ->
            runCatching { json.decodeFromJsonElement(ErrorLogEntry.serializer(), element) }.getOrNull()
        }
        return canonicalize(decoded)
    }

    private fun canonicalize(entries: List<ErrorLogEntry>): List<ErrorLogEntry> =
        entries.asSequence()
            .map(::normalize)
            .filter { it.id.isNotBlank() }
            .sortedWith(chronologicalOrder)
            .distinctBy { it.id }
            .take(MAX_ENTRIES)
            .toList()

    private fun normalize(entry: ErrorLogEntry): ErrorLogEntry = entry.copy(
        id = entry.id.trim().take(MAX_ID_LENGTH),
        service = entry.service?.trim()?.takeIf { it.isNotEmpty() }?.let { takeWhole(it, MAX_SERVICE_LENGTH) },
        serverHost = entry.serverHost.trim().take(MAX_SERVER_HOST_LENGTH),
        modelId = entry.modelId.trim().take(MAX_MODEL_ID_LENGTH),
        message = takeWhole(SecretRedactor.redact(entry.message, emptyList()), MAX_MESSAGE_LENGTH),
        detail = takeWhole(SecretRedactor.redact(entry.detail, emptyList()), MAX_DETAIL_LENGTH),
        sourceLayer = takeWhole(entry.sourceLayer.trim(), MAX_SOURCE_LAYER_LENGTH)
    )

    private fun hostOf(baseUrl: String): String {
        val uri = runCatching { java.net.URI(baseUrl.trim()) }.getOrNull() ?: return ""
        val host = uri.host ?: return ""
        return if (uri.port > 0) "$host:${uri.port}" else host
    }

    /** At most [max] chars, never ending on the first half of an emoji's surrogate pair. */
    private fun takeWhole(text: String, max: Int): String =
        text.take(max).let { if (it.isNotEmpty() && it.last().isHighSurrogate()) it.dropLast(1) else it }
}
