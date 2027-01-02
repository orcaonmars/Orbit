package com.hydrogen.ai.data

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream

/**
 * Notes from parts of a large photo set that were read (and paid for) before the answer arrived, so closing Pagoda
 * midway doesn't mean paying for them again. Kept on this phone only until the question is answered or its chat is
 * deleted. A failure here never stops a send: the part is simply read again.
 */
interface PhotoNotesStore {
    suspend fun find(key: String): String?
    suspend fun keep(chatId: String, questionId: String, key: String, notes: String)
    suspend fun forgetQuestion(chatId: String, questionId: String)
    suspend fun forgetChat(chatId: String)
    /** Throws when the notes could not be removed (Delete all data reports it). */
    suspend fun clearForPrivacy()
}

@Serializable
private data class StoredPhotoNotes(val chatId: String, val questionId: String, val key: String, val notes: String)

@Serializable
private data class PhotoNotesEnvelope(val schemaVersion: Int = 1, val notes: List<StoredPhotoNotes> = emptyList())

class FilePhotoNotesStore(
    dir: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : PhotoNotesStore {
    private val file = File(dir, "orbit_photo_notes.json")
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var loaded: List<StoredPhotoNotes>? = null

    override suspend fun find(key: String): String? =
        quietly { read().firstOrNull { it.key == key }?.notes }

    override suspend fun keep(chatId: String, questionId: String, key: String, notes: String) {
        quietly {
            val next = StoredPhotoNotes(chatId, questionId, key, notes)
            write((read().filterNot { it.key == key } + next).takeLast(MAX_NOTES))
        }
    }

    override suspend fun forgetQuestion(chatId: String, questionId: String) {
        quietly { drop { it.chatId == chatId && it.questionId == questionId } }
    }

    override suspend fun forgetChat(chatId: String) {
        quietly { drop { it.chatId == chatId } }
    }

    override suspend fun clearForPrivacy() = mutex.withLock {
        withContext(ioDispatcher) {
            loaded = emptyList()
            SafeFileReplace.deleteSnapshot(file)
        }
    }

    private fun drop(which: (StoredPhotoNotes) -> Boolean) {
        val current = read()
        val left = current.filterNot(which)
        if (left.size != current.size) write(left)
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun read(): List<StoredPhotoNotes> = loaded ?: run {
        // Unreadable notes only cost a repeated read, so they are ignored rather than reported.
        val stored = if (!file.isFile || file.length() > MAX_FILE_BYTES) emptyList() else runCatching {
            file.inputStream().buffered().use { json.decodeFromStream<PhotoNotesEnvelope>(it) }.notes
        }.getOrDefault(emptyList())
        stored.also { loaded = it }
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun write(notes: List<StoredPhotoNotes>) {
        if (notes.isEmpty()) SafeFileReplace.deleteSnapshot(file)
        else SafeFileReplace.writeStream(file, durable = true) { json.encodeToStream(PhotoNotesEnvelope(notes = notes), it) }
        loaded = notes
    }

    private suspend fun <T> quietly(block: () -> T): T? = mutex.withLock {
        withContext(ioDispatcher) {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
    }

    private companion object {
        /** The same number of parts the reader remembers while Pagoda is open. */
        const val MAX_NOTES = 128
        const val MAX_FILE_BYTES = 8L * 1024 * 1024
    }
}
