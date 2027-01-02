package com.hydrogen.ai.ui

import com.hydrogen.ai.network.StreamDelta
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** About one frame of a 60 Hz screen. A timer rather than the frame clock, which stops while Pagoda is in the background. */
internal const val STREAM_FRAME_MS = 16L

/**
 * Gathers a reply's words and hands them over at most once a frame. The first words go straight through, and so does
 * anything that is not only text, after the words before it. [finish] hands over what is left.
 */
internal class StreamBuffer(
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val show: suspend (StreamDelta) -> Unit
) {
    private val turn = Mutex()
    private var held: StreamDelta? = null
    private var shownAt = 0L
    private var timer: Job? = null

    suspend fun add(delta: StreamDelta) = turn.withLock {
        val words = delta == StreamDelta(textDelta = delta.textDelta, thinkingDelta = delta.thinkingDelta)
        // The first answer word ends the thinking time, so it never waits behind held thoughts.
        val answerStarts = held?.let { it.textDelta.isEmpty() && delta.textDelta.isNotEmpty() } == true
        if (!words || answerStarts) {
            release()
            show(delta)
            return@withLock
        }
        held = held?.let {
            it.copy(textDelta = it.textDelta + delta.textDelta, thinkingDelta = it.thinkingDelta + delta.thinkingDelta)
        } ?: delta
        // The timer shows held words when no more arrive. A late timer never holds up a stream that keeps coming.
        if (timer == null || clock() - shownAt >= STREAM_FRAME_MS) release()
        if (timer == null) timer = scope.launch { eachFrame() }
    }

    suspend fun finish() = turn.withLock {
        timer?.cancel()
        timer = null
        release()
    }

    private suspend fun eachFrame() {
        while (true) {
            delay(STREAM_FRAME_MS)
            val more = turn.withLock {
                if (held == null) timer = null
                release()
                timer != null
            }
            if (!more) return
        }
    }

    private suspend fun release() {
        val words = held ?: return
        held = null
        shownAt = clock()
        show(words)
    }
}
