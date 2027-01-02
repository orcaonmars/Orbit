package com.hydrogen.ai.network

import com.hydrogen.ai.model.LocalServerPresets
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.RequestStep
import java.net.HttpRetryException
import java.net.HttpURLConnection
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

/**
 * The last step one chat request reached, written by the code that did the step. [RoutingChatBackend] puts one in the
 * coroutine context, so a request it ends itself after a time limit can still say how far it got.
 */
internal class RequestSteps : AbstractCoroutineContextElement(RequestSteps) {
    /** Null until a connection is tried. */
    @Volatile var last: RequestStep? = null
        private set

    /** The status the service really answered with. An error inside a reply names its own code, never this one. */
    @Volatile var status: Int? = null

    /** True for a hosted service, which may charge for a request that got no reply. Not the user's own server. */
    @Volatile var hosted = false

    /** True once this request's reply brought anything the person could see, so it is no longer a plain refusal. */
    @Volatile var wrote = false

    fun record(step: RequestStep?) {
        last = step
        if (step == null) {
            status = null
            wrote = false
            hosted = false
        }
    }

    /**
     * True when a hosted service got as far as [RequestStep.SENT] and didn't clearly refuse the request, so it may
     * charge although no full reply came. A 408, a 499 and most 5xx answers don't say the work wasn't done.
     */
    fun mayBeCharged(): Boolean {
        if (!hosted || (last != RequestStep.SENT && last != RequestStep.REPLY_STARTED)) return false
        val answered = status ?: return true
        return answered !in RetryAfterPolicy.RETRY_STATUSES && (answered !in 300..499 || answered == 408 || answered == 499)
    }

    /**
     * True when [failure] says the service turned the request down before doing any of the work: a bad key, no credits,
     * no access or no such model. Some services say so inside a 200 reply, and then it costs as little as the same
     * answer with its own status. A bad request or a busy error there can come after the work began, so it isn't clear.
     */
    fun clearlyRefused(failure: ChatDispatchResult.Failure): Boolean =
        !wrote && !failure.unsafeToRepeat && failure.error.category in REFUSALS

    companion object Key : CoroutineContext.Key<RequestSteps> {
        private val REFUSALS = setOf(
            ProviderErrorCategory.UNAUTHORIZED_RELAY_401,
            ProviderErrorCategory.UNAUTHORIZED_UPSTREAM_401,
            ProviderErrorCategory.OUT_OF_CREDITS,
            ProviderErrorCategory.PAYMENT_REQUIRED_402,
            ProviderErrorCategory.BILLING_NOT_VERIFIED,
            ProviderErrorCategory.FORBIDDEN_403,
            ProviderErrorCategory.REGION_UNAVAILABLE,
            ProviderErrorCategory.MODEL_NOT_FOUND,
            ProviderErrorCategory.REQUEST_TOO_LARGE
        )

        /** The caller's record, or a new one, cleared for a new request. */
        suspend fun start(): RequestSteps = (coroutineContext[RequestSteps] ?: RequestSteps()).also { it.record(null) }
    }
}

/**
 * This result, with the last step and whether the service had accepted the request written on it if it is a failure,
 * and worded to match that step.
 */
internal fun ChatDispatchResult.at(steps: RequestSteps): ChatDispatchResult =
    if (this is ChatDispatchResult.Failure) {
        val started = steps.status in 200..299
        val worded = NetworkErrorClassifier.afterSending(error.copy(lastStep = steps.last), steps.hosted)
        // A busy error inside a hosted reply that had begun is not sent again by Orbit, and Try again may be charged too.
        val mayBeCharged = steps.mayBeCharged() && !steps.clearlyRefused(this)
        val counts = mayBeCharged && started && error.httpStatus in RetryAfterPolicy.RETRY_STATUSES
        copy(error = if (counts) worded.copy(userMessage = worded.userMessage.trimEnd() + NetworkErrorClassifier.MAY_COUNT_IT) else worded,
            started = started, mayBeCharged = mayBeCharged)
    } else this

/**
 * Sends [body] once and returns the reply's status code, recording each step in [steps].
 *
 * The body has a fixed length and is streamed, not buffered. With a buffered body, HttpURLConnection sends a POST
 * again by itself when a reused connection drops before the reply, and the service may charge for both. A streamed
 * body can't be sent twice, and a large photo request needs no second copy in memory.
 */
internal fun HttpURLConnection.postOnce(body: ByteArray, steps: RequestSteps): Int {
    setFixedLengthStreamingMode(body.size)
    steps.hosted = !LocalServerPresets.isPrivateServer(url.toString())
    steps.record(RequestStep.CONNECTING)
    connect()
    steps.record(RequestStep.CONNECTED)
    outputStream.use { out ->
        // In pieces: Android's implementation copies whatever one write gets before sending any of it.
        for (start in body.indices step WRITE_BYTES) out.write(body, start, minOf(WRITE_BYTES, body.size - start))
        out.flush()
    }
    steps.record(RequestStep.SENT)
    val status = try {
        responseCode
    } catch (e: HttpRetryException) {
        // The service did answer: a sign-in demand that a streamed request can't answer. Report that status.
        e.responseCode()
    }
    steps.record(RequestStep.REPLY_STARTED)
    steps.status = status
    return status
}

private const val WRITE_BYTES = 16 * 1024

/** How long a chat request may hear nothing, the same as for a model on a paired PC. */
internal const val REPLY_TIMEOUT_MS = 5 * 60_000

/** The same for a connection test or a model list. */
internal const val CHECK_TIMEOUT_MS = 60_000
