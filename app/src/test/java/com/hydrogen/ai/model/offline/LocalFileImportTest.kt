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

    private fun weights(arch: String = "llama", version: Int = 3, dimensions: LongArray = longArrayOf(4),
                        fileTypes: List<Long?> = emptyList(), tensorType: Int = 0, tensorBytes: Int = 16,
                        order: ByteOrder = ByteOrder.LITTLE_ENDIAN): ByteArray {
        val b = ByteArrayOutputStream()
        fun int(i: Int) { b.write(ByteBuffer.allocate(4).order(order).putInt(i).array()) }
        fun long(v: Long) { b.write(ByteBuffer.allocate(8).order(order).putLong(v).array()) }
        fun str(s: String) { val raw = s.toByteArray(); long(raw.size.toLong()); b.write(raw) }
        b.write("GGUF".toByteArray()); int(version); long(1);long(1L + fileTypes.size)
        str("general.architecture"); int(8);str(arch)
        for (declared in fileTypes) {
            str("general.file_type")
            if (declared == null) { int(8); str("Q8_0") } // Incorrect value type: never read as a quantization id.
            else { int(4); int(declared.toInt()) }
        }
        str("test.weight");int(dimensions.size); dimensions.forEach { long(it) }; int(tensorType); long(0)
        while (b.size() % 32 != 0) b.write(0)
        repeat(tensorBytes) { b.write(it) }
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
        assertEquals("unknown", record.quant)
        assertTrue(File(dir,ModelStore.FOLDER).list()!!.none { it.endsWith(".part") })
    }
    @Test fun declaredFileTypeSurvivesImportWithRealTypeMetadataNotTheFileName() {
        for (order in listOf(ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN)) {
            val f32 = weights(fileTypes = listOf(0L), order = order)
            val q4 = weights(dimensions = longArrayOf(256), fileTypes = listOf(15L),
                tensorType = 12, tensorBytes = 144, order = order)
            val q8 = weights(dimensions = longArrayOf(32), fileTypes = listOf(7L),
                tensorType = 8, tensorBytes = 34, order = order)
            for ((data, expected) in listOf(f32 to "F32", q4 to "Q4_K_M", q8 to "Q8_0")) {
                // The file name intentionally disagrees with the declared precision.
                val record = importer.importFile("claims-F16.gguf", data.size.toLong(), { data.inputStream() })
                assertEquals(expected, record.quant)
                assertEquals(expected, ModelStore(dir).list().single { it.sha256 == record.sha256 }.quant)
            }
        }
    }

    @Test fun missingUnsupportedWrongTypeAndDuplicatePrecisionRemainUnknownRegardlessOfName() {
        for (fileTypes in listOf(emptyList(), listOf(5L), listOf(1024L), listOf(0xffffffffL),
            listOf(null), listOf(0L, 0L), listOf(null, 0L), listOf(0L, null, 7L))) {
            val bytes = weights(fileTypes = fileTypes)
            val record = importer.importFile("claims-Q4_K_M.gguf", bytes.size.toLong(), { bytes.inputStream() })
            assertEquals("unknown", record.quant)
            assertEquals("unknown", ModelStore(dir).list().single { it.sha256 == record.sha256 }.quant)
        }
    }

    @Test fun reimportRepairsOnlyMissingPrecisionWithoutLosingOtherRecordedFacts() {
        val bytes = weights(fileTypes = listOf(0L))
        val record = import(bytes)
        val former = record.copy(quant = "unknown", licence = "Retained", measuredSpeed = 4.5)
        ModelStore(dir).put(former)
        assertEquals("F32", import(bytes).quant)
        assertEquals(former.copy(quant = "F32"), ModelStore(dir).list().single())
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
