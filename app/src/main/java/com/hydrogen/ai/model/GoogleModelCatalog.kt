package com.hydrogen.ai.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Chat models for the Google Gemini provider: built-in suggestions and parsing of the key's own model list. */
object GoogleModelCatalog {
    /** The free-key first-run draft, not a migration of a saved model or a promise about a billed project. */
    const val FREE_SETUP_MODEL = "gemini-3.5-flash-lite"

    /** Shown before the key's list is loaded; the first entry is the default. */
    val suggestions: List<String> = listOf(HydrogenDefaults.PRIMARY_MODEL_ID, "gemini-3.8-flash", FREE_SETUP_MODEL)

    /** Models that answer generateContent but cannot hold a text chat (speech, image, embedding, live audio). */
    private val NON_CHAT_MARKERS = listOf("embedding", "aqa", "-tts", "image-generation", "native-audio", "-live")

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Parses a `GET /v1beta/models` body into chat-capable ids ("models/x" -> "x"): Gemini 4 Hydrogen first,
     * then other Gemini models, then everything else. Within each family, unmarked aliases precede
     * preview/experimental aliases and dated builds. Numeric Gemini versions descend before the final
     * descending id tie-breaker; an unversioned alias receives no special priority. These name-based tiers
     * are a display policy, not verification of a provider's model or release status. Malformed input
     * yields an empty list.
     */
    fun parse(body: String): List<String> {
        val models = runCatching { json.parseToJsonElement(body).jsonObject["models"]?.jsonArray }.getOrNull()
            ?: return emptyList()
        val ids = models.mapNotNull { element ->
            val model = element as? JsonObject ?: return@mapNotNull null
            val name = runCatching { model["name"]?.jsonPrimitive?.takeIf { it.isString }?.content }.getOrNull()
                ?: return@mapNotNull null
            val methods = (model["supportedGenerationMethods"] as? JsonArray)
                ?.mapNotNull { runCatching { it.jsonPrimitive.takeIf { p -> p.isString }?.content }.getOrNull() }
                .orEmpty()
            val id = name.trim().removePrefix("models/").trim()
            id.takeIf {
                it.isNotEmpty() && "generateContent" in methods &&
                    NON_CHAT_MARKERS.none { marker -> it.lowercase().contains(marker) }
            }
        }.distinct()
        return ids.sortedWith(
            compareBy<String> { if (it == HydrogenDefaults.PRIMARY_MODEL_ID) 0 else if (it.startsWith("gemini")) 1 else 2 }
                // A stable alias is the one to pick by default; named previews and dated builds follow it.
                .thenBy { if (isPreviewBuild(it)) 1 else 0 }
                .thenComparator { left, right -> compareGeminiVersions(right, left) }
                .thenByDescending { it }
        )
    }

    /** Compare dotted versions numerically; model-name suffixes remain the final tie-breaker. */
    private fun compareGeminiVersions(left: String, right: String): Int {
        val leftVersion = GEMINI_VERSION.find(left)?.groupValues?.get(1)?.split('.').orEmpty()
        val rightVersion = GEMINI_VERSION.find(right)?.groupValues?.get(1)?.split('.').orEmpty()
        for (index in 0 until maxOf(leftVersion.size, rightVersion.size)) {
            val leftPart = leftVersion.getOrNull(index).orEmpty().trimStart('0')
            val rightPart = rightVersion.getOrNull(index).orEmpty().trimStart('0')
            val comparison = leftPart.length.compareTo(rightPart.length)
                .takeIf { it != 0 } ?: leftPart.compareTo(rightPart)
            if (comparison != 0) return comparison
        }
        return 0
    }

    /** Preview aliases ("-preview-05-06", "-exp") and dated builds ("-001", "-20241022") are not the stable one. */
    private fun isPreviewBuild(id: String): Boolean = PREVIEW_BUILD.containsMatchIn(id)

    private val GEMINI_VERSION = Regex("""^gemini-(\d+(?:\.\d+)*)""")
    private val PREVIEW_BUILD = Regex("""-preview(?:-|$)|-exp(?:-|$)|-(?:\d{3,4}|\d{8})$""")
}
