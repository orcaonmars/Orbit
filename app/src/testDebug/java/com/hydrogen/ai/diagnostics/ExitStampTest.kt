package com.hydrogen.ai.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExitStampTest {
    @Test fun preservesOnlyTimestampAndNumericReason() {
        val stamp = ExitStamp(1700123456789L, 5)
        assertEquals("1700123456789:5", stamp.encode())
        assertEquals(stamp, ExitStamp.decode(stamp.encode()))
    }

    @Test fun rejectsMalformedAndPrivatePayloads() {
        listOf("", "17:crash", "0:5", "100:-1", "100:5:private details")
            .forEach { assertNull(ExitStamp.decode(it)) }
    }
}
