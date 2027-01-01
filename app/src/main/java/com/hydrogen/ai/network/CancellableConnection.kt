package com.hydrogen.ai.network

import java.io.Closeable
import java.io.IOException
import java.net.HttpURLConnection
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive

/** Stopping a request never waits behind other blocking work, and never takes more than two threads. */
private val connectionCleanup = Dispatchers.IO.limitedParallelism(2)

/**
 * Runs a blocking request on [conn] and schedules socket disconnection on Stop. Some HTTP implementations block
 * inside disconnect while a read holds their lock, so cleanup must not run on the thread pressing Stop.
 *
 * A transport can report a closed connection as an IOException or a runtime failure. Once the job has
 * been stopped, preserve the original exception as a cancellation cause. Never mask fatal errors.
 */
suspend inline fun <T> withCancellableConnection(conn: HttpURLConnection, block: () -> T): T {
    val job = coroutineContext[Job]
    val disconnected = AtomicBoolean(false)
    val handle = armConnectionDisconnect(job, conn, disconnected)
    try {
        job?.ensureActive()
        val result = block()
        job?.ensureActive()
        return result
    } catch (t: Throwable) {
        if (disconnected.compareAndSet(false, true)) {
            runCatching { conn.disconnect() }
        }
        if (t is Exception && t !is CancellationException && job != null && !job.isActive) {
            throw CancellationException("Stopped by the user").also { it.initCause(t) }
        }
        throw t
    } finally {
        handle?.dispose()
    }
}

@PublishedApi
@OptIn(InternalCoroutinesApi::class)
internal fun armConnectionDisconnect(
    job: Job?,
    conn: HttpURLConnection,
    disconnected: AtomicBoolean = AtomicBoolean(false)
): DisposableHandle? =
    job?.invokeOnCompletion(onCancelling = true, invokeImmediately = true) { cause ->
        if (cause != null && disconnected.compareAndSet(false, true)) {
            connectionCleanup.dispatch(EmptyCoroutineContext, Runnable { runCatching { conn.disconnect() } })
        }
    }

/**
 * [withCancellableConnection] for transports that are not an HttpURLConnection, such as a raw socket. [block] hands
 * each socket or stream it opens to `register`; on cancellation they are closed on an IO thread so a blocked connect
 * or read returns at once, and the IOException that causes is rethrown as a [CancellationException].
 */
suspend inline fun <T> withCancellableCloseables(block: (register: (Closeable) -> Unit) -> T): T {
    val job = coroutineContext[Job]
    val guard = CloseOnCancel(job)
    try {
        job?.ensureActive()
        val result = block(guard::register)
        job?.ensureActive()
        return result
    } catch (e: IOException) {
        if (job != null && !job.isActive) {
            throw CancellationException("Stopped by the user").also { it.initCause(e) }
        }
        throw e
    } finally {
        guard.dispose()
    }
}

@PublishedApi
@OptIn(InternalCoroutinesApi::class)
internal class CloseOnCancel(private val job: Job?) {
    private val opened = CopyOnWriteArrayList<Closeable>()

    @Volatile
    private var cancelled = false

    private val handle: DisposableHandle? =
        job?.invokeOnCompletion(onCancelling = true, invokeImmediately = true) { cause ->
            if (cause != null) {
                cancelled = true
                closeAllLater()
            }
        }

    fun register(closeable: Closeable) {
        opened.add(closeable)
        // Cancelled before this was opened: the handler has already run, so close it here.
        if (cancelled) closeAllLater()
    }

    fun dispose() {
        handle?.dispose()
    }

    private fun closeAllLater() {
        val snapshot = opened.toList()
        if (snapshot.isEmpty()) return
        connectionCleanup.dispatch(EmptyCoroutineContext, Runnable { snapshot.forEach { runCatching { it.close() } } })
    }
}
