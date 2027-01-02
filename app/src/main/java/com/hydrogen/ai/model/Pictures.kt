package com.hydrogen.ai.model

import kotlinx.serialization.Serializable

@Serializable
enum class PictureShape { SQUARE, WIDE, TALL }

/** What a picture was asked for with. The words are in the message before it. */
@Serializable
data class PictureJob(val model: String, val shape: PictureShape = PictureShape.SQUARE, val detail: String)

private val NEWER = mapOf("low" to (824 to 664), "medium" to (1449 to 1132), "high" to (1756 to 1372))
private val OLDER = mapOf("low" to (196 to 158), "medium" to (439 to 343), "high" to (1756 to 1372))
private val SIZES = mapOf("1K" to (1120 to 1120), "2K" to (1680 to 1680))

/**
 * The image models Pagoda can price, with the rates and token counts their makers publish (read on 2026-12-23).
 * Rates are billionths of a USD per token. [details] maps a detail setting to the picture's tokens, square first
 * and then wide or tall. [textRate] is for words and thinking the model writes beside the picture.
 */
enum class PictureModel(
    val id: String,
    val service: ProviderPreset,
    val details: Map<String, Pair<Int, Int>>,
    val inputRate: Long,
    val textRate: Long,
    val pictureRate: Long = 30_000
) {
    FLARE_2_6("gpt-image-2.6-flare", ProviderPreset.OPENAI, NEWER, 5_000, 30_000),
    SUNBURST_2_6("gpt-image-2.6-sunburst", ProviderPreset.OPENAI, NEWER, 5_000, 30_000),
    FLARE_2_5("gpt-image-2.5-flare", ProviderPreset.OPENAI, OLDER, 5_000, 30_000),
    SUNBURST_2_5("gpt-image-2.5-sunburst", ProviderPreset.OPENAI, OLDER, 5_000, 30_000),
    BANANA_3("gemini-nano-banana-3", ProviderPreset.GOOGLE_GEMINI, SIZES, 1_500, 7_500),
    BANANA_2_1("gemini-nano-banana-2.1", ProviderPreset.GOOGLE_GEMINI, SIZES, 1_500, 7_500),
    FLASH_LITE("gemini-3.1-flash-lite-image", ProviderPreset.GOOGLE_GEMINI, SIZES - "2K", 250, 1_500);

    /** About what one picture costs. Google may also charge a little for thinking, so this is not a quote. */
    fun estimateNanoUsd(prompt: String, job: PictureJob): Long? {
        val (square, long) = details[job.detail] ?: return null
        // About four Latin letters to a token, and one token for each letter of other scripts.
        val words = prompt.count { it.code < 0x250 } / 4 + prompt.count { it.code >= 0x250 } + 1
        return words * inputRate + (if (job.shape == PictureShape.SQUARE) square else long) * pictureRate
    }

    companion object {
        const val MAX_PROMPT = 8_000

        /** Only the makers' own addresses: a relay may bill differently or not know these models. */
        fun service(config: RelayConfig): ProviderPreset? = when (config.route) {
            ProviderRoute.GOOGLE_AI_STUDIO_DIRECT -> ProviderPreset.GOOGLE_GEMINI
            ProviderRoute.GEMINI_HYDROGEN_RELAY ->
                ProviderPresets.hostedPresetFor(config.effectiveBaseUrl).takeIf { it == ProviderPreset.OPENAI }
            else -> null
        }

        fun offered(config: RelayConfig): List<PictureModel> =
            service(config)?.let { from -> entries.filter { it.service == from } }.orEmpty()
    }
}

/** Chat models read words. Each made picture is replaced by a note, and is never sent to one. */
object PictureHistory {
    const val NOTE = "[Pagoda note: an image model made a picture for the request above. You can't see it.]"

    fun asText(messages: List<ChatMessage>): List<ChatMessage> =
        if (messages.none { it.picture != null }) messages else messages.map {
            if (it.picture == null) it else it.copy(content = NOTE, attachments = emptyList())
        }
}
