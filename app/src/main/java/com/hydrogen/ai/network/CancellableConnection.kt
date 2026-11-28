package com.hydrogen.ai.network

import java.io.IOException
import java.net.HttpURLConnection
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive

/**
 * Runs a blocking request on [conn] so that cancelling the coroutine (the Stop button) closes the socket right away,
 * instead of leaving the request running, and billing, until the read timeout.
 *
 * If the job is cancelled, the IOException that closing the socket causes is rethrown as a [CancellationException], so
 * callers' IOException handlers never turn a user Stop into a network or provider error.
 */
suspend inline fun <T> withCancellableConnection(conn: HttpURLConnection, block: () -> T): T {
    val job = coroutineContext[Job]
    val handle = armConnectionDisconnect(job, conn)
    try {
        job?.ensureActive()
        val result = block()
        job?.ensureActive()
        return result
    } catch (e: IOException) {
        if (job != null && !job.isActive) {
            throw CancellationException("Stopped by the user").also { it.initCause(e) }
        }
        throw e
    } finally {
        handle?.dispose()
    }
}

@PublishedApi
@OptIn(InternalCoroutinesApi::class)
internal fun armConnectionDisconnect(job: Job?, conn: HttpURLConnection): DisposableHandle? =
    job?.invokeOnCompletion(onCancelling = true, invokeImmediately = true) { cause ->
        if (cause != null) runCatching { conn.disconnect() }
    }
