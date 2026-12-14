package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class GroundingSourcesUrlKeyTest {

    @Test
    fun schemeAndHostAreLowercasedButPathQueryAndFragmentKeepCase() {
        assertEquals(
            "https://example.com/Path?Q=1#Frag",
            GroundingSources.urlKey("HTTPS://Example.COM/Path?Q=1#Frag")
        )
    }

    @Test
    fun defaultPortsAreDropped() {
        assertEquals("https://example.com/a", GroundingSources.urlKey("https://example.com:443/a"))
        assertEquals("http://example.com/", GroundingSources.urlKey("http://example.com:80"))
    }

    @Test
    fun otherPortsAreKept() {
        assertEquals("https://example.com:8443/a", GroundingSources.urlKey("https://example.com:8443/a"))
        // 443 is only the default for https.
        assertEquals("http://example.com:443/", GroundingSources.urlKey("http://example.com:443/"))
    }

    @Test
    fun emptyPathBecomesSlash() {
        assertEquals("https://example.com/", GroundingSources.urlKey("https://example.com"))
    }

    @Test
    fun equivalentFormsShareOneKey() {
        assertEquals(
            GroundingSources.urlKey("https://example.com:443/"),
            GroundingSources.urlKey("  https://Example.com ")
        )
    }

    @Test
    fun differentPathCaseGivesDifferentKeys() {
        assertNotEquals(
            GroundingSources.urlKey("https://example.com/Page"),
            GroundingSources.urlKey("https://example.com/page")
        )
    }

    @Test
    fun encodedPathStaysEncoded() {
        assertEquals("https://a.com/x%20y", GroundingSources.urlKey("https://a.com/x%20y"))
    }

    @Test
    fun unparseableOrHostlessInputFallsBackToTrimmedText() {
        // A space makes java.net.URI refuse it.
        assertEquals("not a url", GroundingSources.urlKey("  not a url "))
        // No scheme.
        assertEquals("example.com/page", GroundingSources.urlKey("example.com/page"))
        // A scheme but no host.
        assertEquals("urn:isbn:123", GroundingSources.urlKey(" urn:isbn:123"))
    }

    @Test
    fun markdownUrlEncodesSpacesAndParentheses() {
        assertEquals(
            "https://e.com/a%20b%28c%29",
            GroundingSources.encodeMarkdownUrl("https://e.com/a b(c)")
        )
    }

    @Test
    fun markdownUrlLeavesOtherCharactersAlone() {
        assertEquals("https://e.com/[x]?q=1&r=%41#f", GroundingSources.encodeMarkdownUrl("https://e.com/[x]?q=1&r=%41#f"))
        assertEquals("", GroundingSources.encodeMarkdownUrl(""))
    }

    @Test
    fun markdownUrlEncodesEveryOccurrence() {
        assertEquals("%28%28%20%29%29", GroundingSources.encodeMarkdownUrl("(( ))"))
    }
}
