package com.hydrogen.ai.data

import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.CancellationException

/** Only a missing file means a new collection. Compatibility reads keep their empty fallback. */
internal fun <T : Any> panelSnapshot(
    file: File, empty: T, strict: Boolean, decode: (String) -> T?
): T {
    return try {
        if (Files.notExists(file.toPath())) empty
        else decode(file.readText()) ?: throw IOException("Unreadable local data.")
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        if (strict) throw error else empty
    }
}
