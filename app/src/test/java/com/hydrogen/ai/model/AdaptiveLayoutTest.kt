package com.hydrogen.ai.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveLayoutTest {

    @Test
    fun fractionalFontScalePreservesWidenBeforeMultiplyBoundary() {
        assertFalse(AdaptiveLayout.isTwoPane(924, 480, 1.1f))
        assertTrue(AdaptiveLayout.isTwoPane(925, 480, 1.1f))
    }

    @Test
    fun numericExtremesPreserveLayoutRules() {
        val justAboveOne = Float.fromBits(0x3f800001)
        assertFalse(AdaptiveLayout.isTwoPane(840, 480, justAboveOne))
        assertTrue(AdaptiveLayout.isTwoPane(841, 480, justAboveOne))
        assertFalse(
            AdaptiveLayout.isTwoPane(
                Int.MAX_VALUE, Int.MAX_VALUE, Float.MAX_VALUE
            )
        )

        for (scale in floatArrayOf(
            Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY,
            0f, -0f, -1f
        )) {
            assertTrue(AdaptiveLayout.isTwoPane(840, 480, scale))
            assertFalse(AdaptiveLayout.isTwoPane(839, 480, scale))
            assertFalse(AdaptiveLayout.isTwoPane(840, 479, scale))
        }
    }

    @Test
    fun phonesKeepTheSlideInDrawerInBothOrientations() {
        assertFalse(AdaptiveLayout.isTwoPane(412, 915)) // portrait
        assertFalse(AdaptiveLayout.isTwoPane(915, 412)) // landscape: wide but short
    }

    @Test
    fun tabletsAndOpenFoldablesGetTwoPanes() {
        assertTrue(AdaptiveLayout.isTwoPane(1280, 800)) // tablet landscape
        assertTrue(AdaptiveLayout.isTwoPane(841, 701)) // large foldable, unfolded
    }

    @Test
    fun smallTabletPortraitStaysSinglePane() {
        assertFalse(AdaptiveLayout.isTwoPane(800, 1280))
        assertFalse(AdaptiveLayout.isTwoPane(673, 841))
    }

    @Test
    fun thresholdsAreInclusive() {
        assertTrue(AdaptiveLayout.isTwoPane(AdaptiveLayout.TWO_PANE_MIN_WIDTH_DP, AdaptiveLayout.TWO_PANE_MIN_HEIGHT_DP))
        assertFalse(AdaptiveLayout.isTwoPane(AdaptiveLayout.TWO_PANE_MIN_WIDTH_DP - 1, 900))
        assertFalse(AdaptiveLayout.isTwoPane(1200, AdaptiveLayout.TWO_PANE_MIN_HEIGHT_DP - 1))
    }

    @Test
    fun highFontScaleRequiresWiderScreenForTwoPane() {
        assertFalse(AdaptiveLayout.isTwoPane(841, 701, fontScale = 1.5f))
        assertFalse(AdaptiveLayout.isTwoPane(1259, 800, fontScale = 1.5f))
        assertTrue(AdaptiveLayout.isTwoPane(1260, 800, fontScale = 1.5f))
        assertFalse(AdaptiveLayout.isTwoPane(1280, 800, fontScale = 2.0f))
        assertTrue(AdaptiveLayout.isTwoPane(1680, 800, fontScale = 2.0f))
        assertFalse(AdaptiveLayout.isTwoPane(839, 800, fontScale = 0.85f))
        assertTrue(AdaptiveLayout.isTwoPane(840, 480, fontScale = Float.NaN))
    }

    @Test
    fun heightRuleStillAppliesWhenWidthRuleScales() {
        assertFalse(AdaptiveLayout.isTwoPane(1260, 479, fontScale = 1.5f)) // scaled width passes, height one short
        assertFalse(AdaptiveLayout.isTwoPane(1680, 412, fontScale = 2.0f)) // wide landscape with large text, too short
    }
}
