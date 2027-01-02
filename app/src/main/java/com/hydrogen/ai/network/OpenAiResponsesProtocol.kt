package com.hydrogen.ai.network

import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderRoute
import java.io.ByteArrayInputStream
import java.io.InputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * OpenAI Responses API (POST {base}/v1/responses) for OpenAI-compatible servers that opt in. Written from OpenAI's
 * public Responses reference: input items, `output_text` deltas in server-sent events, and a terminal
 * `response.completed` / `response.incomplete` / `response.failed` event. The optional hosted search tool needs no local tool execution.
 *
 * Chat Completions stays the default; this file is only reached when a server's [com.hydrogen.ai.model.OpenAiProtocol]
 * is RESPONSES. Errors go through [RelayErrorClassifier] so auth, billing, 429 and model errors are the same as chat.
 */
internal object OpenAiResponsesProtocol {
    const val PATH = "responses"
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Chat-shaped messages (as built for Chat Completions: string content, or parts of "text" and "image_url") turned
     * into Responses input items. System messages keep their role; the Responses API accepts it in `input`.
     */
    fun inputItems(chatMessages: JsonArray): JsonArray = buildJsonArray {
        for (element in chatMessages) {
            val msg = element as? JsonObject ?: continue
            val role = (msg["role"] as? JsonPrimitive)?.contentOrNull ?: continue
            val content = msg["content"]
            add(buildJsonObject {
                put("role", role)
                if (content is JsonArray) {
                    put("content", JsonArray(content.mapNotNull { convertPart(it as? JsonObject) }))
                } else {
                    put("content", content ?: JsonPrimitive(""))
                }
            })
        }
    }

    private fun convertPart(part: JsonObject?): JsonObject? {
        if (part == null) return null
        return when ((part["type"] as? JsonPrimitive)?.contentOrNull) {
            "text" -> buildJsonObject {
                put("type", "input_text")
                put("text", part["text"] ?: JsonPrimitive(""))
            }
            "image_url" -> {
                val url = ((part["image_url"] as? JsonObject)?.get("url") as? JsonPrimitive)?.contentOrNull
                    ?: return null
                buildJsonObject {
                    put("type", "input_image")
                    put("image_url", url)
                    put("detail", "auto")
                }
            }
            else -> null
        }
    }

    /**
     * The POST body. `store` is false: Pagoda resends the whole conversation each turn and does not want the provider
     * keeping a server-side copy. Reasoning is sent only when the caller already decided the model accepts it.
     */
    fun requestBody(
        model: String,
        stream: Boolean,
        input: JsonArray,
        maxOutputTokens: Int?,
        reasoningEffort: String?,
        webSearch: Boolean = false,
        tools: List<ModelTool> = emptyList(),
        toolsClosed: Boolean = false
    ): JsonObject = buildJsonObject {
        put("model", model)
        put("input", input)
        put("stream", stream)
        put("store", false)
        if (webSearch) {
            put("tools", JsonArray(listOf(buildJsonObject { put("type", "web_search") })))
            put("tool_choice", "auto")
        } else if (tools.isNotEmpty()) {
            put("tools", ToolMessages.responsesTools(tools))
            if (toolsClosed) put("tool_choice", "none")
            // Reasoning goes back with the tool's answer, sealed, because nothing is stored. Other models refuse this field.
            if (reasoningEffort != null || reasons.containsMatchIn(model)) put("include", JsonArray(listOf(JsonPrimitive("reasoning.encrypted_content"))))
        }
        // The service refuses less than 16.
        maxOutputTokens?.let { put("max_output_tokens", it.coerceAtLeast(16)) }
        reasoningEffort?.let { effort -> put("reasoning", buildJsonObject { put("effort", effort) }) }
    }

    private val reasons = Regex("(^|/)(o\\d|gpt-([5-9]|\\d\\d))")

    /** One event from the stream, or the whole body of a non-streamed reply, reduced to what Pagoda uses. */
    internal sealed interface ResponsesEvent {
        data class Text(val delta: String) : ResponsesEvent
        data class Thinking(val delta: String) : ResponsesEvent
        /** [incomplete] is true for `response.incomplete` (for example the output token limit was hit). */
        class Finished(val response: JsonObject?, val incomplete: Boolean) : ResponsesEvent
        class Failed(val error: ProviderError) : ResponsesEvent
        object Ignored : ResponsesEvent
    }

    /**
     * Reads one SSE data payload. The event type comes from the JSON "type" field, or from the SSE "event:" line
     * when the JSON has none. Unknown events (created, in_progress, output_item.*, content_part.*) are ignored.
     */
    internal fun parseEvent(
        payload: String, eventName: String?, serviceName: String?, citations: ResponseCitations? = null,
        markNonText: () -> Unit = {}
    ): ResponsesEvent {
        val trimmed = payload.trim()
        if (trimmed.isEmpty() || trimmed == "[DONE]") return ResponsesEvent.Ignored
        val obj = runCatching { json.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
            ?: return ResponsesEvent.Ignored.also { markNonText() }
        val type = stringOf(obj["type"]) ?: eventName.orEmpty()
        // A tool start need not produce a user-visible delta. Keep the event ignored by the UI,
        // but close the retry gate even when the stream fails before the tool is complete.
        val plain = when (type) {
            "response.output_text.delta", "response.output_text.done", "response.created", "response.in_progress",
            "response.completed" -> true
            "response.output_item.added", "response.output_item.done" ->
                stringOf((obj["item"] as? JsonObject)?.get("type")) == "message"
            "response.content_part.added", "response.content_part.done" ->
                stringOf((obj["part"] as? JsonObject)?.get("type")) == "output_text"
            "response.failed", "error" -> !mixedFailure(obj)
            else -> false
        }
        if (!plain) markNonText()
        citations?.observe(type, obj)
        return when (type) {
            "response.output_text.delta", "response.refusal.delta" ->
                stringOf(obj["delta"])?.takeIf { it.isNotEmpty() }?.let { ResponsesEvent.Text(it) } ?: ResponsesEvent.Ignored
            "response.reasoning_summary_text.delta", "response.reasoning_text.delta" ->
                stringOf(obj["delta"])?.takeIf { it.isNotEmpty() }?.let { ResponsesEvent.Thinking(it) } ?: ResponsesEvent.Ignored
            "response.completed" -> ResponsesEvent.Finished(obj["response"] as? JsonObject, incomplete = false)
            "response.incomplete" -> ResponsesEvent.Finished(obj["response"] as? JsonObject, incomplete = true)
            "response.failed" -> {
                val nested = (obj["response"] as? JsonObject)?.get("error")
                ResponsesEvent.Failed(errorFrom(nested ?: obj["error"], serviceName, FAILED_MESSAGE))
            }
            "response.cancelled" -> ResponsesEvent.Failed(
                emptyReply(serviceName, "status=cancelled; response did not complete").error
            )
            // A stream-level error event: {"type":"error","code":...,"message":...}.
            "error" -> ResponsesEvent.Failed(errorFrom(obj, serviceName, FAILED_MESSAGE))
            else -> ResponsesEvent.Ignored
        }
    }

    // An error and an output item may share an envelope. A malformed non-null output isn't proof of no work.
    private fun mixedFailure(root: JsonObject): Boolean {
        fun hasOutput(obj: JsonObject?): Boolean = when (val output = obj?.get("output")) {
            null, JsonNull -> false
            is JsonArray -> output.isNotEmpty()
            else -> true
        }
        val response = root["response"]
        return hasOutput(root) || hasOutput(root["error"] as? JsonObject) ||
            (response != null && response != JsonNull && (response !is JsonObject || hasOutput(response)))
    }

    /** Maps an error object (or an "error" event) through the same classifier chat uses. Never null. */
    internal fun errorFrom(errorElement: JsonElement?, serviceName: String?, fallback: String): ProviderError {
        if (errorElement == null || errorElement == JsonNull) {
            return ProviderError(ProviderErrorCategory.UNKNOWN_PROTOCOL, userMessage = fallback, sourceLayer = "relay")
        }
        val payload = buildJsonObject { put("error", errorElement) }.toString()
        return RelayErrorClassifier.classifySseErrorPayload(payload, ProviderRoute.GEMINI_HYDROGEN_RELAY, serviceName)
            ?: ProviderError(ProviderErrorCategory.UNKNOWN_PROTOCOL, userMessage = fallback, sourceLayer = "relay")
    }

    /** A non-2xx answer. A 404/405/501 on the Responses path is an older or partial server, named as such. */
    fun httpError(
        code: Int, body: String, retryAfter: String?, serviceName: String?, webSearch: Boolean = false
    ): ProviderError {
        if (webSearch && (code == 400 || code == 422) &&
            (body.contains("web_search", ignoreCase = true) || body.contains("web search", ignoreCase = true))
        ) {
            return ProviderError(
                category = ProviderErrorCategory.UNSUPPORTED_CAPABILITY,
                httpStatus = code,
                userMessage = "This model couldn't use web search. Turn off Web in the composer and retry, or choose another model.",
                technicalDetail = "POST /v1/responses with web search -> $code",
                sourceLayer = "relay"
            )
        }
        if ((code == 404 || code == 405 || code == 501) && !body.lowercase().contains("model")) {
            return ProviderError(
                category = ProviderErrorCategory.UNSUPPORTED_CAPABILITY,
                httpStatus = code,
                userMessage = "${serviceName ?: "This server"} doesn't offer the Responses API at /v1/responses. " +
                    "Switch to Chat Completions in Advanced settings.",
                technicalDetail = "POST /v1/responses -> $code",
                sourceLayer = "relay"
            )
        }
        return RelayErrorClassifier.classifyHttpError(code, body, retryAfter, ProviderRoute.GEMINI_HYDROGEN_RELAY, serviceName)
    }

    /** Text of every assistant `output_text` part in a finished response object (empty when there is none). */
    internal fun outputText(response: JsonObject?): String = outputItems(response)
        .filter { stringOf(it["type"]) == "message" }
        .flatMap { (it["content"] as? JsonArray).orEmpty() }
        .mapNotNull { part ->
            val obj = part as? JsonObject ?: return@mapNotNull null
            when (stringOf(obj["type"])) {
                "output_text" -> stringOf(obj["text"])
                "refusal" -> stringOf(obj["refusal"])
                else -> null
            }
        }
        .joinToString("")

    /** Reasoning-summary text in a finished response object, when the model returned any. */
    internal fun reasoningText(response: JsonObject?): String = outputItems(response)
        .filter { stringOf(it["type"]) == "reasoning" }
        .flatMap { (it["summary"] as? JsonArray).orEmpty() }
        .mapNotNull { part -> (part as? JsonObject)?.let { stringOf(it["text"]) } }
        .joinToString("")

    private fun outputItems(response: JsonObject?): List<JsonObject> =
        (response?.get("output") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    /** Token counts from a finished response. Null when the server sent no usage block. */
    fun usageOf(response: JsonObject?): TokenUsage? = ReportedUsage.responses(response)

    /** What a stream or whole reply has produced so far. Mutated only by [apply]. */
    internal class Accumulator(webSearch: Boolean = false, val tools: Boolean = false) {
        /** Finished output items as they arrive. Some services leave them out of the last event. */
        val items = mutableListOf<JsonObject>()
        val citations = if (webSearch) ResponseCitations() else null
        val text = StringBuilder()
        val thinking = StringBuilder()
        var finished: ResponsesEvent.Finished? = null
        var error: ProviderError? = null
        var nonText = false

        fun accept(event: ResponsesEvent) {
            when (event) {
                is ResponsesEvent.Text -> text.append(event.delta)
                is ResponsesEvent.Thinking -> thinking.append(event.delta)
                is ResponsesEvent.Finished -> finished = event
                is ResponsesEvent.Failed -> error = event.error
                ResponsesEvent.Ignored -> Unit
            }
        }
    }

    /**
     * Reads server-sent events until a terminal event. Text and reasoning deltas go to [onStreamDelta] as they arrive;
     * the frame handling is the standard one: "data:" lines join into one payload, a blank line ends the event, and
     * "event:" names the type when the JSON has none. Checks cancellation before each line.
     */
    suspend fun readEventStream(
        input: InputStream,
        serviceName: String?,
        acc: Accumulator,
        onStreamDelta: suspend (StreamDelta) -> Unit
    ) {
        input.bufferedReader(Charsets.UTF_8).use { reader ->
            val data = mutableListOf<String>()
            var eventName: String? = null
            // Returns false once a terminal event has been applied, so the caller stops reading.
            suspend fun dispatch(): Boolean {
                if (data.isEmpty()) {
                    eventName = null
                    return true
                }
                val payload = data.joinToString("\n")
                data.clear()
                val event = parseEvent(payload, eventName, serviceName, acc.citations) { acc.nonText = true }
                if (acc.tools && "output_item.done" in payload) runCatching { json.parseToJsonElement(payload) as? JsonObject }.getOrNull()
                    ?.takeIf { stringOf(it["type"]) == "response.output_item.done" }?.let { (it["item"] as? JsonObject)?.let(acc.items::add) }
                eventName = null
                return when (event) {
                    is ResponsesEvent.Text -> {
                        acc.accept(event)
                        onStreamDelta(StreamDelta(textDelta = event.delta))
                        true
                    }
                    is ResponsesEvent.Thinking -> {
                        acc.accept(event)
                        onStreamDelta(StreamDelta(thinkingDelta = event.delta))
                        true
                    }
                    is ResponsesEvent.Finished, is ResponsesEvent.Failed -> {
                        acc.accept(event)
                        false
                    }
                    ResponsesEvent.Ignored -> true
                }
            }
            while (true) {
                currentCoroutineContext().ensureActive()
                val line = reader.readLine() ?: break
                when {
                    line.isEmpty() -> if (!dispatch()) return
                    line.startsWith("data:") -> data += line.removePrefix("data:").trimStart()
                    line.startsWith("event:") -> eventName = line.removePrefix("event:").trim()
                    else -> Unit // comments (":"), id: and retry: carry nothing Pagoda uses
                }
            }
            if (data.isNotEmpty()) {
                // Keep a last partial event for the user, never as permission to repeat a request.
                acc.nonText = true
                dispatch()
            }
        }
    }

    /** Turns what was read into the chat result: text, reasoning, usage, or the honest failure. */
    fun finish(
        acc: Accumulator,
        model: String,
        usedVision: Boolean,
        streamed: Boolean,
        serviceName: String?
    ): ChatDispatchResult {
        acc.error?.let { return ChatDispatchResult.Failure(it, acc.nonText || acc.thinking.isNotEmpty()) }
        val finished = acc.finished
        val response = finished?.response
        val text = acc.text.toString().ifEmpty { outputText(response) }
        val thinking = acc.thinking.toString().ifEmpty { reasoningText(response) }.ifBlank { null }
        if (finished == null) {
            // The stream stopped before a terminal event. Keep what arrived, marked as interrupted, as chat does.
            if (text.isBlank()) return emptyReply(serviceName, "stream ended without a completion event")
            return ChatDispatchResult.Success(
                assistantText = text,
                modelId = model,
                turnMetadata = GeminiTurnMetadata(
                    thinkingSummary = thinking, finishReason = "stream_interrupted", isTruncated = true,
                    webSearch = acc.citations?.finish(null, text)
                ),
                usedVision = usedVision,
                wasStreamed = streamed
            )
        }
        if (acc.tools && !finished.incomplete) {
            val items = outputItems(response).ifEmpty { acc.items }
            val calls = ToolMessages.responsesCalls(items)
            if (calls.isNotEmpty()) return ChatDispatchResult.Success(
                assistantText = text,
                modelId = model,
                turnMetadata = GeminiTurnMetadata(thinkingSummary = thinking, toolCalls = calls, finishReason = "tool_calls"),
                usedVision = usedVision,
                wasStreamed = streamed,
                usage = usageOf(response),
                toolReply = JsonArray(items)
            )
        }
        val reason = (response?.get("incomplete_details") as? JsonObject)?.let { stringOf(it["reason"]) }
        if (text.isBlank()) {
            return if (reason == "content_filter") {
                ChatDispatchResult.Failure(
                    ProviderError(
                        category = ProviderErrorCategory.CONTENT_FILTERED,
                        userMessage = SseStreamReader.filteredMessage(serviceName),
                        technicalDetail = "status=incomplete; reason=content_filter",
                        sourceLayer = "provider_policy"
                    )
                )
            } else {
                emptyReply(serviceName, "status=${stringOf(response?.get("status")) ?: "completed"}; no output text")
                    .copy(cutShort = finished.incomplete && (reason == null || reason == "max_output_tokens"))
            }
        }
        val truncated = finished.incomplete
        return ChatDispatchResult.Success(
            assistantText = text,
            modelId = model,
            turnMetadata = GeminiTurnMetadata(
                thinkingSummary = thinking,
                finishReason = when {
                    !truncated -> "stop"
                    reason == null || reason == "max_output_tokens" -> "length"
                    else -> reason
                },
                isTruncated = truncated,
                webSearch = acc.citations?.finish(response, text)
            ),
            usedVision = usedVision,
            wasStreamed = streamed,
            usage = usageOf(response)
        )
    }

    /** A whole (non-streamed) reply body. A JSON error envelope or a failed status is an error, never empty text. */
    fun finishJsonBody(
        body: String, model: String, usedVision: Boolean, serviceName: String?, webSearch: Boolean = false, tools: Boolean = false
    ): ChatDispatchResult {
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            ?: return emptyReply(serviceName, SecretRedactor.redact(body.takeWhole(400)).ifBlank { "(empty reply)" })
        val error = root["error"]
        if (error != null && error != JsonNull) {
            return ChatDispatchResult.Failure(errorFrom(error, serviceName, FAILED_MESSAGE), mixedFailure(root))
        }
        val status = stringOf(root["status"])
        if (status == "failed") {
            return ChatDispatchResult.Failure(errorFrom(root["error"], serviceName, FAILED_MESSAGE), mixedFailure(root))
        }
        if (status == "queued" || status == "in_progress" || status == "cancelled") {
            return emptyReply(serviceName, "status=$status; response did not complete")
        }
        val acc = Accumulator(webSearch, tools)
        acc.accept(ResponsesEvent.Finished(root, incomplete = status == "incomplete"))
        return finish(acc, model, usedVision, streamed = false, serviceName = serviceName)
    }

    /** Reads a successful answer: SSE when streaming was asked for and the server sent it, otherwise one JSON body. */
    suspend fun readSuccess(
        contentType: String?,
        useStream: Boolean,
        openBody: () -> InputStream?,
        model: String,
        usedVision: Boolean,
        serviceName: String?,
        webSearch: Boolean = false,
        tools: Boolean = false,
        onStreamDelta: suspend (StreamDelta) -> Unit
    ): ChatDispatchResult {
        if (useStream && contentType?.lowercase().orEmpty().contains("text/event-stream")) {
            val acc = Accumulator(webSearch, tools)
            readEventStream(openBody() ?: ByteArrayInputStream(ByteArray(0)), serviceName, acc, onStreamDelta)
            return finish(acc, model, usedVision, streamed = true, serviceName = serviceName)
        }
        val body = openBody()?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        return finishJsonBody(body, model, usedVision, serviceName, webSearch, tools)
    }

    /** [take] that never ends on half of an emoji's surrogate pair, so a cut detail stays valid text. */
    private fun String.takeWhole(max: Int): String {
        if (length <= max) return this
        val end = if (max > 0 && this[max - 1].isHighSurrogate()) max - 1 else max
        return substring(0, end)
    }

    private fun emptyReply(serviceName: String?, technical: String): ChatDispatchResult.Failure =
        ChatDispatchResult.Failure(
            ProviderError(
                category = ProviderErrorCategory.UNKNOWN_PROTOCOL,
                userMessage = SseStreamReader.emptyReplyMessage(serviceName),
                technicalDetail = technical,
                sourceLayer = "relay"
            )
        )

    private fun stringOf(element: JsonElement?): String? =
        (element as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull


    private const val FAILED_MESSAGE = "The provider couldn't finish this reply. Tap Try again, or pick another model."
}
