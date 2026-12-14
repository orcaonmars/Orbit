package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PersonalSurrogateCutTest {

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
    fun nameCutAtLimitDoesNotSplitAnEmoji() {
        // 39 letters, then an emoji whose two chars straddle the 40-char limit.
        val name = "a".repeat(Personal.MAX_NAME - 1) + "😀" + "b"
        val cleaned = Personal.clean(PersonalProfile(name = name)).name
        assertFalse(hasLoneSurrogate(cleaned))
        assertEquals("a".repeat(Personal.MAX_NAME - 1), cleaned)
    }

    @Test
    fun longFieldsCutAtLimitDoNotSplitAnEmoji() {
        val text = "x".repeat(Personal.MAX_FIELD - 1) + "🎉" + " more"
        val cleaned = Personal.clean(PersonalProfile(about = text, replyStyle = text))
        assertFalse(hasLoneSurrogate(cleaned.about))
        assertFalse(hasLoneSurrogate(cleaned.replyStyle))
        assertEquals(Personal.MAX_FIELD - 1, cleaned.about.length)
    }

    @Test
    fun encodedProfileRoundTripsWithoutBrokenCharacters() {
        val name = "b".repeat(Personal.MAX_NAME - 1) + "👋"
        val decoded = Personal.decode(Personal.encode(PersonalProfile(name = name)))
        assertFalse(hasLoneSurrogate(decoded.name))
    }

    @Test
    fun emojiThatFitsIsKept() {
        val name = "c".repeat(Personal.MAX_NAME - 2) + "😀"
        assertEquals(name, Personal.clean(PersonalProfile(name = name)).name)
    }
}
