package com.hydrogen.ai.model.offline

import org.junit.Assert.*
import org.junit.Test

class PhoneModelRatingsTest {
    private fun model(id: String, billions: Int = 4, speed: Double? = null) = PhoneModelCandidate(
        id, FitVerdict.RUNS_WELL, billions * 600_000_000L, billions * 1_000_000_000L, "Q4_K_M", speed,
    )
    private val fast = model("small", 1, 15.0)
    private val middle = model("medium", 4, 8.0)
    private val strong = model("large", 16, 0.7)
    private val choices = listOf(strong, fast, middle)

    @Test fun eachPrioritySelectsItsOwnTradeoffAndBalancedIsTheDefault() {
        assertEquals(fast, PhoneModelRatings.recommend(choices, ModelPriority.FASTEST))
        assertEquals(middle, PhoneModelRatings.recommend(choices))
        assertEquals(strong, PhoneModelRatings.recommend(choices, ModelPriority.QUALITY))
    }

    @Test fun aTightCandidateCannotDisplaceOneThatRunsWell() {
        for (priority in ModelPriority.entries) {
            val tight = strong.copy(measuredWordsPerSecond = 100.0, fit = FitVerdict.TIGHT)
            assertEquals(middle, PhoneModelRatings.recommend(listOf(tight, middle), priority))
            assertEquals(tight, PhoneModelRatings.recommend(listOf(tight, fast.copy(fit = null)), priority))
        }
    }

    @Test fun noFitsUnknownFitAndEmptyInventoryDoNotProduceRecommendations() {
        for (priority in ModelPriority.entries) {
            assertNull(PhoneModelRatings.recommend(listOf(fast.copy(fit = FitVerdict.WONT_FIT), strong.copy(fit = null)), priority))
            assertNull(PhoneModelRatings.recommend(emptyList(), priority))
        }
    }

    @Test fun tiesDoNotDependOnListOrder() {
        val a = middle.copy(id = "a")
        val b = a.copy(id = "b")
        for (priority in ModelPriority.entries) {
            assertEquals(a, PhoneModelRatings.recommend(listOf(a, b), priority))
            assertEquals(a, PhoneModelRatings.recommend(listOf(b, a), priority))
        }
    }

    @Test fun qualityTracksTotalParameterAndPrecisionBandsNotSpeedOrFileSize() {
        fun q(m: PhoneModelCandidate) = PhoneModelRatings.rate(m).quality
        assertEquals(listOf(1, 2, 3, 4, 5), listOf(1, 2, 4, 8, 16).map { q(model("m", it)) })
        val eight = model("eight", 8)
        assertEquals(3, q(eight.copy(quant = "iq2_xxs")))
        assertEquals(4, q(eight.copy(quant = "BF16")))
        assertEquals(q(eight), q(eight.copy(measuredWordsPerSecond = .1, sizeBytes = 1, activeParameters = 2_000_000_000L)))
        assertNull(q(eight.copy(quant = "Q40_GUESS")))
        assertNull(q(eight.copy(parameters = null)))
    }

    @Test fun unknownPrecisionSuffixesNeverGetEstimatedRatingsOrRecommendations() {
        val candidate = model("untrusted", 8)
        for (quant in listOf("Q8_MADE_UP", "IQ4_FAKE", "Q4_K_M_EXTREME", "Q4_0_4_4", "Q4", "IQ1_UNSUPPORTED")) {
            val unknown = candidate.copy(quant = quant)
            assertEquals(quant, PhoneModelRating(null, null), PhoneModelRatings.rate(unknown))
            for (mode in ModelPriority.entries) assertNull(PhoneModelRatings.recommend(listOf(unknown), mode))
        }
        val unknown = candidate.copy(quant = "Q8_MADE_UP", measuredWordsPerSecond = 5.0)
        assertEquals(PhoneWordSpeed(5.0, true), PhoneModelRatings.rate(unknown).speed)
        assertNull(PhoneModelRatings.rate(unknown).quality)
    }

    @Test fun recognizedConventionalFormatsFromTheEngineAndLegacyPrecisionAliasesAreRated() {
        val formats = listOf("Q1_0", "IQ1_S", "IQ1_M", "Q2_0", "Q2_K", "Q2_K_S",
            "IQ2_XXS", "IQ2_XS", "IQ2_S", "IQ2_M", "TQ1_0", "TQ2_0", "Q3_K_S",
            "Q3_K_M", "Q3_K_L", "IQ3_XXS", "IQ3_XS", "IQ3_S", "IQ3_M", "Q4_0",
            "Q4_1", "Q4_K_S", "Q4_K_M", "IQ4_NL", "IQ4_XS", "Q5_0", "Q5_1",
            "Q5_K_S", "Q5_K_M", "Q6_K", "Q8_0", "F16", "FP16", "BF16", "F32", "FP32")
        for (name in formats) {
            val rating = PhoneModelRatings.rate(model("model", 4).copy(quant = " " + name.lowercase(java.util.Locale.ROOT) + " "))
            assertNotNull(name, rating.speed)
            assertNotNull(name, rating.quality)
            assertFalse(name, rating.speed!!.measured)
        }
    }

    @Test fun premeasurementDependsOnActualSizeQuantAndPhoneAndIsAlwaysAnEstimate() {
        val m = model("m", 2)
        fun rate(c: PhoneModelCandidate = m, soc: String? = null) = PhoneModelRatings.rate(c, soc).speed!!
        assertFalse(rate().measured)
        assertTrue(rate(m.copy(sizeBytes = m.sizeBytes!! * 2)).wordsPerSecond < rate().wordsPerSecond)
        assertTrue(rate(m.copy(quant = "IQ2_S")).wordsPerSecond < rate().wordsPerSecond)
        assertTrue(rate(soc = "SM8750").wordsPerSecond > rate(soc = "unknown").wordsPerSecond)
        assertTrue(rate(m.copy(activeParameters = 500_000_000L)).wordsPerSecond > rate().wordsPerSecond)
        assertEquals(rate(), rate(m.copy(activeParameters = Long.MAX_VALUE)))
        assertNull(PhoneModelRatings.rate(m.copy(sizeBytes = null)).speed)
    }

    @Test fun validWordMeasurementsOverrideEstimatesAndAreNotInferredFromTokenTiming() {
        for ((wps, band) in listOf(.2 to WordSpeedBand.SLOW, 2.0 to WordSpeedBand.STEADY, 14.0 to WordSpeedBand.FAST)) {
            val r = PhoneModelRatings.rate(middle.copy(measuredWordsPerSecond = wps, sizeBytes = null, quant = null)).speed!!
            assertTrue(r.measured)
            assertEquals(wps, r.wordsPerSecond, 0.0)
            assertEquals(band, r.band)
        }
        for (invalid in listOf(-1.0, 0.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertFalse(PhoneModelRatings.rate(middle.copy(measuredWordsPerSecond = invalid)).speed!!.measured)
        }
    }

    @Test fun insufficientEvidenceIsNotInventedEvenWithAFitVerdict() {
        val unknown = PhoneModelCandidate("m", FitVerdict.RUNS_WELL, null, null, null)
        assertEquals(PhoneModelRating(null, null), PhoneModelRatings.rate(unknown))
        for (priority in ModelPriority.entries) assertNull(PhoneModelRatings.recommend(listOf(unknown), priority))
        val timed = unknown.copy(measuredWordsPerSecond = 7.0)
        assertEquals(timed, PhoneModelRatings.recommend(listOf(timed), ModelPriority.FASTEST))
        assertNull(PhoneModelRatings.recommend(listOf(timed), ModelPriority.QUALITY))
    }
}
