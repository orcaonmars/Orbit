package com.hydrogen.ai.desktop

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FleetPageTest {
    @Test fun onlyTheLiteralCapabilityOnTheVerifiedHelloEnablesPageProposals() {
        fun info(extra: String) = Json.parseToJsonElement(
            """{"protocol":1,"device":{"id":"d"},"desk":{"name":"PC","version":"9"},"folders":[]$extra}"""
        ).jsonObject.info("d")
        assertFalse(info("").fleetReadPage)
        assertTrue(info(""","fleetReadPage":true""").fleetReadPage)
        for (flag in listOf("false", "null", "1", "\"true\"", "{}", "[]")) {
            assertFalse(info(""","fleetReadPage":$flag""").fleetReadPage)
        }
    }

    @Test fun onlyAPlainPublicNameAndSimplePathAreProposed() {
        val root = "https://example.com/"
        assertEquals(root, fleetPageAddress("HTTPS://EXAMPLE.COM"))
        val article = "https://news.example.com/A-b_c/2026/~guide.html"
        assertEquals(article, fleetPageAddress(article))
        val exact = root.padEnd(PAGE_LIMIT, 'a')
        assertEquals(exact, fleetPageAddress(exact))
        for (address in listOf(
            "", " https://example.com/", "http://example.com", "https://localhost", "https://example.com.",
            "https://127.0.0.1/", "https://[::1]/", "https://10.0.0.1", "https://example.com:443/",
            "https://a..example.com", "https://@example.com", "https://-site.example.com",
            "https://" + "x".repeat(64) + ".com", root + "?post", root + "#section", root + "a b",
            root + "a/../b", root + "./a", root + "a/.", root + "x%20y", root + "a\nb", exact + "b"
        )) assertNull(fleetPageAddress(address))
        for (suffix in listOf("test", "arpa", "invalid", "example", "onion", "lan", "corp", "intranet",
            "localhost", "local", "internal", "home", "123", "0xff")) {
            assertNull(fleetPageAddress("https://desk.$suffix/"))
        }
        val draft = FleetPageReview()
        draft.edit(article)
        draft.edit(exact + "b")
        assertTrue(draft.tooLong)
        assertTrue(draft.address.isEmpty())
        draft.edit(exact)
        assertFalse(draft.tooLong)
        assertEquals(exact, draft.address)
    }

    @Test fun pageRecipientIsAlwaysOneNamedProviderAndPrintableModel() {
        assertTrue(fleetPageProvider("ollama"))
        for (provider in listOf("any", "custom", "other")) assertFalse(fleetPageProvider(provider))
        assertTrue(fleetPageModel("model 1"))
        for (model in listOf("", "   ", "a\nb", "a".repeat(257), "a\u200F")) assertFalse(fleetPageModel(model))
    }
}
