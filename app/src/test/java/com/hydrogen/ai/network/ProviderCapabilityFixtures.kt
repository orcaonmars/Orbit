package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.ProviderRoute
import java.io.ByteArrayInputStream
import java.io.FilterInputStream

/** Synthetic response bytes, not traffic collected from provider accounts. */
internal object ProviderCapabilityFixtures {
    enum class Wire(val route: ProviderRoute) {
        COMPLETIONS(ProviderRoute.GEMINI_HYDROGEN_RELAY),
        GENERATE(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT),
        MESSAGES(ProviderRoute.ANTHROPIC_MESSAGES),
    }

    val routes = mapOf(
        ProviderPreset.OPENAI to Wire.COMPLETIONS,
        ProviderPreset.ANTHROPIC to Wire.MESSAGES,
        ProviderPreset.GOOGLE_GEMINI to Wire.GENERATE,
        ProviderPreset.OPENROUTER to Wire.COMPLETIONS,
        ProviderPreset.MISTRAL to Wire.COMPLETIONS,
        ProviderPreset.GROQ to Wire.COMPLETIONS,
        ProviderPreset.DEEPSEEK to Wire.COMPLETIONS,
        ProviderPreset.XAI to Wire.COMPLETIONS,
        ProviderPreset.LM_STUDIO to Wire.COMPLETIONS,
        ProviderPreset.OLLAMA to Wire.COMPLETIONS,
        ProviderPreset.HYDROGEN_RELAY to Wire.COMPLETIONS,
        ProviderPreset.CUSTOM to Wire.COMPLETIONS,
        ProviderPreset.CUSTOM_ANTHROPIC to Wire.MESSAGES,
    )

    const val first = "路线"
    const val second = "准备好了 🧭"
    const val model = "orbit-contract-fixture"

    private fun Wire.text(text: String, terminal: Boolean = false): String = when (this) {
        Wire.COMPLETIONS -> {
            val finish = if (terminal) ""","finish_reason":"stop"""" else ""
            """{"choices":[{"delta":{"content":"$text"}$finish}]}"""
        }
        Wire.GENERATE -> {
            val finish = if (terminal) ""","finishReason":"STOP"""" else ""
            """{"candidates":[{"content":{"parts":[{"text":"$text"}]}$finish}]}"""
        }
        Wire.MESSAGES -> """{"type":"content_block_delta","delta":{"type":"text_delta","text":"$text"}}"""
    }

    fun completion(wire: Wire, reportsUsage: Boolean): OneByteInput {
        val frames = when (wire) {
            Wire.COMPLETIONS -> listOfNotNull(
                wire.text(first),
                wire.text(second, terminal = true),
                if (reportsUsage) """{"choices":[],"usage":{"prompt_tokens":9,"completion_tokens":4,"total_tokens":13}}""" else null,
                "[DONE]",
            )
            Wire.GENERATE -> {
                val usage = if (reportsUsage) ""","usageMetadata":{"promptTokenCount":9,"candidatesTokenCount":4,"totalTokenCount":13}""" else ""
                listOf(wire.text(first), wire.text(second, terminal = true).dropLast(1) + usage + "}")
            }
            Wire.MESSAGES -> {
                val usage = if (reportsUsage) ""","usage":{"output_tokens":4}""" else ""
                listOf(
                    """{"type":"message_start","message":{"usage":{"input_tokens":9,"output_tokens":1}}}""",
                    wire.text(first),
                    wire.text(second),
                    """{"type":"message_delta","delta":{"stop_reason":"end_turn"}$usage}""",
                    """{"type":"message_stop"}""",
                )
            }
        }
        return stream(frames)
    }

    fun rateLimitAfterText(wire: Wire): OneByteInput {
        val rateFailure = when (wire) {
            Wire.COMPLETIONS -> """{"error":{"code":429,"message":"Fixture rate limit"}}"""
            Wire.GENERATE -> """{"error":{"status":"RESOURCE_EXHAUSTED","message":"Fixture rate limit","details":[{"retryDelay":"2.5s"}]}}"""
            Wire.MESSAGES -> """{"type":"error","error":{"type":"rate_limit_error","message":"Fixture rate limit"}}"""
        }
        return stream(listOf(wire.text(first), rateFailure, wire.text("Must not arrive", terminal = true)))
    }

    private fun stream(frames: List<String>): OneByteInput =
        OneByteInput(frames.joinToString("") { "data: $it\r\n\r\n" }.toByteArray(Charsets.UTF_8))

    /** Force UTF-8 and CRLF boundaries to cross reads, without a listener, socket, or credentials. */
    class OneByteInput(bytes: ByteArray) : FilterInputStream(ByteArrayInputStream(bytes)) {
        var closed = false
            private set
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, minOf(1, len))
        override fun close() {
            closed = true
            super.close()
        }
    }
}
