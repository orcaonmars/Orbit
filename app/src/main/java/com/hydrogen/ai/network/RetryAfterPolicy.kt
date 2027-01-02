package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderError
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * When a busy or rate-limited provider may be asked again, and how long to wait first. Pure: no clock of its own and
 * no I/O, so every rule here is checked by plain JVM tests.
 *
 * A send is retried once, and only when nothing has been shown yet: the server answered 429, 503 or 529 before any
 * reply text, thinking or tool call arrived. The wait is the server's Retry-After (or Google's retryDelay), 2 seconds
 * when it gave none, and never more than 20 seconds. A longer wait is not sat through behind a spinner; the error is
 * shown instead, saying how long the server asked for.
 */
object RetryAfterPolicy {
    const val MAX_WAIT_SECONDS = 20
    const val DEFAULT_WAIT_SECONDS = 2

    /** Too many requests, service unavailable, and Anthropic's overloaded. */
    val RETRY_STATUSES: Set<Int> = setOf(429, 503, 529)

    sealed interface Decision {
        /** Ask again once, after [waitSeconds]. */
        data class Retry(val waitSeconds: Int) : Decision

        /** Worth asking again, but the server wants longer than Pagoda waits on its own. */
        data class WaitTooLong(val waitSeconds: Int) : Decision

        /** Not a busy or rate-limit answer, a limit that won't clear soon, or the reply had already started. */
        data object NoRetry : Decision
    }

    /**
     * Decides what to do with [error] from the first attempt. [outputStarted] is true once anything from the reply
     * reached the screen; a retry then would show it twice, so the error is returned as it is.
     */
    /** Shown in place of Thinking during the wait. Text only: no codes, and no promise beyond one more try. */
    fun waitNotice(waitSeconds: Int): String = when {
        waitSeconds <= 0 -> "The provider is busy. Trying again."
        waitSeconds == 1 -> "The provider is busy. Trying again in 1 second."
        else -> "The provider is busy. Trying again in $waitSeconds seconds."
    }

    fun decide(error: ProviderError, outputStarted: Boolean): Decision {
        if (outputStarted) return Decision.NoRetry
        val status = error.httpStatus ?: return Decision.NoRetry
        if (status !in RETRY_STATUSES) return Decision.NoRetry
        // A daily quota, a plan with no free quota, or empty credits also come as 429, but no short wait fixes them.
        if (!RelayErrorClassifier.isTransientError(error.category)) return Decision.NoRetry
        val wait = (error.retryAfterSeconds ?: DEFAULT_WAIT_SECONDS).coerceAtLeast(0)
        return if (wait > MAX_WAIT_SECONDS) Decision.WaitTooLong(wait) else Decision.Retry(wait)
    }

    /**
     * Seconds from a Retry-After header: either a whole number of seconds or an HTTP date, counted from [nowMillis].
     * A date already past gives 0. Anything else, including negative numbers, gives null.
     */
    fun parseSeconds(headerValue: String?, nowMillis: Long = System.currentTimeMillis()): Int? {
        val raw = headerValue?.trim().orEmpty()
        if (raw.isEmpty()) return null
        if (DIGITS.matches(raw)) {
            return raw.toBigInteger().min(Int.MAX_VALUE.toBigInteger()).toInt()
        }
        val atMillis = parseHttpDate(raw) ?: return null
        val deltaMillis = atMillis - nowMillis
        if (deltaMillis <= 0) return 0
        val seconds = (deltaMillis + 999) / 1000
        return seconds.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    /** "about 1 second", "about 45 seconds", "about 3 minutes", "about 2 hours". */
    fun describeWait(seconds: Int): String = when {
        seconds <= 1 -> "about 1 second"
        seconds < 90 -> "about $seconds seconds"
        seconds < 90 * 60 -> "about ${(seconds + 59) / 60} minutes"
        else -> "about ${(seconds + 3599L) / 3600} hours"
    }

    /**
     * [error] with the requested wait in its message, for a wait too long to retry on its own. A message that already
     * names the number of seconds is left as it is.
     */
    fun withWaitExplained(error: ProviderError, waitSeconds: Int): ProviderError {
        if (error.userMessage.contains("$waitSeconds second")) return error.copy(retryAfterSeconds = waitSeconds)
        val sentence = "The server asked Pagoda to wait ${describeWait(waitSeconds)} before trying again."
        val message = error.userMessage.trimEnd()
        val joined = if (message.isEmpty()) sentence else "$message $sentence"
        return error.copy(userMessage = joined, retryAfterSeconds = waitSeconds)
    }

    /** [error] from the second attempt, noting for Copy details that Pagoda already asked again once. */
    fun afterRetry(error: ProviderError, waitedSeconds: Int): ProviderError {
        val note = "Retried once after ${waitedSeconds}s."
        val detail = error.technicalDetail.trimEnd()
        return error.copy(technicalDetail = if (detail.isEmpty()) note else "$detail ($note)")
    }

    private val DIGITS = Regex("""\d+""")
    private val SPACES = Regex("""\s+""")

    /** IMF-fixdate first, then the two obsolete forms HTTP still asks readers to accept. */
    private val HTTP_DATE_PATTERNS = listOf(
        "EEE, dd MMM yyyy HH:mm:ss zzz",
        "EEEE, dd-MMM-yy HH:mm:ss zzz",
        "EEE MMM d HH:mm:ss yyyy"
    )

    private fun parseHttpDate(raw: String): Long? {
        // asctime pads one-digit days with a second space ("Nov  6").
        val text = raw.replace(SPACES, " ")
        for (pattern in HTTP_DATE_PATTERNS) {
            val format = SimpleDateFormat(pattern, Locale.US).apply {
                timeZone = TimeZone.getTimeZone("GMT")
                isLenient = false
            }
            val position = ParsePosition(0)
            val date = format.parse(text, position) ?: continue
            if (position.index == text.length) return date.time
        }
        return null
    }
}
