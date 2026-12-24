package com.hydrogen.ai.network

import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.RelayConfig
import java.net.URI

/** Evidence from a completed backend attempt, including its existing one bounded overload retry. */
internal enum class RelayReason(val label: String, private val waitSeconds: Int) {
    RATE("Request limit reached", 60),
    QUOTA("Daily quota reached", 86_400),
    CREDITS("Out of credits", 3_600),
    OUTAGE("Provider unavailable", 60),
    CONTEXT("This chat needs a larger context window", 0);

    fun waitMillis(error: ProviderError): Long =
        (error.retryAfterSeconds?.takeIf { it > 0 } ?: waitSeconds) * 1_000L

    companion object {
        /** Never switch on server prose alone, local exceptions, uncertain disconnects or policy refusals. */
        fun from(error: ProviderError): RelayReason? {
            val status = error.httpStatus ?: return null
            return when (error.category) {
                ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429 -> RATE.takeIf { status == 429 }
                ProviderErrorCategory.QUOTA_DAILY_429 -> QUOTA.takeIf { status == 429 }
                ProviderErrorCategory.OUT_OF_CREDITS -> CREDITS.takeIf { status in setOf(400, 402, 429) }
                ProviderErrorCategory.OVERLOADED -> when (status) {
                    429 -> RATE
                    503, 529 -> OUTAGE
                    else -> null
                }
                // An internal error or a gateway timeout can follow a successful upstream request.
                ProviderErrorCategory.SERVER_5XX -> OUTAGE.takeIf { status == 503 }
                ProviderErrorCategory.CONTEXT_TOO_LONG -> CONTEXT.takeIf { status in setOf(400, 413, 422) }
                else -> null
            }
        }
    }
}

/** The exact approved model, protocol and endpoint. Only a user-supplied size counts as a model window. */
internal data class RelayTarget(val connection: ChatConnectionPreference, val windowTokens: Int? = null) {
    val service: String? = runCatching {
        val uri = URI(connection.baseUrl)
        if (uri.port == 0 || uri.port > 65535) null else when (val host = uri.host?.lowercase()?.trimEnd('.')) {
            // A second spelling must not create a fallback path to the same local service.
            "127.0.0.1", "[::1]" -> "localhost"
            else -> host
        }
    }.getOrNull()

    fun config(): RelayConfig? {
        if (!valid()) return null
        val target = connection.applyTo(RelayConfig()) ?: return null
        return target.copy(maxContextTokensBudget = windowTokens ?: target.maxContextTokensBudget)
    }

    // An emulator's host alias can be a different machine on a phone's Wi-Fi.
    fun valid(): Boolean = !service.isNullOrEmpty() && !connection.webSearchEnabled &&
        (connection.baseUrl.startsWith("https://", true) || service == "localhost") &&
        (windowTokens == null || windowTokens in 1..10_000_000) &&
        connection.applyTo(RelayConfig()) != null
}

/** In-memory only. Clock is monotonic, not wall time; changing a path, model or port won't clear a wait. */
internal class RelayCooldowns(private val elapsedMillis: () -> Long) {
    private data class Wait(val until: Long, val reason: RelayReason)
    private val waiting = mutableMapOf<String, Wait>()

    fun record(target: RelayTarget, reason: RelayReason, error: ProviderError) {
        val service = target.service ?: return
        val wait = reason.waitMillis(error)
        if (wait <= 0) return
        val now = elapsedMillis()
        val until = now.coerceAtMost(Long.MAX_VALUE - wait) + wait
        waiting.entries.removeAll { it.value.until <= now }
        if (until > (waiting[service]?.until ?: 0L)) waiting[service] = Wait(until, reason)
    }

    fun reason(target: RelayTarget): RelayReason? =
        waiting[target.service]?.takeIf { elapsedMillis() < it.until }?.reason
}

/**
 * One turn on the chat dispatcher. Generating an offer never authorizes a network request.
 * An offer is single-use and bound by identity to this turn; check current settings again on acceptance.
 */
internal class ProviderRelayTurn private constructor(
    private val order: List<RelayTarget>,
    private val cooldowns: RelayCooldowns
) {
    class Offer internal constructor(val from: RelayTarget, val to: RelayTarget, val reason: RelayReason)

    private var position = 0
    private var pending: Offer? = null
    private var stopped = false
    private var minimumWindow = 0
    private var started = false

    val current: RelayTarget get() = order[position]

    /** False means do not contact the primary. A cooling service may have a pending alternative. */
    fun begin(): Boolean {
        if (started || stopped) return false
        started = true
        val reason = cooldowns.reason(current) ?: return true
        offerNext(reason)
        return false
    }

    fun proposal(): Offer? = pending

    /** Any tool activity, hidden output or uncertain transport state ends the turn before another request. */
    fun rejected(error: ProviderError, unsafeToContinue: Boolean): Offer? {
        if (!started || stopped || pending != null) return null
        val reason = RelayReason.from(error)
        if (unsafeToContinue || reason == null) {
            stop()
            return null
        }
        cooldowns.record(current, reason, error)
        return offerNext(reason)
    }

    private fun offerNext(reason: RelayReason): Offer? {
        if (reason == RelayReason.CONTEXT) {
            minimumWindow = current.windowTokens ?: run { stop(); return null }
        }
        val next = order.drop(position + 1).firstOrNull { candidate ->
            cooldowns.reason(candidate) == null &&
                (minimumWindow == 0 || (candidate.windowTokens ?: 0) > minimumWindow)
        }
        if (next == null) {
            stop()
            return null
        }
        return Offer(current, next, reason).also { pending = it }
    }

    fun accept(offer: Offer, stillApproved: List<RelayTarget>): RelayTarget? {
        if (stopped || pending !== offer) return null
        if (stillApproved != order || cooldowns.reason(offer.to) != null) {
            stop()
            return null
        }
        pending = null
        position = order.indexOf(offer.to)
        return current
    }

    fun stop() {
        stopped = true
        pending = null
    }

    companion object {
        const val MAX_SERVICES = 5

        /** No implicit fallback to a recently used, pinned, or newly discovered connection. */
        fun create(
            selected: ChatConnectionPreference?,
            approved: List<RelayTarget>,
            cooldowns: RelayCooldowns,
            privateTurn: Boolean
        ): ProviderRelayTurn? {
            if (privateTurn || approved.size !in 2..MAX_SERVICES || approved.first().connection != selected) return null
            if (!approved.all { it.valid() } || approved.distinctBy { it.service }.size != approved.size) return null
            return ProviderRelayTurn(approved.toList(), cooldowns)
        }
    }
}
