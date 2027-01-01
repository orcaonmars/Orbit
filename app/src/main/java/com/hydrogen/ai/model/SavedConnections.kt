package com.hydrogen.ai.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * A server + model the user has chatted with, remembered so they can switch back in one tap from the model
 * switcher. Never holds an API key: keys stay in the credential store, and a relay key is still dropped
 * whenever the server changes ([ProviderPresets.keyBelongsToOtherServer]), so switching can never send one
 * server's key to another. [needsKey] only records that a key was set, so the app can ask for it again.
 */
@Serializable
data class SavedConnection(
    val route: ProviderRoute,
    val baseUrl: String,
    val modelId: String,
    val webSearchEnabled: Boolean = false,
    val needsKey: Boolean = false,
    val lastUsedAtEpochMs: Long = 0L,
    /** A user's optional nickname for this connection. Never used for credential identity. */
    val label: String = "",
    val reasoningMode: ReasoningMode = ReasoningMode.AUTO,
    val pinned: Boolean = false,
    val openAiProtocol: OpenAiProtocol = OpenAiProtocol.CHAT_COMPLETIONS,
    /** Kept, with its nickname and settings, but left out of the everyday model list. */
    val hidden: Boolean = false
) {
    /** Same server and model, whatever the other settings. */
    fun sameTarget(other: SavedConnection): Boolean = key == other.key

    val key: String
        get() = "${route.name}|${ProviderPresets.endpointIdentity(baseUrl)}|${modelId.trim()}"
}

object SavedConnections {
    const val MAX = 60
    const val MAX_LABEL = 40
    private const val MAX_FIELD = 300

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val serializer = ListSerializer(SavedConnection.serializer())

    /** The connection [config] describes, or null when it is not usable yet (nothing to switch back to). */
    fun from(config: RelayConfig, hasKey: Boolean, nowEpochMs: Long): SavedConnection? {
        // Phone and PC models have their own lists in the menu, read from the phone and the PC each time.
        if (config.route == ProviderRoute.LOCAL_OFFLINE || config.route == ProviderRoute.PC_MODEL || !config.isConfigured) return null
        return sanitize(
            SavedConnection(
                route = config.route,
                baseUrl = config.baseUrl,
                modelId = config.modelId,
                webSearchEnabled = config.webSearchEnabled,
                needsKey = hasKey,
                lastUsedAtEpochMs = nowEpochMs,
                reasoningMode = config.reasoningMode,
                openAiProtocol = config.openAiProtocol
            )
        )
    }

    private fun isSafeBaseUrl(route: ProviderRoute, url: String): Boolean {
        if (url.isEmpty() || url.length > MAX_FIELD) return false
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        if (uri.host.isNullOrBlank() || uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return false
        val secure = uri.scheme.equals("https", ignoreCase = true)
        val local = route == ProviderRoute.GEMINI_HYDROGEN_RELAY && LocalServerPresets.isPrivateServer(url)
        return secure || local
    }

    private fun sanitize(connection: SavedConnection): SavedConnection? {
        if (connection.route == ProviderRoute.LOCAL_OFFLINE || connection.route == ProviderRoute.PC_MODEL) return null
        val baseUrl = when (connection.route) {
            ProviderRoute.GOOGLE_AI_STUDIO_DIRECT -> HydrogenDefaults.GOOGLE_AI_STUDIO_BASE_URL
            else -> ProviderPresets.normalizeBaseUrl(connection.baseUrl)
        }
        val model = connection.modelId.trim()
        if (model.isEmpty() || model.length > MAX_FIELD || model.any { it.isISOControl() }) return null
        // A blank Anthropic address means Anthropic itself (see RelayConfig.effectiveBaseUrl); validate what is dialled.
        val dialled = if (connection.route == ProviderRoute.ANTHROPIC_MESSAGES)
            baseUrl.ifEmpty { HydrogenDefaults.ANTHROPIC_BASE_URL } else baseUrl
        if (!isSafeBaseUrl(connection.route, dialled)) return null
        return connection.copy(
            baseUrl = baseUrl,
            modelId = model,
            webSearchEnabled = connection.webSearchEnabled &&
                WebSearch.supportedBy(connection.route, baseUrl, model, connection.openAiProtocol) != null,
            label = takeWhole(connection.label.trim(), MAX_LABEL),
            openAiProtocol = if (connection.route == ProviderRoute.GEMINI_HYDROGEN_RELAY)
                connection.openAiProtocol else OpenAiProtocol.CHAT_COMPLETIONS
        )
    }

    /** Moves [connection] to the top (most recent first), replacing an older copy, keeping at most [MAX]. */
    fun remember(list: List<SavedConnection>, connection: SavedConnection): List<SavedConnection> {
        val previous = list.firstOrNull { it.sameTarget(connection) }
        // Once a key was needed for this server, keep remembering that even if it is missing right now.
        val merged = connection.copy(
            needsKey = connection.needsKey || previous?.needsKey == true,
            label = previous?.label ?: connection.label,
            pinned = previous?.pinned ?: connection.pinned,
            hidden = previous?.hidden ?: connection.hidden
        )
        val ordered = listOf(merged) + list.filterNot { it.sameTarget(connection) }
        val kept = (ordered.filter { it.pinned } + ordered.filterNot { it.pinned }).take(MAX).map { it.key }.toSet()
        return ordered.filter { it.key in kept }
    }

    fun setPinned(list: List<SavedConnection>, connection: SavedConnection, pinned: Boolean): List<SavedConnection> =
        list.map { if (it.sameTarget(connection)) it.copy(pinned = pinned, hidden = it.hidden && !pinned) else it }

    /** A favorite is something to keep at hand, so hiding a model also stops it being one. */
    fun setHidden(list: List<SavedConnection>, connection: SavedConnection, hidden: Boolean): List<SavedConnection> =
        list.map { if (it.sameTarget(connection)) it.copy(hidden = hidden, pinned = it.pinned && !hidden) else it }

    /** What the model list shows before asking for hidden ones. The model in use is never left out. */
    fun shown(list: List<SavedConnection>, config: RelayConfig): List<SavedConnection> =
        list.filter { !it.hidden || isCurrent(it, config) }

    fun rename(list: List<SavedConnection>, connection: SavedConnection, rawLabel: String): List<SavedConnection> {
        val clean = takeWhole(rawLabel.trim(), MAX_LABEL)
        return list.map { if (it.sameTarget(connection)) it.copy(label = clean) else it }
    }

    fun remove(list: List<SavedConnection>, connection: SavedConnection): List<SavedConnection> =
        list.filterNot { it.sameTarget(connection) }

    /** Same service and endpoint, whatever the model. Credential storage separately uses server origin. */
    fun sameServer(a: SavedConnection, b: SavedConnection): Boolean =
        a.route == b.route && (a.route == ProviderRoute.GOOGLE_AI_STUDIO_DIRECT ||
            ProviderPresets.endpointIdentity(a.baseUrl) ==
            ProviderPresets.endpointIdentity(b.baseUrl))

    /** Every saved model on [server]'s service and endpoint is dropped. */
    fun removeServer(list: List<SavedConnection>, server: SavedConnection): List<SavedConnection> =
        list.filterNot { sameServer(it, server) }

    /**
     * What to switch to when [removing] includes the model in use: a favorite on the same service first, then the
     * most recent model on the same service, then any favorite, then the most recent model anywhere. A hidden model
     * is only used when no other is left. Null when nothing would be left to switch to.
     */
    fun replacementFor(list: List<SavedConnection>, removing: List<SavedConnection>): SavedConnection? {
        val gone = removing.map { it.key }.toSet()
        val rest = list.filterNot { it.key in gone }
        val left = rest.filterNot { it.hidden }.ifEmpty { rest }
        val anchor = removing.firstOrNull()
        val sameService = if (anchor == null) emptyList() else left.filter { sameServer(it, anchor) }
        return sameService.firstOrNull { it.pinned } ?: sameService.firstOrNull()
            ?: left.firstOrNull { it.pinned } ?: left.firstOrNull()
    }

    /** Favorites first, then the rest, each keeping most recent first. */
    fun favoritesFirst(list: List<SavedConnection>): List<SavedConnection> =
        list.filter { it.pinned } + list.filterNot { it.pinned }

    /** True when [connection] is what [config] already points at. */
    fun isCurrent(connection: SavedConnection, config: RelayConfig): Boolean {
        val current = from(config, hasKey = false, nowEpochMs = 0L) ?: return false
        return current.sameTarget(connection)
    }

    /** Where the model runs, in words: "Google AI Studio", "LM Studio, 10.0.2.2", "api.example.com". */
    fun serverLabel(connection: SavedConnection): String {
        if (connection.route == ProviderRoute.GOOGLE_AI_STUDIO_DIRECT) {
            return if (connection.webSearchEnabled) "Google AI Studio, web search" else "Google AI Studio"
        }
        val url = ProviderPresets.normalizeBaseUrl(connection.baseUrl)
        val uri = runCatching { java.net.URI(url) }.getOrNull()
        val host = uri?.host?.lowercase(java.util.Locale.ROOT) ?: return "Server"
        val config = RelayConfig(route = connection.route, baseUrl = url, modelId = connection.modelId)
        val label = when (ProviderPresets.detect(config)) {
            ProviderPreset.LM_STUDIO -> "LM Studio, $host"
            ProviderPreset.OLLAMA -> "Ollama, $host"
            ProviderPreset.HYDROGEN_RELAY -> "Relay, $host"
            else -> if (uri.port != -1) "$host:${uri.port}" else host
        }
        return if (connection.webSearchEnabled) "$label, web search" else label
    }

    fun encode(list: List<SavedConnection>): String = json.encodeToString(serializer, list.take(MAX))

    /** Tolerant read: a damaged or foreign file gives an empty list instead of a crash. */
    fun decode(text: String): List<SavedConnection> = decodeOrNull(text).orEmpty()

    internal fun decodeOrNull(text: String): List<SavedConnection>? =
        runCatching { json.decodeFromString(serializer, text) }.getOrNull()
            ?.mapNotNull(::sanitize)
            ?.distinctBy { it.key }
            ?.take(MAX)

    /** At most [max] chars, never ending on the first half of an emoji's surrogate pair. */
    private fun takeWhole(text: String, max: Int): String =
        text.take(max).let { if (it.isNotEmpty() && it.last().isHighSurrogate()) it.dropLast(1) else it }
}
