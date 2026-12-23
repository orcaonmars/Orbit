package com.hydrogen.ai.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap

/** Null where there is nothing to report to, such as previews and tests. */
internal val LocalCrashReports = staticCompositionLocalOf<CrashReports?> { null }

/**
 * Keeps one short report of the last crash on this phone, and offers it at the next start. Orbit never sends it. The
 * report has the kind of error and where in the code it happened. It leaves out the error's own message, because that
 * can quote a chat, a key, a file name or an address.
 */
class CrashReports(private val file: File, private val versions: String) {

    /** The report from an earlier start, until the person decides what to do with it. */
    var pending: String? by mutableStateOf(read())
        private set

    fun clear() {
        pending = null
        file.delete()
    }

    /** Called while the process is dying: one small write, and no failure may hide the original crash. */
    fun record(error: Throwable) {
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(describe(error, versions))
        }
    }

    fun handler(next: Thread.UncaughtExceptionHandler?) = Thread.UncaughtExceptionHandler { thread, error ->
        record(error)
        next?.uncaughtException(thread, error)
    }

    private fun read(): String? = runCatching {
        if (file.length() !in 1..MAX_FILE_BYTES) null else file.readText().trim().ifEmpty { null }
    }.getOrNull()

    companion object {
        const val FILE_NAME = "orbit_crash_report"
        /** Small enough to fit in the address of a prefilled GitHub issue. */
        const val MAX_CHARS = 4_000
        private const val MAX_FILE_BYTES = 16_384L
        private const val MAX_CAUSES = 4
        private const val FIRST_FRAMES = 30
        private const val CAUSE_FRAMES = 10
        @Volatile private var installed: CrashReports? = null

        /** One per process, however often the activity is recreated. Every crash still reaches the handler before it. */
        fun install(filesDir: File, versions: String): CrashReports =
            installed ?: CrashReports(File(filesDir, FILE_NAME), versions).also {
                installed = it
                Thread.setDefaultUncaughtExceptionHandler(it.handler(Thread.getDefaultUncaughtExceptionHandler()))
            }

        internal fun describe(error: Throwable, versions: String): String = buildString {
            append(versions)
            val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
            var current: Throwable? = error
            while (current != null && seen.size < MAX_CAUSES && seen.add(current)) {
                append(if (seen.size == 1) "\n\n" else "\nCaused by ").append(current.javaClass.name)
                val frames = current.stackTrace
                val shown = if (seen.size == 1) FIRST_FRAMES else CAUSE_FRAMES
                for (frame in frames.take(shown)) append("\n  at ").append(frame)
                if (frames.size > shown) append("\n  and ").append(frames.size - shown).append(" more")
                current = current.cause
            }
        }.take(MAX_CHARS)
    }
}
