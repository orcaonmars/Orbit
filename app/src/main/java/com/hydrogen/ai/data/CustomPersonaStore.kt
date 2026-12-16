package com.hydrogen.ai.data

import java.io.IOException
import java.nio.file.Files
import com.hydrogen.ai.model.CustomPersonaLibrary
import com.hydrogen.ai.model.Persona
import java.io.File

/** Device-local JSON file for imported personas. Call from a background dispatcher. */
class CustomPersonaStore(private val file: File) {

    /** A missing file is a new library. Never let a failed read look safe to overwrite. */
    fun load(): List<Persona>? = try {
        if (Files.notExists(file.toPath())) emptyList() else CustomPersonaLibrary.decode(file.readText())
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

    fun save(personas: List<Persona>) {
        SafeFileReplace.writeText(file, CustomPersonaLibrary.encode(personas))
    }
}
