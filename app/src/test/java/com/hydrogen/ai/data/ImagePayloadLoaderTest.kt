package com.hydrogen.ai.data

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImagePayloadLoaderTest {

    private val base64: (ByteArray) -> String = { Base64.getEncoder().encodeToString(it) }

    @Test
    fun corruptBytesWithImageMimeReturnMissingOrUnreadable() {
        var reencodeCalled = false
        val result = prepareImagePayload(
            rawData = "not-a-valid-jpeg".toByteArray(),
            rawMimeType = "image/jpeg",
            width = 0,
            height = 0,
            needsReencode = { true },
            reencodeToJpeg = {
                reencodeCalled = true
                null
            },
            encodeBase64 = base64
        )

        assertTrue(result is ImageLoadResult.MissingOrUnreadable)
        assertFalse(reencodeCalled)
    }

    @Test
    fun negativeOrZeroDimensionReturnsMissingOrUnreadable() {
        val result = prepareImagePayload(
            rawData = byteArrayOf(1, 2, 3),
            rawMimeType = "image/png",
            width = -1,
            height = 100,
            needsReencode = { false },
            reencodeToJpeg = { null },
            encodeBase64 = base64
        )

        assertTrue(result is ImageLoadResult.MissingOrUnreadable)
    }

    @Test
    fun validSmallCompatibleImagePassesThroughUnchanged() {
        val raw = byteArrayOf(10, 20, 30, 40)
        var reencodeCalled = false
        val result = prepareImagePayload(
            rawData = raw,
            rawMimeType = "image/png",
            width = 320,
            height = 240,
            needsReencode = { false },
            reencodeToJpeg = {
                reencodeCalled = true
                byteArrayOf(99)
            },
            encodeBase64 = base64
        )

        assertFalse(reencodeCalled)
        assertTrue(result is ImageLoadResult.Success)
        val payload = (result as ImageLoadResult.Success).payload
        assertEquals("image/png", payload.mimeType)
        assertEquals(base64(raw), payload.base64Data)
        assertEquals(raw.size.toLong(), payload.sizeBytes)
    }

    @Test
    fun reencodeReturningNullReturnsMissingOrUnreadableInsteadOfRawBytes() {
        val result = prepareImagePayload(
            rawData = byteArrayOf(1, 2, 3, 4),
            rawMimeType = "image/jpeg",
            width = 4000,
            height = 3000,
            needsReencode = { true },
            reencodeToJpeg = { null },
            encodeBase64 = base64
        )

        assertTrue(result is ImageLoadResult.MissingOrUnreadable)
    }

    @Test
    fun reencodeReturningEmptyBytesReturnsMissingOrUnreadable() {
        val result = prepareImagePayload(
            rawData = byteArrayOf(1, 2, 3, 4),
            rawMimeType = "image/jpeg",
            width = 4000,
            height = 3000,
            needsReencode = { true },
            reencodeToJpeg = { ByteArray(0) },
            encodeBase64 = base64
        )

        assertTrue(result is ImageLoadResult.MissingOrUnreadable)
    }

    @Test
    fun reencodeSuccessReturnsJpegPayload() {
        val reencoded = byteArrayOf(7, 8, 9)
        val result = prepareImagePayload(
            rawData = byteArrayOf(1, 2, 3, 4),
            rawMimeType = "image/heic",
            width = 4000,
            height = 3000,
            needsReencode = { true },
            reencodeToJpeg = { reencoded },
            encodeBase64 = base64
        )

        assertTrue(result is ImageLoadResult.Success)
        val payload = (result as ImageLoadResult.Success).payload
        assertEquals("image/jpeg", payload.mimeType)
        assertEquals(base64(reencoded), payload.base64Data)
        assertEquals(reencoded.size.toLong(), payload.sizeBytes)
    }
}
