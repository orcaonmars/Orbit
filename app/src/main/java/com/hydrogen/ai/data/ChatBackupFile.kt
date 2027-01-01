package com.hydrogen.ai.data

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.SequenceInputStream
import java.util.Collections
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Outcomes of a chat backup. The screen picks the wording, so changing the copy can't break a translation. */
internal enum class BackupNotice {
    ALREADY_RUNNING, CHATS_UPDATING, REPLY_RUNNING, NOTHING_TO_SAVE, NOT_PORTABLE, TOO_LARGE, OUT_OF_MEMORY,
    PICKER_UNAVAILABLE, LOCATION_REFUSED, EXPIRED, CHATS_CHANGED, NOT_VERIFIED, NOT_SAVED, SAVED
}

/** A portable snapshot, not a reference to the next chat showing when the picker returns. */
internal sealed interface ChatBackupFile {
    data class Failure(val notice: BackupNotice) : ChatBackupFile

    class Ready internal constructor(private val source: () -> InputStream) : ChatBackupFile {
        internal constructor(bytes: ByteArray) : this({ ByteArrayInputStream(bytes) })

        fun open(): InputStream = source()

        /** A provider can truncate a file without throwing from write or close. Verify the complete document. */
        fun writeVerified(output: () -> OutputStream?, readBack: () -> InputStream?): Boolean {
            // CreateDocument should return a new file. Do not truncate an existing backup if a
            // provider unexpectedly hands us a non-empty document, or cannot confirm that it is new.
            if (readBack()?.use { it.read() } != -1) return false
            val target = output() ?: return false
            target.use { stream -> open().use { it.copyTo(stream) } }
            val saved = readBack() ?: return false
            return saved.use { stream -> open().buffered().use { expected -> sameBytes(stream, expected) } }
        }
    }
}

private fun sameBytes(saved: InputStream, expected: InputStream): Boolean {
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val n = saved.read(buffer)
        if (n < 0) return expected.read() == -1
        // A stream that returns nothing for a whole buffer is broken, not finished.
        if (n == 0) return false
        for (i in 0 until n) if (buffer[i].toInt() and 0xFF != expected.read()) return false
    }
}

/**
 * Holds a backup until a place is picked, packed: chats shrink to about a fifth, so a long history fits in memory. The
 * limit counts the real bytes, before packing.
 */
internal class BackupBuffer : OutputStream() {
    class TooLarge : IOException()

    private val chunks = mutableListOf<ByteArray>()
    private var remaining = ChatBackupCodec.MAX_BACKUP_BYTES
    private val packer = GZIPOutputStream(object : OutputStream() {
        override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)
        override fun write(bytes: ByteArray, offset: Int, length: Int) {
            if (length > 0) chunks += bytes.copyOfRange(offset, offset + length)
        }
    }, 64 * 1024)

    override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)

    override fun write(bytes: ByteArray, offset: Int, length: Int) {
        if (length > remaining) throw TooLarge()
        packer.write(bytes, offset, length)
        remaining -= length
    }

    fun snapshot(): ChatBackupFile.Ready {
        packer.finish()
        val packed = chunks.toList()
        return ChatBackupFile.Ready {
            GZIPInputStream(SequenceInputStream(Collections.enumeration(packed.map(::ByteArrayInputStream))), 64 * 1024)
        }
    }
}
