package com.hydrogen.ai.data

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.PushbackInputStream

/**
 * Walks a chats file or a backup and hands over the chats in its "conversations" list one at a time, as raw bytes. Only
 * one chat is ever in memory, and a file that breaks off still gives every chat before the break. It finds where a chat
 * starts and ends. Whether a chat makes sense is for the JSON decoder to say.
 */
internal class ChatListScan(input: InputStream, private val maxChatBytes: Int) {
    enum class End {
        /** The whole file was read, with a chat list in it. */
        COMPLETE,
        /** Nothing but white space. */
        BLANK,
        /** The whole file was read, but it has no chat list. */
        NO_LIST,
        /** The file stops early or is not JSON from some point on. */
        BROKEN
    }

    private class Broken : IOException()

    private val source = PushbackInputStream(Chunks(input), 1)

    /**
     * [field] gets the other values at the top of the file, without quotes and cut to a short length. [chat] gets null for a
     * chat above the size limit. Throws only when reading fails.
     */
    fun run(field: (String, String) -> Unit, chat: (ByteArray?) -> Unit): End {
        var listed = false
        try {
            var first = next(skipMark = true)
            if (first < 0) return End.BLANK
            if (first != '{'.code) return End.BROKEN
            first = next()
            while (first != '}'.code) {
                if (first != '"'.code) return End.BROKEN
                val name = text(first)
                if (next() != ':'.code) return End.BROKEN
                val value = next()
                if (name == "conversations" && value == '['.code && !listed) {
                    chats(chat)
                    listed = true
                } else {
                    field(name, text(value))
                }
                first = next()
                if (first == ','.code) {
                    first = next()
                    if (first == '}'.code) return End.BROKEN
                } else if (first != '}'.code) return End.BROKEN
            }
            if (next() >= 0) return End.BROKEN
        } catch (_: Broken) {
            return End.BROKEN
        }
        return if (listed) End.COMPLETE else End.NO_LIST
    }

    private fun chats(chat: (ByteArray?) -> Unit) {
        var first = next()
        if (first == ']'.code) return
        while (true) {
            val bytes = ByteArrayOutputStream()
            var size = 0L
            value(first) { byte ->
                if (++size <= maxChatBytes) bytes.write(byte) else if (size == maxChatBytes + 1L) bytes.reset()
            }
            chat(if (size <= maxChatBytes) bytes.toByteArray() else null)
            when (next()) {
                ','.code -> first = next()
                ']'.code -> return
                else -> throw Broken()
            }
        }
    }

    private fun text(first: Int): String {
        val bytes = ByteArrayOutputStream()
        value(first) { if (bytes.size() < MAX_FIELD) bytes.write(it) }
        // A cut in the middle of a character must not look like damage.
        val text = bytes.toString("UTF-8").let { if (bytes.size() < MAX_FIELD) it else it.trimEnd('\uFFFD') }
        return text.removeSurrounding("\"")
    }

    /** One JSON value, from its [first] byte to its last. */
    private inline fun value(first: Int, take: (Int) -> Unit) {
        var byte = first
        var depth = 0
        var quoted = false
        var escaped = false
        var size = 0
        while (true) {
            if (byte < 0) throw Broken()
            if (quoted) {
                take(byte)
                when {
                    escaped -> escaped = false
                    byte == '\\'.code -> escaped = true
                    byte == '"'.code -> {
                        quoted = false
                        if (depth == 0) return
                    }
                }
            } else {
                // A bare number or word has no closing mark of its own.
                if (depth == 0 && (byte == ','.code || byte == '}'.code || byte == ']'.code || byte <= ' '.code)) {
                    if (size == 0) throw Broken()
                    source.unread(byte)
                    return
                }
                take(byte)
                when (byte) {
                    '"'.code -> quoted = true
                    '{'.code, '['.code -> depth++
                    '}'.code, ']'.code -> if (--depth == 0) return
                }
            }
            size = 1
            byte = source.read()
        }
    }

    /** The next byte that is not white space, or -1 at the end. */
    private fun next(skipMark: Boolean = false): Int {
        var byte = source.read()
        if (skipMark && byte == 0xEF) {
            if (source.read() != 0xBB || source.read() != 0xBF) throw Broken()
            byte = source.read()
        }
        while (byte == ' '.code || byte == '\n'.code || byte == '\r'.code || byte == '\t'.code) byte = source.read()
        return byte
    }

    /** A provider that answers "no bytes yet" for a whole buffer would otherwise be asked forever. */
    private class Chunks(private val input: InputStream) : InputStream() {
        private val buffer = ByteArray(64 * 1024)
        private var at = 0
        private var size = 0

        override fun read(): Int {
            if (at == size) {
                size = input.read(buffer, 0, buffer.size)
                at = 0
                if (size == 0) throw EOFException("The file returned no data.")
                if (size < 0) {
                    size = 0
                    return -1
                }
            }
            return buffer[at++].toInt() and 0xFF
        }
    }

    private companion object {
        const val MAX_FIELD = 200
    }
}
