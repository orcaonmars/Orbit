package com.hydrogen.ai.lecture

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import com.orbit.lectureengine.LectureEngineService
import com.orbit.lectureengine.LectureWire
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CodingErrorAction

internal interface LectureSpeechEngine : Closeable {
    suspend fun load(model: File)
    suspend fun transcribe(chunk: LectureChunk): List<LectureSegment>
}

/** Inference receives only a verified model and one bounded audio descriptor; no chat or routing backend. */
internal class LocalLectureEngine(context: Context) : LectureSpeechEngine {
    private val app = context.applicationContext
    private val ready = CompletableDeferred<Messenger>()
    private var bound = false
    private var serial = 0
    private var pending: Pair<Int, CompletableDeferred<Bundle>>? = null
    private val replies = Messenger(Handler(Looper.getMainLooper()) { message ->
        val current = synchronized(this) { pending }
        if (message.what == LectureWire.RESULT && current?.first == message.arg1) current.second.complete(message.data)
        true
    })
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) { ready.complete(Messenger(binder)) }
        override fun onServiceDisconnected(name: ComponentName) = failed()
        override fun onBindingDied(name: ComponentName) = failed()
        override fun onNullBinding(name: ComponentName) = failed()
    }

    private fun failed() {
        val error = IOException("Speech engine disconnected")
        ready.completeExceptionally(error)
        synchronized(this) { pending?.second }?.completeExceptionally(error)
    }

    override suspend fun load(model: File) {
        withContext(Dispatchers.Main.immediate) {
            if (!app.bindService(Intent(app, LectureEngineService::class.java), connection, Context.BIND_AUTO_CREATE))
                throw IOException("Speech engine unavailable")
            bound = true
        }
        request(LectureWire.LOAD, model, 0)
    }

    override suspend fun transcribe(chunk: LectureChunk): List<LectureSegment> {
        val file = chunk.file
        val bytes = file.length()
        if (bytes !in 2..LectureAudio.CHUNK_BYTES.toLong() || bytes % 2 != 0L) throw IOException("Invalid recording")
        val reply = request(LectureWire.TRANSCRIBE, file, bytes.toInt())
        @Suppress("DEPRECATION")
        val segments = reply.getParcelableArrayList<Bundle>(LectureWire.SEGMENTS) ?: throw IOException("Missing transcript")
        if (segments.size > 100) throw IOException("Transcript exceeded limit")
        return segments.mapNotNull { segment ->
            val receipt = segment.getByteArray(LectureWire.INPUT) ?: throw IOException("Invalid transcript")
            if (receipt.size !in 16..8016) throw IOException("Invalid transcript")
            val buffer = ByteBuffer.wrap(receipt).order(ByteOrder.LITTLE_ENDIAN)
            val start = buffer.long; val end = buffer.long
            if (start !in 0..chunk.durationMs || end !in start..chunk.durationMs) throw IOException("Invalid transcript time")
            val text = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(buffer).toString().trim()
            if (text.isEmpty()) null else LectureSegment(chunk.startMs + start, chunk.startMs + end, text)
        }
    }

    private suspend fun request(what: Int, file: File, bytes: Int): Bundle {
        val remote = withTimeout(30_000) { ready.await() }
        val id = ++serial
        val response = CompletableDeferred<Bundle>()
        synchronized(this) { check(pending == null); pending = id to response }
        try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                val message = Message.obtain(null, what, id, 0)
                message.replyTo = replies
                message.data = Bundle().apply { putParcelable(LectureWire.INPUT, fd); putInt(LectureWire.BYTES, bytes) }
                remote.send(message)
            }
            val result = withTimeout(10 * 60_000L) { response.await() }
            if (!result.getBoolean(LectureWire.OK)) throw IOException("Speech engine could not process the audio")
            return result
        } finally { synchronized(this) { pending = null } }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    override fun close() {
        if (!bound) return
        if (ready.isCompleted && !ready.isCancelled) runCatching {
            ready.getCompleted().send(Message.obtain(null, LectureWire.CANCEL).apply { replyTo = replies })
        }
        runCatching { app.unbindService(connection) }
        bound = false
    }
}

internal object LectureTranscriber {
    suspend fun run(store: LectureStore, id: String, model: File, engine: () -> LectureSpeechEngine,
                    progress: (Int, Int) -> Unit) = withContext(Dispatchers.IO) {
        val entry = store.beginTranscription(id)
        var complete = false
        try {
            engine().use { asr ->
                asr.load(model)
                progress(entry.record.processedChunks, entry.chunks.size)
                for (chunk in entry.chunks.drop(entry.record.processedChunks)) {
                    currentCoroutineContext().ensureActive()
                    val segments = asr.transcribe(chunk)
                    currentCoroutineContext().ensureActive()
                    store.checkpoint(id, chunk.index, segments)
                    progress(chunk.index + 1, entry.chunks.size)
                }
                complete = true
            }
        } finally { runCatching { store.endTranscription(id, !complete) } }
    }
}
