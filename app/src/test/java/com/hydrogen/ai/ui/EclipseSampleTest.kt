package com.hydrogen.ai.ui

import androidx.compose.runtime.saveable.SaverScope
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
    fun recreatingTheDialogKeepsTheSameRangeAndNeverStartsANewRun() {
        fun recreate(sample: EclipseSample) = with(EclipseSample.PositionSaver) {
            val position = with(SaverScope { true }) { requireNotNull(save(sample)) }
            requireNotNull(restore(position))
        }
        assertSame(EclipseSample.Ready, recreate(EclipseSample.Ready))
        val reading = EclipseSample.Ready.onAction(false).advance().advance()
        val restored = recreate(reading)
        assertEquals("Reading photos 59 to 87 of 200", restored.progress?.label)
        assertEquals("Reading photos 88 to 116 of 200", restored.advance().progress?.label)
        assertTrue(recreate(restored.onAction(reducedMotion = true)).answered)
        assertSame(EclipseSample.Ready, EclipseSample.PositionSaver.restore(100))
    }

    @Test
    fun skipAndReducedMotionBothRevealTheAnswerWithoutWaiting() {
        val ready = EclipseSample.Ready
        assertTrue(ready.onAction(reducedMotion = true).answered)
        val reading = ready.onAction(reducedMotion = false)
        assertTrue(reading.onAction(reducedMotion = false).answered)
    }
}
