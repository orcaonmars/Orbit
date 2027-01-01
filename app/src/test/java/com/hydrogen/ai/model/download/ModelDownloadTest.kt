package com.hydrogen.ai.model.download

import com.hydrogen.ai.model.offline.ModelStore
import com.hydrogen.ai.model.offline.PhoneModelFileUse
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class ModelDownloadTest {
    private val root = Files.createTempDirectory("hub-install").toFile()
    private val store = ModelStore(root)
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val id = UUID.randomUUID().toString()
    private val model = weights("llama")
    private val projector = weights("clip")
    private val primary = ref(model, "folder/model-Q8_0.gguf")
    private val addOn = ref(projector, "mmproj-F16.gguf")
    private val selected = ModelDownload(primary, "apache-2.0", addOn)
    private val requests = CopyOnWriteArrayList<String>()
    private val cleared = mutableListOf<String>()

    private fun weights(architecture: String): ByteArray {
        val bytes = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
        fun field(text: String) { bytes.putLong(text.length.toLong()).put(text.toByteArray()) }
        bytes.put("GGUF".toByteArray()).putInt(3).putLong(1).putLong(2)
        field("general.architecture")
        bytes.putInt(8)
        field(architecture)
        field("general.file_type")
        bytes.putInt(4).putInt(15)
        field("embedding")
        bytes.putInt(1).putLong(8).putInt(0).putLong(0)
        return bytes.array()
    }

    private fun ref(bytes: ByteArray, path: String) = ModelFileRef(
        "demo/Tiny", "d".repeat(40), path, bytes.size.toLong(),
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    )

    private fun serve(main: ByteArray = model, extra: ByteArray = projector) {
        server.createContext("/") { exchange ->
            exchange.use {
                val path = it.requestURI.path
                requests.add(path)
                val body = if (path.endsWith(addOn.path)) extra else main
                val start = it.requestHeaders.getFirst("Range")?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
                if (start > 0) it.responseHeaders.add("Content-Range", "bytes $start-${body.lastIndex}/${body.size}")
                it.sendResponseHeaders(if (start > 0) 206 else 200, (body.size - start).toLong())
                it.responseBody.write(body, start, body.size - start)
            }
        }
        server.start()
    }

    private fun run(plan: ModelDownload = selected, active: () -> Unit = {}) {
        val transfer = VerifiedModelTransfer(plan.staging(root), space = { Long.MAX_VALUE }) {
            URL("http://127.0.0.1:${server.address.port}${it.path}").openConnection() as HttpURLConnection
        }
        plan.install(root, id, transfer, active) { cleared.add(it) }
    }

    @After fun close() {
        server.stop(0)
        root.deleteRecursively()
    }

    @Test fun verifiedPairPublishesOnceWithHeaderPrecisionAndCanBeRemoved() {
        serve()
        selected.approve(root, id)
        File(selected.staging(root), "${primary.sha256}.part").writeBytes(model.copyOf(45))
        assertTrue(store.available().isEmpty())
        run()
        val entry = ModelStore(root).available().single()
        assertEquals(listOf(primary.url.path, addOn.url.path), requests)
        assertEquals(primary.repo, entry.repo)
        assertEquals(primary.path, entry.file)
        assertEquals("Q4_K_M", entry.quant)
        assertEquals(8L, entry.parameters)
        assertEquals("apache-2.0", entry.licence)
        assertEquals(listOf(primary.sha256), cleared)
        val weight = requireNotNull(store.resolve(entry.sha256))
        val vision = File(weight.parentFile, requireNotNull(entry.visionFile))
        assertArrayEquals(model, weight.readBytes())
        assertArrayEquals(projector, vision.readBytes())
        assertTrue(store.remove(entry))
        assertFalse(weight.exists())
        assertFalse(vision.exists())
        assertTrue(ModelStore(root).list().isEmpty())
    }

    @Test fun removingDownloadedWeightsProtectsActiveLoadsAndSharedProjectors() {
        serve()
        selected.approve(root, id)
        run()
        val first = store.available().single()
        val weight = requireNotNull(store.resolve(first.sha256))
        val vision = File(weight.parentFile, requireNotNull(first.visionFile))
        val otherBytes = model.copyOf().apply { this[lastIndex] = 1 }
        val other = ref(otherBytes, "second.gguf")
        val second = first.copy(file = other.path, sha256 = other.sha256)
        File(weight.parentFile, "${other.sha256}.gguf").writeBytes(otherBytes)
        store.put(second)
        val removed = mutableListOf<String>()

        requireNotNull(PhoneModelFileUse.claim(first.sha256)).use {
            assertThrows(IOException::class.java) { store.remove(first) { removed.add(it) } }
            assertTrue(removed.isEmpty())
            assertArrayEquals(model, weight.readBytes())
            assertArrayEquals(projector, vision.readBytes())
            assertEquals(2, store.available().size)
        }

        assertTrue(store.remove(first) { removed.add(it) })
        assertEquals(listOf(first.sha256), removed)
        assertFalse(weight.exists())
        assertArrayEquals(projector, vision.readBytes())
        assertEquals(listOf(second), store.available())

        assertTrue(store.remove(second) { removed.add(it) })
        assertEquals(listOf(first.sha256, second.sha256), removed)
        assertFalse(vision.exists())
        assertTrue(store.available().isEmpty())
    }

    @Test fun theWorkerReservesBothFilesButCountsBytesAlreadyOnDisk() {
        selected.approve(root, id)
        val dir = selected.staging(root)
        val space = diskMargin(selected.bytes) + selected.bytes - 1
        val transfer = VerifiedModelTransfer(dir, space = { space }) {
            URL("http://127.0.0.1:${server.address.port}${it.path}").openConnection() as HttpURLConnection
        }
        serve()
        assertThrows(NotEnoughDisk::class.java) { selected.install(root, id, transfer, {}, {}) }
        assertTrue(requests.isEmpty())
        assertTrue(store.available().isEmpty())
        File(dir, "${addOn.sha256}.part").writeBytes(projector.copyOf(1))
        selected.install(root, id, transfer, {}, {})
        assertEquals(listOf(primary.url.path, addOn.url.path), requests)
        assertEquals(primary.sha256, store.available().single().sha256)
    }

    @Test fun aFinishedFirstFileCountsAsProgressForTheWorker() {
        val both = listOf(primary, addOn)
        fun saved() = PhoneDownloadWorker.savedBytes(root, both)
        assertEquals(0L, saved())
        File(root, "${primary.sha256}.part").writeBytes(model.copyOf(100))
        assertEquals(100L, saved())
        File(root, "${primary.sha256}.part").delete()
        File(root, "${primary.sha256}.gguf").writeBytes(model)
        assertEquals(primary.size, saved())
        File(root, "${addOn.sha256}.part").writeBytes(projector.copyOf(7))
        assertEquals(primary.size + 7, saved())
    }

    @Test fun aBadAddOnNeverPublishesTheMainFile() {
        serve(extra = ByteArray(projector.size))
        selected.approve(root, id)
        assertThrows(InvalidTransfer::class.java) { run() }
        assertEquals(2, requests.size)
        assertTrue(store.list().isEmpty())
        assertTrue(cleared.isEmpty())
        assertFalse(File(selected.staging(root), "${addOn.sha256}.part").exists())
    }

    @Test fun aMatchingHashDoesNotMakeAnUnsupportedHeaderLoadable() {
        val unsupported = weights("unsupported")
        val bad = ModelDownload(ref(unsupported, "bad.gguf"), null)
        serve(unsupported)
        bad.approve(root, id)
        assertThrows(InvalidTransfer::class.java) { run(bad) }
        assertTrue(store.available().isEmpty())
        assertTrue(cleared.isEmpty())
    }

    @Test fun changingRepositoryOrRevisionForAnAddOnIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { selected.copy(vision = addOn.copy(repo = "other/model")) }
        assertThrows(IllegalArgumentException::class.java) { selected.copy(vision = addOn.copy(revision = "f".repeat(40))) }
        assertThrows(IllegalArgumentException::class.java) { selected.copy(vision = primary) }
    }

    @Test fun clearingDataInvalidatesAQueuedDownloadBeforeAnyRequest() {
        serve()
        selected.approve(root, id)
        ModelStore.deleteAll(root)
        assertThrows(InvalidTransfer::class.java) { run() }
        assertTrue(requests.isEmpty())
        assertTrue(store.list().isEmpty())
    }

    @Test fun cancellationAfterTransferLeavesNoPickerChoiceAndResumesWithoutFetchingAgain() {
        serve()
        selected.approve(root, id)
        val ready = File(selected.staging(root), "${addOn.sha256}.gguf")
        assertThrows(CancellationException::class.java) {
            run { if (ready.isFile) throw CancellationException() }
        }
        assertTrue(store.list().isEmpty())
        assertTrue(cleared.isEmpty())
        run()
        assertEquals(2, requests.size)
        assertEquals(primary.sha256, store.available().single().sha256)
    }

    @Test fun anActiveLoadKeepsItsReceiptAndPreventsReplacement() {
        serve()
        selected.approve(root, id)
        requireNotNull(PhoneModelFileUse.claim(primary.sha256)).use {
            assertThrows(IOException::class.java) { run() }
        }
        assertTrue(store.list().isEmpty())
        assertTrue(cleared.isEmpty())
        run()
        assertEquals(listOf(primary.sha256), cleared)
    }
}
