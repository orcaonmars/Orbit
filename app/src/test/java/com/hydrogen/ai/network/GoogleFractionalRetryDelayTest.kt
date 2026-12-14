package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderErrorCategory
import org.junit.Assert.assertEquals
import org.junit.Test

class GoogleFractionalRetryDelayTest {
    private fun body(delay: String) =
        """{"error":{"code":429,"message":"Resource has been exhausted (e.g. check quota).","status":"RESOURCE_EXHAUSTED",""" +
            """"details":[{"@type":"type.googleapis.com/google.rpc.RetryInfo","retryDelay":"$delay"}]}}"""

    @Test fun wholeSecondDelayIsReadAsBefore() {
        val error = RelayErrorClassifier.classifyHttpError(429, body("16s"))
        assertEquals(ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429, error.category)
        assertEquals(16, error.retryAfterSeconds)
    }

    @Test fun fractionalDelayRoundsUpInsteadOfBeingLost() {
        assertEquals(3, RelayErrorClassifier.classifyHttpError(429, body("2.5s")).retryAfterSeconds)
        assertEquals(39, RelayErrorClassifier.classifyHttpError(429, body("38.123456789s")).retryAfterSeconds)
        assertEquals(1, RelayErrorClassifier.classifyHttpError(429, body("0.25s")).retryAfterSeconds)
        assertEquals(7, RelayErrorClassifier.classifyHttpError(429, body("7.000s")).retryAfterSeconds)
    }

    @Test fun headerStillWinsOverTheBody() {
        assertEquals(15, RelayErrorClassifier.classifyHttpError(429, body("2.5s"), "15").retryAfterSeconds)
    }
}
