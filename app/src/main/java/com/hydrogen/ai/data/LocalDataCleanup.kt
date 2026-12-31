package com.hydrogen.ai.data

import com.hydrogen.ai.model.offline.ModelStore
import com.hydrogen.ai.schedule.ScheduledPrompts
import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/** Attempt each independent removal even when an earlier one fails. */
internal class DeletionAttempts {
    private var failure: IOException? = null

    fun run(block: () -> Unit) {
        try {
            block()
        } catch (error: IOException) {
            record(error)
        } catch (error: SecurityException) {
            record(IOException("Cannot access local data", error))
        }
    }

    fun record(error: IOException) {
        val first = failure
        if (first == null) failure = error else if (first !== error) first.addSuppressed(error)
    }

    fun finish() {
        failure?.let { throw it }
    }
}

/** Only Orbit's known private folders and snapshots, never user-selected external documents. */
internal object LocalDataCleanup {
    fun deleteScreenFiles(
        filesDir: File,
        cacheDir: File,
        deleteConnections: () -> Unit = { SafeFileReplace.deleteSnapshot(File(filesDir, "hydrogen_connections.json")) }
    ) {
        val attempts = DeletionAttempts()
        attempts.run(deleteConnections)
        attempts.run { ModelStore.deleteAll(filesDir) }
        listOf("hydrogen_prompts.json", "hydrogen_personas.json", "orbit_chat_sync.json", ScheduledPrompts.FILE)
            .forEach { name -> attempts.run { SafeFileReplace.deleteSnapshot(File(filesDir, name)) } }
        listOf(
            File(filesDir, "hydrogen_attachments"),
            File(cacheDir, "camera"),
            File(cacheDir, "documents"),
            File(cacheDir, "orbit_grids"),
            File(cacheDir, AppBackups.FOLDER)
        ).forEach { root -> attempts.run { deleteContents(root.toPath()) } }
        attempts.finish()
    }

    /** One folder and everything in it. */
    fun deleteTree(root: File) {
        deleteContents(root.toPath())
        Files.deleteIfExists(root.toPath())
    }

    private fun deleteContents(root: Path) {
        if (Files.notExists(root, NOFOLLOW_LINKS)) return
        val attempts = DeletionAttempts()
        // walkFileTree does not follow symbolic links, so no external targets can be deleted.
        Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                attempts.run { Files.deleteIfExists(file) }
                return FileVisitResult.CONTINUE
            }
            override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                attempts.record(exc)
                return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                if (exc != null) attempts.record(exc)
                if (dir != root) attempts.run { Files.deleteIfExists(dir) }
                return FileVisitResult.CONTINUE
            }
        })
        attempts.finish()
    }
}
