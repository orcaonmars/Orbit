package com.hydrogen.ai.ui

import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.ReplyRequestProfile

/** Who a failed request went to: a hosted service and its key page, or null and whether it was the person's own server. */
internal data class FailedRequest(val serviceName: String?, val keyPage: String?, val ownServer: Boolean)

/**
 * The service recorded with the failed reply. [current] is the chat's connection now, which may be a different one;
 * it stands in only for older replies that recorded nothing.
 */
internal fun failedRequest(profile: ReplyRequestProfile?, current: FailedRequest): FailedRequest {
    val label = profile?.providerLabel?.takeIf { it.isNotBlank() } ?: return current
    if (label == current.serviceName) return current
    val preset = if (label == "Google") ProviderPreset.GOOGLE_GEMINI
    else ProviderPreset.entries.firstOrNull { it.isHosted && it.title == label }
    return FailedRequest(label.takeIf { preset != null }, preset?.let(::keyPageFor), ownServer = label == "Local server")
}

/** True when sending the same thing again can't work until the key, credits, model or address changes. */
internal fun needsProviderSetup(error: ProviderError): Boolean = when (error.category) {
    ProviderErrorCategory.UNCONFIGURED,
    ProviderErrorCategory.UNAUTHORIZED_RELAY_401,
    ProviderErrorCategory.UNAUTHORIZED_UPSTREAM_401,
    ProviderErrorCategory.FORBIDDEN_403,
    ProviderErrorCategory.OUT_OF_CREDITS,
    ProviderErrorCategory.BILLING_NOT_VERIFIED,
    ProviderErrorCategory.PAYMENT_REQUIRED_402,
    ProviderErrorCategory.MODEL_NOT_FOUND,
    ProviderErrorCategory.REGION_UNAVAILABLE -> true
    // Nothing answers chats at this address.
    ProviderErrorCategory.UNKNOWN_PROTOCOL -> error.httpStatus == 404
    else -> error.sourceLayer == "local_model"
}
