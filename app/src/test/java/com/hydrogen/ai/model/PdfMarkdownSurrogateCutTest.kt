package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PdfMarkdownSurrogateCutTest {

    private val grin = "😀"

    private fun hasLoneSurrogate(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= text.length || !Character.isLowSurrogate(text[i + 1])) return true
                i += 2
                continue
            }
            if (Character.isLowSurrogate(c)) return true
            i++
        }
        return false
    }

    @Test
    fun fileNameDoesNotEndOnHalfAnEmoji() {
        val name = PdfMarkdown.fileName("a".repeat(59) + grin + " plan")
        assertFalse(hasLoneSurrogate(name))
        assertEquals("a".repeat(59) + ".pdf", name)
    }

    @Test
    fun longTitleDoesNotEndOnHalfAnEmoji() {
        val title = PdfMarkdown.titleOf("a".repeat(58) + grin + "b".repeat(10))
        assertFalse(hasLoneSurrogate(title))
        assertEquals("a".repeat(58) + "…", title)
    }

    @Test
    fun emojiThatFitsIsKept() {
        assertEquals("a".repeat(58) + grin + ".pdf", PdfMarkdown.fileName("a".repeat(58) + grin + " plan"))
    }
}
