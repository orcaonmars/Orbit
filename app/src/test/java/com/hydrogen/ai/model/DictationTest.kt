package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationTest {

    @Test
    fun levelsStayBetweenTheQuietBarAndFull() {
        assertEquals(Dictation.MIN_LEVEL, Dictation.normalize(-10f), 0.0001f)
        assertEquals(Dictation.MIN_LEVEL, Dictation.normalize(-2f), 0.0001f)
        assertEquals(1f, Dictation.normalize(12f), 0.0001f)
        assertEquals(1f, Dictation.normalize(40f), 0.0001f)
        assertEquals(Dictation.MIN_LEVEL, Dictation.normalize(Float.NaN), 0.0001f)
        val mid = Dictation.normalize(4f)
        assertTrue(mid > Dictation.MIN_LEVEL && mid < 1f)
    }

    @Test
    fun waveformKeepsTheNewestBarsOnTheRight() {
        var history = emptyList<Float>()
        repeat(Dictation.BAR_COUNT + 5) { i -> history = Dictation.pushLevel(history, i / 100f) }
        assertEquals(Dictation.BAR_COUNT, history.size)
        assertEquals((Dictation.BAR_COUNT + 4) / 100f, history.last(), 0.0001f)
        assertEquals(5 / 100f, history.first(), 0.0001f)
        assertEquals(1f, Dictation.pushLevel(emptyList(), 3f).single(), 0.0001f)
    }

    @Test
    fun barsArePaddedWithQuietBarsOnTheLeft() {
        val bars = Dictation.bars(listOf(0.5f, 0.9f))
        assertEquals(Dictation.BAR_COUNT, bars.size)
        assertEquals(Dictation.MIN_LEVEL, bars.first(), 0.0001f)
        assertEquals(listOf(0.5f, 0.9f), bars.takeLast(2))
        assertEquals(Dictation.BAR_COUNT, Dictation.bars(List(40) { 0.3f }).size)
    }

    @Test
    fun orbRisesQuicklyAndFallsSlowly() {
        val up = Dictation.smooth(0f, 1f)
        val down = Dictation.smooth(1f, 0f)
        assertTrue(up > 0.5f)
        assertTrue(down > 0.7f)
        assertEquals(0.5f, Dictation.smooth(0.5f, 0.5f), 0.0001f)
    }

    @Test
    fun timerReadsLikeAClock() {
        assertEquals("0:00", Dictation.formatElapsed(0))
        assertEquals("0:07", Dictation.formatElapsed(7_900))
        assertEquals("1:05", Dictation.formatElapsed(65_000))
        assertEquals("12:00", Dictation.formatElapsed(720_000))
        assertEquals("0:00", Dictation.formatElapsed(-50))
    }

    @Test
    fun screenReadersHearPlainDurations() {
        assertEquals("Recording, 7 seconds", Dictation.recordingLabel(7_200))
        assertEquals("Recording, 1 second", Dictation.recordingLabel(1_000))
        assertEquals("Recording, 1 minute", Dictation.recordingLabel(60_000))
        assertEquals("Recording, 2 minutes 1 second", Dictation.recordingLabel(121_000))
    }

    @Test
    fun ordinaryPausesNeverEndADictationOnlyAForgottenMicDoes() {
        // A thinking pause of half a minute keeps listening; two quiet minutes stop it.
        assertFalse(Dictation.shouldAutoStop(nowMs = 600_000, startedMs = 0, lastSpeechMs = 570_000))
        assertFalse(Dictation.shouldAutoStop(nowMs = 600_000, startedMs = 0, lastSpeechMs = 600_000 - 119_999))
        assertTrue(Dictation.shouldAutoStop(nowMs = 600_000, startedMs = 0, lastSpeechMs = 600_000 - 120_000))
    }

    @Test
    fun aHalfHourTalkFitsInOneDictation() {
        val halfHour = 30 * 60_000L
        assertFalse(Dictation.shouldAutoStop(nowMs = halfHour, startedMs = 0, lastSpeechMs = halfHour - 1_000))
        assertTrue(Dictation.MAX_DICTATION_MS > halfHour)
        // About 180 words a minute for half an hour, at six characters a word.
        assertTrue(Dictation.MAX_TRANSCRIPT_CHARS >= 30 * 180 * 6)
        val long = "a".repeat(Dictation.MAX_TRANSCRIPT_CHARS - 10)
        assertEquals(long + " more", Dictation.transcript(long, "more"))
    }

    @Test
    fun givesMoreTimeBeforeTheFirstWordAndHasAHardCap() {
        assertFalse(Dictation.shouldAutoStop(nowMs = 19_000, startedMs = 0, lastSpeechMs = null))
        assertTrue(Dictation.shouldAutoStop(nowMs = 20_000, startedMs = 0, lastSpeechMs = null))
        assertTrue(
            Dictation.shouldAutoStop(
                nowMs = Dictation.MAX_DICTATION_MS, startedMs = 0, lastSpeechMs = Dictation.MAX_DICTATION_MS - 10
            )
        )
    }

    @Test
    fun transcriptJoinsPiecesAndIsNullWhenNothingWasHeard() {
        assertEquals("hello there friend", Dictation.transcript(" hello there ", "friend "))
        assertEquals("hello", Dictation.transcript("hello", "  "))
        assertNull(Dictation.transcript("", " "))
        val long = "a".repeat(Dictation.MAX_TRANSCRIPT_CHARS + 50)
        assertEquals(Dictation.MAX_TRANSCRIPT_CHARS, Dictation.transcript(long, "")!!.length)
        assertEquals("a b", Dictation.join(null, " a", "", "b "))
    }

    @Test
    fun transcriptUsesDraftSpacingWhenKeepingCommittedAndPartialWords() {
        assertEquals("Hello, world", Dictation.transcript(" Hello ", ", world "))
        assertEquals("你好世界", Dictation.transcript("你好", "世界"))
        assertEquals("「你好」", Dictation.transcript("「", "你好」"))
        assertEquals("hello world", Dictation.transcript("hello", "world"))
    }

    @Test
    fun errorCodesMatchAndroid() {
        // Same numbers as android.speech.SpeechRecognizer.ERROR_*.
        assertEquals(1, Dictation.Error.NETWORK_TIMEOUT)
        assertEquals(6, Dictation.Error.SPEECH_TIMEOUT)
        assertEquals(7, Dictation.Error.NO_MATCH)
        assertEquals(9, Dictation.Error.INSUFFICIENT_PERMISSIONS)
        assertEquals(13, Dictation.Error.LANGUAGE_UNAVAILABLE)
    }

    @Test
    fun silenceIsNotAFault() {
        assertTrue(Dictation.isNoSpeech(Dictation.Error.NO_MATCH))
        assertTrue(Dictation.isNoSpeech(Dictation.Error.SPEECH_TIMEOUT))
        assertFalse(Dictation.isNoSpeech(Dictation.Error.AUDIO))
    }

    @Test
    fun onDeviceFailuresFallBackToTheSpeechService() {
        assertTrue(Dictation.shouldFallBackToService(Dictation.Error.LANGUAGE_UNAVAILABLE, onDevice = true))
        assertTrue(Dictation.shouldFallBackToService(Dictation.Error.CLIENT, onDevice = true))
        assertFalse(Dictation.shouldFallBackToService(Dictation.Error.LANGUAGE_UNAVAILABLE, onDevice = false))
        assertFalse(Dictation.shouldFallBackToService(Dictation.Error.NO_MATCH, onDevice = true))
        assertFalse(Dictation.shouldFallBackToService(Dictation.Error.INSUFFICIENT_PERMISSIONS, onDevice = true))
    }

    @Test
    fun everyErrorSaysWhatHappenedInOrbitsVoice() {
        val banned = listOf("!", "—", "please note", "oops", "sorry")
        (0..20).forEach { code ->
            val message = Dictation.errorMessage(code)
            assertTrue(message.isNotBlank())
            assertTrue(message.endsWith("."))
            banned.forEach { word -> assertFalse("$code: $message", message.lowercase().contains(word)) }
        }
        assertEquals(Dictation.NO_SPEECH_MESSAGE, Dictation.errorMessage(Dictation.Error.NO_MATCH))
        assertEquals(Dictation.MIC_PERMISSION_MESSAGE, Dictation.errorMessage(Dictation.Error.INSUFFICIENT_PERMISSIONS))
    }

    @Test
    fun autoStopHandlesClockRegressionClampingBoundariesAndExtremeLongs() {
        assertTrue(Dictation.shouldAutoStop(nowMs = 999, startedMs = 1_000, lastSpeechMs = null))
        assertTrue(Dictation.shouldAutoStop(nowMs = 999, startedMs = 1_000, lastSpeechMs = 999))

        assertFalse(Dictation.shouldAutoStop(nowMs = 1_000, startedMs = 1_000, lastSpeechMs = null))
        assertFalse(Dictation.shouldAutoStop(nowMs = 1_000, startedMs = 1_000, lastSpeechMs = 1_000))

        assertFalse(Dictation.shouldAutoStop(nowMs = 4_000, startedMs = 1_000, lastSpeechMs = 9_000))
        // A last-speech time before the start counts from the start.
        assertTrue(Dictation.shouldAutoStop(nowMs = 121_000, startedMs = 1_000, lastSpeechMs = 0))
        assertFalse(Dictation.shouldAutoStop(nowMs = 120_999, startedMs = 1_000, lastSpeechMs = 0))

        assertFalse(Dictation.shouldAutoStop(nowMs = Dictation.FIRST_WORD_WAIT_MS - 1, startedMs = 0, lastSpeechMs = null))
        assertTrue(Dictation.shouldAutoStop(nowMs = Dictation.FIRST_WORD_WAIT_MS, startedMs = 0, lastSpeechMs = null))
        assertFalse(Dictation.shouldAutoStop(nowMs = Dictation.SILENCE_STOP_MS - 1, startedMs = 0, lastSpeechMs = 0))
        assertTrue(Dictation.shouldAutoStop(nowMs = Dictation.SILENCE_STOP_MS, startedMs = 0, lastSpeechMs = 0))
        assertFalse(
            Dictation.shouldAutoStop(
                nowMs = Dictation.MAX_DICTATION_MS - 1,
                startedMs = 0,
                lastSpeechMs = Dictation.MAX_DICTATION_MS - 1
            )
        )
        assertTrue(
            Dictation.shouldAutoStop(
                nowMs = Dictation.MAX_DICTATION_MS,
                startedMs = 0,
                lastSpeechMs = Dictation.MAX_DICTATION_MS
            )
        )

        assertTrue(Dictation.shouldAutoStop(nowMs = Long.MAX_VALUE, startedMs = Long.MIN_VALUE, lastSpeechMs = null))
        assertTrue(Dictation.shouldAutoStop(nowMs = Long.MAX_VALUE, startedMs = Long.MIN_VALUE, lastSpeechMs = Long.MAX_VALUE))
        assertTrue(Dictation.shouldAutoStop(nowMs = Long.MIN_VALUE, startedMs = Long.MAX_VALUE, lastSpeechMs = null))
        assertFalse(Dictation.shouldAutoStop(nowMs = Long.MIN_VALUE, startedMs = Long.MIN_VALUE, lastSpeechMs = Long.MIN_VALUE))
        assertFalse(Dictation.shouldAutoStop(nowMs = Long.MAX_VALUE, startedMs = Long.MAX_VALUE, lastSpeechMs = Long.MIN_VALUE))
    }

    @Test
    fun pushLevelAndSmoothGuardAgainstNaNAndInfinity() {
        assertEquals(Dictation.MIN_LEVEL, Dictation.pushLevel(emptyList(), Float.NaN).single(), 0.0001f)
        assertEquals(1f, Dictation.pushLevel(emptyList(), Float.POSITIVE_INFINITY).single(), 0.0001f)
        assertEquals(0f, Dictation.pushLevel(emptyList(), Float.NEGATIVE_INFINITY).single(), 0.0001f)

        assertEquals(0.4f, Dictation.smooth(0.4f, Float.NaN), 0.0001f)
        assertEquals(Dictation.MIN_LEVEL, Dictation.smooth(Float.NaN, Float.NaN), 0.0001f)
        assertEquals(1f, Dictation.smooth(0.4f, Float.POSITIVE_INFINITY), 0.0001f)
        assertEquals(0f, Dictation.smooth(0.4f, Float.NEGATIVE_INFINITY), 0.0001f)
        assertEquals(1f, Dictation.smooth(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY), 0.0001f)
        assertEquals(0f, Dictation.smooth(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY), 0.0001f)
    }

    @Test
    fun transcriptHandlesBlankCommittedAndDoesNotSplitSurrogatePairs() {
        assertEquals("partial words", Dictation.transcript("   ", "partial words"))

        val max = Dictation.MAX_TRANSCRIPT_CHARS
        val prefix = "a".repeat(max - 1)
        val withEmoji = "$prefix😀"
        val capped = Dictation.transcript(withEmoji, "")!!
        assertEquals(max - 1, capped.length)
        assertFalse(capped.last().isHighSurrogate())
    }

    @Test
    fun loudAndQuietSpeechLookClearlyDifferent() {
        val quiet = Dictation.normalize(3f)
        val loud = Dictation.normalize(10f)
        assertTrue("quiet $quiet, loud $loud", loud > 2.5f * quiet)
        assertTrue(Dictation.normalize(-1f) < Dictation.MIN_LEVEL + 0.05f)
    }

    @Test
    fun steadySpeechDrawsVariedBarsNotAFlatRow() {
        val meter = Dictation.LevelMeter()
        val bars = List(60) { meter.next(Dictation.normalize(9f)) }.takeLast(Dictation.BAR_COUNT)
        val mean = bars.average()
        val spread = kotlin.math.sqrt(bars.sumOf { (it - mean) * (it - mean) } / bars.size)
        assertTrue("spread $spread", spread > 0.1)
        // Neighbours differ visibly in most places.
        val differing = bars.zipWithNext().count { (a, b) -> kotlin.math.abs(a - b) > 0.05f }
        assertTrue("differing $differing", differing > bars.size / 2)
        assertTrue(bars.all { it in Dictation.MIN_LEVEL..1f })
        assertTrue(bars.max() > 0.85f)
    }

    @Test
    fun barsRiseQuicklyFallGentlyAndRestAtTheQuietLevel() {
        val meter = Dictation.LevelMeter()
        repeat(10) { meter.next(Dictation.MIN_LEVEL) }
        val rising = List(2) { meter.next(1f) }
        assertTrue("rising $rising", rising.last() > 0.4f)
        val falling = List(2) { meter.next(Dictation.MIN_LEVEL) }
        assertTrue("falling $falling", falling.first() > Dictation.MIN_LEVEL + 0.05f)
        repeat(30) { meter.next(Dictation.MIN_LEVEL) }
        assertEquals(Dictation.MIN_LEVEL, meter.next(Dictation.MIN_LEVEL), 0.01f)
        assertEquals(Dictation.MIN_LEVEL, meter.next(Float.NaN), 0.01f)
    }

    @Test
    fun aQuietSpeakerStillMovesTheBarsButARoomHumDoesNot() {
        val soft = Dictation.LevelMeter()
        val softBars = List(60) { soft.next(Dictation.normalize(5f)) }.takeLast(Dictation.BAR_COUNT)
        assertTrue(softBars.max() > 0.6f)
        val hum = Dictation.LevelMeter()
        val humBars = List(60) { hum.next(Dictation.normalize(0f)) }.takeLast(Dictation.BAR_COUNT)
        assertTrue(humBars.max() < 0.3f)
    }

    @Test
    fun onlyALostConnectionFromThePhoneServiceSwitchesToOnDeviceAndOnlyOnce() {
        assertTrue(Dictation.shouldSwitchToOnDevice(Dictation.Error.NETWORK, onDevice = false, onDeviceAvailable = true, alreadySwitched = false))
        assertTrue(Dictation.shouldSwitchToOnDevice(Dictation.Error.NETWORK_TIMEOUT, false, true, false))
        assertTrue(Dictation.shouldSwitchToOnDevice(Dictation.Error.SERVER_DISCONNECTED, false, true, false))
        assertFalse(Dictation.shouldSwitchToOnDevice(Dictation.Error.NETWORK, onDevice = true, onDeviceAvailable = true, alreadySwitched = false))
        assertFalse(Dictation.shouldSwitchToOnDevice(Dictation.Error.NETWORK, false, onDeviceAvailable = false, alreadySwitched = false))
        assertFalse(Dictation.shouldSwitchToOnDevice(Dictation.Error.NETWORK, false, true, alreadySwitched = true))
        assertFalse(Dictation.shouldSwitchToOnDevice(Dictation.Error.AUDIO, false, true, false))
    }
}
