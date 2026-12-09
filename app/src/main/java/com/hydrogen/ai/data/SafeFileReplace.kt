package com.hydrogen.ai.data

import java.io.File
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/**
 * Writes replacement JSON in the same directory without deleting the previous good copy first.
 *
 * Use an atomic move when supported. Otherwise replace the destination in one move operation.
 * Neither path deliberately deletes the last known-good target before replacement.
 * The non-atomic fallback cannot guarantee recovery from every filesystem or power failure.
 */
internal object SafeFileReplace {
    fun writeText(
        target: File,
        text: String,
        replace: (Path, Path) -> Unit = ::replaceFile
    ) = writeStream(target, replace) { output -> output.writer(Charsets.UTF_8).use { it.write(text) } }

    /** Streams without building a snapshot string. With [durable], flushes and fsyncs data before replacement.
     * Directory metadata and physical power-loss recovery still depend on the filesystem/platform.
     */
    fun writeStream(
        target: File,
        replace: (Path, Path) -> Unit = ::replaceFile,
        durable: Boolean = false,
        write: (OutputStream) -> Unit
    ) {
        val destination = target.absoluteFile
        val parent = destination.parentFile
            ?: throw IOException("The destination has no parent directory")
        if (!parent.isDirectory && !parent.mkdirs() && !parent.isDirectory) {
            throw IOException("Cannot create directory for saved data")
        }

        val temporary = Files.createTempFile(parent.toPath(), destination.name + ".", ".tmp").toFile()
        try {
            if (durable) {
                FileOutputStream(temporary).use { fileOutput ->
                    fileOutput.buffered().use { buffered ->
                        // A writer may close its view of the stream; sync must still run before replacement.
                        val closeSafe = object : FilterOutputStream(buffered) {
                            override fun write(bytes: ByteArray, offset: Int, length: Int) = buffered.write(bytes, offset, length)
                            override fun close() = flush()
                        }
                        write(closeSafe)
                        buffered.flush()
                        fileOutput.fd.sync()
                    }
                }
            } else {
                temporary.outputStream().buffered().use(write)
            }
            replace(temporary.toPath(), destination.toPath())
        } finally {
            // Never remove the previously saved destination on a failed replacement.
            // Do not leave a second copy of sensitive data behind in the temp file.
            Files.deleteIfExists(temporary.toPath())
        }
    }

    /** Remove a saved snapshot and abandoned temp files on an explicit user deletion.
     * Callers serialize deletes with writes to the same store.
     */
    fun deleteSnapshot(target: File) {
        val destination = target.absoluteFile
        val parent = destination.parentFile ?: throw IOException("No parent directory")
        if (Files.notExists(parent.toPath())) return
        val attempts = DeletionAttempts()
        attempts.run {
            val abandoned = parent.listFiles { entry ->
                entry.name == destination.name + ".tmp" ||
                    (entry.name.startsWith(destination.name + ".") && entry.name.endsWith(".tmp"))
            } ?: throw IOException("Cannot list saved data copies")
            abandoned.forEach { attempts.run { Files.deleteIfExists(it.toPath()) } }
        }
        attempts.run { Files.deleteIfExists(destination.toPath()) }
        attempts.finish()
    }

    private fun replaceFile(source: Path, destination: Path) {
        try {
            Files.move(source, destination, ATOMIC_MOVE, REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source, destination, REPLACE_EXISTING)
        } catch (_: FileAlreadyExistsException) {
            Files.move(source, destination, REPLACE_EXISTING)
        }
    }
}
