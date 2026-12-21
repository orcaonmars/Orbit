package com.hydrogen.ai.data

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.SequenceInputStream
import java.util.Collections

/** Outcomes of a chat backup. The screen picks the wording, so changing the copy can't break a translation. */
internal enum class BackupNotice {
    ALREADY_RUNNING, CHATS_UPDATING, REPLY_RUNNING, NOTHING_TO_SAVE, NOT_PORTABLE, TOO_LARGE, OUT_OF_MEMORY,
    PICKER_UNAVAILABLE, LOCATION_REFUSED, EXPIRED, CHATS_CHANGED, NOT_VERIFIED, NOT_SAVED, SAVED
}

/** A portable snapshot, not a reference to the next chat showing when the picker returns. */
internal sealed interface ChatBackupFile {
    data class Failure(val notice: BackupNotice) : ChatBackupFile

    class Ready internal constructor(private val chunks: List<ByteArray>) : ChatBackupFile {
        fun open(): InputStream = SequenceInputStream(Collections.enumeration(chunks.map(::ByteArrayInputStream)))

        /** A provider can truncate a file without throwing from write or close. Verify the complete document. */
        fun writeVerified(output: () -> OutputStream?, readBack: () -> InputStream?): Boolean {
            // CreateDocument should return a new file. Do not truncate an existing backup if a
            // provider unexpectedly hands us a non-empty document, or cannot confirm that it is new.
            if (readBack()?.use { it.read() } != -1) return false
            val target = output() ?: return false
            target.use { stream -> chunks.forEach { stream.write(it) } }
            val saved = readBack() ?: return false
            return saved.use { stream ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                for (chunk in chunks) {
                    var offset = 0
                    while (offset < chunk.size) {
                        val n = stream.read(buffer, 0, minOf(buffer.size, chunk.size - offset))
                        if (n <= 0) return false
                        for (i in 0 until n) if (buffer[i] != chunk[offset + i]) return false
                        offset += n
                    }
                }
                stream.read() == -1
            }
        }
    }
}

/** Count the actual UTF-8 bytes, including JSON escaping. Avoid a second, growing history-sized buffer. */
internal class BackupBuffer : OutputStream() {
    class TooLarge : IOException()

    private val chunks = mutableListOf<ByteArray>()
    private var remaining = ChatBackupCodec.MAX_IMPORT_BYTES

    override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)

    override fun write(bytes: ByteArray, offset: Int, length: Int) {
        if (length > remaining) throw TooLarge()
        if (length > 0) chunks += bytes.copyOfRange(offset, offset + length)
        remaining -= length
    }

    fun snapshot() = ChatBackupFile.Ready(chunks.toList())
}
