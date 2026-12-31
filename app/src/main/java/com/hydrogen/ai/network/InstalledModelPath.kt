package com.hydrogen.ai.network

import java.io.File

/** Translate only a trusted filesDir alias. Never resolve the model directory or leaf. */
internal fun installedModelPathForEngine(filesDir: File, requestedPath: String): String {
    val requested = File(requestedPath)
    val lexical = File(File(filesDir.absoluteFile, "orbit_models"), requested.name)
    if (requested != lexical) return requestedPath
    return File(File(filesDir.canonicalFile, "orbit_models"), requested.name).absolutePath
}
