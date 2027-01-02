package com.hydrogen.ai.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** QR and pasted pairing text from PROTOCOL.md "Pairing", step 2. */
class DeskOfferPayloadTest {
    private val fields = linkedMapOf(
        "v" to "1", "n" to "\"Test PC\"", "k" to "\"${TEST_DESKTOP_KEY.base64Url()}\"", "i" to "\"AAECAwQFBgcICQoL\"",
        "c" to "\"AAECAwQFBgcICQoLDA0ODw\"", "h" to "[\"192.168.1.2\"]", "p" to "18813", "x" to "${TEST_NOW + 299_000}"
    )

    private fun encode(body: String, prefix: String = "orbit-desk:1:") = prefix + body.encodeToByteArray().base64Url()
    private fun payload(changes: Map<String, String?> = emptyMap()): String {
        val merged = fields.toMutableMap<String, String?>().apply { putAll(changes) }
        return encode(merged.filterValues { it != null }.entries.joinToString(",", "{", "}") { "\"${it.key}\":${it.value}" })
    }

    private fun failure(raw: String): DeskFailure {
        val failure = assertThrows(DeskFailure::class.java) { DeskOffer.read(raw, TEST_NOW) }
        // Fixed text only: never the code, pairing id or key, and no decoder exception attached.
        assertNull(failure.cause)
        for (secret in listOf("AAECAwQFBgcICQoL", "AAECAwQFBgcICQoLDA0ODw", TEST_DESKTOP_KEY.base64Url())) {
            assertFalse(failure.description.contains(secret))
        }
        return failure
    }

    @Test fun builderMatchesTheSharedFixture() {
        assertEquals(pairingInput(), payload())
        assertEquals("Test PC", DeskOffer.read(payload(), TEST_NOW).name)
    }

    @Test fun everyRequiredFieldMustBePresent() {
        for (key in fields.keys) failure(payload(mapOf(key to null)))
    }

    @Test fun wrongTypesAndShapesAreRejected() {
        val invalid = listOf(
            "v" to "\"1\"", "v" to "1.5", "v" to "0", "p" to "\"18813\"", "p" to "18813.5", "x" to "\"soon\"",
            "x" to "null", "n" to "7", "k" to "\"${TEST_DESKTOP_KEY.base64Url()}=\"", "k" to "\"%%%\"",
            "i" to "\"AAECAwQF\"", "c" to "\"AAECAwQFBgcICQoL\"", "c" to "1",
            "h" to "\"192.168.1.2\"", "h" to "[1]", "h" to "[null]", "h" to "[[\"192.168.1.2\"]]",
            "h" to List(7) { "\"192.168.1.${it + 2}\"" }.joinToString(",", "[", "]")
        )
        for ((key, value) in invalid) {
            val description = failure(payload(mapOf(key to value))).description
            assertFalse("$key=$value", description.contains("newer"))
        }
        for (body in listOf("", "[]", "null", "\"text\"", "{", "{}")) failure(encode(body))
        failure("orbit-desk:1:" + "!".repeat(40))
        failure("orbit-desk:1:")
        failure("orbit-desk:")
        failure("")
        failure("https://example.org/orbit-desk:1:abc")
    }

    @Test fun oversizedInputFailsBeforeDecoding() {
        val padded = payload(mapOf("n" to "\"${"N".repeat(DeskOffer.MAX_LENGTH)}\""))
        assertTrue(padded.length > DeskOffer.MAX_LENGTH)
        failure(padded)
        // Surrounding whitespace from a paste is not counted, and up to six hosts are fine.
        val six = List(6) { "\"192.168.1.${it + 2}\"" }.joinToString(",", "[", "]")
        assertEquals(6, DeskOffer.read("\n\t ${payload(mapOf("h" to six))}  \n", TEST_NOW).addresses.size)
    }

    @Test fun newerVersionsAskForAnUpdate() {
        for (raw in listOf(
            payload().replaceFirst("orbit-desk:1:", "orbit-desk:2:"),
            encode("{\"v\":2,\"future\":true}", "orbit-desk:2:"),
            payload(mapOf("v" to "2")),
            payload(mapOf("v" to "2", "k" to null, "h" to null))
        )) assertTrue(raw, failure(raw).description.contains("Update Pagoda"))
        // Unknown fields from a compatible desktop are ignored.
        val extended = payload(mapOf("tailscale" to "true", "extra" to "{\"a\":[1]}"))
        assertEquals(18813, DeskOffer.read(extended, TEST_NOW).target(DeskAddress.parse("192.168.1.2")!!).port)
    }

    @Test fun deviceNameIsCleanedForDisplay() {
        assertEquals("Pagoda Desktop", DeskOffer.read(payload(mapOf("n" to "\"\\u200b \\u0007\"")), TEST_NOW).name)
        assertEquals("Studio", DeskOffer.read(payload(mapOf("n" to "\"\\u202eStudio\\u001b\"")), TEST_NOW).name)
        assertEquals(80, DeskOffer.read(payload(mapOf("n" to "\"${"a".repeat(200)}\"")), TEST_NOW).name.length)
    }
}
