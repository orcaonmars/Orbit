package com.hydrogen.ai.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import java.net.URI
import java.net.URISyntaxException
import java.security.MessageDigest
import java.util.Locale

/** Local audit metadata only. Never stores a key, raw endpoint, or prompt. */
@Serializable
data class ReplyRequestProfile(
    val route: ProviderRoute,
    val endpointFingerprint: String,
    val requestedModel: String,
    val providerLabel: String,
    val reasoningMode: ReasoningMode,
    val completionBudget: Int? = null,
    /** Which endpoint the reply came from. Defaults to Chat Completions for records saved before 0.3.5. */
    val openAiProtocol: OpenAiProtocol = OpenAiProtocol.CHAT_COMPLETIONS,
    val webSearchEnabled: Boolean = false,
    /** Never reuse a cached answer from a different temporary profile choice. Not sent or persisted. */
    @Transient internal val temporaryProfileGrant: String? = null
) {
    fun sameRequestTarget(other: ReplyRequestProfile): Boolean =
        route == other.route && endpointFingerprint == other.endpointFingerprint &&
            requestedModel == other.requestedModel && reasoningMode == other.reasoningMode &&
            completionBudget == other.completionBudget && openAiProtocol == other.openAiProtocol &&
            webSearchEnabled == other.webSearchEnabled && temporaryProfileGrant == other.temporaryProfileGrant

    /**
     * What was asked of the model beyond the defaults, as its own short line under the reply header; null when
     * nothing was (the header already names the model and service).
     */
    fun requestNote(): String? = when {
        completionBudget != null -> "Asked for a reply limit of $completionBudget tokens"
        reasoningMode != ReasoningMode.AUTO -> "Asked for ${reasoningMode.label.lowercase()} effort"
        else -> null
    }

    companion object {
        fun from(config: RelayConfig): ReplyRequestProfile {
            val endpoint = config.effectiveBaseUrl
            val fingerprint = MessageDigest.getInstance("SHA-256")
                .digest(canonicalEndpoint(endpoint).toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
            val provider = ProviderPresets.serviceNameFor(config.route, endpoint)
                ?: when {
                    config.route == ProviderRoute.LOCAL_OFFLINE -> "Offline"
                    // Matches the spend receipt and the model picker, which call this a local server.
                    config.route == ProviderRoute.PC_MODEL || LocalServerPresets.isPrivateServer(endpoint) -> "Local server"
                    else -> "Custom provider"
                }
            return ReplyRequestProfile(config.route, fingerprint, config.modelId, provider,
                config.reasoningMode, ReasoningPolicy.cleanApisBudget(endpoint, config.reasoningMode),
                openAiProtocol = config.openAiProtocol,
                webSearchEnabled = WebSearch.enabled(config))
        }

        /**
         * One spelling per endpoint for the fingerprint: scheme and host lowercased, the scheme's default port
         * dropped and one trailing '/' removed. Path, query and their case are kept, since case-sensitive provider
         * paths are deliberate. An already canonical URL is returned unchanged, so its digest is what older
         * records stored; anything that does not parse as a hierarchical URL with a host is hashed as is.
         * The result is only ever hashed, never stored or logged.
         */
        private fun canonicalEndpoint(raw: String): String {
            val uri = try {
                URI(raw)
            } catch (e: URISyntaxException) {
                return raw
            }
            if (uri.isOpaque) return raw
            val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return raw
            val host = uri.host?.lowercase(Locale.ROOT) ?: return raw
            val defaultPort = (scheme == "http" && uri.port == 80) || (scheme == "https" && uri.port == 443)
            return buildString {
                append(scheme).append("://")
                uri.rawUserInfo?.let { append(it).append('@') }
                append(host)
                if (uri.port != -1 && !defaultPort) append(':').append(uri.port)
                append(uri.rawPath.orEmpty().removeSuffix("/"))
                uri.rawQuery?.let { append('?').append(it) }
                uri.rawFragment?.let { append('#').append(it) }
            }
        }
    }
}
