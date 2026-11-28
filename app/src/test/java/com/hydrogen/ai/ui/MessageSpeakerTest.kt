package com.hydrogen.ai.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageSpeakerTest {
    @Test
    fun lateInitCallbackIsIgnoredAfterShutdownOrReplacement() {
        val first = Any()
        val second = Any()
        assertTrue(MessageSpeaker.isCurrentEngine(first, first))
        assertFalse(MessageSpeaker.isCurrentEngine(null, first))
        assertFalse(MessageSpeaker.isCurrentEngine(second, first))
        assertFalse(MessageSpeaker.isCurrentEngine(null, null))
    }
}
