package com.hydrogen.ai.ui.diagram

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import android.util.Size
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Turns Mermaid text or a Vega-Lite chart into a picture. */
internal interface DiagramDrawer {
    /** The picture when it is already made. */
    fun ready(job: DiagramJob): Bitmap?

    /** The size the picture had, so its place can be held while it is made again. */
    fun knownSize(job: DiagramJob): Size?

    /** The picture, or null when the source has to do. */
    suspend fun draw(context: Context, job: DiagramJob): Bitmap?
}

internal val LocalDiagramDrawer = staticCompositionLocalOf<DiagramDrawer> { HiddenPageDrawer }

/**
 * One hidden [DiagramPage] draws every diagram, one at a time, and the chat only shows pictures. So a long chat never
 * holds a web page per diagram. The page is freed when it has had nothing to do for a while.
 */
@SuppressLint("StaticFieldLeak") // The page holds the application, never a screen.
internal object HiddenPageDrawer : DiagramDrawer {
    /** For one diagram, once the page is open. */
    internal const val DRAW_LIMIT_MS = 6_000L
    private const val OPEN_LIMIT_MS = 10_000L
    private const val IDLE_MS = 20_000L
    private const val OPEN_TRIES = 2

    private val pictures = object : LruCache<DiagramJob, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 6).coerceIn(24L shl 20, 64L shl 20).toInt()
    ) {
        override fun sizeOf(key: DiagramJob, value: Bitmap) = value.byteCount
    }
    private val sizes = LruCache<DiagramJob, Size>(200)
    /** Sources that failed or took too long. They aren't tried again until Pagoda restarts. */
    private val refused = LruCache<String, Boolean>(200)

    private val turn = Mutex()
    internal var page: DiagramPage? = null
        private set
    private var failedOpens = 0
    private var idle: Job? = null
    private val scope = MainScope()

    override fun ready(job: DiagramJob): Bitmap? = pictures.get(job)
    override fun knownSize(job: DiagramJob): Size? = sizes.get(job)

    override suspend fun draw(context: Context, job: DiagramJob): Bitmap? = withContext(Dispatchers.Main) {
        // A card that scrolls away stops waiting here. One that has started finishes, so the next has a clean page.
        turn.withLock {
            ready(job) ?: if (refused.get(job.source) != null) null else withContext(NonCancellable) { drawNow(context, job) }
        }
    }

    private suspend fun drawNow(context: Context, job: DiagramJob): Bitmap? {
        idle?.cancel()
        val open = page?.takeUnless { it.gone } ?: open(context) ?: return null
        var finished = false
        val picture = try {
            withTimeoutOrNull(DRAW_LIMIT_MS) { open.draw(job).also { finished = true } }
        } catch (_: RuntimeException) {
            null
        }
        if (picture == null) refused.put(job.source, true)
        else {
            pictures.put(job, picture)
            sizes.put(job, Size(picture.width, picture.height))
        }
        if (!finished || open.gone) close(stuck = !finished)
        else idle = scope.launch {
            delay(IDLE_MS)
            turn.withLock { close(stuck = false) }
        }
        return picture
    }

    /** Null when this phone has no WebView, or it won't start. Diagrams then stay source. */
    private suspend fun open(context: Context): DiagramPage? {
        close(stuck = false)
        if (failedOpens >= OPEN_TRIES) return null
        try {
            val fresh = DiagramPage(context).also { page = it }
            if (withTimeoutOrNull(OPEN_LIMIT_MS) { fresh.open(); true } == true && !fresh.gone) {
                failedOpens = 0
                return fresh
            }
        } catch (_: RuntimeException) {
            // Android throws when the WebView is missing or being updated.
        }
        failedOpens++
        close(stuck = true)
        return null
    }

    private fun close(stuck: Boolean) {
        page?.close(stuck)
        page = null
    }
}
