package com.hydrogen.ai.network

import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.ThinkingSplitter
import com.hydrogen.ai.model.ToolCallRecord
import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull

internal data class AccumulatedStreamResult(
    val text: String,
    val metadata: GeminiTurnMetadata?,
    val isContentFiltered: Boolean,
    val streamError: ProviderError? = null,
    val unsafeToRepeat: Boolean = false,
    val usage: TokenUsage? = null
)

internal object SseStreamReader {

    const val FILTERED_MESSAGE =
        "The provider's safety filter blocked this reply. Try rewording your message."
    const val EMPTY_REPLY_MESSAGE =
        "The AI sent back an empty reply. Tap Try again, or pick another model."

    /** [take] that never ends on half of an emoji's surrogate pair, so a cut detail stays valid text. */
    private fun String.takeWhole(max: Int): String {
        if (length <= max) return this
        val end = if (max > 0 && this[max - 1].isHighSurrogate()) max - 1 else max
        return substring(0, end)
    }

    fun filteredMessage(serviceName: String?): String =
        if (serviceName == null) FILTERED_MESSAGE
        else "$serviceName's safety filter blocked this reply. Try rewording your message."

    /** A body that isn't a model reply at all, such as a proxy or sign-in page, isn't an empty reply. */
    fun unreadableReplyMessage(serviceName: String?): String =
        "${serviceName ?: "The server"} sent back something that isn't a reply, such as a web page. " +
            "Check the server address, then tap Try again."

    /**
     * Only a JSON object or array can be a model's response. The parser also accepts a bare word, so a short status
     * page such as `<html>Offline</html>` would otherwise count as JSON and be called an empty reply (#173).
     */
    private fun isResponseObject(body: String): Boolean =
        runCatching { Json.parseToJsonElement(body) }.getOrNull().let { it is JsonObject || it is JsonArray }

    fun emptyReplyMessage(serviceName: String?): String =
        if (serviceName == null) EMPTY_REPLY_MESSAGE
        else "$serviceName sent back an empty reply. Tap Try again, or pick another model."

    /** A provider error can arrive in the same frame as a tool call or other partial output. */
    private fun errorWithOutput(payload: String): Boolean {
        val root = Json.parseToJsonElement(payload) as? JsonObject ?: return true
        return listOf("choices", "candidates", "content", "output", "delta", "tool_calls", "promptFeedback").any {
            val field = root[it]
            field != null && field != JsonNull && (field !is JsonArray || field.isNotEmpty())
        }
    }

    suspend fun handleSuccessResponse(
        conn: HttpURLConnection,
        useStream: Boolean,
        model: String,
        usedVision: Boolean,
        sourceLayer: String,
        onStreamDelta: suspend (StreamDelta) -> Unit,
        route: ProviderRoute = ProviderRoute.GEMINI_HYDROGEN_RELAY,
        onRawEvent: ((String) -> Unit)? = null,
        serviceName: String? = null
    ): ChatDispatchResult = handleSuccessBody(
        code = conn.responseCode,
        contentType = conn.contentType,
        openBody = { conn.inputStream },
        useStream = useStream,
        model = model,
        usedVision = usedVision,
        sourceLayer = sourceLayer,
        onStreamDelta = onStreamDelta,
        route = route,
        onRawEvent = onRawEvent,
        serviceName = serviceName
    )

    /** Same as [handleSuccessResponse] for any transport (e.g. the Wi-Fi socket transport); [openBody] is read once. */
    suspend fun handleSuccessBody(
        code: Int,
        contentType: String?,
        openBody: () -> InputStream?,
        useStream: Boolean,
        model: String,
        usedVision: Boolean,
        sourceLayer: String,
        onStreamDelta: suspend (StreamDelta) -> Unit,
        route: ProviderRoute = ProviderRoute.GEMINI_HYDROGEN_RELAY,
        onRawEvent: ((String) -> Unit)? = null,
        serviceName: String? = null
    ): ChatDispatchResult {
        val type = contentType?.lowercase().orEmpty()
        if (useStream && type.contains("text/event-stream")) {
            val streamed = readSseStream(openBody() ?: ByteArrayInputStream(ByteArray(0)), onStreamDelta, route, onRawEvent, serviceName)
            if (streamed.streamError != null) {
                return ChatDispatchResult.Failure(streamed.streamError, streamed.unsafeToRepeat)
            }
            if (streamed.isContentFiltered && streamed.text.isBlank()) {
                return ChatDispatchResult.Failure(
                    ProviderError(
                        category = ProviderErrorCategory.CONTENT_FILTERED,
                        httpStatus = code,
                        userMessage = filteredMessage(serviceName),
                        technicalDetail = "finishReason=${streamed.metadata?.finishReason ?: "filtered"}",
                        sourceLayer = sourceLayer
                    )
                )
            }
            if (streamed.text.isBlank() && streamed.metadata?.toolCalls.isNullOrEmpty()) {
                val interrupted = streamed.metadata?.isTruncated == true
                return ChatDispatchResult.Failure(
                    ProviderError(
                        category = ProviderErrorCategory.UNKNOWN_PROTOCOL,
                        httpStatus = code,
                        userMessage = if (interrupted) "The reply ended before an answer was ready. Tap Try again, or pick another model."
                            else emptyReplyMessage(serviceName),
                        technicalDetail = "stream ended without assistant text; finishReason=${streamed.metadata?.finishReason}",
                        sourceLayer = sourceLayer
                    ),
                    unsafeToRepeat = false,
                    cutShort = interrupted && streamed.metadata?.finishReason != "stream_interrupted"
                )
            }
            return ChatDispatchResult.Success(
                assistantText = streamed.text,
                modelId = model,
                turnMetadata = streamed.metadata,
                usedVision = usedVision,
                wasStreamed = true,
                usage = streamed.usage
            )
        }
        val body = openBody()?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        onRawEvent?.invoke(body)
        // Some gateways return a JSON error envelope with HTTP 200.
        RelayErrorClassifier.classifySseErrorPayload(body, route, serviceName)?.let {
            return ChatDispatchResult.Failure(it, errorWithOutput(body))
        }
        val parsed = RelayResponseParser.parseCompleteResponse(body)?.let { whole ->
            // Inline <think> blocks from local reasoning models go to the thought line, not the answer.
            val split = ThinkingSplitter.split(whole.text)
            if (split.thinking.isEmpty()) {
                whole
            } else {
                whole.copy(
                    text = split.answer,
                    thinkingText = listOf(whole.thinkingText, split.thinking).filter { it.isNotBlank() }.joinToString("\n")
                )
            }
        }
        if (parsed?.isContentFiltered == true && parsed.text.isBlank()) {
            return ChatDispatchResult.Failure(
                ProviderError(
                    category = ProviderErrorCategory.CONTENT_FILTERED,
                    httpStatus = code,
                    userMessage = filteredMessage(serviceName),
                    technicalDetail = SecretRedactor.redact("finishReason=${parsed.finishReason ?: "filtered"}; " + body.takeWhole(400)),
                    sourceLayer = sourceLayer
                )
            )
        }
        if (parsed == null || (parsed.text.isBlank() && parsed.toolCalls.isEmpty())) {
            return ChatDispatchResult.Failure(
                ProviderError(
                    category = ProviderErrorCategory.UNKNOWN_PROTOCOL,
                    httpStatus = code,
                    userMessage = if (body.isNotBlank() && !isResponseObject(body)) unreadableReplyMessage(serviceName)
                        else emptyReplyMessage(serviceName),
                    technicalDetail = SecretRedactor.redact(body.takeWhole(400)).ifBlank { "(empty reply)" },
                    sourceLayer = sourceLayer
                ),
                unsafeToRepeat = false,
                cutShort = parsed?.isTruncated == true
            )
        }
        return ChatDispatchResult.Success(
            assistantText = parsed.text,
            modelId = model,
            turnMetadata = RelayResponseParser.toMetadata(
                parsed.thoughtSignature, parsed.thinkingText, parsed.toolCalls, parsed.finishReason, parsed.isTruncated
            ),
            usedVision = usedVision,
            wasStreamed = false,
            usage = parsed.usage
        )
    }

    suspend fun readSseStream(
        inputStream: InputStream,
        onDelta: suspend (StreamDelta) -> Unit,
        route: ProviderRoute = ProviderRoute.GEMINI_HYDROGEN_RELAY,
        /** Sees every event's raw JSON (e.g. to collect web-search sources); must not throw. */
        onRawEvent: ((String) -> Unit)? = null,
        /** Names the service in a mid-stream error ("Anthropic is busy..."); null for your own server. */
        serviceName: String? = null
    ): AccumulatedStreamResult {
        val textBuilder = StringBuilder()
        val thinkingBuilder = StringBuilder()
        var latestSignature: String? = null
        var finishReason: String? = null
        var isTruncated = false
        var receivedDone = false
        var usage: TokenUsage? = null
        var isFiltered = false
        var streamError: ProviderError? = null
        var transportInterrupted = false
        var transportError: IOException? = null
        var closeError: IOException? = null
        var receivedOutput = false
        var nonText = false
        val toolCalls = mutableListOf<ToolCallRecord>()
        // Index is stable across OpenAI delta events even when subsequent events omit the id and name.
        data class PendingTool(var id: String? = null, val name: StringBuilder = StringBuilder(),
            val arguments: StringBuilder = StringBuilder(), val signatures: MutableMap<String, String> = mutableMapOf())
        val pendingTools = sortedMapOf<Int, PendingTool>()
        // Inline <think> blocks from local reasoning models stream to the thought line, not the answer.
        val splitter = ThinkingSplitter()

        suspend fun emit(delta: StreamDelta) {
            currentCoroutineContext().ensureActive()
            onDelta(delta)
        }

        suspend fun accept(chunk: ParsedAssistantChunk) {
            currentCoroutineContext().ensureActive()
            if (chunk.nonTextOutput) nonText = true
            // Repeated events are cumulative. A later content frame invalidates an earlier count.
            usage = chunk.usage
            receivedOutput = receivedOutput || chunk.text.isNotEmpty() || chunk.thinkingText.isNotEmpty() ||
                chunk.toolCalls.isNotEmpty() || chunk.toolCallFragments.isNotEmpty()
            val part = splitter.feed(chunk.text)
            val thinkingDelta = chunk.thinkingText + part.thinking
            if (part.answer.isNotEmpty()) textBuilder.append(part.answer)
            if (thinkingDelta.isNotEmpty()) thinkingBuilder.append(thinkingDelta)
            if (!chunk.thoughtSignature.isNullOrBlank()) latestSignature = chunk.thoughtSignature
            if (chunk.toolCalls.isNotEmpty()) toolCalls += chunk.toolCalls
            for (fragment in chunk.toolCallFragments) {
                val pending = pendingTools.getOrPut(fragment.index) { PendingTool() }
                if (!fragment.id.isNullOrBlank()) pending.id = fragment.id
                fragment.name?.let { pending.name.append(it) }
                fragment.arguments?.let { pending.arguments.append(it) }
                pending.signatures.putAll(fragment.chatSignatures)
            }
            if (!chunk.finishReason.isNullOrBlank()) finishReason = chunk.finishReason
            if (chunk.isTruncated) isTruncated = true
            if (chunk.isContentFiltered) isFiltered = true
            emit(
                StreamDelta(
                    textDelta = part.answer,
                    thinkingDelta = thinkingDelta,
                    thoughtSignature = chunk.thoughtSignature,
                    toolCalls = chunk.toolCalls,
                    finishReason = chunk.finishReason
                )
            )
        }

        // A close failure must not erase an already completed answer, or replace a primary provider error.
        val closingTracked = object : FilterInputStream(inputStream) {
            override fun close() {
                try { super.close() } catch (error: IOException) { closeError = error }
            }
        }
        closingTracked.bufferedReader(Charsets.UTF_8).use { reader ->
            val dataLines = mutableListOf<String>()
            var firstLine = true
            while (true) {
                currentCoroutineContext().ensureActive()
                val nextLine = try {
                    reader.readLine()
                } catch (error: IOException) {
                    // Closing a blocked socket is how Stop works: cancellation must win over a transport error.
                    currentCoroutineContext().ensureActive()
                    if (!receivedOutput && !isFiltered) throw error
                    transportInterrupted = true
                    transportError = error
                    break
                }
                currentCoroutineContext().ensureActive()
                if (nextLine == null) break
                val line = if (firstLine) nextLine.removePrefix("\uFEFF") else nextLine
                firstLine = false
                if (line.isEmpty()) {
                    if (dataLines.isNotEmpty()) {
                        val payload = dataLines.joinToString("\n")
                        dataLines.clear()
                        onRawEvent?.invoke(payload)
                        if (payload.trim() == "[DONE]") { receivedDone = true; break }
                        val chunk = RelayResponseParser.parseSseEventData(payload)
                        if (chunk != null) {
                            accept(chunk)
                        } else {
                            val err = RelayErrorClassifier.classifySseErrorPayload(payload, route, serviceName)
                            if (err != null) {
                                if (errorWithOutput(payload)) nonText = true
                                streamError = err
                                break
                            }
                            // A malformed or unknown frame cannot prove that only text was produced.
                            nonText = true
                        }
                    }
                } else if (line.startsWith("data:")) {
                    dataLines += line.removePrefix("data:").trimStart()
                }
            }
            if (!transportInterrupted && streamError == null && dataLines.isNotEmpty()) {
                val payload = dataLines.joinToString("\n")
                onRawEvent?.invoke(payload)
                if (payload.trim() == "[DONE]") {
                    receivedDone = true
                } else {
                    val chunk = RelayResponseParser.parseSseEventData(payload)
                    if (chunk != null) {
                        accept(chunk)
                    } else {
                        streamError = RelayErrorClassifier.classifySseErrorPayload(payload, route, serviceName)
                        // Surface a final error at EOF, but only a framed event is safe to retry.
                        if (streamError != null) nonText = true
                    }
                }
            }
        }
        currentCoroutineContext().ensureActive()
        if (streamError == null) {
            // Emit assembled records once, not misleading half-JSON tool arguments during streaming.
            val terminal = receivedDone || finishReason.equals("tool_calls", ignoreCase = true) ||
                finishReason.equals("stop", ignoreCase = true)
            val assembled = if (!terminal || isTruncated || isFiltered) emptyList() else
                pendingTools.mapNotNull { (index, pending) ->
                    val name = pending.name.toString()
                    // The request is complete here, so no arguments at all means "none". Some servers write that as an empty text.
                    val arguments = pending.arguments.toString().ifBlank { "{}" }
                    // Never surface a half-assembled request.
                    val valid = runCatching { Json.parseToJsonElement(arguments) is JsonObject }.getOrDefault(false)
                    if (name.isBlank() || !valid) null
                    else ToolCallRecord(pending.id ?: "call_stream_$index", name, arguments, chatSignatures = pending.signatures)
                }
            if (assembled.size < pendingTools.size && !isFiltered && !isTruncated) {
                isTruncated = true
                finishReason = "tool_call_incomplete"
            }
            if (assembled.isNotEmpty()) {
                toolCalls += assembled
                emit(StreamDelta(toolCalls = assembled))
            }
        }
        // Accepted answer text is kept even when the next event is a provider error.
        val tail = splitter.finish()
        if (!tail.isEmpty()) {
            textBuilder.append(tail.answer)
            thinkingBuilder.append(tail.thinking)
            emit(StreamDelta(textDelta = tail.answer, thinkingDelta = tail.thinking))
        }
        var finalText = textBuilder.toString()
        var finalThinking = thinkingBuilder.toString()
        if (!splitter.sawThinkingBlock) {
            // The template opened the block in the prompt, so only "</think>" appeared: fix the saved reply.
            ThinkingSplitter.splitOrphanClose(finalText)?.let { orphan ->
                finalText = orphan.answer
                finalThinking = listOf(finalThinking, orphan.thinking).filter { it.isNotBlank() }.joinToString("\n")
            }
        }

        currentCoroutineContext().ensureActive()
        val failedTransport = transportError ?: closeError
        if (streamError == null && failedTransport != null && finalText.isBlank() && toolCalls.isEmpty() && !isFiltered) {
            // Thinking and incomplete tool fragments are not an answer; retain the real network error.
            throw failedTransport
        }

        val interrupted = streamError == null && !receivedDone && finishReason.isNullOrBlank() && receivedOutput
        return AccumulatedStreamResult(
            text = finalText,
            metadata = RelayResponseParser.toMetadata(
                thoughtSignature = latestSignature,
                thinkingSummary = finalThinking,
                toolCalls = toolCalls,
                finishReason = if (interrupted) "stream_interrupted" else finishReason,
                isTruncated = isTruncated || interrupted
            ),
            isContentFiltered = isFiltered,
            streamError = streamError,
            usage = if (interrupted || streamError != null) null else usage,
            unsafeToRepeat = nonText || isFiltered || isTruncated || !finishReason.isNullOrBlank() ||
                latestSignature != null || finalThinking.isNotEmpty() || pendingTools.isNotEmpty() || toolCalls.isNotEmpty()
        )
    }
}
