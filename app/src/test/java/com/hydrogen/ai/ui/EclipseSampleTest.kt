package com.hydrogen.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class EclipseSampleTest {
    @Test
    fun sampleUsesSevenBalancedBatchesThenStopsAtTheAnswer() {
        val ready = EclipseSample.Ready
        assertFalse(ready.answered)
        assertNull(ready.progress)
        assertSame(ready, ready.advance())

        var sample = ready.onAction(reducedMotion = false)
        listOf(1..29, 30..58, 59..87, 88..116, 117..144, 145..172, 173..200).forEachIndexed { index, range ->
            val status = requireNotNull(sample.progress)
            assertEquals("Reading photos ${range.first} to ${range.last} of 200", status.label)
            assertEquals(index / 7f, status.fraction, 0.001f)
            sample = sample.advance()
        }
        assertTrue(sample.answered)
        assertNull(sample.progress)
        assertSame(sample, sample.advance())
        assertSame(ready, sample.onAction(reducedMotion = false))
    }

    @Test
    fun skipAndReducedMotionBothRevealTheAnswerWithoutWaiting() {
        val ready = EclipseSample.Ready
        assertTrue(ready.onAction(reducedMotion = true).answered)
        val reading = ready.onAction(reducedMotion = false)
        assertTrue(reading.onAction(reducedMotion = false).answered)
    }
}
