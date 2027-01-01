package com.hydrogen.ai.model

import java.net.URI
import kotlinx.serialization.Serializable

/** Local-only chat routing choice. Does not contain tokens, quota data or credential settings. */
@Serializable
data class ChatConnectionPreference(
    val route: ProviderRoute,
    val baseUrl: String,
    val modelId: String,
    val reasoningMode: ReasoningMode = ReasoningMode.AUTO,
    val webSearchEnabled: Boolean = false,
    val openAiProtocol: OpenAiProtocol = OpenAiProtocol.CHAT_COMPLETIONS
) {
    fun applyTo(global: RelayConfig): RelayConfig? {
        val candidate = global.copy(
            route = route, baseUrl = baseUrl, modelId = modelId,
            reasoningMode = reasoningMode,
            openAiProtocol = if (route == ProviderRoute.GEMINI_HYDROGEN_RELAY)
                openAiProtocol else OpenAiProtocol.CHAT_COMPLETIONS,
            webSearchEnabled = webSearchEnabled,
            openRouterReasoningModels = if (route == global.route &&
                ProviderPresets.endpointIdentity(baseUrl) == ProviderPresets.endpointIdentity(global.effectiveBaseUrl)
            ) global.openRouterReasoningModels else emptySet()
        )
        // Older Google chats could store a true flag even for Gemma. Keep the original model and turn
        // search off there. A stale opt-in must never redirect the chat to a different global provider.
        val expected = if (route == ProviderRoute.GOOGLE_AI_STUDIO_DIRECT && !WebSearch.enabled(candidate))
            copy(webSearchEnabled = false) else this
        return candidate.copy(webSearchEnabled = expected.webSearchEnabled).takeIf { capture(it) == expected }
    }

    companion object {
        fun capture(config: RelayConfig): ChatConnectionPreference? {
            if (!config.isConfigured) return null
            // Pin an offline conversation to its local identifier, not a later global cloud default.
            if (config.route == ProviderRoute.LOCAL_OFFLINE) return ChatConnectionPreference(
                config.route, "", config.modelId, config.reasoningMode
            )
            val model = config.modelId.trim()
            val url = config.effectiveBaseUrl.trimEnd('/')
            if (model.isEmpty() || model.length > 300 || url.length > 500) return null
            if (model.any { it.isISOControl() }) return null
            val uri = runCatching { URI(url) }.getOrNull() ?: return null
            if (config.route == ProviderRoute.PC_MODEL) return ChatConnectionPreference(config.route, url, model, config.reasoningMode)
            if (uri.host.isNullOrBlank() || uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return null
            val secure = uri.scheme.equals("https", ignoreCase = true)
            val local = config.route == ProviderRoute.GEMINI_HYDROGEN_RELAY && LocalServerPresets.isPrivateServer(url)
            if (!secure && !local) return null
            return ChatConnectionPreference(config.route, url, model, config.reasoningMode,
                WebSearch.enabled(config),
                if (config.route == ProviderRoute.GEMINI_HYDROGEN_RELAY) config.openAiProtocol
                else OpenAiProtocol.CHAT_COMPLETIONS)
        }
    }
}
