package com.hydrogen.ai.lecture

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.io.IOException

class LecturePipelineTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun recordingStoresOnlyBoundedLittleEndianChunksAndKeepsTheFinalTail() {
        val store = LectureStore(temp.newFolder())
        val recording = store.create(123L)
        var samples = 0
        var closed = false
        val target = LectureAudio.RATE * LectureAudio.CHUNK_SECONDS + 3200
        val source = object : LecturePcmSource {
            override fun read(buffer: ShortArray): Int {
                val count = minOf(buffer.size, target - samples)
                for (i in 0 until count) buffer[i] = 0x1234.toShort()
                samples += count
                return count
            }
            override fun stop() {}
            override fun close() { closed = true }
        }
        LectureCapture.record(source, store, recording.id, { samples == target }, { true }) {}
        val entry = store.open(recording.id)
        assertTrue(closed)
        assertEquals(LecturePhase.READY, entry.record.phase)
        assertEquals(listOf(960_000L, 6_400L), entry.chunks.map { it.file.length() })
        assertEquals(listOf(0L, 30_000L), entry.chunks.map { it.startMs })
        assertEquals(30_200L, entry.durationMs)
        assertArrayEquals(byteArrayOf(0x34, 0x12), entry.chunks.first().file.inputStream().use { it.readNBytes(2) })
    }

    @Test fun processRestartWithoutStopKeepsFinalizedAudioButDoesNotRestartTheMicrophone() {
        val root = temp.newFolder()
        val first = LectureStore(root, owners = LectureLiveness())
        val id = first.create(10L).id
        first.appendAudio(id, ByteArray(3200))
        // A new screen in the same process cannot mark an active recording interrupted.
        assertEquals(LecturePhase.RECORDING, first.list().single().record.phase)
        val recovered = LectureStore(root, owners = LectureLiveness()).list().single()
        assertEquals(LecturePhase.INTERRUPTED, recovered.record.phase)
        assertEquals(100L, recovered.durationMs)
        assertEquals(0, recovered.record.processedChunks)
    }

    @Test fun lowDiskNeverWritesUnfinishedAudioAndOldWritersCannotRecreateDeletedProfile() {
        val root = temp.newFolder()
        val anotherRoot = temp.newFolder()
        val first = LectureStore(root, free = { 0 })
        val another = LectureStore(anotherRoot)
        val id = first.create().id
        another.create()
        assertTrue(runCatching { first.appendAudio(id, ByteArray(3200)) }.exceptionOrNull() is LectureStorageFailure)
        assertTrue(first.open(id).chunks.isEmpty())
        LectureStore.wipe(root)
        assertTrue(runCatching { first.create() }.isFailure)
        assertTrue(LectureStore(root).list().isEmpty())
        assertFalse(LectureStore(root).modelFile().exists())
        assertEquals(1, another.list().size)
        assertFalse(File(root, LectureStore.FOLDER).exists())
    }

    @Test fun namedProfileTokenCannotBeStoppedByAnotherProfileAndMismatchReleasesReservation() {
        val named = temp.newFolder("named")
        val other = temp.newFolder("other")
        val token = requireNotNull(LectureRecording.reserve(named))
        try {
            assertEquals(token, LectureRecording.acceptsToken(token, named))
            LectureRecording.cancelFor(other)
            assertFalse(LectureRecording.stopping(token))
            assertEquals(null, LectureRecording.acceptsToken("wrong-token", other))
            assertTrue(LectureRecording.state.value.active)
            assertEquals(null, LectureRecording.acceptsToken(token, other))
            assertFalse(LectureRecording.state.value.active)
            val next = requireNotNull(LectureRecording.reserve(named))
            LectureRecording.finish(next, null)
        } finally { LectureRecording.finish(token, null) }
    }

    @Test fun stoppingKeepsTheOldLeaseReservedUntilTeardownAndAStaleStopCannotAffectItsSuccessor() {
        val root = temp.newFolder()
        val old = requireNotNull(LectureRecording.reserve(root))
        val oldStops = intArrayOf(0)
        val newStops = intArrayOf(0)
        fun source(stops: IntArray) = object : LecturePcmSource {
            override fun read(samples: ShortArray) = 0
            override fun stop() { stops[0]++ }
            override fun close() {}
        }
        try {
            assertTrue(LectureRecording.attach(old, source(oldStops)))
            LectureRecording.stop(old)
            assertEquals(1, oldStops[0])
            assertEquals(null, LectureRecording.reserve(root))
            LectureRecording.finish(old, null)
            val next = requireNotNull(LectureRecording.reserve(root))
            try {
                assertTrue(LectureRecording.attach(next, source(newStops)))
                LectureRecording.stop(old)
                LectureRecording.finish(old, null)
                assertFalse(LectureRecording.stopping(next))
                assertEquals(0, newStops[0])
            } finally { LectureRecording.finish(next, null) }
        } finally { LectureRecording.finish(old, null) }
    }

    @Test fun aSeparateStoreRefreshCannotInterruptLiveRecordingOrTranscription() {
        val root = temp.newFolder()
        val first = LectureStore(root)
        val screen = LectureStore(root)
        val id = first.create().id
        assertEquals(LecturePhase.RECORDING, screen.list().single().record.phase)
        first.appendAudio(id, ByteArray(3200))
        first.endRecording(id, false)
        first.beginTranscription(id)
        assertEquals(LecturePhase.TRANSCRIBING, screen.list().single().record.phase)
        assertTrue(runCatching { screen.beginTranscription(id) }.isFailure)
        first.checkpoint(id, 0, listOf(LectureSegment(0, 100, "A fact")))
        first.endTranscription(id, false)
        assertEquals(LecturePhase.TRANSCRIBED, screen.list().single().record.phase)
    }

    @Test fun damagedRecordingIsReportedWithoutHidingOrDeletingAnIntactLecture() {
        val root = temp.newFolder()
        val store = LectureStore(root)
        val id = store.create().id
        store.appendAudio(id, ByteArray(3200))
        store.endRecording(id, false)
        val orphan = File(File(root, LectureStore.FOLDER), "a".repeat(32)).apply { mkdir() }
        val preserved = File(orphan, "0000.pcm").apply { writeBytes(byteArrayOf(42, 43)) }
        var damaged = 0
        assertEquals(listOf(id), store.list { damaged = it }.map { it.record.id })
        assertEquals(1, damaged)
        assertArrayEquals(byteArrayOf(42, 43), preserved.readBytes())
    }

    @Test fun aProfileWipeCancelsOnlyItsOwnOfflineWork() {
        val root = temp.newFolder()
        val other = temp.newFolder()
        val first = kotlinx.coroutines.Job()
        val second = kotlinx.coroutines.Job()
        LectureWork.track(root, first)
        LectureWork.track(other, second)
        try {
            LectureStore.wipe(root)
            assertTrue(first.isCancelled)
            assertFalse(second.isCancelled)
        } finally { second.cancel() }
    }

    @Test fun failedTranscriptionResumesOnlyUnfinishedAudioAndPersistsStudyEdits() = runBlocking {
        val root = temp.newFolder()
        val store = LectureStore(root)
        val id = store.create().id
        repeat(2) { store.appendAudio(id, ByteArray(3200)) }
        store.endRecording(id, false)
        val called = mutableListOf<Int>()
        fun engine(fail: Boolean) = object : LectureSpeechEngine {
            override suspend fun load(model: File) {}
            override suspend fun transcribe(chunk: LectureChunk): List<LectureSegment> {
                called += chunk.index
                if (fail && chunk.index == 1) throw IOException("Interrupted")
                return listOf(LectureSegment(chunk.startMs, chunk.startMs + chunk.durationMs, "Plant cells have chloroplasts."))
            }
            override fun close() {}
        }
        assertTrue(runCatching {
            LectureTranscriber.run(store, id, File(root, "fake"), { engine(true) }) { _, _ -> }
        }.isFailure)
        val interrupted = LectureStore(root).open(id)
        assertEquals(LecturePhase.INTERRUPTED, interrupted.record.phase)
        assertEquals(1, interrupted.record.processedChunks)
        LectureTranscriber.run(store, id, File(root, "fake"), { engine(false) }) { _, _ -> }
        val result = store.open(id).record
        assertEquals(listOf(0, 1, 1), called)
        assertEquals(LecturePhase.TRANSCRIBED, result.phase)
        assertEquals(listOf(0L, 100L), result.transcript.map { it.startMs })
        store.setMaterial(id) { StudyMaterial.generate(result.transcript) }
        store.setMaterial(id) { requireNotNull(it).copy(notes = listOf(LectureNote(0, "Edited note"))) }
        assertEquals("Edited note", LectureStore(root).open(id).record.material?.notes?.single()?.text)
    }

    @Test fun modelTransferChecksLengthAndDigestAndTrustsNoArbitraryRedirectHost() {
        val raw = "fictional speech model".toByteArray()
        val digest = MessageDigest.getInstance("SHA-256").digest(raw).joinToString("") { "%02x".format(it) }
        val output = ByteArrayOutputStream()
        assertEquals(raw.size.toLong(), LectureSpeechModel.copyVerified(ByteArrayInputStream(raw), output, raw.size.toLong(), digest) {})
        assertArrayEquals(raw, output.toByteArray())
        listOf(raw.size.toLong() - 1 to digest, raw.size.toLong() + 1 to digest, raw.size.toLong() to "0".repeat(64))
            .forEach { (size, hash) ->
                assertTrue(runCatching { LectureSpeechModel.copyVerified(ByteArrayInputStream(raw), ByteArrayOutputStream(), size, hash) {} }.isFailure)
            }
        assertTrue(LectureSpeechModel.modelHost("cas-bridge.xethub.hf.co"))
        assertFalse(LectureSpeechModel.modelHost("hf.co.example.com"))
        assertFalse(LectureSpeechModel.modelHost("fake-huggingface.co"))
    }
}
