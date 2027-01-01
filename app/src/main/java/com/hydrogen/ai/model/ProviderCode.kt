package com.hydrogen.ai.model

import com.hydrogen.ai.network.SecretRedactor
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

/**
 * A model service as it travels in a QR code: its address, its format and its models. The text is [PREFIX] and then JSON,
 * so any QR tool can make one (docs/PROVIDERS.md). Version 1 has no proof of origin. A provider code cannot supply
 * credentials, even if a field claims it came from this phone.
 */
internal class ProviderCode(
    val name: String,
    val baseUrl: String,
    val format: Format,
    val models: List<String>
) {
    enum class Format(val word: String) { CHAT("openai"), RESPONSES("openai-responses"), MESSAGES("anthropic") }

    enum class Problem { NOT_A_CODE, NEWER, ADDRESS, KEY }

    sealed interface Reading {
        class Read(val code: ProviderCode) : Reading
        class Refused(val problem: Problem) : Reading
    }

    @Serializable
    private class Wire(
        val url: String = "",
        val name: String = "",
        val format: String = Format.CHAT.word,
        val models: List<String> = emptyList()
    )

    val route get() = if (format == Format.MESSAGES) ProviderRoute.ANTHROPIC_MESSAGES else ProviderRoute.GEMINI_HYDROGEN_RELAY
    val protocol get() = if (format == Format.RESPONSES) OpenAiProtocol.RESPONSES else OpenAiProtocol.CHAT_COMPLETIONS

    /** The card of the setup page this address belongs on. A known service is recognized by its address, never by [name]. */
    val preset: ProviderPreset
        get() = ProviderPresets.detect(RelayConfig(route = route, baseUrl = baseUrl, modelId = models.firstOrNull().orEmpty()))

    /** The address the setup page shows and uses for [preset]. */
    val address get() = preset.let { if (it.showsBaseUrl) baseUrl else it.defaultBaseUrl }

    override fun toString() = "ProviderCode($baseUrl)"

    companion object {
        const val PREFIX = "orbit-provider:v1:"
        const val MAX_MODELS = 40
        /** About what a phone still reads well from another screen. */
        const val MAX_SHARED_BYTES = 700
        private const val MAX_TEXT = 8_000
        private const val MAX_NAME = 40
        private const val MAX_FIELD = 300
        private val VERSION = Regex("^orbit-provider:v\\d+:")
        private val json = Json { ignoreUnknownKeys = true }

        fun read(raw: String): Reading {
            val text = raw.trim()
            if (text.length > MAX_TEXT || !VERSION.containsMatchIn(text)) return Reading.Refused(Problem.NOT_A_CODE)
            if (!text.startsWith(PREFIX)) return Reading.Refused(Problem.NEWER)
            val wire = try {
                val fields = json.parseToJsonElement(text.removePrefix(PREFIX)) as? JsonObject
                    ?: return Reading.Refused(Problem.NOT_A_CODE)
                if (hasCredentialField(fields)) return Reading.Refused(Problem.KEY)
                json.decodeFromJsonElement<Wire>(fields)
            } catch (_: IllegalArgumentException) {
                return Reading.Refused(Problem.NOT_A_CODE)
            }
            val format = Format.entries.firstOrNull { it.word == wire.format } ?: return Reading.Refused(Problem.NEWER)
            val url = safeAddress(wire.url, format) ?: return Reading.Refused(Problem.ADDRESS)
            if (hasSecret(url, wire.name, wire.models)) return Reading.Refused(Problem.KEY)
            return Reading.Read(ProviderCode(plain(wire.name).trim().take(MAX_NAME), url, format, clean(wire.models)))
        }

        /**
         * The text of a code for sharing, or null when the address means nothing on another phone. There is no way to pass a
         * key in. The first models are kept when not all fit.
         */
        fun write(name: String, baseUrl: String, format: Format, models: List<String>): Shared? {
            val url = safeAddress(baseUrl, format)?.takeUnless(LocalServerPresets::isLocalServer) ?: return null
            if (hasSecret(url, name, models)) return null
            var kept = clean(models)
            while (true) {
                val text = PREFIX + json.encodeToString(Wire(url, plain(name).trim().take(MAX_NAME), format.word, kept))
                if (text.toByteArray().size <= MAX_SHARED_BYTES) return Shared(text, kept.size)
                if (kept.isEmpty()) return null
                kept = kept.dropLast(1)
            }
        }

        class Shared(val text: String, val models: Int)

        private val credentialFields = setOf(
            "key", "keys", "apikey", "apikeys", "xapikey", "xgoogapikey", "providerkey", "secretkey",
            "token", "accesstoken", "apitoken", "authtoken", "bearer", "bearertoken", "refreshtoken",
            "authorization", "credentials", "password", "secret", "clientsecret"
        )

        /** Check decoded names, including extensions, before the forward-compatible decoder can ignore them. */
        private fun hasCredentialField(root: JsonObject): Boolean {
            val pending = ArrayDeque<JsonElement>()
            pending.add(root)
            while (pending.isNotEmpty()) {
                when (val value = pending.removeLast()) {
                    is JsonObject -> {
                        if (value.keys.any { it.filter(Char::isLetterOrDigit).lowercase() in credentialFields }) return true
                        pending.addAll(value.values)
                    }
                    is JsonArray -> pending.addAll(value)
                    else -> Unit
                }
            }
            return false
        }

        /** Refuse recognizable credentials in display fields or paths in either direction. */
        private fun hasSecret(url: String, name: String, models: List<String>): Boolean {
            fun secret(text: String) = SecretRedactor.redact(text) != text
            return secret(url) || secret(java.net.URI(url).path.orEmpty()) || secret(plain(name)) || models.any { secret(plain(it)) }
        }

        private fun clean(models: List<String>) = models.map { it.trim() }
            .filter { it.isNotEmpty() && it.length <= MAX_FIELD && plain(it) == it }.distinct().take(MAX_MODELS)

        /** Without characters that are invisible or that turn the direction of a line. */
        private fun plain(text: String) = text.filterNot {
            it.isISOControl() || it.isSurrogate() || it.category in setOf(CharCategory.FORMAT, CharCategory.LINE_SEPARATOR, CharCategory.PARAGRAPH_SEPARATOR)
        }

        private fun safeAddress(raw: String, format: Format): String? {
            if (raw.length > MAX_FIELD) return null
            val url = ProviderPresets.normalizeBaseUrl(raw)
            val card = if (format == Format.MESSAGES) ProviderPreset.CUSTOM_ANTHROPIC else ProviderPreset.CUSTOM
            if (ProviderPresets.validate(card, url, "", requireModel = false) != null) return null
            val parsed = runCatching { java.net.URI(url) }.getOrNull() ?: return null
            return url.takeIf { parsed.rawUserInfo == null && parsed.rawQuery == null && parsed.rawFragment == null }
        }
    }
}
