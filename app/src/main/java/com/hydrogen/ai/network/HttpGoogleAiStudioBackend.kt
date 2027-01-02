package com.hydrogen.ai.network

import com.hydrogen.ai.data.ImageLoadResult
import com.hydrogen.ai.data.ImagePayloadLoader
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.GoogleModelCatalog
import com.hydrogen.ai.model.GroundingSources
import com.hydrogen.ai.model.WebSource
import com.hydrogen.ai.model.WebSearch
import com.hydrogen.ai.model.WebSearchResult
import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class HttpGoogleAiStudioBackend(
    private val imageLoader: ImagePayloadLoader? = null,
    private val connectTimeoutMs: Int = 8_000,
    private val readTimeoutMs: Int = REPLY_TIMEOUT_MS,
    /** Metadata transport seam for synthetic model-list tests; generation keeps its fixed official endpoint. */
    private val openModelConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    /** The same for sending a chat: tests take the official address and answer from a local server instead. */
    private val openChatConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }
) : ChatBackend {

    private val json = Json { ignoreUnknownKeys = true }

    internal companion object {
        const val SERVICE_NAME = "Google"
        internal const val MAX_ERROR_BODY_BYTES = 64 * 1024
        internal const val MAX_METADATA_BODY_BYTES = 2 * 1024 * 1024
        private const val MAX_MODEL_LIST_PAGES = 10
        private const val MAX_MODEL_LIST_ITEMS = 10_000
        private const val MAX_MODEL_PAGE_TOKEN_CHARS = 4_096

        /** "gemma-3-27b-it" and "models/gemma-3-27b-it" are Gemma; Gemini models are not. */
        fun isGemmaModel(model: String): Boolean = model.trim().lowercase().substringAfterLast('/').startsWith("gemma")

        /** Strips any leading "models/" resource prefix so URL construction never duplicates it. */
        fun normalizeModelId(model: String): String =
            model.trim().removePrefix("models/").trim()

        fun readBoundedUtf8(stream: InputStream?, maxBytes: Int): String {
            if (stream == null || maxBytes <= 0) return ""
            stream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(minOf(8192, maxBytes))
                var remaining = maxBytes
                while (remaining > 0) {
                    val read = input.read(buf, 0, minOf(buf.size, remaining))
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    remaining -= read
                }
                return String(out.toByteArray(), Charsets.UTF_8)
            }
        }
    }

    override suspend fun checkHealth(config: RelayConfig, bearerToken: String?): RelayHealthResult =
        withContext(Dispatchers.IO) {
            val apiKey = bearerToken?.trim().orEmpty()
            if (apiKey.isEmpty()) {
                return@withContext RelayHealthResult.Failure(
                    ProviderError(
                        category = ProviderErrorCategory.UNCONFIGURED,
                        userMessage = "Enter a Google AI Studio API key before verifying.",
                        sourceLayer = "client"
                    )
                )
            }
            val baseUrl = config.effectiveBaseUrl
            val model = normalizeModelId(config.modelId)
            var conn: HttpURLConnection? = null
            try {
                conn = (URL("$baseUrl/models/$model").openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    requestMethod = "GET"
                    connectTimeout = connectTimeoutMs.coerceAtLeast(1)
                    readTimeout = minOf(readTimeoutMs, CHECK_TIMEOUT_MS).coerceAtLeast(1)
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("x-goog-api-key", apiKey)
                }
                val live: HttpURLConnection = conn
                withCancellableConnection(live) {
                    val code = live.responseCode
                    val body = readStream(live, code >= 400)
                    if (code in 200..299) {
                        RelayHealthResult.Reachable(
                            authenticated = true,
                            detail = "Google AI Studio key accepted for '$model' (HTTP $code). Send a message to test a reply."
                        )
                    } else {
                        RelayHealthResult.Failure(
                            RelayErrorClassifier.classifyHttpError(
                                code, body, live.getHeaderField("Retry-After"), ProviderRoute.GOOGLE_AI_STUDIO_DIRECT
                            )
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: IOException) {
                RelayHealthResult.Failure(NetworkErrorClassifier.classify(e, baseUrl, SERVICE_NAME))
            } finally {
                conn?.disconnect()
            }
        }

    /** Lists the chat models this key can use (a free metadata call; no tokens are spent). */
    override suspend fun listModels(config: RelayConfig, bearerToken: String?): ModelListResult =
        withContext(Dispatchers.IO) {
            val apiKey = bearerToken?.trim().orEmpty()
            if (apiKey.isEmpty()) {
                return@withContext ModelListResult.Failure("Enter your Gemini API key and tap Save first.")
            }
            val baseUrl = config.effectiveBaseUrl
            val models = mutableListOf<JsonElement>()
            val seenTokens = mutableSetOf<String>()
            var pageToken: String? = null
            try {
                // The server may return fewer than pageSize entries. Never silently present page one as complete.
                repeat(MAX_MODEL_LIST_PAGES) {
                    var conn: HttpURLConnection? = null
                    try {
                        val suffix = pageToken?.let { "&pageToken=" + URLEncoder.encode(it, "UTF-8") }.orEmpty()
                        conn = openModelConnection(URL("$baseUrl/models?pageSize=1000$suffix")).apply {
                            instanceFollowRedirects = false
                            requestMethod = "GET"
                            connectTimeout = connectTimeoutMs.coerceAtLeast(1)
                            readTimeout = minOf(readTimeoutMs, CHECK_TIMEOUT_MS).coerceAtLeast(1)
                            setRequestProperty("Accept", "application/json")
                            setRequestProperty("x-goog-api-key", apiKey)
                        }
                        val live: HttpURLConnection = conn
                        val body = withCancellableConnection(live) {
                            val code = live.responseCode
                            val response = readStream(live, code >= 400)
                            if (code !in 200..299) return@withContext ModelListResult.Failure(
                                RelayErrorClassifier.classifyHttpError(code, response, live.getHeaderField("Retry-After"),
                                    ProviderRoute.GOOGLE_AI_STUDIO_DIRECT).userMessage)
                            response
                        }
                        RelayErrorClassifier.classifySseErrorPayload(body, ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, SERVICE_NAME)?.let {
                            return@withContext ModelListResult.Failure(it.userMessage)
                        }
                        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
                            ?: return@withContext ModelListResult.Failure("Google returned an unreadable model list. Try again, or type the model name.")
                        // An omitted repeated field can represent an empty page; explicit invalid values cannot.
                        val page = if (!root.containsKey("models")) JsonArray(emptyList()) else root["models"] as? JsonArray
                            ?: return@withContext ModelListResult.Failure("Google returned an unreadable model list. Try again, or type the model name.")
                        models.addAll(page)
                        if (models.size > MAX_MODEL_LIST_ITEMS) return@withContext ModelListResult.Failure("Google's model list is too large. Type the model name instead.")
                        val next = root["nextPageToken"]
                        if (next != null && next != JsonNull && (next !is JsonPrimitive || !next.isString)) {
                            return@withContext ModelListResult.Failure("Google returned an unreadable model page token. Try again, or type the model name.")
                        }
                        val nextToken = if (next == JsonNull) null else (next as? JsonPrimitive)?.content?.takeIf { it.isNotEmpty() }
                        if (nextToken == null) {
                            val ids = GoogleModelCatalog.parse(buildJsonObject { put("models", JsonArray(models)) }.toString())
                            return@withContext if (ids.isEmpty()) ModelListResult.Failure("Google returned no chat models for this key. Type the model name instead.")
                                else ModelListResult.Success(ids)
                        }
                        if (nextToken.length > MAX_MODEL_PAGE_TOKEN_CHARS || !seenTokens.add(nextToken)) {
                            return@withContext ModelListResult.Failure("Google returned a repeated or invalid model page token. Try again, or type the model name.")
                        }
                        pageToken = nextToken
                    } finally {
                        conn?.disconnect()
                    }
                }
                ModelListResult.Failure("Google's model list has too many pages. Type the model name instead.")
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: IOException) {
                ModelListResult.Failure(NetworkErrorClassifier.classify(e, baseUrl, SERVICE_NAME).userMessage)
            }
        }

    override suspend fun sendChat(
        request: ChatDispatchRequest,
        config: RelayConfig,
        bearerToken: String?,
        onStreamDelta: suspend (StreamDelta) -> Unit
    ): ChatDispatchResult = withContext(Dispatchers.IO) {
        val apiKey = bearerToken?.trim().orEmpty()
        if (apiKey.isEmpty()) {
            return@withContext ChatDispatchResult.Failure(
                ProviderError(
                    category = ProviderErrorCategory.UNCONFIGURED,
                    userMessage = "Add your Google AI Studio API key in Set up, then tap Try again. Your message is saved.",
                    sourceLayer = "client"
                )
            )
        }
        val model = normalizeModelId(request.modelId.ifBlank { config.modelId })
        val isGemma = isGemmaModel(model)
        // Gemma models on AI Studio reject the Google Search tool; only ask Gemini models to search.
        val webSearch = request.searchFor(config) == WebSearch.GOOGLE
        val payloadBuild = buildPayload(request, webSearch, instructionsInFirstUserTurn = isGemma,
            thinkingLevel = com.hydrogen.ai.model.ReasoningPolicy.googleLevel(model, config.reasoningMode))
        if (payloadBuild.error != null) {
            return@withContext ChatDispatchResult.Failure(payloadBuild.error)
        }
        val baseUrl = config.effectiveBaseUrl
        val useStream = request.stream && config.streamingEnabled
        val endpoint = if (useStream) {
            "$baseUrl/models/$model:streamGenerateContent?alt=sse"
        } else {
            "$baseUrl/models/$model:generateContent"
        }
        var conn: HttpURLConnection? = null
        val steps = RequestSteps.start()
        try {
            conn = openChatConnection(URL(endpoint)).apply {
                instanceFollowRedirects = false
                requestMethod = "POST"
                doOutput = true
                connectTimeout = connectTimeoutMs.coerceAtLeast(1)
                readTimeout = readTimeoutMs.coerceAtLeast(1)
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", if (useStream) "text/event-stream, application/json" else "application/json")
                setRequestProperty("x-goog-api-key", apiKey)
                setRequestProperty("X-Correlation-Id", request.correlationId)
            }
            val live: HttpURLConnection = conn
            withCancellableConnection(live) {
                val code = live.postOnce(payloadBuild.body!!.toString().toByteArray(Charsets.UTF_8), steps)
                if (code !in 200..299) {
                    val errBody = readStream(live, true)
                    return@withContext ChatDispatchResult.Failure(
                        RelayErrorClassifier.classifyHttpError(
                            code, errBody, live.getHeaderField("Retry-After"), ProviderRoute.GOOGLE_AI_STUDIO_DIRECT
                        )
                    ).at(steps)
                }
                var sources = emptyList<WebSource>()
                val collectSources: (String) -> Unit = { payload -> sources = GroundingSources.collect(payload, sources) }
                val result = SseStreamReader.handleSuccessResponse(
                    conn = live,
                    useStream = useStream,
                    model = model,
                    usedVision = payloadBuild.usedVision,
                    sourceLayer = "upstream_google",
                    onStreamDelta = onStreamDelta,
                    route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT,
                    onRawEvent = if (webSearch) collectSources else null,
                    serviceName = SERVICE_NAME
                )
                if (result is ChatDispatchResult.Success && sources.isNotEmpty()) {
                    val metadata = result.turnMetadata ?: GeminiTurnMetadata()
                    result.copy(turnMetadata = metadata.copy(webSearch = WebSearchResult(sources)))
                } else {
                    result.at(steps)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: IOException) {
            ChatDispatchResult.Failure(NetworkErrorClassifier.classify(e, baseUrl, SERVICE_NAME, forChat = true)).at(steps)
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Gemini wants a functionCall's args as a JSON object. A saved call from another provider's reply can carry a
     * blank, cut-off or non-object arguments string, which would otherwise throw and break the whole send.
     */
    private fun functionCallArgs(argumentsJson: String): JsonObject =
        runCatching { json.parseToJsonElement(argumentsJson) }.getOrNull() as? JsonObject ?: JsonObject(emptyMap())

    internal data class PayloadBuildResult(
        val body: JsonObject? = null,
        val usedVision: Boolean = false,
        val error: ProviderError? = null
    )

    /**
     * [instructionsInFirstUserTurn]: Gemma on AI Studio answers 400 "Developer instruction is not enabled" to a
     * systemInstruction, so for Gemma the instructions ride at the top of the first user turn instead.
     */
    internal suspend fun buildPayload(
        request: ChatDispatchRequest,
        webSearch: Boolean = false,
        instructionsInFirstUserTurn: Boolean = false,
        thinkingLevel: String? = null
    ): PayloadBuildResult {
        var usedVision = false
        val systemTexts = mutableListOf<String>()
        val contents = mutableListOf<JsonObject>()
        var instructionsPlaced = false
        val currentIndex = HistoryImages.newestUserIndex(request.messages)

        for ((msgIndex, msg) in request.messages.withIndex()) {
            if (msg.role == MessageRole.SYSTEM) {
                if (msg.content.isNotBlank()) systemTexts += msg.content
                continue
            }
            val role = if (msg.role == MessageRole.USER) "user" else "model"
            val parts = mutableListOf<JsonObject>()
            if (instructionsInFirstUserTurn && !instructionsPlaced && msg.role == MessageRole.USER && systemTexts.isNotEmpty()) {
                parts += buildJsonObject { put("text", systemTexts.joinToString("\n\n")) }
                instructionsPlaced = true
            }

            if (msg.role == MessageRole.ASSISTANT) {
                val meta = msg.turnMetadata
                if (msg.content.isNotBlank()) {
                    parts += buildJsonObject {
                        put("text", msg.content)
                        if (meta != null && !meta.thoughtSignature.isNullOrBlank() && meta.toolCalls.isEmpty()) {
                            put("thoughtSignature", meta.thoughtSignature)
                        }
                    }
                }
                // A request Orbit answered already has its result in the text. A bare request without one would be refused.
                meta?.toolCalls?.filterNot { it.answered || it.executed }?.forEach { call ->
                    parts += buildJsonObject {
                        put(
                            "functionCall",
                            buildJsonObject {
                                put("name", call.name)
                                put("args", functionCallArgs(call.argumentsJson))
                            }
                        )
                        val sig = call.thoughtSignature ?: meta.thoughtSignature
                        if (!sig.isNullOrBlank()) {
                            put("thoughtSignature", sig)
                        }
                    }
                }
            } else {
                if (msg.content.isNotBlank()) {
                    parts += buildJsonObject { put("text", msg.content) }
                }
                val includedAtts = msg.attachments.filterNot { it.id in request.omittedAttachmentIds }
                var leftOutPhoto = false
                for (att in includedAtts) {
                    val loader = imageLoader ?: return PayloadBuildResult(
                        error = ProviderError(
                            category = ProviderErrorCategory.BAD_REQUEST_400,
                            userMessage = "\"${att.displayName}\" couldn't be attached. Remove it and try again.",
                            technicalDetail = "no image loader",
                            sourceLayer = "client"
                        )
                    )
                    when (val loaded = loader.loadImage(att.localUri, att.mimeType)) {
                        is ImageLoadResult.Success -> {
                            usedVision = true
                            request.photoLabel(msg, att)?.let { label -> parts += buildJsonObject { put("text", label) } }
                            parts += buildJsonObject {
                                put(
                                    "inlineData",
                                    buildJsonObject {
                                        put("mimeType", loaded.payload.mimeType)
                                        put("data", loaded.payload.base64Data)
                                    }
                                )
                            }
                        }
                        is ImageLoadResult.MissingOrUnreadable -> {
                            if (msgIndex != currentIndex) {
                                leftOutPhoto = true
                                continue
                            }
                            return PayloadBuildResult(
                                error = ProviderError(
                                    category = ProviderErrorCategory.BAD_REQUEST_400,
                                    userMessage = "\"${att.displayName}\" couldn't be read, so nothing was sent. Remove it " +
                                        "or attach it again.",
                                    technicalDetail = loaded.reason,
                                    sourceLayer = "client"
                                )
                            )
                        }
                    }
                }
                if (leftOutPhoto) parts += buildJsonObject { put("text", HistoryImages.LEFT_OUT_NOTE) }
            }

            if (parts.isNotEmpty()) {
                contents += buildJsonObject {
                    put("role", role)
                    put("parts", JsonArray(parts))
                }
            }
        }

        val root = buildJsonObject {
            if (systemTexts.isNotEmpty() && !instructionsInFirstUserTurn) {
                put(
                    "systemInstruction",
                    buildJsonObject {
                        put("parts", buildJsonArray { add(buildJsonObject { put("text", systemTexts.joinToString("\n\n")) }) })
                    }
                )
            }
            put("contents", JsonArray(contents + request.toolRounds.flatMap(ToolMessages::googleRound)))
            if (!thinkingLevel.isNullOrBlank() || request.completionTokenBudget != null) {
                put("generationConfig", buildJsonObject {
                    request.completionTokenBudget?.let { put("maxOutputTokens", it) }
                    if (!thinkingLevel.isNullOrBlank()) put("thinkingConfig", buildJsonObject { put("thinkingLevel", thinkingLevel) })
                })
            }
            if (webSearch) {
                put("tools", buildJsonArray { add(buildJsonObject { put("google_search", buildJsonObject {}) }) })
            } else if (request.tools.isNotEmpty()) {
                put("tools", ToolMessages.googleTools(request.tools))
                if (request.toolsClosed) put("toolConfig", buildJsonObject {
                    put("functionCallingConfig", buildJsonObject { put("mode", "NONE") })
                })
            }
        }
        return PayloadBuildResult(body = root, usedVision = usedVision)
    }

    private fun readStream(conn: HttpURLConnection, isError: Boolean): String {
        val stream = if (isError) conn.errorStream else conn.inputStream
        return readBoundedUtf8(stream, if (isError) MAX_ERROR_BODY_BYTES else MAX_METADATA_BODY_BYTES)
    }
}
