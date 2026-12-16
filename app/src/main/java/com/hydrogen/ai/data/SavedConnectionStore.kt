package com.hydrogen.ai.data

import com.hydrogen.ai.model.SavedConnection
import com.hydrogen.ai.model.SavedConnections
import java.io.File
import java.io.IOException
import java.nio.file.Files

/** Device-local JSON file of recently used servers and models (no keys). Call from a background dispatcher. */
class SavedConnectionStore(private val file: File) {

    @Synchronized
    fun load(): List<SavedConnection> = readForDisplay().orEmpty()

    /** The switcher needs to tell a new installation from a failed read. Updates remain tolerant. */
    @Synchronized
    internal fun readForDisplay(): List<SavedConnection>? = runCatching {
        if (Files.notExists(file.toPath())) emptyList() else SavedConnections.decodeOrNull(file.readText())
    }.getOrNull()

    /** A background refresh must not overwrite an unreadable list with just the active model. */
    @Synchronized
    fun update(
        requireReadable: Boolean = false,
        transform: (List<SavedConnection>) -> List<SavedConnection>
    ): List<SavedConnection> {
        val current = readForDisplay()
        if (current == null && requireReadable) throw IOException("Cannot read saved models.")
        val next = transform(current.orEmpty())
        save(next)
        return next
    }

    @Synchronized
    fun deleteAll() {
        SafeFileReplace.deleteSnapshot(file)
    }

    @Synchronized
    fun save(connections: List<SavedConnection>) {
        SafeFileReplace.writeText(file, SavedConnections.encode(connections))
    }
}
