package com.hydrogen.ai.ui

import android.content.res.Resources
import com.hydrogen.ai.R
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.ReasoningMode
import com.hydrogen.ai.model.ReasoningPolicy
import com.hydrogen.ai.network.HttpAnthropicMessagesBackend

internal fun reasoningOptions(route: ProviderRoute, baseUrl: String, model: String,
    catalogReasoningModels: Set<String> = emptySet()): List<ReasoningMode> =
    ReasoningMode.entries.filter { mode ->
        mode == ReasoningMode.AUTO || when (route) {
            ProviderRoute.GOOGLE_AI_STUDIO_DIRECT -> ReasoningPolicy.googleLevel(model, mode) != null
            ProviderRoute.GEMINI_HYDROGEN_RELAY -> ReasoningPolicy.compatibleEffort(baseUrl, model, mode) != null ||
                ReasoningPolicy.openRouterEffort(baseUrl, model, mode, catalogReasoningModels) != null ||
                (model.isNotBlank() && ReasoningPolicy.cleanApisBudget(baseUrl, mode) != null)
            ProviderRoute.ANTHROPIC_MESSAGES -> HttpAnthropicMessagesBackend.supportsAdaptiveThinking(model) &&
                ReasoningPolicy.anthropicEffort(baseUrl, model, mode) != null
            ProviderRoute.LOCAL_OFFLINE, ProviderRoute.PC_MODEL -> false
        }
    }

internal fun reasoningDetail(mode: ReasoningMode, cleanApisBudget: Boolean): String =
    if (!cleanApisBudget) mode.description else
        ReasoningPolicy.cleanApisBudget("https://cleanapis.com", mode)?.let { "Up to $it tokens per reply" }
            ?: "Provider default (8,192 tokens)"

internal fun normalizeReasoning(config: com.hydrogen.ai.model.RelayConfig): com.hydrogen.ai.model.RelayConfig =
    if (config.reasoningMode in reasoningOptions(config.route, config.effectiveBaseUrl, config.modelId, config.openRouterReasoningModels)) config
    else config.copy(reasoningMode = ReasoningMode.AUTO)

internal fun reasoningLabel(resources: Resources, mode: ReasoningMode): String =
    resources.getString(when (mode) {
        ReasoningMode.AUTO -> R.string.locale_auto
        ReasoningMode.LOW -> R.string.locale_low
        ReasoningMode.MEDIUM -> R.string.locale_medium
        ReasoningMode.HIGH -> R.string.locale_high
        ReasoningMode.EXTRA_HIGH -> R.string.locale_extra_high
        ReasoningMode.ULTRA -> R.string.locale_ultra
    })

internal fun localizedReasoningDetail(resources: Resources, mode: ReasoningMode, cleanApisBudget: Boolean): String {
    if (cleanApisBudget) {
        val limit = ReasoningPolicy.cleanApisBudget("https://cleanapis.com", mode)
        return if (limit == null) resources.getString(R.string.locale_provider_default_8_192_tokens) else resources.getString(R.string.locale_up_to_tokens_per_reply, limit)
    }
    return resources.getString(when (mode) {
        ReasoningMode.AUTO -> R.string.locale_use_the_model_s_default
        ReasoningMode.LOW -> R.string.locale_fast_answers_and_simple_tasks
        ReasoningMode.MEDIUM -> R.string.locale_balanced_speed_and_depth
        ReasoningMode.HIGH -> R.string.locale_hard_problems_and_coding
        ReasoningMode.EXTRA_HIGH -> R.string.locale_extended_analysis_and_planning
        ReasoningMode.ULTRA -> R.string.locale_maximum_supported_effort_slowest
    })
}
