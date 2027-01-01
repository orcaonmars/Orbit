package com.hydrogen.ai.lecture

import com.hydrogen.ai.data.LocalDataCleanup
import com.hydrogen.ai.data.SafeFileReplace
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.util.Locale
import java.util.UUID

internal object LectureAudio {
    const val RATE = 16_000
    const val BYTES_PER_SECOND = RATE * 2
    const val CHUNK_SECONDS = 30
    const val CHUNK_BYTES = BYTES_PER_SECOND * CHUNK_SECONDS
    const val MAX_CHUNKS = 4 * 60 * 60 / CHUNK_SECONDS
    const val RESERVE_BYTES = 256L * 1024 * 1024
    fun duration(bytes: Long): Long = bytes * 1000 / BYTES_PER_SECOND
}

@Serializable
internal enum class LecturePhase { RECORDING, READY, INTERRUPTED, TRANSCRIBING, TRANSCRIBED }

@Serializable
internal data class LectureRecord(
    val id: String,
    val createdAtMs: Long,
    val phase: LecturePhase,
    val processedChunks: Int = 0,
    val transcript: List<LectureSegment> = emptyList(),
    val material: StudyMaterials? = null
)

internal data class LectureChunk(val index: Int, val file: File, val startMs: Long, val durationMs: Long)
internal data class LectureEntry(val record: LectureRecord, val chunks: List<LectureChunk>) {
    val durationMs get() = chunks.sumOf { it.durationMs }
}

/** In-memory ownership disappears with the process, not with an Activity or a stale UI refresh. */
internal class LectureLiveness {
    val recording = mutableSetOf<String>()
    val processing = mutableSetOf<String>()
}

/** Profile-private files. The epoch prevents an old writer recreating erased data. */
internal class LectureStore(private val filesDir: File, private val free: (File) -> Long = { it.usableSpace },
                            private val owners: LectureLiveness = processOwners) {
    private val root = File(filesDir, FOLDER)
    private val key = root.absolutePath
    private val epoch = synchronized(lock) { epochs[key] ?: 0L }
    private val json = Json { ignoreUnknownKeys = false }

    internal fun <T> current(block: () -> T): T = synchronized(lock) {
        if ((epochs[key] ?: 0L) != epoch) throw IOException("Lecture data was removed")
        block()
    }

    fun list(onDamaged: (Int) -> Unit = {}): List<LectureEntry> = current {
        if (!Files.exists(root.toPath(), NOFOLLOW_LINKS)) return@current emptyList()
        if (!Files.isDirectory(root.toPath(), NOFOLLOW_LINKS)) throw IOException("Invalid lecture folder")
        var damaged = 0
        val readable = root.listFiles().orEmpty()
            .filter { ID.matches(it.name) && Files.isDirectory(it.toPath(), NOFOLLOW_LINKS) }
            // A process can die between mkdir and the first saved state. Do not erase or
            // let one damaged directory hide the other recordings.
            .mapNotNull {
                try { open(it.name) } catch (_: Exception) { damaged++; null }
            }
            .sortedByDescending { it.record.createdAtMs }
        onDamaged(damaged)
        readable
    }

    fun create(now: Long = System.currentTimeMillis()): LectureRecord = current {
        ensureRoot()
        val id = UUID.randomUUID().toString().replace("-", "")
        val directory = File(root, id)
        if (!directory.mkdir()) throw IOException("Cannot create recording")
        val record = LectureRecord(id, now, LecturePhase.RECORDING)
        save(directory, record)
        owners.recording += owner(id)
        record
    }

    fun open(id: String): LectureEntry = current {
        val directory = directory(id)
        val audio = chunks(directory)
        val record = read(directory, id)
        val recovered = when {
            record.phase == LecturePhase.RECORDING && owner(id) !in owners.recording -> record.copy(phase = LecturePhase.INTERRUPTED)
            record.phase == LecturePhase.TRANSCRIBING && owner(id) !in owners.processing -> record.copy(phase = LecturePhase.INTERRUPTED)
            else -> record
        }
        if (record.processedChunks !in 0..audio.size) throw IOException("Invalid lecture checkpoint")
        if (recovered != record) save(directory, recovered)
        LectureEntry(recovered, audio)
    }

    fun appendAudio(id: String, pcm: ByteArray, length: Int = pcm.size): Unit = current {
        val directory = directory(id)
        require(read(directory, id).phase == LecturePhase.RECORDING && owner(id) in owners.recording)
        require(length in 2..LectureAudio.CHUNK_BYTES && length <= pcm.size && length % 2 == 0)
        val index = chunks(directory).size
        if (index >= LectureAudio.MAX_CHUNKS || free(directory) < LectureAudio.RESERVE_BYTES + length)
            throw LectureStorageFailure()
        val target = chunkFile(directory, index)
        if (Files.exists(target.toPath(), NOFOLLOW_LINKS)) throw IOException("Audio chunk already exists")
        SafeFileReplace.writeStream(target, durable = true) { it.write(pcm, 0, length) }
    }

    fun endRecording(id: String, interrupted: Boolean): Unit = current {
        try {
            val directory = directory(id)
            val record = read(directory, id)
            if (record.phase == LecturePhase.RECORDING)
                save(directory, record.copy(phase = if (interrupted) LecturePhase.INTERRUPTED else LecturePhase.READY))
        } finally { owners.recording.remove(owner(id)) }
    }

    fun beginTranscription(id: String): LectureEntry = current {
        val directory = directory(id)
        val record = read(directory, id)
        val audio = chunks(directory)
        require(record.phase != LecturePhase.RECORDING && audio.isNotEmpty() && record.processedChunks in 0..audio.size &&
            owner(id) !in owners.processing && owner(id) !in owners.recording)
        val next = record.copy(phase = LecturePhase.TRANSCRIBING)
        save(directory, next)
        owners.processing += owner(id)
        LectureEntry(next, audio)
    }

    /** Commit a whole chunk once; an interrupted chunk is repeated, never appended twice. */
    fun checkpoint(id: String, index: Int, segments: List<LectureSegment>): Unit = current {
        val directory = directory(id)
        val record = read(directory, id)
        val chunk = chunks(directory).getOrNull(index) ?: throw IOException("Missing audio")
        require(record.phase == LecturePhase.TRANSCRIBING && record.processedChunks == index && owner(id) in owners.processing)
        require(segments.size <= 100 && segments.all {
            it.startMs >= chunk.startMs && it.endMs >= it.startMs &&
                it.endMs <= chunk.startMs + chunk.durationMs && it.text.length in 1..2000
        } && segments.zipWithNext().all { (a, b) -> a.startMs <= b.startMs })
        val transcript = record.transcript + segments
        if (transcript.sumOf { it.text.length.toLong() } > MAX_TRANSCRIPT_CHARS)
            throw IOException("Lecture transcript exceeds limit")
        save(directory, record.copy(processedChunks = index + 1, transcript = transcript, material = null))
    }

    fun endTranscription(id: String, interrupted: Boolean): Unit = current {
        try {
            val directory = directory(id)
            val record = read(directory, id)
            if (record.phase == LecturePhase.TRANSCRIBING) {
                val completed = !interrupted && record.processedChunks == chunks(directory).size
                save(directory, record.copy(phase = if (completed) LecturePhase.TRANSCRIBED else LecturePhase.INTERRUPTED))
            }
        } finally { owners.processing.remove(owner(id)) }
    }

    fun setMaterial(id: String, update: (StudyMaterials?) -> StudyMaterials): Unit = current {
        val directory = directory(id)
        val record = read(directory, id)
        require(record.phase == LecturePhase.TRANSCRIBED)
        save(directory, record.copy(material = update(record.material)))
    }

    fun delete(id: String): Unit = current {
        val directory = directory(id)
        val record = read(directory, id)
        require(record.phase != LecturePhase.RECORDING && record.phase != LecturePhase.TRANSCRIBING)
        LocalDataCleanup.deleteTree(directory)
    }

    fun modelFile(createFolder: Boolean = false): File = current {
        if (createFolder) ensureRoot()
        if (Files.exists(root.toPath(), NOFOLLOW_LINKS) && !Files.isDirectory(root.toPath(), NOFOLLOW_LINKS))
            throw IOException("Invalid lecture folder")
        File(root, MODEL_FILE).also { file ->
            if (Files.exists(file.toPath(), NOFOLLOW_LINKS) && !Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS))
                throw IOException("Invalid speech model location")
        }
    }

    private fun ensureRoot() {
        if (!Files.exists(root.toPath(), NOFOLLOW_LINKS) && !root.mkdir()) throw IOException("Cannot create lecture folder")
        if (!Files.isDirectory(root.toPath(), NOFOLLOW_LINKS)) throw IOException("Invalid lecture folder")
    }

    private fun directory(id: String): File {
        require(ID.matches(id))
        if (!Files.isDirectory(root.toPath(), NOFOLLOW_LINKS)) throw IOException("Missing lecture folder")
        return File(root, id).also { if (!Files.isDirectory(it.toPath(), NOFOLLOW_LINKS)) throw IOException("Missing recording") }
    }

    private fun chunkFile(directory: File, index: Int) = File(directory, String.format(Locale.ROOT, "%04d.pcm", index))
    private fun owner(id: String) = "$key/$id"

    private fun chunks(directory: File): List<LectureChunk> {
        val files = directory.listFiles().orEmpty().filter { CHUNK.matches(it.name) }.sortedBy { it.name }
        if (files.size > LectureAudio.MAX_CHUNKS) throw IOException("Too many audio chunks")
        var start = 0L
        return files.mapIndexed { index, file ->
            if (file != chunkFile(directory, index) || !Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS))
                throw IOException("Invalid lecture audio")
            val bytes = file.length()
            if (bytes !in 2L..LectureAudio.CHUNK_BYTES.toLong() || bytes % 2L != 0L)
                throw IOException("Incomplete lecture audio")
            val duration = LectureAudio.duration(bytes)
            LectureChunk(index, file, start, duration).also { start += duration }
        }
    }

    private fun read(directory: File, id: String): LectureRecord {
        val file = File(directory, STATE)
        if (!Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) || file.length() > MAX_STATE_BYTES)
            throw IOException("Missing lecture checkpoint")
        return json.decodeFromString<LectureRecord>(file.readText()).also { require(it.id == id) }
    }

    private fun save(directory: File, record: LectureRecord) {
        val state = File(directory, STATE)
        if (Files.exists(state.toPath(), NOFOLLOW_LINKS) && !Files.isRegularFile(state.toPath(), NOFOLLOW_LINKS))
            throw IOException("Invalid lecture checkpoint")
        SafeFileReplace.writeStream(state, durable = true) { it.write(json.encodeToString(LectureRecord.serializer(), record).toByteArray(Charsets.UTF_8)) }
    }

    companion object {
        const val FOLDER = "lecture"
        const val MODEL_FILE = "speech-model.bin"
        private const val STATE = "lecture.json"
        private const val MAX_TRANSCRIPT_CHARS = 2_000_000L
        private const val MAX_STATE_BYTES = 16_000_000L
        private val ID = Regex("[a-f0-9]{32}")
        private val CHUNK = Regex("[0-9]{4}\\.pcm")
        private val lock = Any()
        private val epochs = mutableMapOf<String, Long>()
        private val processOwners = LectureLiveness()

        /** Stop and invalidate first, including download and transcription writers. */
        fun wipe(filesDir: File) {
            LectureRecording.cancelFor(filesDir)
            LectureWork.cancelFor(filesDir)
            synchronized(lock) {
                val root = File(filesDir, FOLDER)
                epochs[root.absolutePath] = (epochs[root.absolutePath] ?: 0L) + 1L
                processOwners.recording.removeAll { it.startsWith(root.absolutePath + "/") }
                processOwners.processing.removeAll { it.startsWith(root.absolutePath + "/") }
                LocalDataCleanup.deleteTree(root)
            }
        }
    }
}

internal class LectureStorageFailure : IOException("Not enough recording space")
