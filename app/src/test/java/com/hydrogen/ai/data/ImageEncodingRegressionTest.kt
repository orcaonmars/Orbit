package com.hydrogen.ai.data

import java.io.File
import java.io.IOException
import java.net.URI
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ImageEncodingRegressionTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    @Test
    fun compressToJpegBytesReturnsNullWhenCompressFailsEvenWithPartialBytes() {
        val result = AndroidImageCodec.compressToJpegBytes { out ->
            out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
            false
        }
        assertNull(result)
    }

    @Test
    fun compressToJpegBytesReturnsNullWhenCompressProducesEmptyOutput() {
        val result = AndroidImageCodec.compressToJpegBytes { true }
        assertNull(result)
    }

    @Test
    fun compressToJpegBytesReturnsBytesWhenCompressSucceeds() {
        val expected = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())
        val result = AndroidImageCodec.compressToJpegBytes { out ->
            out.write(expected)
            true
        }
        assertArrayEquals(expected, result)
    }

    @Test
    fun writeSheetAttachmentReturnsNullAndCreatesNoFileOnFailedOrEmptyEncoding() {
        val outDir = File(tempDir.root, "sheets")
        assertNull(writeSheetAttachment(outDir, "orbit_grid_", 1, 2, encode = { null }))
        assertNull(writeSheetAttachment(outDir, "orbit_grid_", 1, 2, encode = { ByteArray(0) }))
        assertTrue(outDir.listFiles().isNullOrEmpty())
    }

    @Test
    fun writeSheetAttachmentDeletesPartiallyWrittenFileOnWriteFailure() {
        val outDir = File(tempDir.root, "sheets")
        var thrown: IOException? = null
        try {
            writeSheetAttachment(
                outDir = outDir,
                prefix = "orbit_grid_",
                firstNumber = 1,
                itemCount = 2,
                encode = { byteArrayOf(1, 2, 3, 4) },
                writeFile = { file, bytes ->
                    file.writeBytes(bytes.copyOf(2))
                    throw IOException("disk full")
                }
            )
        } catch (e: IOException) {
            thrown = e
        }
        assertNotNull(thrown)
        assertTrue(outDir.listFiles().isNullOrEmpty())
    }

    @Test
    fun writeSheetAttachmentWritesValidSheetAndReturnsManifestItem() {
        val outDir = File(tempDir.root, "sheets")
        val payload = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02)
        val item = writeSheetAttachment(outDir, "orbit_grid_", 2, 3, encode = { payload })

        assertNotNull(item)
        item!!
        assertEquals("Photos 2 to 4", item.displayName)
        assertEquals("image/jpeg", item.mimeType)
        assertEquals(payload.size.toLong(), item.sizeBytes)
        val writtenFile = File(URI.create(item.localUri))
        assertTrue(writtenFile.exists())
        assertArrayEquals(payload, writtenFile.readBytes())
    }

    @Test fun stopAsTheGridIsReturnedRemovesTheUnclaimedFile() = runTest {
        val dir = tempDir.newFolder()
        val io = StandardTestDispatcher(testScheduler)
        val job = launch {
            val request = this
            composeOwnedGrid(io, { File(URI.create(it.localUri)).delete() }) {
                val written = writeSheetAttachment(dir, "orbit_grid_", 1, 2, { byteArrayOf(1, 2) })
                assertNotNull(written)
                request.coroutineContext[kotlinx.coroutines.Job]!!.cancel()
                written
            }
            error("A cancelled grid was delivered")
        }
        job.join()
        assertTrue(job.isCancelled)
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }
}
