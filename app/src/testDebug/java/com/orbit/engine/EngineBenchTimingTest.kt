package com.orbit.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EngineBenchTimingTest {
    @Test fun returnsTheMeasuredTokenCountAndElapsedTimeAlongsideTheOriginalRate() {
        val result = LocalEngineService.benchResult(longArrayOf(105, 10_500_000_000L))
        assertEquals(105, result.getInt("tokens"))
        assertEquals(10_500L, result.getLong("elapsedMillis"))
        assertEquals(10.0, result.getDouble("tokensPerSecond"), 0.0)
    }

    @Test fun rejectsAnIncompleteCalibration() {
        assertThrows(IllegalArgumentException::class.java) {
            LocalEngineService.benchResult(longArrayOf(100, 9_999_999_999L))
        }
    }
}
