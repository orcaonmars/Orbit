package com.hydrogen.ai.model

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * The speech models Pagoda can talk to live, with OpenAI's published rates (read on 2026-12-23).
 * Rates are billionths of a USD per token.
 */
enum class LiveModel(
    val id: String,
    val audioIn: Long,
    val audioOut: Long,
    val textIn: Long,
    val textOut: Long,
    val cachedAudio: Long,
    val cachedText: Long
) {
    MINI("gpt-realtime-2.1-mini", 10_000, 20_000, 600, 2_400, 300, 60),
    FULL("gpt-realtime-2.1", 32_000, 64_000, 4_000, 24_000, 400, 400);

    /**
     * A minute shared evenly between both speakers, before there is much conversation to read again: 10 tokens for a
     * second of the person's voice and 20 for a second of the model's, plus writing down what the person said.
     */
    val minuteNanoUsd: Long get() = 30 * (10 * audioIn + 20 * audioOut + LiveProtocol.TRANSCRIPT_SECOND_NANO)

    companion object {
        /** Only OpenAI's own address, with the person's own key. */
        fun offered(config: RelayConfig): List<LiveModel> =
            if (config.route == ProviderRoute.GEMINI_HYDROGEN_RELAY && PictureModel.service(config) == ProviderPreset.OPENAI) entries.toList()
            else emptyList()
    }
}

/** What the service charged for one spoken answer. [nanoUsd] is Pagoda's estimate at the published rates. */
data class LiveCost(val input: Int?, val output: Int?, val cached: Int?, val nanoUsd: Long?)

sealed interface LiveEvent {
    data object Ready : LiveEvent
    data object TalkStarted : LiveEvent
    data object TalkStopped : LiveEvent
    /** The person's turn has its place in the conversation. Its words follow in [Heard]. */
    data class TurnKept(val item: String) : LiveEvent
    /** Null [text]: the service couldn't write it down. */
    data class Heard(val item: String, val text: String?, val nanoUsd: Long) : LiveEvent
    data object AnswerStarted : LiveEvent
    data class Sound(val item: String, val pcm: ByteArray) : LiveEvent
    data class Words(val item: String, val text: String) : LiveEvent
    data class AnswerDone(val cost: LiveCost?, val failure: String?) : LiveEvent
    data class Problem(val code: String, val message: String) : LiveEvent
    data object Other : LiveEvent
}

/** The messages of OpenAI's Realtime API that Pagoda uses. No network and no audio, so tests cover all of it. */
object LiveProtocol {
    const val SAMPLE_RATE = 24_000
    const val TRANSCRIBER = "gpt-transcribe"
    /** US$0.0045 a minute. */
    const val TRANSCRIPT_SECOND_NANO = 75_000L
    const val MAX_MESSAGES = 30
    const val MAX_HISTORY = 12_000
    /** Every answer reads the conversation again. Older turns drop out beyond this, so the price can't keep climbing. */
    const val MAX_CONTEXT_TOKENS = 12_000
    private const val MAX_ANSWER_TOKENS = 4_096
    private const val STYLE = "You are talking with the person by voice. Speak the way people talk: short sentences, no lists, no headings, " +
        "no formatting. Answer in the language they speak. Say so when you are not sure what you heard."

    private val json = Json { ignoreUnknownKeys = true }

    fun setup(model: LiveModel, instructions: String): String = buildJsonObject {
        put("type", "session.update")
        putJsonObject("session") {
            put("type", "realtime")
            put("model", model.id)
            put("instructions", if (instructions.isBlank()) STYLE else instructions.trim() + "\n\n" + STYLE)
            putJsonArray("output_modalities") { add("audio") }
            put("max_output_tokens", MAX_ANSWER_TOKENS)
            putJsonObject("truncation") {
                put("type", "retention_ratio")
                put("retention_ratio", 0.8)
                putJsonObject("token_limits") { put("post_instructions", MAX_CONTEXT_TOKENS) }
            }
            putJsonObject("audio") {
                putJsonObject("input") {
                    pcm("format")
                    putJsonObject("transcription") { put("model", TRANSCRIBER) }
                    putJsonObject("turn_detection") {
                        put("type", "semantic_vad")
                        put("create_response", true)
                        put("interrupt_response", true)
                    }
                }
                putJsonObject("output") {
                    pcm("format")
                    put("voice", "marin")
                }
            }
        }
    }.toString()

    private fun kotlinx.serialization.json.JsonObjectBuilder.pcm(name: String) = putJsonObject(name) {
        put("type", "audio/pcm")
        put("rate", SAMPLE_RATE)
    }

    /** The newest finished messages as text, oldest first. Files and pictures stay on the phone. */
    fun history(messages: List<ChatMessage>): List<ChatMessage> {
        var room = MAX_HISTORY
        return messages.asReversed().asSequence()
            .filter { it.role != MessageRole.SYSTEM && it.status == MessageStatus.COMPLETED && !it.comparison && it.content.isNotBlank() }
            .take(MAX_MESSAGES)
            .takeWhile { room -= it.content.length; room >= 0 }
            .toList().asReversed()
    }

    fun message(message: ChatMessage): String = buildJsonObject {
        put("type", "conversation.item.create")
        putJsonObject("item") {
            put("type", "message")
            put("role", if (message.role == MessageRole.USER) "user" else "assistant")
            putJsonArray("content") {
                add(buildJsonObject {
                    put("type", if (message.role == MessageRole.USER) "input_text" else "output_text")
                    put("text", message.content)
                })
            }
        }
    }.toString()

    fun sound(pcm: ByteArray): String =
        "{\"type\":\"input_audio_buffer.append\",\"audio\":\"" + Base64.getEncoder().encodeToString(pcm) + "\"}"

    fun cancel(): String = "{\"type\":\"response.cancel\"}"

    /** Tells the model how much of its answer was heard, so it doesn't rely on words that were never played. */
    fun heardOnly(item: String, ms: Long): String = buildJsonObject {
        put("type", "conversation.item.truncate")
        put("item_id", item)
        put("content_index", 0)
        put("audio_end_ms", ms)
    }.toString()

    /** Null when [text] isn't a message at all. */
    fun read(text: String, model: LiveModel): LiveEvent? {
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val item = root.text("item_id").orEmpty()
        return when (root.text("type")) {
            "session.updated" -> LiveEvent.Ready
            "input_audio_buffer.speech_started" -> LiveEvent.TalkStarted
            "input_audio_buffer.speech_stopped" -> LiveEvent.TalkStopped
            "input_audio_buffer.committed" -> LiveEvent.TurnKept(item)
            "conversation.item.input_audio_transcription.completed" ->
                LiveEvent.Heard(item, root.text("transcript")?.trim()?.takeIf { it.isNotEmpty() }, transcriptCost(root["usage"] as? JsonObject))
            "conversation.item.input_audio_transcription.failed" -> LiveEvent.Heard(item, null, 0)
            "response.created" -> LiveEvent.AnswerStarted
            "response.output_audio.delta" ->
                runCatching { Base64.getDecoder().decode(root.text("delta").orEmpty()) }.getOrNull()?.let { LiveEvent.Sound(item, it) }
            "response.output_audio_transcript.delta" -> LiveEvent.Words(item, root.text("delta").orEmpty())
            "response.done" -> {
                val response = root["response"] as? JsonObject
                val error = (response?.get("status_details") as? JsonObject)?.get("error") as? JsonObject
                LiveEvent.AnswerDone(cost(response?.get("usage") as? JsonObject, model),
                    if (response.text("status") == "failed") error.text("code") ?: error.text("type") ?: "failed" else null)
            }
            "error" -> (root["error"] as? JsonObject).let { LiveEvent.Problem(it.text("code").orEmpty(), it.text("message").orEmpty()) }
            null -> null
            else -> LiveEvent.Other
        }
    }

    private fun transcriptCost(usage: JsonObject?): Long {
        val tokens = (usage?.get("input_token_details") as? JsonObject).number("audio_tokens") ?: usage.number("input_tokens")
        val seconds = (usage?.get("seconds") as? JsonPrimitive)?.doubleOrNull ?: tokens?.let { it / 10.0 } ?: return 0
        if (!seconds.isFinite() || seconds < 0) return 0
        return BigDecimal(seconds).multiply(BigDecimal(TRANSCRIPT_SECOND_NANO)).setScale(0, RoundingMode.CEILING).toLong()
    }

    /** Anything the service doesn't break down counts at the higher audio rate, so an estimate is never too low for that. */
    internal fun cost(usage: JsonObject?, model: LiveModel): LiveCost? {
        val input = usage.number("input_tokens") ?: return null
        val output = usage.number("output_tokens") ?: return null
        val given = usage?.get("input_token_details") as? JsonObject
        val cachedParts = given?.get("cached_tokens_details") as? JsonObject
        val made = usage?.get("output_token_details") as? JsonObject
        val textIn = minOf(given.number("text_tokens") ?: 0, input)
        val audioIn = input - textIn
        val cachedText = minOf(cachedParts.number("text_tokens") ?: 0, textIn)
        val cachedAudio = minOf(cachedParts.number("audio_tokens") ?: 0, audioIn)
        val textOut = minOf(made.number("text_tokens") ?: 0, output)
        val nano = (textIn - cachedText) * model.textIn + cachedText * model.cachedText +
            (audioIn - cachedAudio) * model.audioIn + cachedAudio * model.cachedAudio +
            textOut * model.textOut + (output - textOut) * model.audioOut
        return LiveCost(input, output, cachedText + cachedAudio, nano)
    }

    private fun JsonObject?.text(name: String): String? = (this?.get(name) as? JsonPrimitive)?.contentOrNull
    private fun JsonObject?.number(name: String): Int? =
        (this?.get(name) as JsonElement? as? JsonPrimitive)?.intOrNull?.takeIf { it >= 0 }
}
