package com.hydrogen.ai.ui

import com.hydrogen.ai.network.StreamDelta
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StreamBufferTest {
    private val shown = mutableListOf<StreamDelta>()

    @Test fun manyWordsInOneFrameAreShownTogether() = runTest {
        val buffer = StreamBuffer(this, { testScheduler.currentTime }) { shown += it }
        for (word in listOf("One ", "two ", "three ", "four")) buffer.add(StreamDelta(textDelta = word))
        assertEquals("The first word never waits", listOf("One "), shown.map { it.textDelta })
        advanceTimeBy(STREAM_FRAME_MS + 1)
        assertEquals(listOf("One ", "two three four"), shown.map { it.textDelta })
        // The next word waits for its own frame, and then the timer stops.
        buffer.add(StreamDelta(textDelta = "!"))
        assertEquals(2, shown.size)
        advanceUntilIdle()
        assertEquals("One two three four!", shown.joinToString("") { it.textDelta })
    }

    @Test fun aLongReplyChangesTheScreenOnceAFrame() = runTest {
        val buffer = StreamBuffer(this, { testScheduler.currentTime }) { shown += it }
        repeat(500) {
            buffer.add(StreamDelta(textDelta = "x"))
            advanceTimeBy(1)
            runCurrent()
        }
        advanceUntilIdle()
        assertEquals(500, shown.sumOf { it.textDelta.length })
        assertTrue("${shown.size} changes", shown.size <= 500 / STREAM_FRAME_MS + 2)
    }

    @Test fun theEndNeverWaitsAndNothingIsLost() = runTest {
        val buffer = StreamBuffer(this, { testScheduler.currentTime }) { shown += it }
        buffer.add(StreamDelta(textDelta = "One "))
        buffer.add(StreamDelta(textDelta = "two"))
        buffer.finish()
        assertEquals("One two", shown.joinToString("") { it.textDelta })
        advanceUntilIdle()
        assertEquals(2, shown.size)
    }

    @Test fun anythingElseKeepsItsPlaceAfterTheWordsBeforeIt() = runTest {
        val buffer = StreamBuffer(this, { testScheduler.currentTime }) { shown += it }
        buffer.add(StreamDelta(thinkingDelta = "Hm"))
        buffer.add(StreamDelta(thinkingDelta = "m"))
        // The first answer word is shown at once: it ends the thinking time.
        buffer.add(StreamDelta(textDelta = "One "))
        buffer.add(StreamDelta(textDelta = "two"))
        buffer.add(StreamDelta(finishReason = "stop"))
        assertEquals(listOf("Hm", "m", "One ", "two", "stop"),
            shown.map { it.finishReason ?: (it.thinkingDelta + it.textDelta) })
        buffer.finish()
    }
}
