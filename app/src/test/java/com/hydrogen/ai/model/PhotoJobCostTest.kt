package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoJobCostTest {

    @Test fun manyPhotosCountEveryRoundAndTheAnswer() {
        val estimate = PhotoJobCost.estimate(photos = 200, cap = 20, tokensPerPhoto = 2_400, rates = 2_000L to 10_000L)
        val rounds = PhotoReadingPlan.rounds(200, 20)
        assertEquals(rounds.size + 1, estimate.requests)
        val roundInput = rounds.sumOf { minOf(it.count(), 20).toLong() * 2_400 + PhotoJobCost.PROMPT_TOKENS }
        val answerInput = 20L * 2_400 + PhotoJobCost.PROMPT_TOKENS + PhotoReadingPlan.notesTokens(200, 20)
        val output = 200L * PhotoReadingPlan.NOTE_TOKENS_PER_PHOTO + PhotoJobCost.ANSWER_TOKENS
        assertEquals((roundInput + answerInput) * 2_000 + output * 10_000, estimate.nanoUsd)
    }

    @Test fun unknownPriceGivesNoFigure() {
        assertNull(PhotoJobCost.estimate(200, 20, 2_400, null).nanoUsd)
    }

    @Test fun photosThatFitOneRequestAreOneRequest() {
        assertEquals(1, PhotoJobCost.estimate(10, 20, 2_400, 1L to 1L).requests)
    }

    @Test fun capIsReachedOnlyWhenSet() {
        assertFalse(PhotoJobCost.reachesCap(5_000_000_000, 1, null))
        assertTrue(PhotoJobCost.reachesCap(1_000_000_000, 1_000_000_000, 2_000_000_000))
        assertFalse(PhotoJobCost.reachesCap(1_000_000_000, null, 2_000_000_000))
        assertTrue(PhotoJobCost.reachesCap(2_000_000_000, null, 2_000_000_000))
    }

    @Test fun dollarsRoundAndNeverHideASmallCost() {
        assertEquals("0.01", PhotoJobCost.dollars(1_000))
        assertEquals("0.00", PhotoJobCost.dollars(0))
        assertEquals("1.25", PhotoJobCost.dollars(1_249_999_999))
    }

    @Test fun capParsing() {
        assertEquals(2_500_000_000L, PhotoJobCost.parseCap(" \$2.50 "))
        assertEquals(2_500_000_000L, PhotoJobCost.parseCap("2,5"))
        assertNull(PhotoJobCost.parseCap(""))
        assertNull(PhotoJobCost.parseCap("0"))
        assertNull(PhotoJobCost.parseCap("-3"))
        assertNull(PhotoJobCost.parseCap("abc"))
    }

    @Test fun spentSumsPricedReceiptsOnly() {
        val reply = ChatMessage(
            id = "a", correlationId = "c", role = MessageRole.ASSISTANT, content = "", createdAtEpochMs = 0,
            modelId = "m", status = MessageStatus.COMPLETED,
            spend = listOf(SpendReceipt("OpenAI", estimatedNanoUsd = 300), SpendReceipt("OpenAI"))
        )
        assertEquals(300L, PhotoJobCost.spentNanoUsd(listOf(reply, reply)))
    }
}
