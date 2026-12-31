package com.hydrogen.ai.model.offline

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class LocalFileImportTest {
    private val dir = Files.createTempDirectory("local-import-").toFile()
    private val importer = LocalFileImport(dir) { Long.MAX_VALUE }
    @After fun close() { dir.deleteRecursively() }

    private fun weights(arch: String = "llama", version: Int = 3, dimensions: LongArray = longArrayOf(4)): ByteArray {
        val b = ByteArrayOutputStream()
        fun int(i: Int) { b.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(i).array()) }
        fun long(v: Long) { b.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array()) }
        fun str(s: String) { val raw = s.toByteArray(); long(raw.size.toLong()); b.write(raw) }
        b.write("GGUF".toByteArray()); int(version); long(1);long(1)
        str("general.architecture"); int(8);str(arch)
        str("test.weight");int(dimensions.size); dimensions.forEach { long(it) }; int(0); long(0)
        while (b.size() % 32 != 0) b.write(0)
        repeat(16) { b.write(it) }
        return b.toByteArray()
    }
    private fun import(data: ByteArray, size: Long? = data.size.toLong()) =
        importer.importFile("Local model.gguf",size,{ data.inputStream() })
    private fun noLeftovers() {
        assertTrue(ModelStore(dir).list().isEmpty())
        assertTrue(File(dir,ModelStore.FOLDER).listFiles().orEmpty().isEmpty())
    }

    @Test fun reimportClearsOnlyTheVerifiedDigestReceipt() {
        val data = weights()
        val record = import(data)
        val other = "a5".repeat(32)
        val receipts = mutableSetOf(record.sha256, other, "nano_diagnostics_consent_v1")
        val chosen = LocalFileImport(dir, clearLoadMarker = { receipts.remove(it) }) { Long.MAX_VALUE }
        assertThrows(IOException::class.java) {
            chosen.importFile("Local model.gguf", data.size.toLong(), { data.copyOf(20).inputStream() })
        }
        assertTrue(receipts.contains(record.sha256))
        requireNotNull(PhoneModelFileUse.claim(record.sha256)).use {
            assertThrows(IOException::class.java) {
                chosen.importFile("Same bytes.gguf", null, { data.inputStream() })
            }
            assertTrue(receipts.contains(record.sha256))
        }
        val restored = chosen.importFile("Same bytes.gguf", null, { data.inputStream() })
        assertEquals(record.sha256, restored.sha256)
        assertArrayEquals(data, ModelStore(dir).resolve(record.sha256)!!.readBytes())
        assertEquals(setOf(other, "nano_diagnostics_consent_v1"), receipts)
    }

    @Test fun stagesAndVerifiesOneStreamWithUnknownLength() {
        val bytes = weights()
        val record = import(bytes,null)
        assertEquals(4L,record.parameters); assertEquals("",record.repo)
        assertArrayEquals(bytes,ModelStore(dir).resolve(record.sha256)!!.readBytes())
        assertEquals("Local model.gguf",ModelStore(dir).list().single().file)
        assertTrue(File(dir,ModelStore.FOLDER).list()!!.none { it.endsWith(".part") })
    }
    @Test fun duplicatesDoNotAddAnIndexEntry() {
        val first = import(weights()); assertEquals(first,import(weights()))
        assertEquals(1,ModelStore(dir).list().size)
    }
    @Test fun invalidMagicVersionAndArchitectureAreRejectedBeforeRegistration() {
        for (data in listOf( "not GGUF".toByteArray(), weights(version=7), weights("vision-only"),weights().copyOf(28))) {
            assertThrows(IOException::class.java) { import(data) }; noLeftovers()
        }
    }
    @Test fun wrongLengthOrHostileTensorShapeLeavesNoBytes() {
        val data = weights()
        assertThrows(IOException::class.java) { import(data,1) }; noLeftovers()
        assertThrows(IOException::class.java) { import(weights(dimensions=longArrayOf(Long.MAX_VALUE,2))) }; noLeftovers()
    }
    @Test fun lowSpaceStopsBeforeOpeningTheDocument() {
        assertThrows(IOException::class.java) {
            LocalFileImport(dir) { 900_000_000 }.importFile("a.gguf",40,{ error("must not open") })
        }
        noLeftovers()
    }
    @Test fun cancellationOrUnsafeNameDoesNotLeavePartialData() {
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            importer.importFile("a.gguf",null,{ weights().inputStream() }) { throw java.util.concurrent.CancellationException() }
        }; noLeftovers()
        assertThrows(IOException::class.java) { importer.importFile("../bad.gguf",null,{ error("must not open") }) }; noLeftovers()
    }
}
