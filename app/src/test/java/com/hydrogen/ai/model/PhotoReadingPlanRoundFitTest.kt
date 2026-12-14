package com.hydrogen.ai.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoReadingPlanRoundFitTest {

    @Test
    fun combinedRoundsCountAtMostCapImages() {
        // 40 photos at cap 8 with grids: 32 a round, read as 20 and 20; each request carries 8 images.
        assertTrue(PhotoReadingPlan.everyRoundFits(40, cap = 8, tokensPerImage = 1_000, budgetTokens = 8_000))
        assertFalse(PhotoReadingPlan.everyRoundFits(40, cap = 8, tokensPerImage = 1_000, budgetTokens = 7_999))
    }

    @Test
    fun uncombinedRoundsUseTheLargestEvenShare() {
        // 20 photos at 8 a round without grids: 7, 7 and 6, so the largest request carries 7 images.
        assertTrue(
            PhotoReadingPlan.everyRoundFits(20, cap = 8, tokensPerImage = 1_000, budgetTokens = 7_000, canCombine = false)
        )
        assertFalse(
            PhotoReadingPlan.everyRoundFits(20, cap = 8, tokensPerImage = 1_000, budgetTokens = 6_999, canCombine = false)
        )
    }

    @Test
    fun aSmallSetIsOneRoundOfItsOwnSize() {
        // 3 photos fit one request, and only 3 images go in it.
        assertTrue(PhotoReadingPlan.everyRoundFits(3, cap = 8, tokensPerImage = 500, budgetTokens = 1_500))
        assertFalse(PhotoReadingPlan.everyRoundFits(3, cap = 8, tokensPerImage = 500, budgetTokens = 1_499))
    }

    @Test
    fun noPhotosOrNoCapNeverFits() {
        assertFalse(PhotoReadingPlan.everyRoundFits(0, cap = 8, tokensPerImage = 1, budgetTokens = 1_000_000))
        assertFalse(PhotoReadingPlan.everyRoundFits(5, cap = 0, tokensPerImage = 1, budgetTokens = 1_000_000))
        assertFalse(PhotoReadingPlan.everyRoundFits(-1, cap = 8, tokensPerImage = 1, budgetTokens = 1_000_000))
    }

    @Test
    fun hugeTokenCostsDoNotOverflow() {
        // 2 images at Int.MAX_VALUE each is 4294967294, which would wrap negative in Int arithmetic.
        assertFalse(
            PhotoReadingPlan.everyRoundFits(2, cap = 2, tokensPerImage = Int.MAX_VALUE, budgetTokens = Int.MAX_VALUE)
        )
        assertTrue(
            PhotoReadingPlan.everyRoundFits(1, cap = 2, tokensPerImage = Int.MAX_VALUE, budgetTokens = Int.MAX_VALUE)
        )
    }

    @Test
    fun zeroCostImagesAlwaysFitWhenThereAreRounds() {
        assertTrue(PhotoReadingPlan.everyRoundFits(100, cap = 4, tokensPerImage = 0, budgetTokens = 0))
    }

    @Test
    fun manyRoundsAllCheckedAgainstTheBudget() {
        // 100 photos at cap 4 with grids: 16 a round, 7 rounds of 15 or 14; each carries 4 images.
        assertTrue(PhotoReadingPlan.everyRoundFits(100, cap = 4, tokensPerImage = 250, budgetTokens = 1_000))
        assertFalse(PhotoReadingPlan.everyRoundFits(100, cap = 4, tokensPerImage = 251, budgetTokens = 1_000))
    }
}
