package com.hydrogen.ai.lecture

import java.io.Closeable
import java.io.IOException

internal interface LecturePcmSource : Closeable {
    /** Mono signed 16-bit samples, or a negative result if the recorder was interrupted. */
    fun read(samples: ShortArray): Int
    fun stop()
}

/** Capture logic has no Android dependency, so its chunking and interruption are testable. */
internal object LectureCapture {
    fun record(
        source: LecturePcmSource,
        store: LectureStore,
        id: String,
        stopRequested: () -> Boolean,
        canContinue: () -> Boolean,
        progress: (Long) -> Unit
    ) {
        val samples = ShortArray(LectureAudio.RATE / 5)
        val chunk = ByteArray(LectureAudio.CHUNK_BYTES)
        var used = 0
        var persisted = 0L
        var interrupted = true
        var failure: Throwable? = null
        fun flush() {
            if (used == 0) return
            val count = used
            used = 0
            store.appendAudio(id, chunk, count)
            persisted += count
        }
        try {
            while (!stopRequested() && canContinue() && persisted < LectureAudio.MAX_CHUNKS.toLong() * LectureAudio.CHUNK_BYTES) {
                val count = source.read(samples)
                if (count <= 0) {
                    if (stopRequested()) break
                    throw IOException("Microphone was interrupted")
                }
                // Permission or notification visibility may have changed while read was blocked.
                if (!canContinue()) break
                if (count > samples.size) throw IOException("Invalid microphone output")
                for (index in 0 until count) {
                    if (persisted >= LectureAudio.MAX_CHUNKS.toLong() * LectureAudio.CHUNK_BYTES) break
                    val value = samples[index].toInt()
                    chunk[used++] = value.toByte()
                    chunk[used++] = (value ushr 8).toByte()
                    if (used == chunk.size) flush()
                }
                progress(LectureAudio.duration(persisted + used))
            }
            interrupted = !canContinue()
        } catch (error: Throwable) {
            failure = error
        } finally {
            try { flush() } catch (error: Throwable) { failure = failure ?: error }
            try { source.close() } catch (error: Throwable) { failure = failure ?: error }
            try { store.endRecording(id, interrupted || failure != null) } catch (error: Throwable) { failure = failure ?: error }
        }
        failure?.let { throw it }
    }
}
