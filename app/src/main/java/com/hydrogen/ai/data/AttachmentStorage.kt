package com.hydrogen.ai.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.hydrogen.ai.model.AttachmentManifestItem
import java.io.File
import java.io.InputStream
import java.net.URI
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface AttachmentImportResult {
    data class Success(val item: AttachmentManifestItem) : AttachmentImportResult
    /** [name] is the file's own name, when it could be read. */
    data class Failure(val reason: String, val name: String? = null) : AttachmentImportResult
}

class LocalAttachmentStorage(
    private val attachmentsDir: File,
    private val maxPersistBytes: Long = DEFAULT_MAX_PERSIST_BYTES
) {
    /**
     * @param mimeTypeHint a concrete type declared by the sender (e.g. a share intent), used only when
     * the content resolver cannot report one. Non-image hints are still rejected below.
     */
    suspend fun importContentUri(context: Context, uri: Uri, mimeTypeHint: String? = null): AttachmentImportResult {
        // Even the name and MIME type can involve a slow provider or a revoked permission.
        // Switch back before handing the file to importFromStream: its cancellation cleanup
        // must own the final handoff to the caller.
        val (displayName, mimeType, sizeBytes) = try {
            withContext(Dispatchers.IO) {
                var name = uri.lastPathSegment ?: "attachment"
                var size = 0L
                val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
                context.contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (cursor.moveToFirst()) {
                        if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                    }
                }
                ensureActive()
                val type = context.contentResolver.getType(uri) ?: mimeTypeHint ?: "application/octet-stream"
                Triple(name, type, size)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return AttachmentImportResult.Failure("Couldn’t open this photo. Choose it again or check file access.")
        }
        return importFromStream(
            displayName = displayName,
            mimeType = mimeType,
            reportedSizeBytes = sizeBytes,
            openInput = { context.contentResolver.openInputStream(uri) }
        ).let { if (it is AttachmentImportResult.Failure) it.copy(name = displayName) else it }
    }

    suspend fun importFromStream(
        displayName: String,
        mimeType: String,
        reportedSizeBytes: Long = 0L,
        openInput: () -> InputStream?
    ): AttachmentImportResult {
        var committedFile: File? = null
        try {
            return withContext(Dispatchers.IO) {
                copyToPrivateStorage(displayName, mimeType, reportedSizeBytes, openInput) { committedFile = it }
            }
        } catch (cancelled: CancellationException) {
            // IO can finish before a cancelled caller receives the result and takes ownership.
            val unclaimed = committedFile
            if (unclaimed != null) {
                try {
                    withContext(NonCancellable) {
                        withContext(Dispatchers.IO) {
                            if (!unclaimed.delete() && unclaimed.exists()) {
                                throw java.io.IOException("Could not remove a cancelled attachment.")
                            }
                        }
                    }
                } catch (cleanupFailure: Exception) {
                    cancelled.addSuppressed(cleanupFailure)
                }
            }
            throw cancelled
        }
    }

    private fun CoroutineScope.copyToPrivateStorage(
        displayName: String,
        mimeType: String,
        reportedSizeBytes: Long,
        openInput: () -> InputStream?,
        onCommitted: (File) -> Unit
    ): AttachmentImportResult {
        val normalizedMimeType = mimeType.lowercase().substringBefore(';').trim()
        if (!normalizedMimeType.startsWith("image/") || normalizedMimeType.length <= "image/".length) {
            return AttachmentImportResult.Failure(
                "'$displayName' isn't an image ($mimeType). Only images can be attached here."
            )
        }
        if (maxPersistBytes <= 0L) {
            return AttachmentImportResult.Failure(
                "Attachment storage limit is invalid."
            )
        }
        if (reportedSizeBytes > maxPersistBytes) {
            return AttachmentImportResult.Failure(
                "'$displayName' is larger than the ${maxPersistBytes / (1024 * 1024)} MB attachment limit."
            )
        }

        val attachmentId = UUID.randomUUID().toString()
        val safeName = sanitizeFileName(displayName)
        if (!attachmentsDir.isDirectory && !attachmentsDir.mkdirs() && !attachmentsDir.isDirectory) {
            return AttachmentImportResult.Failure("Couldn't make room for attachments on this phone.")
        }
        cleanupAbandonedTempFiles()
        val tempFile = File(attachmentsDir, "${TEMP_PREFIX}${attachmentId}_${safeName}${TEMP_SUFFIX}")
        val destFile = File(attachmentsDir, "${attachmentId}_$safeName")
        var committed = false

        return try {
            val stream = openInput()
                ?: return AttachmentImportResult.Failure(
                    "Couldn't open '$displayName'."
                )
            var totalBytes = 0L
            // A provider can block in read() for as long as it likes, and a blocked read never checks for
            // cancellation. Closing the stream from another thread is what ends it, so cancel can't wait it out.
            // Start it now: queued, it could sit behind this very thread while the read blocks, and a watcher
            // cancelled before it starts never closes anything.
            val closeOnCancel = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    runCatching { stream.close() }
                }
            }
            try { stream.use { input ->
                tempFile.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) throw java.io.IOException("Attachment stream returned no data.")
                        totalBytes += read
                        if (totalBytes > maxPersistBytes) {
                            throw IllegalArgumentException(
                                "'$displayName' is larger than the ${maxPersistBytes / (1024 * 1024)} MB attachment limit."
                            )
                        }
                        output.write(buffer, 0, read)
                    }
                }
            } } finally {
                closeOnCancel.cancel()
            }
            coroutineContext.ensureActive()
            if (totalBytes <= 0L) {
                return AttachmentImportResult.Failure("'$displayName' is empty.")
            }
            if (!tempFile.renameTo(destFile)) {
                return AttachmentImportResult.Failure(
                    "Could not import '$displayName'. Check file access and available storage."
                )
            }
            committed = true
            onCommitted(destFile)
            AttachmentImportResult.Success(
                AttachmentManifestItem(
                    id = attachmentId,
                    displayName = displayName,
                    mimeType = normalizedMimeType,
                    sizeBytes = totalBytes,
                    localUri = destFile.toURI().toString()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: IllegalArgumentException) {
            AttachmentImportResult.Failure("This file is too large to attach, or it can't be read.")
        } catch (_: Exception) {
            // A read ended by closing the stream on cancel is a cancellation, not a failed file.
            coroutineContext.ensureActive()
            AttachmentImportResult.Failure("Could not import '$displayName'. Check file access and available storage.")
        } finally {
            if (!committed) {
                tempFile.delete()
            }
        }
    }

    fun cleanupAbandonedTempFiles(
        olderThanMs: Long = DEFAULT_TEMP_TTL_MS,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        if (!attachmentsDir.isDirectory) return 0
        val files = attachmentsDir.listFiles() ?: return 0
        var deletedCount = 0
        for (file in files) {
            if (!file.isFile) continue
            if (!file.name.startsWith(TEMP_PREFIX) || !file.name.endsWith(TEMP_SUFFIX)) continue
            val ageMs = nowMs - file.lastModified()
            if (olderThanMs <= 0L || ageMs >= olderThanMs) {
                if (file.delete()) deletedCount++
            }
        }
        return deletedCount
    }

    /**
     * Deletes photos that nothing points to any more, left behind when Pagoda was closed in the middle of something. Runs at
     * most once for each start, and leaves everything alone when anything at all is uncertain:
     * - only files this class named itself, and only after [STRAY_AGE_MS];
     * - never while the chats file is missing, or while a chats or drafts file that couldn't be read is kept. Its owner may
     *   still get those chats back, and they would need their photos;
     * - never a photo whose id appears anywhere in Pagoda's saved files, also in a part this version doesn't know;
     * - never a photo in [inUse], which is asked first and again at the very end. Null means it can't tell, and keeps everything.
     */
    fun sweepStray(nowMs: Long = System.currentTimeMillis(), inUse: () -> Collection<AttachmentManifestItem>?): Int {
        val root = attachmentsDir.absoluteFile.parentFile ?: return 0
        if (!swept.add(attachmentsDir.canonicalPath)) return 0
        val stray = attachmentsDir.listFiles().orEmpty().filter { file ->
            STORED_NAME.containsMatchIn(file.name) && Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS) &&
                file.lastModified().let { it > 0L && nowMs - it >= STRAY_AGE_MS }
        }.groupByTo(HashMap()) { it.name.take(ID_LENGTH) }
        fun keepUsed(): Boolean {
            val used = inUse() ?: return false
            used.forEach { item ->
                stray.remove(item.id)
                stray.remove(item.localUri.substringAfterLast('/').take(ID_LENGTH))
            }
            return stray.isNotEmpty()
        }
        // Nearly always every photo is known here, and the saved files needn't be read.
        if (stray.isEmpty() || !keepUsed()) return 0
        val chats = File(root, FileConversationStore.FOLDER)
        if (!File(chats, "conversations.json").isFile) return 0
        val saved = (root.listFiles() ?: return 0).toList() + (chats.listFiles() ?: return 0)
        if (saved.any { it.name.contains(".unreadable-") }) return 0
        try {
            saved.filter { it.isFile }.forEach { file -> forEachId(file) { stray.remove(it) } }
        } catch (_: java.io.IOException) {
            return 0
        }
        if (!keepUsed()) return 0
        return stray.values.flatten().count { it.delete() }
    }

    /** Every id written in [file], whatever is around it. */
    private fun forEachId(file: File, found: (String) -> Unit) {
        file.inputStream().buffered(64 * 1024).use { input ->
            val run = StringBuilder()
            while (true) {
                val byte = input.read()
                val char = byte.toChar()
                if (byte >= 0 && (char in '0'..'9' || char in 'a'..'f' || char == '-')) {
                    run.append(char)
                    if (run.length > ID_LENGTH) run.deleteCharAt(0)
                    if (run.length == ID_LENGTH && run[8] == '-' && run[13] == '-' && run[18] == '-' && run[23] == '-') found(run.toString())
                } else {
                    if (byte < 0) return
                    run.setLength(0)
                }
            }
        }
    }

    fun deleteIfOwned(localUri: String): Boolean {
        return try {
            val parsed = URI.create(localUri)
            if (parsed.scheme != "file") return false
            val target = File(parsed).canonicalFile
            val ownedRoot = attachmentsDir.canonicalFile
            if (target.parentFile != ownedRoot) return false
            if (target.isFile) target.delete() else false
        } catch (_: Exception) {
            false
        }
    }

    private fun sanitizeFileName(name: String): String {
        val cleaned = name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(64)
        return cleaned.ifBlank { "image" }
    }

    companion object {
        const val DEFAULT_MAX_PERSIST_BYTES = 20L * 1024L * 1024L
        const val DEFAULT_TEMP_TTL_MS = 60L * 60L * 1000L
        internal const val STRAY_AGE_MS = 60L * 60L * 1000L
        private const val ID_LENGTH = 36
        private val STORED_NAME = Regex("^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}_")
        /** A second screen in this run can hold a temporary chat that no file knows about, so only the first start looks. */
        private val swept = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        internal const val TEMP_PREFIX = ".orbit_import_"
        internal const val TEMP_SUFFIX = ".tmp"
    }
}

fun resolveLocalAttachmentFile(localUri: String): File? {
    return try {
        val parsed = URI.create(localUri)
        if (parsed.scheme != "file") return null
        val file = File(parsed)
        if (file.exists() && file.isFile) file else null
    } catch (_: Exception) {
        null
    }
}

fun computeSampleSize(srcWidth: Int, srcHeight: Int, reqWidth: Int, reqHeight: Int): Int {
    if (srcWidth <= 0 || srcHeight <= 0 || reqWidth <= 0 || reqHeight <= 0) return 1
    var inSampleSize = 1
    if (srcHeight > reqHeight || srcWidth > reqWidth) {
        val halfHeight = srcHeight / 2
        val halfWidth = srcWidth / 2
        while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
            inSampleSize *= 2
        }
    }
    // Preserve aspect ratio but cap the decoded pixel count of unusually wide/tall images.
    val budget = (reqWidth.toLong() * reqHeight.toLong()).coerceAtMost(Long.MAX_VALUE / 5) * 5
    while (((srcWidth.toLong() + inSampleSize - 1) / inSampleSize) *
        ((srcHeight.toLong() + inSampleSize - 1) / inSampleSize) > budget &&
        inSampleSize <= Int.MAX_VALUE / 2
    ) {
        inSampleSize *= 2
    }
    return inSampleSize
}
