package com.hydrogen.ai.network

import com.hydrogen.ai.model.LocalServerPresets
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.RequestStep
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Turns a connection failure into a plain message that says what went wrong and what to check. All of these stay in
 * [ProviderErrorCategory.NETWORK_TIMEOUT] (the chat offers Retry); [ProviderError.sourceLayer] tells them apart for
 * the error log and the step-by-step help ([com.hydrogen.ai.model.ErrorExplainer]).
 */
object NetworkErrorClassifier {
    const val DNS = "network_dns"
    const val REFUSED = "network_refused"
    const val TIMEOUT = "network_timeout"
    const val TLS = "network_tls"
    const val UNREACHABLE = "network_unreachable"
    const val OTHER = "network"
    const val OFFLINE = "network_offline"
    const val OFFLINE_MESSAGE = "This phone is offline. Connect to Wi-Fi or mobile data, then try again."

    /**
     * Whether the phone has no usable network at all. Set once by the app from Android's connectivity service; tests
     * and other hosts keep the default. A loopback address (a USB tunnel to the PC) still works offline, so it is
     * never reported this way.
     */
    @Volatile var deviceOffline: () -> Boolean = { false }

    /**
     * [serviceName] is the hosted service ("OpenAI"), or null for the user's own server, which is then named by its
     * host. [forChat] adds that the message is saved, for a failed send.
     */
    fun classify(e: IOException, baseUrl: String, serviceName: String?, forChat: Boolean = false): ProviderError {
        val host = hostOf(baseUrl)
        val who = serviceName ?: host.ifEmpty { "the server" }
        val ownServer = serviceName == null && LocalServerPresets.isPrivateServer(baseUrl)
        val loopback = host == "localhost" || host == "::1" || host == "[::1]" || host.startsWith("127.")
        val offline = !loopback && runCatching { deviceOffline() }.getOrDefault(false)
        val (layer, message) = if (offline) OFFLINE to OFFLINE_MESSAGE else when (e) {
            is UnknownHostException ->
                DNS to if (serviceName != null) {
                    "Orbit couldn't look up $who. Check that this phone is online, then try again."
                } else {
                    "Orbit couldn't find $who. Check that this phone is online and the address is spelled right."
                }
            is SocketTimeoutException ->
                TIMEOUT to "$who took too long to answer. Try again, or pick a smaller model."
            is SSLException ->
                TLS to "The secure connection to $who failed. Check the phone's date and time, and try another network."
            is NoRouteToHostException ->
                UNREACHABLE to "This phone can't reach $who from this network. Check the Wi-Fi or the address."
            is ConnectException ->
                REFUSED to if (ownServer) {
                    "Nothing answered at $who. Check that the server is running and that this phone can reach it."
                } else {
                    "$who refused the connection. Check the address, or try again in a moment."
                }
            // Over USB the phone's own port forward accepts and then drops the connection when the PC's server is
            // stopped, so it arrives here rather than as a refusal.
            else -> if (ownServer) {
                REFUSED to "Nothing answered at $who. Check that the server is running and that this phone can reach it."
            } else {
                OTHER to "Orbit couldn't reach $who. Check your connection, then try again."
            }
        }
        val sentence = message.replaceFirstChar { if (it == 't' && message.startsWith("the server")) 'T' else it }
        return ProviderError(
            category = ProviderErrorCategory.NETWORK_TIMEOUT,
            userMessage = if (forChat) "$sentence Your message is saved." else sentence,
            technicalDetail = SecretRedactor.redact("${e::class.java.simpleName}: ${e.message.orEmpty()}".trimEnd(' ', ':')),
            sourceLayer = layer
        )
    }

    /**
     * True when the connection ended after the whole request had left the phone. That alone doesn't prove the server
     * received it: a reused connection may already have been closed at the other end. A reply that took too long is
     * not a lost connection.
     */
    fun lostAfterSending(error: ProviderError): Boolean =
        error.category == ProviderErrorCategory.NETWORK_TIMEOUT && error.httpStatus == null &&
            (error.lastStep == RequestStep.SENT || error.lastStep == RequestStep.REPLY_STARTED) &&
            error.sourceLayer in setOf(DNS, REFUSED, TLS, UNREACHABLE, OTHER, OFFLINE)

    /** [error] from a chat request, saying what the recorded step proves. Unchanged unless [lostAfterSending]. */
    fun afterSending(error: ProviderError, hosted: Boolean): ProviderError {
        if (!lostAfterSending(error)) return error
        val message = if (error.lastStep == RequestStep.SENT) "Your message was sent, but the connection ended before a reply arrived."
        else "The reply started, but the connection ended before it was complete."
        return error.copy(userMessage = message + (if (hosted) MAY_COUNT_IT else "") + " Your message is saved.")
    }

    /** Added for a hosted service that may charge for this request although it brought no full reply. */
    const val MAY_COUNT_IT = " The service may still count it."

    /** [failure] from reading photos in parts. Its own line about counting covers every part, so one is enough. */
    internal fun countedOnce(failure: ChatDispatchResult.Failure): ChatDispatchResult.Failure =
        if (PhotoBatchReader.MAY_STILL_COUNT !in failure.error.userMessage) failure
        else failure.copy(error = failure.error.copy(userMessage = failure.error.userMessage.replace(MAY_COUNT_IT, "")))

    /**
     * True when [error], made by [classify], says no connection was ever made, so the server got nothing. The
     * recorded step settles it, including for a connect timeout. Without one, only the exception is known: a broken
     * secure connection or a phone that went offline can also interrupt a request that was already sent, so those
     * count only when the exception itself belongs to connecting.
     */
    fun neverConnected(error: ProviderError): Boolean =
        if (error.lastStep != null) error.lastStep == RequestStep.CONNECTING
        else error.technicalDetail.substringBefore(':') in CONNECT_FAILURES

    private val CONNECT_FAILURES = setOf("UnknownHostException", "ConnectException", "NoRouteToHostException",
        "SSLHandshakeException", "SSLPeerUnverifiedException")

    fun hostOf(baseUrl: String): String = runCatching { java.net.URI(baseUrl.trim()).host }.getOrNull().orEmpty()

    /** Returns true if this IO error is likely retryable (network congestion, transient timeouts). */
    fun isRetryable(e: IOException): Boolean = when (e) {
        is UnknownHostException -> false
        is SocketTimeoutException -> true
        is SSLException -> false
        is NoRouteToHostException -> false
        is ConnectException -> false
        else -> true
    }

    /** Categories for errors that may be retried safely before a response begins. */
    enum class RetryCategory {
        TIMEOUT,
        OTHER
    }

    /** Non-retryable DNS, TLS, unreachable and refused failures return null. */
    fun retryCategory(e: IOException): RetryCategory? = when {
        !isRetryable(e) -> null
        e is SocketTimeoutException -> RetryCategory.TIMEOUT
        else -> RetryCategory.OTHER
    }
}
