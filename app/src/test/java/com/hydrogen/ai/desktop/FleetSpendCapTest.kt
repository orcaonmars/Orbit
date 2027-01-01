package com.hydrogen.ai.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FleetSpendCapTest {
    @Test fun emptyMeansNoCapAndIsAllowed() {
        assertTrue(FleetSpendCap.valid(""))
        assertTrue(FleetSpendCap.valid("   "))
        assertNull(FleetSpendCap.parse(""))
    }

    @Test fun readsPlainAmountsWithinTheDesktopRange() {
        assertEquals(2.0, FleetSpendCap.parse("2")!!, 0.0)
        assertEquals(2.5, FleetSpendCap.parse(" 2.50 ")!!, 0.0)
        assertEquals(2.5, FleetSpendCap.parse("2,50")!!, 0.0)
        assertEquals(0.01, FleetSpendCap.parse("$0.01")!!, 0.0)
        assertEquals(1000.0, FleetSpendCap.parse("US$1000")!!, 0.0)
    }

    @Test fun refusesAmountsTheDesktopWouldRefuse() {
        for (text in listOf("0", "0.001", "1000.01", "5000", "-2", "two", "2.5.0", "1e3", "NaN")) {
            assertNull(text, FleetSpendCap.parse(text))
            assertFalse(text, FleetSpendCap.valid(text))
        }
    }
}
