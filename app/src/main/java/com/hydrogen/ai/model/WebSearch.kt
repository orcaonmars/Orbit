package com.hydrogen.ai.model

/**
 * Only the selected provider can search. No second client, third-party key or Pagoda proxy.
 * Keep the allowlist in one place for the switch, connection snapshots, retries and the wire.
 */
enum class WebSearch(val provider: String) {
    GOOGLE("Google"), OPENAI("OpenAI");

    companion object {
        fun supportedBy(config: RelayConfig): WebSearch? = supportedBy(
            config.route, config.effectiveBaseUrl, config.modelId, config.openAiProtocol
        )

        fun supportedBy(
            route: ProviderRoute, baseUrl: String, modelId: String, protocol: OpenAiProtocol
        ): WebSearch? {
            val model = modelId.trim().removePrefix("models/").lowercase()
            return when (route) {
                ProviderRoute.GOOGLE_AI_STUDIO_DIRECT -> GOOGLE.takeIf {
                    model.startsWith("gemini-") && !model.startsWith("gemini-1") &&
                        listOf("embedding", "audio", "-live", "-tts", "image-generation").none { it in model }
                }
                ProviderRoute.GEMINI_HYDROGEN_RELAY -> OPENAI.takeIf {
                    protocol == OpenAiProtocol.RESPONSES &&
                        ProviderPresets.normalizeBaseUrl(baseUrl).lowercase() in openAiOrigins &&
                        openAiChatModel.matches(model) && excludedModels.none { it in model }
                }
                else -> null
            }
        }

        private val openAiOrigins = setOf("https://api.openai.com", "https://api.openai.com:443")
        private val openAiChatModel = Regex("""(?:gpt-(?:4o|4\.1|[56](?:\.\d+)?)|o3|o4-mini)(?:-[a-z0-9-]+)?""")
        private val excludedModels = listOf("-nano", "-realtime", "-audio", "-search", "-transcribe", "-tts", "-image", "o3-mini")

        fun enabled(config: RelayConfig): Boolean = config.webSearchEnabled && supportedBy(config) != null

        /** Pause for image-bearing chat histories, including photo reading rounds and synthesis. */
        fun forTurn(config: RelayConfig, messages: List<ChatMessage>): RelayConfig =
            if (!config.webSearchEnabled || (enabled(config) && messages.none { it.picture == null && it.attachments.isNotEmpty() })) config
            else config.copy(webSearchEnabled = false)
    }
}

/** Search-enabled answers are untrusted text, even when no source annotations made it through. */
val ChatMessage.allowsPcProposal: Boolean
    get() = role == MessageRole.ASSISTANT && status == MessageStatus.COMPLETED &&
        requestProfile?.webSearchEnabled != true && turnMetadata?.webSearch == null
