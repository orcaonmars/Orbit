package com.hydrogen.ai.network

import com.hydrogen.ai.model.HydrogenDefaults
import com.hydrogen.ai.model.LocalServerPresets
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.ProviderPresets
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SpendReceipt

/** Standard paid text rates, in billionths of a USD per token. Exact model + endpoint only. */
internal object ReplyPricing {
    private data class Rate(
        val ordinary: Long,
        val cached: Long,
        val output: Long,
        val shortWrite: Long? = null,
        val longWrite: Long? = null
    )

    private fun rate(service: ProviderPreset?, id: String, nowMs: Long): Rate? = when (service) {
        ProviderPreset.OPENAI -> when (id) {
            "gpt-6.3-astra" -> Rate(8000, 400, 40000, 10000, 20000)
            "gpt-6.2-sol" -> Rate(2000, 100, 10000, 2500, 5000)
            "gpt-6.1-terra" -> Rate(1000, 50, 5000, 1250, 2500)
            "gpt-6-luna" -> Rate(100, 10, 500, 125, 250)
            "gpt-5.5" -> Rate(5000, 500, 30000)
            "gpt-5.4" -> Rate(2500, 250, 15000)
            "gpt-5-mini" -> Rate(250, 25, 2000)
            "gpt-4.1-mini" -> Rate(400, 100, 1600)
            "gpt-4o-mini" -> Rate(150, 75, 600)
            else -> null
        }
        ProviderPreset.ANTHROPIC -> when (id) {
            "claude-fable-5-2" -> Rate(8000, 200, 40000, 10000, 16000)
            "claude-opus-5-5" -> Rate(4000, 200, 20000, 5000, 8000)
            "claude-sonnet-5-5" -> Rate(2000, 100, 10000, 2500, 4000)
            "claude-haiku-5-5" -> Rate(100, 10, 500, 125, 200)
            "claude-opus-4-6" -> Rate(5000, 500, 25000, 6250, 10000)
            "claude-sonnet-4-6" -> Rate(3000, 300, 15000, 3750, 6000)
            "claude-haiku-4-5" -> Rate(1000, 100, 5000, 1250, 2000)
            else -> null
        }
        ProviderPreset.GOOGLE_GEMINI -> when (id.removePrefix("models/")) {
            // Scheduled change to cache-write billing on 2027-01-12 UTC.
            "gemini-4-hydrogen" -> if (nowMs < 1_799_712_000_000L) Rate(1500, 75, 7500) else null
            "gemini-4-carbon" -> if (nowMs < 1_799_712_000_000L) Rate(4000, 200, 20000) else null
            "gemini-3.5-flash-lite" -> Rate(300, 30, 2500)
            "gemini-2.5-flash-lite" -> Rate(100, 10, 400)
            else -> null
        }
        else -> null
    }

    private fun serviceFor(config: RelayConfig): ProviderPreset? {
        val endpoint = config.effectiveBaseUrl
        return when (config.route) {
            ProviderRoute.GOOGLE_AI_STUDIO_DIRECT -> ProviderPreset.GOOGLE_GEMINI
            ProviderRoute.GEMINI_HYDROGEN_RELAY -> ProviderPresets.hostedPresetFor(endpoint)
            ProviderRoute.ANTHROPIC_MESSAGES -> ProviderPreset.ANTHROPIC.takeIf {
                ProviderPresets.endpointIdentity(endpoint) == HydrogenDefaults.ANTHROPIC_BASE_URL
            }
            ProviderRoute.LOCAL_OFFLINE, ProviderRoute.PC_MODEL -> null
        }
    }

    /**
     * The ordinary input and output rates, in billionths of a USD per token, for the chosen model before a request
     * goes out, or null when Pagoda has no published rate for it. Used only for estimates shown ahead of a send.
     */
    fun rates(config: RelayConfig, nowMs: Long): Pair<Long, Long>? =
        rate(serviceFor(config), config.modelId, nowMs)?.let { it.ordinary to it.output }

    private fun nameOf(config: RelayConfig): String = serviceFor(config)?.title ?: when {
        config.route == ProviderRoute.LOCAL_OFFLINE -> "Offline"
        config.route == ProviderRoute.PC_MODEL || LocalServerPresets.isPrivateServer(config.effectiveBaseUrl) -> "Local server"
        else -> "Custom provider"
    }

    /** A request that failed after it went out. Its cost is unknown, so there is no amount to fill in. */
    fun unfinished(config: RelayConfig, photoRead: Boolean): SpendReceipt =
        SpendReceipt(nameOf(config), photoRead, unfinished = true)

    fun capture(
        config: RelayConfig, result: ChatDispatchResult.Success, nowMs: Long, photoRead: Boolean = false
    ): SpendReceipt {
        if (config.route == ProviderRoute.LOCAL_OFFLINE || config.route == ProviderRoute.PC_MODEL) return SpendReceipt(nameOf(config), photoRead, estimatedNanoUsd = 0L)
        val service = serviceFor(config)
        val name = nameOf(config)
        val u = result.usage ?: return SpendReceipt(name, photoRead)
        val receipt = SpendReceipt(
            name, photoRead, u.inputTokens, u.outputTokens, u.cachedInputTokens, u.cacheWriteTokens,
            reportedNanoCredits = u.reportedNanoCredits.takeIf { service == ProviderPreset.OPENROUTER }
        )
        if (!u.standardTier || config.webSearchEnabled || result.turnMetadata?.webSearch != null ||
            result.turnMetadata?.toolCalls?.any { !it.answered } == true || result.modelId != config.modelId
        ) return receipt
        val price = rate(service, result.modelId, nowMs) ?: return receipt
        // Exclude tier boundaries and incomplete write lifetimes instead of guessing the cheaper tier.
        val input = u.inputTokens?.takeIf { it in 0..100_000 } ?: return receipt
        val output = u.outputTokens?.takeIf { it in 0..1_000_000_000 } ?: return receipt
        // Native Messages excludes cached reads from its ordinary input field.
        val read = u.cachedInputTokens ?: if (service == ProviderPreset.ANTHROPIC) return receipt else 0
        val written = u.cacheWriteTokens ?: if (price.shortWrite != null) return receipt else 0
        val extended = u.extendedWriteTokens ?: if (written != 0) return receipt else 0
        if (read !in 0..input || written !in 0..(input - read) || extended !in 0..written ||
            (written > 0 && price.shortWrite == null)) return receipt
        val regular = input * price.ordinary + output * price.output
        val adjusted = (input - read - written) * price.ordinary + read * price.cached +
            (written - extended) * (price.shortWrite ?: 0L) + extended * (price.longWrite ?: 0L) +
            output * price.output
        return receipt.copy(
            estimatedNanoUsd = adjusted,
            estimatedSavingNanoUsd = (regular - adjusted).takeIf { u.cachedInputTokens != null }
        )
    }
}
