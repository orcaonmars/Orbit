package com.hydrogen.ai.model.offline

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StoredSpeedTest {
    @get:Rule val tmp = TemporaryFolder()
    private val model = InstalledModel("demo/model", "model.gguf", "ab".repeat(32),
        100, "MIT", "Q4", 2_000_000_000L, measuredSpeed = 7.25)

    @Test fun reopeningTheIndexKeepsMeasuredSpeedInsteadOfGuessingFromTheChip() {
        val files = tmp.newFolder("files")
        ModelStore(files).put(model)
        val restored = ModelStore(files).list().single()
        assertEquals(SpeedEstimate(7.25, SpeedSource.SAVED_MEASUREMENT), SpeedEstimator.estimate("SM8750", restored))
        // Invalid fresh samples must not override a previous good measurement.
        assertEquals(SpeedEstimate(7.25, SpeedSource.SAVED_MEASUREMENT),
            SpeedEstimator.estimate("SM8750", restored,
                benchmark = DecodeTiming(500, 9999), replies = listOf(DecodeTiming(0, 1000))))
        assertEquals(SpeedEstimate(2.0, SpeedSource.BENCHMARK),
            SpeedEstimator.estimate("SM8750", restored, benchmark = DecodeTiming(20, 10_000)))
        assertEquals(SpeedEstimate(3.0, SpeedSource.REPLIES),
            SpeedEstimator.estimate("SM8750", restored, benchmark = DecodeTiming(20, 10_000),
                replies = listOf(DecodeTiming(2, 1000), DecodeTiming(4, 1000))))
    }

    @Test fun absentOrInvalidSavedMeasurementUsesTheChipEstimate() {
        for (value in listOf(null, Double.NaN, Double.POSITIVE_INFINITY, -1.0, 0.0)) {
            assertEquals(SpeedEstimate(6.0, SpeedSource.SOC_ESTIMATE),
                SpeedEstimator.estimate("SM8750", model.copy(measuredSpeed = value)))
        }
    }
}
