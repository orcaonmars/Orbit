package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RelayErrorSurrogateCutTest {
    private val emoji = "😀"

    private fun hasLoneSurrogate(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c.isHighSurrogate()) {
                if (i + 1 >= text.length || !text[i + 1].isLowSurrogate()) return true
                i += 2
                continue
            }
            if (c.isLowSurrogate()) return true
            i++
        }
        return false
    }

    @Test
    fun plainBodyDetailKeepsWholeEmoji() {
        val detail = RelayErrorClassifier.detailOf("x".repeat(399) + emoji + " and more")
        assertFalse(hasLoneSurrogate(detail))
        assertEquals("x".repeat(399), detail)
    }

    @Test
    fun jsonMessageDetailKeepsWholeEmoji() {
        val body = "{\"error\":{\"message\":\"" + "m".repeat(399) + emoji + " and more\"}}"
        val detail = RelayErrorClassifier.detailOf(body)
        assertFalse(hasLoneSurrogate(detail))
        assertEquals("m".repeat(399), detail)
    }

    @Test
    fun quotedServerTextKeepsWholeEmoji() {
        val body = "{\"error\":{\"code\":\"insufficient_funds\",\"message\":\"" + "q".repeat(199) + emoji +
            " and more\",\"type\":\"insufficient_funds\"}}"
        val error = RelayErrorClassifier.classifyHttpError(
            402, body, null, ProviderRoute.GEMINI_HYDROGEN_RELAY, "Example"
        )
        assertEquals(ProviderErrorCategory.OUT_OF_CREDITS, error.category)
        assertFalse(error.userMessage, hasLoneSurrogate(error.userMessage))
        assertTrue(error.userMessage, error.userMessage.contains("\"" + "q".repeat(199) + "\""))
        assertFalse(hasLoneSurrogate(error.technicalDetail))
    }
}
