package com.hydrogen.ai.data

import com.hydrogen.ai.model.ErrorLog
import com.hydrogen.ai.model.ErrorLogEntry
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Settings → Error log. Device-local only; never sent anywhere by Pagoda. */
interface ErrorLogStore {
    suspend fun load(): List<ErrorLogEntry>
    suspend fun readForDisplay(): List<ErrorLogEntry> = load()
    suspend fun save(entries: List<ErrorLogEntry>)
}

class InMemoryErrorLogStore(private var entries: List<ErrorLogEntry> = emptyList()) : ErrorLogStore {
    override suspend fun load(): List<ErrorLogEntry> = entries
    override suspend fun save(entries: List<ErrorLogEntry>) {
        this.entries = ErrorLog.sanitize(entries)
    }
}

/** JSON in [dir]/orbit_error_log.json; an empty log removes the file and any half-written copy. */
class FileErrorLogStore(private val dir: File) : ErrorLogStore {
    private val file get() = File(dir, "orbit_error_log.json")

    override suspend fun load(): List<ErrorLogEntry> = read(strict = false)
    override suspend fun readForDisplay(): List<ErrorLogEntry> = read(strict = true)

    private suspend fun read(strict: Boolean): List<ErrorLogEntry> = withContext(Dispatchers.IO) {
        panelSnapshot(file, emptyList(), strict, ErrorLog::decodeOrNull)
    }

    override suspend fun save(entries: List<ErrorLogEntry>) = withContext(Dispatchers.IO) {
        val sanitized = ErrorLog.sanitize(entries)
        if (sanitized.isEmpty()) {
            SafeFileReplace.deleteSnapshot(file)
            return@withContext
        }
        SafeFileReplace.writeText(file, ErrorLog.encode(sanitized))
        Unit
    }
}
