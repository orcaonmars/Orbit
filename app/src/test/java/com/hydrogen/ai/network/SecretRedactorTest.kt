package com.hydrogen.ai.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SecretRedactorTest {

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
            Authorization: Bearer sk-ant-api03-abcdef1234567890
            x-api-key: secret-diagnostic-key-1234
            url: https://api.openai.com/v1/models?api_key=AIzaSyA12345678901234567890
            body: {"token": "my-secret-token-xyz", "status": "failed"}
        """.trimIndent()

        val redacted = SecretRedactor.redact(
            text = sampleDiag,
            knownSecrets = listOf("my-secret-token-xyz")
        )

        assertFalse("Raw anthropic key leaked", redacted.contains("sk-ant-api03-abcdef1234567890"))
        assertFalse("Raw api key header leaked", redacted.contains("secret-diagnostic-key-1234"))
        assertFalse("Raw google key leaked", redacted.contains("AIzaSyA12345678901234567890"))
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
            "key pplx-1234567890abcdef" to "key [hidden]",
            "ghp ghp_1234567890abcdef1234" to "ghp [hidden]",
            "gho gho_1234567890abcdef1234" to "gho [hidden]",
            "ghs ghs_1234567890abcdef1234" to "ghs [hidden]",
            "pat github_pat_1234567890abcdef1234" to "pat [hidden]",
            "oauth ya29.a0AfH6SMB1234567890abcdef" to "oauth [hidden]",
            "rep r8_1234567890abcdef" to "rep [hidden]",
            "jwt eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJV_adQssw5c" to "jwt [hidden]"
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
            Authorization: Bearer ghp_1234567890abcdef1234
            x-api-key: abc+def/ghi=123
            url: https://example.invalid/?k=abc%2Bdef%2Fghi%3D123
            jwt: eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJV_adQssw5c
            model: gpt-4o
            note: ghp pplx eyJ ya29
        """.trimIndent()
        val secrets = listOf("abc+def/ghi=123", "abc+def")

        val once = SecretRedactor.redact(sample, secrets)
        val twice = SecretRedactor.redact(once, secrets)

        assertEquals(once, twice)
        assertFalse(once.contains("ghp_1234567890abcdef1234"))
        assertFalse(once.contains("abc%2Bdef%2Fghi%3D123"))
    }
}
