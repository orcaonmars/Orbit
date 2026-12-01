package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Test

class ReplyPlaybackPolicyTest {
    @Test fun resumesAtCurrentChunkWithoutSkippingSpeech() {
        assertEquals(listOf("two", "three"), ReplyPlaybackPolicy.remaining(listOf("one", "two", "three"), 1))
    }
    @Test fun clampsBadChunkIndicesAndHandlesEmptyQueue() {
        assertEquals(listOf("one"), ReplyPlaybackPolicy.remaining(listOf("one"), 99))
        assertEquals(listOf("one"), ReplyPlaybackPolicy.remaining(listOf("one"), -1))
        assertEquals(emptyList<String>(), ReplyPlaybackPolicy.remaining(emptyList(), 0))
    }
    @Test fun clampsOutOfRangeIndicesInMultiChunkQueueAndKeepsChunkTextIntact() {
        val chunks = listOf("你好。", "今天天气很好！", "See you \uD83D\uDE00")
        assertEquals(listOf("See you \uD83D\uDE00"), ReplyPlaybackPolicy.remaining(chunks, chunks.size))
        assertEquals(listOf("See you \uD83D\uDE00"), ReplyPlaybackPolicy.remaining(chunks, Int.MAX_VALUE))
        assertEquals(chunks, ReplyPlaybackPolicy.remaining(chunks, -1))
        assertEquals(chunks, ReplyPlaybackPolicy.remaining(chunks, Int.MIN_VALUE))
    }
    @Test fun acceptsSupportedRatesAndRejectsInvalidRates() {
        for (rate in ReplyPlaybackPolicy.speeds) assertEquals(rate, ReplyPlaybackPolicy.normalizeSpeed(rate), 0f)
        assertEquals(1f, ReplyPlaybackPolicy.normalizeSpeed(Float.NaN), 0f)
        assertEquals(1f, ReplyPlaybackPolicy.normalizeSpeed(99f), 0f)
    }
}