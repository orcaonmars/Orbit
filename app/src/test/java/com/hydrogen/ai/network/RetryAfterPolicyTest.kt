package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RetryAfterPolicyTest {

    // Sun, 06 Nov 1994 08:49:37 GMT, the example date HTTP uses.
    private val now = 784111777000L

    private fun error(status: Int?, category: ProviderErrorCategory, retryAfter: Int? = null) = ProviderError(
        category = category,
        httpStatus = status,
        userMessage = "The server is busy right now.",
        retryAfterSeconds = retryAfter
    )

    @Test
    fun secondsAreReadAsTheyAre() {
        assertEquals(0, RetryAfterPolicy.parseSeconds("0", now))
        assertEquals(7, RetryAfterPolicy.parseSeconds(" 7 ", now))
        assertEquals(120, RetryAfterPolicy.parseSeconds("120", now))
        assertEquals(Int.MAX_VALUE, RetryAfterPolicy.parseSeconds("99999999999999999999", now))
    }

    @Test
    fun anHttpDateIsCountedFromNow() {
        assertEquals(15, RetryAfterPolicy.parseSeconds("Sun, 06 Nov 1994 08:49:52 GMT", now))
        assertEquals(15, RetryAfterPolicy.parseSeconds("Sunday, 06-Nov-94 08:49:52 GMT", now))
        assertEquals(15, RetryAfterPolicy.parseSeconds("Sun Nov  6 08:49:52 1994", now))
        // Part of a second still waits the whole second.
        assertEquals(1, RetryAfterPolicy.parseSeconds("Sun, 06 Nov 1994 08:49:38 GMT", now + 500))
        assertEquals(0, RetryAfterPolicy.parseSeconds("Sun, 06 Nov 1994 08:00:00 GMT", now))
    }

    @Test
    fun anythingElseIsNotAWait() {
        assertNull(RetryAfterPolicy.parseSeconds(null, now))
        assertNull(RetryAfterPolicy.parseSeconds("  ", now))
        assertNull(RetryAfterPolicy.parseSeconds("-5", now))
        assertNull(RetryAfterPolicy.parseSeconds("1.5", now))
        assertNull(RetryAfterPolicy.parseSeconds("soon", now))
        assertNull(RetryAfterPolicy.parseSeconds("Sun, 06 Nov 1994 08:49:52 GMT trailing", now))
    }

    @Test
    fun theClassifierKeepsHttpDatesAndAtLeastOneSecond() {
        assertEquals(1, RelayErrorClassifier.parseRetryAfterSeconds("0"))
        val later = java.util.Date(System.currentTimeMillis() + 60_000)
        val header = java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", java.util.Locale.US)
            .apply { timeZone = java.util.TimeZone.getTimeZone("GMT") }
            .format(later)
        val seconds = RelayErrorClassifier.parseRetryAfterSeconds(header)!!
        assertTrue("$seconds", seconds in 55..61)
    }

    @Test
    fun busyAndRateLimitAnswersAreRetriedAfterTheirWait() {
        assertEquals(
            RetryAfterPolicy.Decision.Retry(5),
            RetryAfterPolicy.decide(error(429, ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429, 5), outputStarted = false)
        )
        assertEquals(
            RetryAfterPolicy.Decision.Retry(20),
            RetryAfterPolicy.decide(error(529, ProviderErrorCategory.OVERLOADED, 20), outputStarted = false)
        )
        assertEquals(
            RetryAfterPolicy.Decision.Retry(RetryAfterPolicy.DEFAULT_WAIT_SECONDS),
            RetryAfterPolicy.decide(error(503, ProviderErrorCategory.SERVER_5XX), outputStarted = false)
        )
    }

    @Test
    fun aWaitOverTheCapIsNotSatThrough() {
        assertEquals(
            RetryAfterPolicy.Decision.WaitTooLong(21),
            RetryAfterPolicy.decide(error(429, ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429, 21), outputStarted = false)
        )
    }

    @Test
    fun nothingIsRetriedOnceOutputStartedOrForOtherFailures() {
        val none = RetryAfterPolicy.Decision.NoRetry
        assertEquals(none, RetryAfterPolicy.decide(error(529, ProviderErrorCategory.OVERLOADED, 1), outputStarted = true))
        assertEquals(none, RetryAfterPolicy.decide(error(500, ProviderErrorCategory.SERVER_5XX), outputStarted = false))
        assertEquals(none, RetryAfterPolicy.decide(error(502, ProviderErrorCategory.SERVER_5XX), outputStarted = false))
        assertEquals(none, RetryAfterPolicy.decide(error(401, ProviderErrorCategory.UNAUTHORIZED_UPSTREAM_401), false))
        assertEquals(none, RetryAfterPolicy.decide(error(null, ProviderErrorCategory.NETWORK_TIMEOUT), false))
        // A daily limit or a plan without free quota is a 429 that no short wait fixes.
        assertEquals(none, RetryAfterPolicy.decide(error(429, ProviderErrorCategory.QUOTA_DAILY_429, 3), false))
        assertEquals(none, RetryAfterPolicy.decide(error(429, ProviderErrorCategory.FORBIDDEN_403), false))
        assertEquals(none, RetryAfterPolicy.decide(error(429, ProviderErrorCategory.OUT_OF_CREDITS), false))
    }

    @Test
    fun waitsAreSaidInPlainWords() {
        assertEquals("about 1 second", RetryAfterPolicy.describeWait(1))
        assertEquals("about 45 seconds", RetryAfterPolicy.describeWait(45))
        assertEquals("about 2 minutes", RetryAfterPolicy.describeWait(90))
        assertEquals("about 60 minutes", RetryAfterPolicy.describeWait(3600))
        assertEquals("about 2 hours", RetryAfterPolicy.describeWait(7200))
    }

    @Test
    fun aLongWaitIsAddedToTheMessageOnce() {
        val busy = RetryAfterPolicy.withWaitExplained(error(529, ProviderErrorCategory.OVERLOADED), 120)
        assertEquals(
            "The server is busy right now. The server asked Pagoda to wait about 2 minutes before trying again.",
            busy.userMessage
        )
        assertEquals(120, busy.retryAfterSeconds)
        val named = error(429, ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429)
            .copy(userMessage = "Too many requests. Try again in 45 seconds.")
        assertEquals(named.userMessage, RetryAfterPolicy.withWaitExplained(named, 45).userMessage)
    }

    @Test
    fun aSecondFailureNotesTheRetryInDetails() {
        val failed = error(503, ProviderErrorCategory.SERVER_5XX).copy(technicalDetail = "unavailable")
        assertEquals("unavailable (Retried once after 2s.)", RetryAfterPolicy.afterRetry(failed, 2).technicalDetail)
    }
}
