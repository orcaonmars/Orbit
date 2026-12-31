package com.hydrogen.ai.network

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
import android.os.RemoteException
import com.orbit.engine.InstalledModelInput
import com.orbit.engine.EngineWire
import com.orbit.engine.LocalEngineService
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

/** A binding lives for one reply; disconnect never reconnects or repeats an accepted operation. */
internal class PhoneEngineConnection(private val context: Context) : ServiceConnection, EngineSession {
    private val connected = CompletableDeferred<Messenger>()
    private val dead = AtomicBoolean()
    private val replies = Channel<Message>(256, onUndeliveredElement = { it.recycle() })
    private val receiver = Messenger(Handler(Looper.getMainLooper()) { msg ->
        val copy = Message.obtain(msg)
        if (dead.get() || replies.trySend(copy).isFailure) {
            copy.recycle()
            lost()
        }
        true
    })
    private var bound = false
    private var nextId = 0
    private lateinit var remote: Messenger

    private fun lost() {
        dead.set(true)
        val death = PhoneFailure(PhoneIssue.DIED)
        connected.completeExceptionally(death)
        replies.close(death)
    }
    override fun onServiceConnected(name: ComponentName, binder: IBinder) {
        connected.complete(Messenger(binder))
    }
    override fun onNullBinding(name: ComponentName) = lost()
    override fun onServiceDisconnected(name: ComponentName) = lost()
    override fun onBindingDied(name: ComponentName) = lost()

    suspend fun connect() {
        bound = context.bindService(Intent(context, LocalEngineService::class.java), this, Context.BIND_AUTO_CREATE)
        if (!bound) throw PhoneFailure(PhoneIssue.DIED)
        remote = withTimeoutOrNull(10_000) { connected.await() } ?: throw PhoneFailure(PhoneIssue.DIED)
    }

    private fun send(what: Int, id: Int, data: Bundle) {
        try {
            remote.send(Message.obtain(null, what, id, 0).also { it.data = data; it.replyTo = receiver })
        } catch (_: RemoteException) {
            throw PhoneFailure(PhoneIssue.DIED)
        }
    }

    // A closed channel can still contain accepted messages. Do not publish that buffered output after a disconnect.
    override val bindingAlive: Boolean get() = !dead.get() && remote.binder.isBinderAlive

    private fun ensureAlive() {
        if (!bindingAlive) {
            lost()
            throw PhoneFailure(PhoneIssue.DIED)
        }
    }

    private suspend fun call(what: Int, data: Bundle = Bundle(), bytes: suspend (ByteArray) -> Unit = {}): Bundle {
        ensureAlive()
        val id = ++nextId
        var done = false
        var hasOutput = false
        try {
            send(what, id, data)
            while (true) {
                val reply = awaitEngineReply(what, hasOutput) {
                    val next = replies.receive()
                    if (next.arg1 == id) next else {
                        next.recycle()
                        ensureAlive()
                        null
                    }
                } ?: throw PhoneFailure(PhoneIssue.DIED)
                try {
                    ensureAlive()
                    when (reply.what) {
                        EngineWire.CHUNK -> {
                            val chunk = reply.data.getByteArray("bytes") ?: throw PhoneFailure(PhoneIssue.FORMAT)
                            if (chunk.isNotEmpty()) hasOutput = true
                            bytes(chunk)
                            ensureAlive()
                        }
                        EngineWire.OK -> { done = true; return reply.data }
                        EngineWire.ERROR -> {
                            done = true
                            throw PhoneFailure(when (reply.data.getString("code")) {
                                "busy" -> PhoneIssue.BUSY
                                "memory" -> PhoneIssue.NO_MEMORY
                                else -> PhoneIssue.FORMAT
                            })
                        }
                        else -> throw PhoneFailure(PhoneIssue.FORMAT)
                    }
                } finally { reply.recycle() }
            }
        } finally {
            if (!done) try { send(EngineWire.CANCEL, id, Bundle()) } catch (_: PhoneFailure) { /* dead */ }
        }
    }
    override suspend fun load(path: String, context: Int) {
        val descriptor = try {
            val files = this.context.filesDir
            InstalledModelInput.open(files, installedModelPathForEngine(files, path))
        } catch (_: java.io.IOException) { throw PhoneFailure(PhoneIssue.FORMAT) }
        descriptor.use { model ->
            call(EngineWire.LOAD, Bundle().apply {
                putParcelable(EngineWire.MODEL_DESCRIPTOR, model)
                putInt("context", context)
            })
        }
    }
    override suspend fun metadata(): Pair<String, String> = call(EngineWire.METADATA).let {
        it.getString("name").orEmpty() to it.getString("template").orEmpty()
    }
    override suspend fun render(turns: List<PhoneTurn>): String = call(EngineWire.RENDER, Bundle().apply {
        putStringArrayList("roles", ArrayList(turns.map { it.role }))
        putStringArrayList("contents", ArrayList(turns.map { it.text }))
    }).getString("text") ?: throw PhoneFailure(PhoneIssue.FORMAT)
    override suspend fun count(prompt: String): Int = call(EngineWire.COUNT, Bundle().apply {
        putString("prompt", prompt)
    }).getInt("tokens", -1)

    override suspend fun generate(prompt: String, limit: Int, emit: suspend (String) -> Unit) {
        generateWithTiming(prompt, limit, emit)
    }

    override suspend fun generateWithTiming(prompt: String, limit: Int, emit: suspend (String) -> Unit): Long? {
        val utf8 = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPLACE)
        var tail = ByteArray(0)
        suspend fun decode(piece: ByteArray, end: Boolean) {
            val input = ByteBuffer.wrap(tail + piece)
            val out = CharBuffer.allocate(input.remaining() + 2)
            utf8.decode(input, out, end)
            if (end) utf8.flush(out)
            out.flip()
            if (out.hasRemaining()) emit(out.toString())
            tail = ByteArray(input.remaining()).also { input.get(it) }
        }
        val started = System.nanoTime()
        val result = call(EngineWire.GENERATE, Bundle().apply {
            putString("prompt", prompt); putInt("maxTokens", limit)
        }) { decode(it, false) }
        decode(ByteArray(0), true)
        // The optional engine receipt cannot exceed the full request's wall-clock interval.
        return PhoneWordSpeed.validReceipt(result.getLong(EngineWire.GENERATION_NANOS, -1L), System.nanoTime() - started)
    }

    override fun close() {
        if (bound) {
            bound = false
            context.unbindService(this)
        }
        // No receive will follow a closed binding. Cancel drains and recycles already queued Messages.
        replies.cancel()
    }
}
