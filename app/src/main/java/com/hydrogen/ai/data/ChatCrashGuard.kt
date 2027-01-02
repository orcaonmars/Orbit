package com.hydrogen.ai.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/**
 * Remembers which chat was on screen when Pagoda crashed, so a chat that can't be drawn opens as plain text next time
 * instead of crashing again. Holds chat ids only, never their text.
 */
class ChatCrashGuard(private val file: File) {

    /** The chat being drawn right now, or null when there is none or it is never saved. */
    @Volatile var onScreen: String? = null

    /** Chats to show as plain text, oldest first. */
    var plainChats: List<String> by mutableStateOf(read())
        private set

    /** The person asked for the normal view back. Another crash turns plain text on again. */
    fun showNormally(chatId: String) {
        plainChats = plainChats - chatId
        runCatching { if (plainChats.isEmpty()) file.delete() else file.writeText(plainChats.joinToString("\n")) }
    }

    fun clear() {
        plainChats = emptyList()
        file.delete()
    }

    /** Called while the process is dying: one small write, and no failure may hide the original crash. */
    fun recordCrash() {
        val chat = onScreen ?: return
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText((read() - chat + chat).takeLast(MAX_CHATS).joinToString("\n"))
        }
    }

    /** Runs [recordCrash] for a crash on [uiThread], then hands every crash to [next] as before. */
    fun handler(uiThread: Thread, next: Thread.UncaughtExceptionHandler?) =
        Thread.UncaughtExceptionHandler { thread, error ->
            if (thread === uiThread) recordCrash()
            next?.uncaughtException(thread, error)
        }

    private fun read(): List<String> = runCatching {
        if (file.length() !in 1..MAX_FILE_BYTES) emptyList()
        else file.readLines().filter { it.isNotBlank() }.distinct().takeLast(MAX_CHATS)
    }.getOrDefault(emptyList())

    companion object {
        const val FILE_NAME = "orbit_plain_chats"
        private const val MAX_CHATS = 20
        private const val MAX_FILE_BYTES = 16_384L
        @Volatile private var installed: ChatCrashGuard? = null

        /** One guard per process, however often the activity is recreated. Call on the main thread. */
        fun install(filesDir: File): ChatCrashGuard = installed ?: ChatCrashGuard(File(filesDir, FILE_NAME)).also {
            installed = it
            Thread.setDefaultUncaughtExceptionHandler(
                it.handler(Thread.currentThread(), Thread.getDefaultUncaughtExceptionHandler()))
        }
    }
}
