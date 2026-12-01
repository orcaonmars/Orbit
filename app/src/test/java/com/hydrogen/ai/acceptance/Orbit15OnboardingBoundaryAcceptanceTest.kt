package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.AboutOrbit
import com.hydrogen.ai.model.StartGreeting
import com.hydrogen.ai.model.StartIdeas
import com.hydrogen.ai.model.WhatsNew
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit15OnboardingBoundaryAcceptanceTest {

    @Test
    fun unicodeNamesLoseUnicodeSpacePaddingAndKeepTheirBmpLetters() {
        assertEquals("Good morning, 山田", StartGreeting.greeting(9, "\u3000山田\u3000"))
        assertEquals("Good evening, José", StartGreeting.greeting(20, "\u00A0José\t"))
        assertEquals("Good afternoon, Zoë", StartGreeting.greeting(14, "Zoë"))
        assertEquals("Good afternoon", StartGreeting.greeting(14, "\u00A0\u2003\u3000\n"))

        val cjk24 = "名".repeat(24)
        assertEquals("Good morning, $cjk24", StartGreeting.greeting(9, cjk24))
        assertEquals("Good morning, $cjk24", StartGreeting.greeting(9, "\u3000" + "名".repeat(30)))
    }

    @Test
    fun greetingRepeatsEveryTwentyFourHoursUpToIntExtremes() {
        for (h in -72..72) {
            assertEquals("hour $h", StartGreeting.greeting(h, "Ana"), StartGreeting.greeting(h + 24, "Ana"))
        }
        // Int.MAX_VALUE = 2^31 - 1, and 2^31 mod 24 = 8, so MAX wraps to 07 and MIN wraps to 16.
        assertEquals(StartGreeting.greeting(7, "Ana"), StartGreeting.greeting(Int.MAX_VALUE, "Ana"))
        assertEquals(StartGreeting.greeting(16, "Ana"), StartGreeting.greeting(Int.MIN_VALUE, "Ana"))
    }

    @Test
    fun lateNightGreetingAlwaysHasTheMoonAndAfternoonAlwaysHasTheSun() {
        for (minute in 0 until 24 * 60) {
            val greeting = StartGreeting.greeting(minute / 60)
            val sky = StartGreeting.skyPosition(minute)
            if (greeting == "Still up?") assertFalse("minute $minute", sky.day)
            if (greeting == "Good afternoon") assertTrue("minute $minute", sky.day)
        }
    }

    @Test
    fun sunAndMoonMirrorEachOtherTwelveHoursApart() {
        for (minute in 0 until 24 * 60) {
            val now = StartGreeting.skyPosition(minute)
            val later = StartGreeting.skyPosition(minute + 12 * 60)
            assertEquals("minute $minute", now.fraction, later.fraction, 0f)
            assertTrue("minute $minute", now.day != later.day)
        }
    }

    @Test
    fun skyPositionStaysOnTheArcAtIntExtremes() {
        // 2^31 mod 1440 = 128, so Int.MAX_VALUE wraps to minute 127 and Int.MIN_VALUE to minute 1312.
        val max = StartGreeting.skyPosition(Int.MAX_VALUE)
        val min = StartGreeting.skyPosition(Int.MIN_VALUE)
        assertEquals(StartGreeting.skyPosition(127), max)
        assertEquals(StartGreeting.skyPosition(1312), min)
        listOf(max, min).forEach { assertTrue("${it.fraction}", it.fraction in 0f..1f) }
    }

    @Test
    fun pickHandlesExtremeSeedsAndCountsWithoutLeavingTheCatalog() {
        val catalog = StartIdeas.ALL.toSet()
        for (seed in listOf(Long.MIN_VALUE, -1L, 0L, Long.MAX_VALUE)) {
            val three = StartIdeas.pick(seed)
            assertEquals("seed $seed", three, StartIdeas.pick(seed))
            assertEquals("seed $seed", 3, three.toSet().size)
            assertTrue("seed $seed", catalog.containsAll(three))

            val all = StartIdeas.pick(seed, Int.MAX_VALUE)
            assertEquals("seed $seed", StartIdeas.ALL.size, all.size)
            assertEquals("seed $seed", catalog, all.toSet())

            assertTrue("seed $seed", StartIdeas.pick(seed, 0).isEmpty())
            assertTrue("seed $seed", StartIdeas.pick(seed, Int.MIN_VALUE).isEmpty())
        }
    }

    @Test
    fun pickingNeverReordersTheCatalog() {
        val before = StartIdeas.ALL.toList()
        for (seed in -20L..20L) StartIdeas.pick(seed, StartIdeas.ALL.size)
        assertEquals(before, StartIdeas.ALL)
    }

    @Test
    fun versionLineTreatsUnicodeSpaceAsMissingAndKeepsOtherTextVerbatim() {
        assertEquals("Version unknown", AboutOrbit.versionLine("\u00A0"))
        assertEquals("Version unknown", AboutOrbit.versionLine("\u2003\u3000"))
        assertEquals("Version 1.0.0-βeta", AboutOrbit.versionLine("1.0.0-βeta"))
        val long = "9".repeat(200)
        assertEquals("Version $long", AboutOrbit.versionLine(long))
    }

    @Test
    fun reflowOfEmptyOrBlankTextHasNoParagraphs() {
        listOf("", "\n", "\r\n\r\n", "  \n \t\n  ", "\n".repeat(1000)).forEach { input ->
            assertEquals(input.length.toString(), emptyList<String>(), AboutOrbit.reflow(input))
        }
    }

    @Test
    fun reflowKeepsUnicodeWordsAndJoinsALongParagraph() {
        assertEquals(
            listOf("Grüße 日本語", "Été \uD83D\uDE00 ok \uD83D\uDE00"),
            AboutOrbit.reflow("Grüße\n  日本語\n\nÉté \uD83D\uDE00 ok\n\t\uD83D\uDE00")
        )
        assertEquals(listOf(List(500) { "word" }.joinToString(" ")), AboutOrbit.reflow("word\n".repeat(500)))
    }

    @Test
    fun savedDataCanOnlyAddReasonsToShowTheSheet() {
        val codes = listOf(Int.MIN_VALUE, -1, 0, 1, 2, Int.MAX_VALUE - 1, Int.MAX_VALUE)
        for (last in codes) for (current in codes) {
            val withoutData = WhatsNew.shouldShow(last, current, hadSavedData = false)
            val withData = WhatsNew.shouldShow(last, current, hadSavedData = true)
            assertEquals("$last -> $current", last > 0 && last < current, withoutData)
            if (withoutData) assertTrue("$last -> $current", withData)
        }
        assertTrue(WhatsNew.shouldShow(Int.MAX_VALUE - 1, Int.MAX_VALUE, hadSavedData = false))
        assertFalse(WhatsNew.shouldShow(Int.MIN_VALUE, 2, hadSavedData = false))
    }

    @Test
    fun firstRunCopyUsesStraightQuotesAndSublinesAreDistinctSentences() {
        val copy = StartGreeting.SUBLINES +
            (0..23).map { StartGreeting.greeting(it) } +
            StartIdeas.ALL.flatMap { listOf(it.title, it.detail, it.draft) } +
            listOf(WhatsNew.TITLE, WhatsNew.SUBTITLE, WhatsNew.DONE, AboutOrbit.WHATS_NEW)
        val curly = listOf('\u2018', '\u2019', '\u201C', '\u201D')
        copy.forEach { line -> assertFalse(line, line.any { it in curly }) }

        assertEquals(StartGreeting.SUBLINES.size, StartGreeting.SUBLINES.toSet().size)
        StartGreeting.SUBLINES.forEach { assertTrue(it, it.endsWith("?") || it.endsWith(".")) }
    }
}
