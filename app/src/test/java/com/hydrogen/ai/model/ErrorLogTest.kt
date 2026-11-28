package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorLogTest {

    @Test
    fun decodeSkipsMalformedRowsAndRecoversValidEntries() {
        val raw = """
            [
              {"id":"old","atEpochMs":1000,"category":"UNKNOWN_PROTOCOL","message":"Old failure."},
              {"id":"broken-missing-fields"},
              {"id":"unknown-enum","atEpochMs":1500,"category":"REMOVED_CATEGORY","message":"Bad enum."},
              "not-an-object",
              {"id":"   ","atEpochMs":1800,"category":"UNKNOWN_PROTOCOL","message":"Blank id."},
              {"id":"new","atEpochMs":2000,"category":"UNCONFIGURED","message":"New failure."}
            ]
        """.trimIndent()

        val decoded = ErrorLog.decode(raw)
        assertEquals(listOf("new", "old"), decoded.map { it.id })
    }

    @Test
    fun encodeAndDecodeEnforceCapacityAndDeterministicOrder() {
        val entries = (1..(ErrorLog.MAX_ENTRIES + 25)).map { index ->
            ErrorLogEntry(
                id = "e-%03d".format(index),
                atEpochMs = (index / 2).toLong(),
                category = ProviderErrorCategory.UNKNOWN_PROTOCOL,
                message = "Error $index."
            )
        } + ErrorLogEntry(
            id = "e-225",
            atEpochMs = 112L,
            category = ProviderErrorCategory.UNKNOWN_PROTOCOL,
            message = "Duplicate id."
        )

        val roundTripped = ErrorLog.decode(ErrorLog.encode(entries.shuffled()))
        assertEquals(ErrorLog.MAX_ENTRIES, roundTripped.size)
        assertEquals(roundTripped.size, roundTripped.map { it.id }.toSet().size)
        for (i in 0 until roundTripped.lastIndex) {
            val current = roundTripped[i]
            val next = roundTripped[i + 1]
            assertTrue(
                current.atEpochMs > next.atEpochMs ||
                    (current.atEpochMs == next.atEpochMs && current.id > next.id)
            )
        }
    }

    @Test
    fun encodeAndDecodeClampOversizedFields() {
        val oversized = ErrorLogEntry(
            id = "i".repeat(ErrorLog.MAX_ID_LENGTH + 50),
            atEpochMs = 42L,
            category = ProviderErrorCategory.UNKNOWN_PROTOCOL,
            service = "s".repeat(ErrorLog.MAX_SERVICE_LENGTH + 50),
            serverHost = "h".repeat(ErrorLog.MAX_SERVER_HOST_LENGTH + 50),
            modelId = "m".repeat(ErrorLog.MAX_MODEL_ID_LENGTH + 50),
            message = "x".repeat(ErrorLog.MAX_MESSAGE_LENGTH + 500),
            detail = "d".repeat(ErrorLog.MAX_DETAIL_LENGTH + 500),
            sourceLayer = "l".repeat(ErrorLog.MAX_SOURCE_LAYER_LENGTH + 50)
        )

        val decoded = ErrorLog.decode(ErrorLog.encode(listOf(oversized))).single()
        assertEquals(ErrorLog.MAX_ID_LENGTH, decoded.id.length)
        assertEquals(ErrorLog.MAX_SERVICE_LENGTH, decoded.service?.length)
        assertEquals(ErrorLog.MAX_SERVER_HOST_LENGTH, decoded.serverHost.length)
        assertEquals(ErrorLog.MAX_MODEL_ID_LENGTH, decoded.modelId.length)
        assertEquals(ErrorLog.MAX_MESSAGE_LENGTH, decoded.message.length)
        assertEquals(ErrorLog.MAX_DETAIL_LENGTH, decoded.detail.length)
        assertEquals(ErrorLog.MAX_SOURCE_LAYER_LENGTH, decoded.sourceLayer.length)
    }

    @Test
    fun decodeReturnsEmptyListOnCorruptJson() {
        assertTrue(ErrorLog.decode("").isEmpty())
        assertTrue(ErrorLog.decode("{not-an-array}").isEmpty())
        assertTrue(ErrorLog.decode("[{\"id\":\"truncated\"").isEmpty())
    }
}
