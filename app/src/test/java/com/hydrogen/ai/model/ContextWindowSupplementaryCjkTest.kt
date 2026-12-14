package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Test

class ContextWindowSupplementaryCjkTest {

    private val weight = ContextWindowPolicy.CJK_CHAR_WEIGHT

    @Test
    fun supplementaryIdeographsCostTheSameAsBmpIdeographs() {
        // U+20000 (Extension B, first), U+2A6DF (Extension B, last), U+2F800 (Compatibility Supplement), U+30000 (Extension G).
        val ideographs = listOf("\uD840\uDC00", "\uD869\uDEDF", "\uD87E\uDC00", "\uD880\uDC00")
        for (ideograph in ideographs) {
            assertEquals(ideograph, weight, ContextWindowPolicy.estimatedChars(ideograph))
            assertEquals(ideograph, weight.toLong(), ContextWindowPolicy.estimatedCharsLong(ideograph))
        }
        // "hi" + U+4E2D + U+20BB7 + U+1F680 (rocket, not CJK, still one per UTF-16 unit).
        assertEquals(2 + weight + weight + 2, ContextWindowPolicy.estimatedChars("hi\u4E2D\uD842\uDFB7\uD83D\uDE80"))
    }

    @Test
    fun brokenOrNonCjkSurrogatesStillCostOnePerCodeUnit() {
        // U+1FFFF and U+40000 sit just outside the ideographic planes.
        assertEquals(2, ContextWindowPolicy.estimatedChars("\uD83F\uDFFF"))
        assertEquals(2, ContextWindowPolicy.estimatedChars("\uD8C0\uDC00"))
        // Unpaired halves, including a low surrogate before a high one.
        assertEquals(1, ContextWindowPolicy.estimatedChars("\uD840"))
        assertEquals(1, ContextWindowPolicy.estimatedChars("\uDC00"))
        assertEquals(2, ContextWindowPolicy.estimatedChars("\uDC00\uD840"))
        assertEquals(1 + weight, ContextWindowPolicy.estimatedChars("\uD840\uD840\uDC00"))
    }
}
