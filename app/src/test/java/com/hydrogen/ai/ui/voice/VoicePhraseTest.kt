package com.hydrogen.ai.ui.voice

import com.hydrogen.ai.model.VoiceConversation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoicePhraseTest {
    @Test fun onlyWholeStopPhrasesEndTheConversation() {
        assertTrue(VoiceConversation.isStopPhrase("That’s all."))
        assertTrue(VoiceConversation.isStopPhrase("Good-bye!"))
        assertFalse(VoiceConversation.isStopPhrase("Stop 2"))
        assertFalse(VoiceConversation.isStopPhrase("Stop 这是什么意思？"))
    }

    @Test fun captionsKeepDecimalsAndFollowFullWidthPunctuation() {
        val text = "It costs 3.50. 你好。下一步是什么？继续！"
        assertEquals("It costs 3.50.", VoiceConversation.captionAt(text, text.indexOf("50")))
        assertEquals("你好。", VoiceConversation.captionAt(text, text.indexOf("你")))
        assertEquals("下一步是什么？", VoiceConversation.captionAt(text, text.indexOf("步")))
        assertEquals("继续！", VoiceConversation.captionAt(text, text.lastIndex))
    }
}
