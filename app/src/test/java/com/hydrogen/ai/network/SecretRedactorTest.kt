package com.hydrogen.ai.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SecretRedactorTest {
    private val filler = "x".repeat(24)
    private val marked = "sk-" + filler
    private val segments = listOf("eyJ" + filler, "eyJ" + filler, filler).joinToString(".")

    @Test
    fun googleAuthorizationKeyIsHiddenEvenWithoutAHeaderOrSavedKey() {
        val key = "AQ.test-fixture_part.another-part"
        assertEquals("Rejected [hidden]. Try again.", SecretRedactor.redact("Rejected $key. Try again."))
    }

    @Test
    fun redactShortKeyShapedPathSegmentsWithoutRemovingRouteSeparators() {
        val cases = listOf(
            "https://example.invalid/sk-test01/models" to "https://example.invalid/[hidden]/models",
            "https://example.invalid/sk-test02?format=json" to "https://example.invalid/[hidden]?format=json",
            "https://example.invalid/sk-test03#details" to "https://example.invalid/[hidden]#details",
            "GET /sk-test04 HTTP/1.1" to "GET /[hidden] HTTP/1.1",
            "https://example.invalid/sk-test05" to "https://example.invalid/[hidden]",
            "\"https://example.invalid/SK-test06\"" to "\"https://example.invalid/[hidden]\""
        )
        for ((input, expected) in cases) {
            assertEquals(expected, SecretRedactor.redact(input))
        }
        val ordinary = "GET /v1/sk-model HTTP/1.1"
        assertEquals(ordinary, SecretRedactor.redact(ordinary))
    }


    @Test
    fun redactHidesKeyShapesAndTokensWithoutRevealingSecrets() {
        val sampleDiag = """
            GET /v1/chat/completions HTTP/1.1
            Authorization: Bearer $marked
            x-api-key: secret-diagnostic-key-1234
            url: https://api.openai.com/v1/models?api_key=AIza$filler
            body: {"token": "my-secret-token-xyz", "status": "failed"}
        """.trimIndent()

        val redacted = SecretRedactor.redact(
            text = sampleDiag,
            knownSecrets = listOf("my-secret-token-xyz")
        )

        assertFalse("Raw anthropic key leaked", redacted.contains(marked))
        assertFalse("Raw api key header leaked", redacted.contains("secret-diagnostic-key-1234"))
        assertFalse("Raw google key leaked", redacted.contains("AIza$filler"))
        assertFalse("Raw known secret leaked", redacted.contains("my-secret-token-xyz"))
        assertFalse("Internal secret structure leaked", redacted.contains("1234567890"))

        assertEquals(
            """
            GET /v1/chat/completions HTTP/1.1
            Authorization: Bearer [hidden]
            x-api-key: [hidden]
            url: https://api.openai.com/v1/models?api_key=[hidden]
            body: {"token": "[hidden]", "status": "failed"}
            """.trimIndent(),
            redacted
        )
    }

    @Test
    fun redactPreservesSafeDiagnosticText() {
        val safeText = "HTTP 401 Unauthorized: invalid authentication credentials provided"
        assertEquals(safeText, SecretRedactor.redact(safeText))
    }

    @Test
    fun redactHidesNonBearerAuthorizationSchemesWithoutAffectingNormalText() {
        val cases = listOf(
            "Authorization: Basic dXNlcjpzZWNyZXQ=" to "Authorization: Basic [hidden]",
            "Authorization: Token synth-token-9876" to "Authorization: Token [hidden]",
            "Authorization: ApiKey synth-key-5432" to "Authorization: ApiKey [hidden]",
            """{"authorization": "Basic dXNlcjpzZWNyZXQ="}""" to """{"authorization": "Basic [hidden]"}"""
        )
        for ((input, expected) in cases) assertEquals(expected, SecretRedactor.redact(input))
        val normal = "Basic authentication failed for token endpoint"
        assertEquals(normal, SecretRedactor.redact(normal))
    }

    @Test
    fun redactOverlappingKnownSecretsLongestFirstInBothOrders() {
        val shortKey = "sk-abcdef"
        val longKey = "sk-abcdef123456"
        val input = "rejected $longKey and $shortKey"

        assertEquals(
            "rejected [hidden] and [hidden]",
            SecretRedactor.redact(input, listOf("  $shortKey  ", longKey, shortKey, "12345"))
        )
        assertEquals(
            "rejected [hidden] and [hidden]",
            SecretRedactor.redact(input, listOf(longKey, shortKey))
        )
    }

    @Test
    fun redactUrlEncodedAndJsonEscapedKnownSecrets() {
        val secret = "abc+def/ghi=123"
        val input = """url=https://example.invalid/?k=abc%2Bdef%2Fghi%3D123 json={"k":"abc+def\/ghi=123"}"""
        val expected = """url=https://example.invalid/?k=[hidden] json={"k":"[hidden]"}"""

        assertEquals(expected, SecretRedactor.redact(input, listOf(secret)))
    }

    @Test
    fun redactNewProviderAndJwtTokenShapesWithoutFalsePositives() {
        val cases = listOf(
            "key pplx-$filler" to "key [hidden]",
            "ghp ghp_$filler" to "ghp [hidden]",
            "gho gho_$filler" to "gho [hidden]",
            "ghs ghs_$filler" to "ghs [hidden]",
            "pat github_pat_$filler" to "pat [hidden]",
            "oauth ya29.$filler" to "oauth [hidden]",
            "rep r8_$filler" to "rep [hidden]",
            "jwt $segments" to "jwt [hidden]"
        )
        for ((input, expected) in cases) {
            assertEquals(expected, SecretRedactor.redact(input))
        }

        val safeStrings = listOf(
            "ghp",
            "pplx",
            "eyJ",
            "ya29",
            "Model gpt-4o failed on /v1/chat/completions with normal prose"
        )
        for (safe in safeStrings) {
            assertEquals(safe, SecretRedactor.redact(safe))
        }
    }

    @Test
    fun redactIsIdempotentOverMixedSample() {
        val sample = """
            Authorization: Bearer ghp_$filler
            x-api-key: abc+def/ghi=123
            url: https://example.invalid/?k=abc%2Bdef%2Fghi%3D123
            jwt: $segments
            model: gpt-4o
            note: ghp pplx eyJ ya29
        """.trimIndent()
        val secrets = listOf("abc+def/ghi=123", "abc+def")

        val once = SecretRedactor.redact(sample, secrets)
        val twice = SecretRedactor.redact(once, secrets)

        assertEquals(once, twice)
        assertFalse(once.contains("ghp_$filler"))
        assertFalse(once.contains("abc%2Bdef%2Fghi%3D123"))
    }

    @Test
    fun aShortPlaceholderKeyIsHiddenOnlyWhereItStandsAlone() {
        val text = "Failed to connect to localhost: Connection refused (max retries exceeded) with key x."
        assertEquals(
            "Failed to connect to localhost: Connection refused (max retries exceeded) with key [hidden].",
            SecretRedactor.redact(text, listOf("x"))
        )
        assertEquals("lm-studio said [hidden]", SecretRedactor.redact("lm-studio said lm", listOf("lm")))
        assertEquals("prefix [hidden]_suffix", SecretRedactor.redact("prefix abcdef_suffix", listOf("abcdef")))
    }
}
