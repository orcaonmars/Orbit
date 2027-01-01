package com.hydrogen.ai.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import com.hydrogen.ai.model.MdSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkHostTest {
    @Test fun hostIsTheRealDestinationNotTheLinkText() {
        assertEquals("evil.example", linkHost("https://evil.example/paypal.com/login"))
        assertEquals("paypal.com.evil.example", linkHost("https://www.paypal.com.evil.example/"))
        assertEquals("xn--pypal-4ve.com", linkHost("https://xn--pypal-4ve.com"))
        assertEquals("someone@example.com", linkHost("mailto:someone@example.com"))
        assertEquals("xn--pypal-4ve.com", linkHost("https://p\u0430ypal.com/login"))
        assertEquals("example.com", linkHost("https://user@example.com:8443/x"))
    }

    @Test fun aTapAsksFirstWhenTheMessageProvidesAHandler() {
        val spans = listOf(MdSpan("paypal.com", url = "https://evil.example/"))
        val asked = mutableListOf<String>()
        val withHandler = spansToAnnotated(spans, Color.Black, Color.Blue, null) { asked += it }
        val link = withHandler.getLinkAnnotations(0, 1).single().item as LinkAnnotation.Url
        assertEquals("https://evil.example/", link.url)
        assertNotNull(link.linkInteractionListener)
        link.linkInteractionListener!!.onClick(link)
        assertEquals(listOf("https://evil.example/"), asked)

        val plain = spansToAnnotated(spans, Color.Black, Color.Blue, null)
        assertNull((plain.getLinkAnnotations(0, 1).single().item as LinkAnnotation.Url).linkInteractionListener)
    }

    @Test fun aLinkThatShowsItsAddressOpensAtOnce() {
        for ((text, url) in listOf(
            "https://example.com/a?b=1" to "https://example.com/a?b=1", "https://example.com" to "https://example.com/",
            "example.com" to "https://example.com/deep/page", "Example.com" to "https://www.example.com/x",
            "www.example.com" to "https://www.example.com/", " example.com " to "https://example.com",
            "example.com:8443" to "https://example.com:8443/x"
        )) assertTrue("$text, $url", linkNamesItsTarget(text, url))
    }

    @Test fun aLinkThatHidesSomethingStillAsks() {
        for ((text, url) in listOf(
            "paypal.com" to "https://evil.example/", "paypal.com" to "https://paypal.com.evil.example/",
            "https://paypal.com" to "https://evil.example/paypal.com", "the docs" to "https://example.com/",
            "example.com" to "http://example.com/", "http://example.com" to "http://example.com",
            "example.com/a" to "https://example.com/b", "example.com" to "https://example.com:8443/x",
            "example.com" to "https://example.com@evil.example/", "https://example.com@evil.example/" to "https://example.com@evil.example/",
            "p\u0430ypal.com" to "https://p\u0430ypal.com", "p\u0430ypal.com" to "https://xn--pypal-4ve.com",
            "someone@example.com" to "mailto:someone@example.com", "" to "https://example.com"
        )) assertFalse("$text, $url", linkNamesItsTarget(text, url))
    }

    @Test fun onlyTheHonestLinkSkipsTheQuestion() {
        fun listener(text: String) = (spansToAnnotated(listOf(MdSpan(text, url = "https://example.com/a")), Color.Black, Color.Blue, null) {}
            .getLinkAnnotations(0, 1).single().item as LinkAnnotation.Url).linkInteractionListener
        assertNull(listener("example.com"))
        assertNotNull(listener("here"))
    }
}
