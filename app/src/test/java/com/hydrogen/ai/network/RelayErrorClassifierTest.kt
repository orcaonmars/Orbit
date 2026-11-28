package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderErrorCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RelayErrorClassifierTest {

    @Test fun generic402DoesNotClaimExhaustedCredits() {
        for (body in listOf("", "Payment Required", "billing_error", """{"error":{"code":402,"message":"Payment required"}}""")) {
            val error = RelayErrorClassifier.classifyHttpError(402, body)
            assertEquals(ProviderErrorCategory.PAYMENT_REQUIRED_402, error.category)
            assertEquals(402, error.httpStatus)
            assertEquals(RelayErrorClassifier.LAYER_BILLING, error.sourceLayer)
            assertTrue(error.userMessage.contains("didn't confirm"))
            assertFalse(RelayErrorClassifier.isTransientError(error.category))
        }
    }

    @Test fun explicit402QuotaAndBillingSignalsStillIdentifyCredits() {
        for (signal in listOf(
            "insufficient_quota", "insufficient_credits",
            "credit balance is too low", "insufficient balance", "insufficient credits", "billing_hard_limit"
        )) {
            val error = RelayErrorClassifier.classifyHttpError(402, signal)
            assertEquals(ProviderErrorCategory.OUT_OF_CREDITS, error.category)
            assertEquals(RelayErrorClassifier.LAYER_BILLING, error.sourceLayer)
        }
    }

    @Test fun explicit402InsufficientFundsPreservesAllowanceExplanation() {
        val error = RelayErrorClassifier.classifyHttpError(
            402, """{"error":{"code":"insufficient_funds"}}""", serviceName = "Clean APIs"
        )
        assertEquals(ProviderErrorCategory.OUT_OF_CREDITS, error.category)
        assertEquals(RelayErrorClassifier.LAYER_BILLING, error.sourceLayer)
        assertTrue(error.userMessage.contains("plan allowance and your balance are both used up"))
    }

    @Test fun billingVerification402TakesPrecedenceOverCreditSignals() {
        val error = RelayErrorClassifier.classifyHttpError(
            402, """{"error":{"code":"insufficient_funds","message":"Billing verification failed. Please check your payment method."}}"""
        )
        assertEquals(ProviderErrorCategory.BILLING_NOT_VERIFIED, error.category)
        assertEquals(RelayErrorClassifier.LAYER_BILLING, error.sourceLayer)
        assertTrue(error.userMessage.contains("This is not used-up usage"))
    }

    @Test fun explicitContentFilter402TakesPrecedenceOverBilling() {
        val error = RelayErrorClassifier.classifyHttpError(
            402, """{"error":{"code":"content_filter","message":"Billing verification failed: insufficient_funds"}}"""
        )
        assertEquals(ProviderErrorCategory.CONTENT_FILTERED, error.category)
        assertEquals("provider_policy", error.sourceLayer)
    }

    @Test fun dailyRequestQuotaIsDistinguishedFromRateLimit() {
        val error = RelayErrorClassifier.classifyHttpError(
            429, """{"error":{"message":"Quota exceeded for metric generate_content_free_tier_requests, requests per day limit exceeded"}}"""
        )
        assertEquals(ProviderErrorCategory.QUOTA_DAILY_429, error.category)
        assertEquals("upstream_quota_daily", error.sourceLayer)
    }

    @Test fun genericQuotaDoesNotImplyDailyExhaustion() {
        for (body in listOf(
            """{"error":{"status":"RESOURCE_EXHAUSTED","message":"Quota exceeded for free_tier"}}""",
            """{"error":{"code":"quota_exhausted","message":"Capacity exhausted"}}""",
            """{"error":{"status":"RESOURCE_EXHAUSTED"}}"""
        )) {
            val error = RelayErrorClassifier.classifyHttpError(429, body, "15")
            assertEquals(ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429, error.category)
            assertEquals("upstream_quota_unknown", error.sourceLayer)
            assertEquals(15, error.retryAfterSeconds)
            assertTrue(error.userMessage.contains("has not confirmed"))
            assertTrue(RelayErrorClassifier.isTransientError(error.category))
        }
    }

    @Test fun explicitDailyQuotaWinsOverGenericRateLimitCode() {
        val error = RelayErrorClassifier.classifyHttpError(
            429, """{"error":{"code":"rate_limit_exceeded","message":"Requests per day limit reached"}}"""
        )
        assertEquals(ProviderErrorCategory.QUOTA_DAILY_429, error.category)
        assertFalse(error.userMessage.contains("resets tomorrow"))
    }

    @Test fun mixedQuotaPeriodsDoNotClaimDailyExhaustion() {
        val error = RelayErrorClassifier.classifyHttpError(
            429, "Quota limits: requests per minute and requests per day"
        )
        assertEquals("upstream_quota_unknown", error.sourceLayer)
    }
    @Test fun temporaryRateLimitPreservesRetryAfter() {
        val error = RelayErrorClassifier.classifyHttpError(
            429, """{"error":{"message":"Requests per minute exceeded"}}""", "12"
        )
        assertEquals(ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429, error.category)
        assertEquals(12, error.retryAfterSeconds)
    }

    @Test fun localRelay401DoesNotMasqueradeAsGoogleOutage() {
        val error = RelayErrorClassifier.classifyHttpError(401, """{"error":"Local authentication required"}""")
        assertEquals(ProviderErrorCategory.UNAUTHORIZED_RELAY_401, error.category)
        assertEquals("local_relay", error.sourceLayer)
    }

    @Test fun upstream401IsClassifiedSeparately() {
        val error = RelayErrorClassifier.classifyHttpError(401, """{"error":"Google API_KEY_INVALID"}""")
        assertEquals(ProviderErrorCategory.UNAUTHORIZED_UPSTREAM_401, error.category)
    }

    @Test fun invalidRequestDoesNotBecomeTransientRetry() {
        assertEquals(ProviderErrorCategory.BAD_REQUEST_400,
            RelayErrorClassifier.classifyHttpError(400, "Invalid JSON schema").category)
    }

    @Test fun retryAfterInvalidHeaderIsSafelyIgnored() {
        assertNull(RelayErrorClassifier.parseRetryAfterSeconds("not-a-number"))
        assertEquals(1, RelayErrorClassifier.parseRetryAfterSeconds("0"))
    }

    @Test fun googleAiStudio400ApiKeyInvalidIsClassifiedAsUpstreamAuthFailure() {
        val error = RelayErrorClassifier.classifyHttpError(
            statusCode = 400,
            responseBody = """{"error":{"code":400,"message":"API key not valid. Please pass a valid API key.","status":"INVALID_ARGUMENT","details":[{"reason":"API_KEY_INVALID"}]}}""",
            route = com.hydrogen.ai.model.ProviderRoute.GOOGLE_AI_STUDIO_DIRECT
        )
        assertEquals(ProviderErrorCategory.UNAUTHORIZED_UPSTREAM_401, error.category)
        assertEquals(400, error.httpStatus)
        assertEquals("upstream_google", error.sourceLayer)
    }

    @Test fun freeTierPerMinute429IsClassifiedAsRateNotDaily() {
        val error = RelayErrorClassifier.classifyHttpError(
            statusCode = 429,
            responseBody = """{"error":{"code":429,"message":"Quota exceeded for quota metric 'GenerateRequestsPerMinutePerProjectPerModel-FreeTier'."}}""",
            route = com.hydrogen.ai.model.ProviderRoute.GOOGLE_AI_STUDIO_DIRECT
        )
        assertEquals(ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429, error.category)
    }

    @Test fun sseEmbeddedErrorJsonIsClassified() {
        val error = RelayErrorClassifier.classifySseErrorPayload(
            dataPayload = """{"error":{"code":429,"message":"Requests per minute exceeded"}}""",
            route = com.hydrogen.ai.model.ProviderRoute.GOOGLE_AI_STUDIO_DIRECT
        )
        assertEquals(ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429, error?.category)
    }

    @Test fun isTransientError_overloaded_returnsTrue() {
        assertTrue(RelayErrorClassifier.isTransientError(ProviderErrorCategory.OVERLOADED))
    }

    @Test fun isTransientError_quotaRate429_returnsTrue() {
        assertTrue(RelayErrorClassifier.isTransientError(ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429))
    }

    @Test fun isTransientError_quotaDaily429_returnsFalse() {
        assertFalse(RelayErrorClassifier.isTransientError(ProviderErrorCategory.QUOTA_DAILY_429))
    }

    @Test fun isTransientError_server5xx_returnsTrue() {
        assertTrue(RelayErrorClassifier.isTransientError(ProviderErrorCategory.SERVER_5XX))
    }

    @Test fun isTransientError_contentFiltered_returnsFalse() {
        assertFalse(RelayErrorClassifier.isTransientError(ProviderErrorCategory.CONTENT_FILTERED))
    }

    @Test fun isTransientError_badRequest_400_returnsFalse() {
        assertFalse(RelayErrorClassifier.isTransientError(ProviderErrorCategory.BAD_REQUEST_400))
    }

    @Test fun isTransientError_unauthorized_401_returnsFalse() {
        assertFalse(RelayErrorClassifier.isTransientError(ProviderErrorCategory.UNAUTHORIZED_RELAY_401))
        assertFalse(RelayErrorClassifier.isTransientError(ProviderErrorCategory.UNAUTHORIZED_UPSTREAM_401))
    }

    @Test fun isTransientError_modelNotFound_returnsFalse() {
        assertFalse(RelayErrorClassifier.isTransientError(ProviderErrorCategory.MODEL_NOT_FOUND))
    }

    @Test fun isTransientError_contextTooLong_returnsFalse() {
        assertFalse(RelayErrorClassifier.isTransientError(ProviderErrorCategory.CONTEXT_TOO_LONG))
    }

    @Test fun isTransientError_requestTooLarge_returnsFalse() {
        assertFalse(RelayErrorClassifier.isTransientError(ProviderErrorCategory.REQUEST_TOO_LARGE))
    }

    @Test fun isTransientError_unknownProtocol_returnsFalse() {
        assertFalse(RelayErrorClassifier.isTransientError(ProviderErrorCategory.UNKNOWN_PROTOCOL))
    }

    @Test fun isTransientError_outOfCredits_returnsFalse() {
        assertFalse(RelayErrorClassifier.isTransientError(ProviderErrorCategory.OUT_OF_CREDITS))
    }

    @Test fun isTransientError_regionUnavailable_returnsFalse() {
        assertFalse(RelayErrorClassifier.isTransientError(ProviderErrorCategory.REGION_UNAVAILABLE))
    }

    @Test fun isTransientError_unrecognizedCategory_returnsFalse() {
        assertFalse(RelayErrorClassifier.isTransientError(ProviderErrorCategory.UNCONFIGURED))
    }

    @Test fun vyceAi403VerificationRequiredIsClassifiedForDashboardVerification() {
        val body = """{"error":{"type":"permission_error","code":"verification_required","message":"This model requires a verified account. Verify with Discord or Google in your dashboard to unlock it."}}"""
        val error = RelayErrorClassifier.classifyHttpError(
            statusCode = 403,
            responseBody = body,
            serviceName = "VyceAI"
        )
        assertEquals(ProviderErrorCategory.FORBIDDEN_403, error.category)
        assertEquals(403, error.httpStatus)
        assertEquals("provider_account", error.sourceLayer)
        assertTrue(error.userMessage.contains("VyceAI"))
        assertTrue(error.userMessage.contains("Verify your account"))
        assertTrue(error.userMessage.contains("dashboard"))
        assertFalse(RelayErrorClassifier.isTransientError(error.category))
    }

    @Test fun sseVerificationRequiredErrorEnvelopeIsClassified() {
        val payload = """{"error":{"type":"permission_error","code":"verification_required","message":"This model requires a verified account. Verify with Discord or Google in your dashboard to unlock it."}}"""
        val error = RelayErrorClassifier.classifySseErrorPayload(
            dataPayload = payload,
            serviceName = "VyceAI"
        )
        assertEquals(ProviderErrorCategory.FORBIDDEN_403, error?.category)
        assertEquals(403, error?.httpStatus)
        assertEquals("provider_account", error?.sourceLayer)
    }

    @Test fun xingChi403ClientNotAllowedIsClassifiedClearly() {
        val body = """{"error":{"type":"permission_error","code":"client_not_allowed","message":"Only supported coding clients are allowed."}}"""
        val error = RelayErrorClassifier.classifyHttpError(
            statusCode = 403,
            responseBody = body,
            serviceName = "XingChi"
        )
        assertEquals(ProviderErrorCategory.FORBIDDEN_403, error.category)
        assertEquals(403, error.httpStatus)
        assertEquals("provider_client", error.sourceLayer)
        assertTrue(error.userMessage.contains("XingChi"))
        assertTrue(error.userMessage.contains("coding client"))
        assertFalse(RelayErrorClassifier.isTransientError(error.category))
    }

    @Test fun sseClientNotAllowedErrorEnvelopeIsClassified() {
        val payload = """{"error":{"code":"client_not_allowed","message":"Only supported coding clients are allowed."}}"""
        val error = RelayErrorClassifier.classifySseErrorPayload(
            dataPayload = payload,
            serviceName = "XingChi"
        )
        assertEquals(ProviderErrorCategory.FORBIDDEN_403, error?.category)
        assertEquals(403, error?.httpStatus)
        assertEquals("provider_client", error?.sourceLayer)
    }
}
