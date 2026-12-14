package com.hydrogen.ai.desktop

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DeskLabelSurrogateTest {
    private fun hasLoneSurrogate(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= text.length || !Character.isLowSurrogate(text[i + 1])) return true
                i += 2
            } else {
                if (Character.isLowSurrogate(c)) return true
                i++
            }
        }
        return false
    }

    @Test fun deviceLabelNeverEndsOnHalfAnEmoji() {
        val name = "x".repeat(79) + "🌒" + " desk"
        val label = name.deviceLabel()
        assertFalse(hasLoneSurrogate(label))
        assertEquals("x".repeat(79), label)
    }

    @Test fun deviceLabelKeepsAnEmojiThatFitsWhole() {
        val name = "x".repeat(78) + "🌒" + "y"
        assertEquals("x".repeat(78) + "🌒", name.deviceLabel())
    }

    @Test fun fleetTitleIsCutOnWholeCharacters() {
        val title = "t".repeat(79) + "🚀" + " launch"
        val rows = Json.parseToJsonElement(
            """[{"id":"a1","title":"$title","status":"running","maxTurns":10,"turns":1,"healthNote":""}]"""
        )
        val item = rows.fleetItems().single()
        assertFalse(hasLoneSurrogate(item.title))
        assertEquals("t".repeat(79), item.title)
    }
}
