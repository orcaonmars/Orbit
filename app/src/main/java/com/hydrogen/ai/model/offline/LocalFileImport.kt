package com.hydrogen.ai.model.offline

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest

/** Copy a chosen document to private storage. Never trust its display name as a local path. */
internal class LocalFileImport(private val filesDir: File, private val clearLoadMarker: (String) -> Unit = {}, private val free: (File) -> Long = File::getUsableSpace) {
    fun importFile(name: String, expectedSize: Long?, input: () -> InputStream, active: () -> Unit = {}): InstalledModel {
        if ('/' in name || !name.endsWith(".gguf", true) || !HubModelLink.validFile(name)) throw IOException("Invalid model name")
        if (expectedSize != null && expectedSize !in 1..MAX_BYTES) throw IOException("Invalid file size")
        val dir = File(filesDir, ModelStore.FOLDER)
        if (Files.isSymbolicLink(dir.toPath())) throw IOException("Invalid model directory")
        Files.createDirectories(dir.toPath())
        if (free(dir) < RESERVE + (expectedSize ?: 1)) throw IOException("Insufficient storage")
        val part = File.createTempFile("import-", ".part", dir)
        try {
            val hash = MessageDigest.getInstance("SHA-256")
            var count = 0L
            input().use { source -> part.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var nextCheck = 0L
                while (true) {
                    active()
                    if (count >= nextCheck) {
                        if (free(dir) < RESERVE + ((expectedSize ?: count) - count).coerceAtLeast(buf.size.toLong()))
                            throw IOException("Insufficient storage")
                        nextCheck = count + 1024 * 1024
                    }
                    val n = source.read(buf)
                    if (n < 0) break
                    if (n > (expectedSize ?: MAX_BYTES) - count) throw IOException("Unexpected file size")
                    out.write(buf, 0, n); hash.update(buf, 0, n); count += n
                }
                out.fd.sync()
            } }
            if (count == 0L || expectedSize != null && expectedSize != count) throw IOException("Incomplete file")
            val (header, parameters) = GgufHeader.inspectForImport(part)
            if (!supported(header))
                throw IOException("Unsupported architecture or split file")
            val record = InstalledModel("", name, hash.digest().joinToString("") { "%02x".format(it) }, count,
                "unknown", header.quant ?: "unknown", parameters, experts = header.experts)
            active()
            val use = PhoneModelFileUse.claim(record.sha256) ?: throw IOException("Model in use")
            use.use {
                ModelStore(filesDir).install(part, record)
                clearLoadMarker(record.sha256)
            }
            return record
        } finally { Files.deleteIfExists(part.toPath()) }
    }
    companion object {
        internal fun supported(header: GgufHeader) = header.weightFileCount == 1 && header.architecture in ARCHITECTURES

        // CPU text model families accepted for this import path. Never identify an architecture from the extension.
        private val ARCHITECTURES = setOf("llama", "qwen2", "qwen3", "qwen3moe", "qwen35", "qwen35moe", "gemma", "gemma2", "gemma3")
        private const val RESERVE = 1_000_000_000L
        private const val MAX_BYTES = 128L * 1024 * 1024 * 1024
    }
}
