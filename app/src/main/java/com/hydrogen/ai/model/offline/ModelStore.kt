package com.hydrogen.ai.model.offline

import com.hydrogen.ai.data.SafeFileReplace
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.*

internal data class InstalledModel(
    val repo: String, val file: String, val sha256: String, val size: Long, val licence: String,
    val quant: String, val parameters: Long, val visionFile: String? = null, val measuredSpeed: Double? = null,
    // From the model header; the active parameter figure must come from explicit model metadata.
    val experts: MoeExperts? = null, val activeParameters: Long? = null,
    // Separate units: measuredSpeed is tokens/s. Never display it as words/s.
    val measuredWordsPerSecond: Double? = null
)

/** App-private index. The file name from a remote repository is display metadata, never a local path. */
internal class ModelStore(filesDir: File) {
    private val folder = File(filesDir, FOLDER)
    private val index = File(folder, "models.json")
    private val nanoRate = File(folder, "nano_words_per_second")

    fun list(): List<InstalledModel> = synchronized(lock) { read() }

    /** One index read per picker refresh. Incomplete, unregistered and removed files are never choices. */
    fun available(): List<InstalledModel> = availableFiles().map { it.first }

    fun availableFiles(): List<Pair<InstalledModel, File>> = synchronized(lock) {
        read().mapNotNull { entry -> fileFor(entry)?.let { entry to it } }
    }

    /** The importer supplies verified bytes at the digest path before registering the entry. */
    fun put(model: InstalledModel) = synchronized(lock) {
        require(valid(model))
        val previous = read()
        val sameFile = previous.firstOrNull { it.sha256 == model.sha256 }
        val updated = model.copy(measuredWordsPerSecond = model.measuredWordsPerSecond ?: sameFile?.measuredWordsPerSecond)
        val all = previous.filterNot { it.sha256 == model.sha256 } + updated
        write(all)
    }

    /** Removes only this registered digest, never the original file selected for import. */
    fun remove(expected: InstalledModel, clearLoadMarker: (String) -> Unit = {}): Boolean = synchronized(lock) {
        require(digest.matches(expected.sha256))
        val records = read()
        val current = records.firstOrNull { it.sha256 == expected.sha256 } ?: return false
        // A completed reply can update only this observation while the removal confirmation is open.
        if (expected.copy(measuredWordsPerSecond = current.measuredWordsPerSecond) != current) return false
        val weight = File(folder, "${expected.sha256}.gguf").toPath()
        if (!Files.notExists(weight, NOFOLLOW_LINKS) && !Files.isRegularFile(weight, NOFOLLOW_LINKS)) {
            throw IOException("Invalid installed file")
        }
        // If space or permissions prevent cleanup, leave the row intact for a retry.
        val use = PhoneModelFileUse.claim(expected.sha256) ?: throw IOException("Model in use")
        use.use {
            Files.deleteIfExists(weight)
            val remaining = records.filterNot { it.sha256 == expected.sha256 }
            write(remaining)
            discardUnusedVision(current.visionFile, remaining)
            clearLoadMarker(expected.sha256)
        }
        true
    }

    private fun discardUnusedVision(name: String?, rows: List<InstalledModel>) {
        if (name != null && visionName.matches(name) && rows.none { it.visionFile == name }) {
            File(folder, name).delete()
        }
    }

    private fun write(all: List<InstalledModel>) {
        require(all.size <= MAX_MODELS)
        val json = buildJsonObject {
            put("version", 1)
            put("models", buildJsonArray { all.forEach { add(it.encode()) } })
        }.toString()
        if (json.toByteArray().size > MAX_BYTES) throw IOException("Model index is full")
        SafeFileReplace.writeText(index, json)
        changes.value++
    }

    /** Update the current row under the same lock as removal/import. A late answer cannot revive a removed file. */
    fun recordWordsPerSecond(id: String, rate: Double): Boolean = synchronized(lock) {
        require(rate.isFinite() && rate > 0)
        val records = read()
        val model = records.firstOrNull { it.sha256 == id } ?: return false
        if (fileFor(model) == null) return false
        write(records.map { if (it.sha256 == id) it.copy(measuredWordsPerSecond = rate) else it })
        true
    }

    /** The system-model sample belongs to the same private storage and deletion lock as local model records. */
    fun recordNanoWordsPerSecond(rate: Double) = synchronized(lock) {
        require(rate.isFinite() && rate > 0)
        if (Files.isSymbolicLink(folder.toPath())) throw IOException("Invalid model directory")
        SafeFileReplace.writeText(nanoRate, rate.toString())
    }

    fun nanoWordsPerSecond(): Double? = synchronized(lock) {
        if (Files.isSymbolicLink(folder.toPath()) || !Files.isRegularFile(nanoRate.toPath(), NOFOLLOW_LINKS) ||
            nanoRate.length() !in 1..64L) return null
        nanoRate.readText().toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
    }

    fun resolve(id: String): File? = synchronized(lock) {
        if (!digest.matches(id)) return null
        val record = read().firstOrNull { it.sha256 == id } ?: return null
        fileFor(record)
    }

    private fun fileFor(record: InstalledModel): File? {
        return File(folder, "${record.sha256}.gguf").takeIf {
            Files.isRegularFile(it.toPath(), NOFOLLOW_LINKS) && it.length() == record.size
        }
    }

    private fun read(): List<InstalledModel> {
        if (Files.isSymbolicLink(folder.toPath())) throw IOException("Invalid model directory")
        if (Files.notExists(index.toPath(), NOFOLLOW_LINKS)) return emptyList()
        if (!Files.isRegularFile(index.toPath(), NOFOLLOW_LINKS) || index.length() !in 1..MAX_BYTES.toLong()) {
            throw IOException("Invalid model index")
        }
        return try {
            val json = Json.parseToJsonElement(index.readText()).jsonObject
            require(json.getValue("version").jsonPrimitive.int == 1)
            val entries = json.getValue("models").jsonArray
            require(entries.size <= MAX_MODELS)
            entries.map { decode(it.jsonObject) }.also { records ->
                require(records.all(::valid) && records.distinctBy { it.sha256 }.size == records.size)
            }
        } catch (e: RuntimeException) {
            throw IOException("Invalid model index", e)
        }
    }

    private fun InstalledModel.encode() = buildJsonObject {
        put("repo", repo); put("file", file); put("sha256", sha256); put("size", size)
        put("licence", licence); put("quant", quant); put("parameters", parameters)
        visionFile?.let { put("visionFile", it) }; measuredSpeed?.let { put("measuredSpeed", it) }
        experts?.let { e -> put("experts", buildJsonObject { put("count", e.count); put("usedCount", e.usedCount) }) }
        activeParameters?.let { put("activeParameters", it) }
        measuredWordsPerSecond?.let { put("wordsPerSecond", it) }
    }

    private fun decode(o: JsonObject): InstalledModel {
        fun s(key: String) = o.getValue(key).jsonPrimitive.let { require(it.isString); it.content }
        return InstalledModel(s("repo"), s("file"), s("sha256"), o.getValue("size").jsonPrimitive.long,
            s("licence"), s("quant"), o.getValue("parameters").jsonPrimitive.long,
            o["visionFile"]?.let { s("visionFile") }, o["measuredSpeed"]?.jsonPrimitive?.double,
            o["experts"]?.jsonObject?.let { MoeExperts(it.getValue("count").jsonPrimitive.long, it.getValue("usedCount").jsonPrimitive.long) },
            o["activeParameters"]?.jsonPrimitive?.long, o["wordsPerSecond"]?.jsonPrimitive?.double)
    }

    private fun valid(m: InstalledModel) = digest.matches(m.sha256) && m.size > 0 && m.parameters > 0 &&
        (m.repo == "" || HubModelLink.validRepo(m.repo)) && HubModelLink.validFile(m.file) &&
        m.licence.length in 1..256 && m.quant.length in 1..64 && m.licence.isNotBlank() && m.quant.isNotBlank() &&
        (m.visionFile == null || HubModelLink.validFile(m.visionFile)) &&
        (m.measuredSpeed == null || (m.measuredSpeed.isFinite() && m.measuredSpeed > 0)) &&
        (m.measuredWordsPerSecond == null || (m.measuredWordsPerSecond.isFinite() && m.measuredWordsPerSecond > 0)) &&
        (m.activeParameters == null || m.activeParameters in 1..m.parameters)

    companion object {
        const val FOLDER = "orbit_models"
        private const val MAX_BYTES = 2 * 1024 * 1024
        private const val MAX_MODELS = 512
        private val digest = Regex("[a-f0-9]{64}")
        private val lock = Any()
        private val visionName = Regex("vision-[a-f0-9]{64}[.]gguf")
        val changes = MutableStateFlow(0L)
        fun deleteAll(filesDir: File) = synchronized(lock) {
            com.hydrogen.ai.data.LocalDataCleanup.deleteTree(File(filesDir, FOLDER))
            changes.value++
        }
    }

    /** Publish only the reviewed, verified pair. Never derive a disk path from a repository file name. */
    fun installDownload(weights: File, vision: File?, model: InstalledModel, approved: () -> Unit) = synchronized(lock) {
        approved()
        val dir = weights.parentFile
        require(dir != null && dir.parentFile == folder && dir.name.startsWith("download-") &&
            !Files.isSymbolicLink(dir.toPath()) && !Files.isSymbolicLink(folder.toPath()))
        require(valid(model) && weights.name == "${model.sha256}.gguf" &&
            Files.isRegularFile(weights.toPath(), NOFOLLOW_LINKS) && weights.length() == model.size)
        require((vision == null) == (model.visionFile == null))
        val previous = read()
        val old = previous.firstOrNull { it.sha256 == model.sha256 }
        val extra = vision?.let {
            val name = requireNotNull(model.visionFile)
            require(visionName.matches(name) && name == "vision-${it.name}" && it.parentFile == dir &&
                Files.isRegularFile(it.toPath(), NOFOLLOW_LINKS))
            File(folder, name).also { target -> Files.move(it.toPath(), target.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING) }
        }
        val dest = File(folder, weights.name)
        try {
            Files.move(weights.toPath(), dest.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            val updated = model.copy(visionFile = model.visionFile ?: old?.visionFile,
                measuredSpeed = old?.measuredSpeed, activeParameters = old?.activeParameters?.takeIf { it <= model.parameters })
            put(updated)
        } catch (failure: Exception) {
            if (old == null) dest.delete()
            discardUnusedVision(extra?.name, previous)
            throw failure
        }
        if (extra != null) discardUnusedVision(old?.visionFile, previous.filterNot { it == old } + model)
    }

    /** Verified staging file and registry entry are published under the same mutation lock. */
    fun install(staged: File, model: InstalledModel) = synchronized(lock) {
        require(valid(model) && !Files.isSymbolicLink(folder.toPath()))
        require(staged.parentFile?.canonicalFile == folder.canonicalFile &&
            staged.name.startsWith("import-") && staged.name.endsWith(".part") &&
            Files.isRegularFile(staged.toPath(), NOFOLLOW_LINKS) && staged.length() == model.size)
        val dest = File(folder, "${model.sha256}.gguf")
        val prior = read().firstOrNull { it.sha256 == model.sha256 }
        Files.move(staged.toPath(), dest.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        try {
            // A new inspection can fill missing precision for the same verified digest.
            // Preserve the previous record and measurements otherwise.
            put(prior?.let { if (it.quant == "unknown") it.copy(quant = model.quant) else it } ?: model)
        } catch (failure: Exception) {
            if (prior == null) Files.deleteIfExists(dest.toPath())
            throw failure
        }
    }
}
