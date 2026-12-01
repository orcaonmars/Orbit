package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.AboutOrbit
import com.hydrogen.ai.model.StartGreeting
import com.hydrogen.ai.model.StartIdeas
import com.hydrogen.ai.model.WhatsNew
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit15OnboardingContractAcceptanceTest {

    private val lateNight = "Still up?"

    @Test
    fun greetingPartitionsTheDayIntoFourContiguousPhrases() {
        val byHour = (0..23).map { StartGreeting.greeting(it) }
        assertEquals(6, byHour.count { it == lateNight })
        assertEquals(7, byHour.count { it == "Good morning" })
        assertEquals(6, byHour.count { it == "Good afternoon" })
        assertEquals(5, byHour.count { it == "Good evening" })

        // Going once around the clock from 05:00 and back to 05:00 changes phrase exactly four times.
        val fromDawn = (5..28).map { StartGreeting.greeting(it) }
        val cyclic = fromDawn + fromDawn.first()
        val changes = cyclic.zipWithNext().count { (a, b) -> a != b }
        assertEquals(4, changes)
        assertEquals(listOf("Good morning", "Good afternoon", "Good evening", lateNight), fromDawn.distinct())

        for (h in 0..23) {
            for (k in -3..3) {
                assertEquals("hour $h, day offset $k", byHour[h], StartGreeting.greeting(h + 24 * k))
            }
        }
    }

    @Test
    fun greetingAddsTheTrimmedNameOnlyWhenTheBaseIsNotLateNight() {
        for (h in 0..23) {
            val base = StartGreeting.greeting(h)
            val expected = if (base == lateNight) base else "$base, Mary Ann"
            assertEquals("hour $h", expected, StartGreeting.greeting(h, "\t Mary Ann \n"))
            assertEquals("hour $h", base, StartGreeting.greeting(h, ""))
            assertEquals("hour $h", base, StartGreeting.greeting(h, "\n\t "))
        }
    }

    @Test
    fun skyPositionHitsQuarterPointsAndHandsOffBetweenSunAndMoon() {
        assertEquals(StartGreeting.SkyPosition(0.25f, day = true), StartGreeting.skyPosition(9 * 60))
        assertEquals(StartGreeting.SkyPosition(0.75f, day = true), StartGreeting.skyPosition(15 * 60))
        assertEquals(StartGreeting.SkyPosition(0.25f, day = false), StartGreeting.skyPosition(21 * 60))
        assertEquals(StartGreeting.SkyPosition(0.75f, day = false), StartGreeting.skyPosition(3 * 60))

        assertEquals(StartGreeting.SkyPosition(719 / 720f, day = true), StartGreeting.skyPosition(18 * 60 - 1))
        assertEquals(StartGreeting.SkyPosition(0f, day = false), StartGreeting.skyPosition(18 * 60))
        assertEquals(StartGreeting.SkyPosition(719 / 720f, day = false), StartGreeting.skyPosition(6 * 60 - 1))
        assertEquals(StartGreeting.SkyPosition(0f, day = true), StartGreeting.skyPosition(6 * 60))
    }

    @Test
    fun skyFractionRisesStrictlyThroughEachHalfOfTheDay() {
        val daytime = (360 until 1080).map { StartGreeting.skyPosition(it) }
        assertTrue(daytime.all { it.day })
        daytime.zipWithNext().forEachIndexed { i, (a, b) ->
            assertTrue("day minute ${360 + i + 1}", b.fraction > a.fraction)
        }

        val nightMinutes = (1080..1439) + (0 until 360)
        val night = nightMinutes.map { StartGreeting.skyPosition(it) }
        assertTrue(night.none { it.day })
        night.zipWithNext().forEachIndexed { i, (a, b) ->
            assertTrue("night minute ${nightMinutes[i + 1]}", b.fraction > a.fraction)
        }
    }

    @Test
    fun pickReturnsTheRequestedNumberOfDistinctIdeasStablyForOneSeed() {
        for (seed in listOf(0L, 7L, 42L, -3L, 20261130L)) {
            for (k in 0..StartIdeas.ALL.size) {
                val picked = StartIdeas.pick(seed, k)
                assertEquals("seed $seed count $k", k, picked.size)
                assertEquals("seed $seed count $k", k, picked.toSet().size)
                assertTrue("seed $seed count $k", StartIdeas.ALL.containsAll(picked))
                assertEquals("seed $seed count $k", picked, StartIdeas.pick(seed, k))
            }
            // A rotation recreates the screen and asks again with the same seed.
            assertEquals(StartIdeas.pick(seed), StartIdeas.pick(seed))
            assertEquals(StartIdeas.pick(seed, 3), StartIdeas.pick(seed))
        }
    }

    @Test
    fun pickAtFullCountIsAPermutationOfAllIdeas() {
        for (seed in listOf(0L, 1L, 42L, -7L, Long.MAX_VALUE, Long.MIN_VALUE)) {
            val all = StartIdeas.pick(seed, StartIdeas.ALL.size)
            assertEquals(StartIdeas.ALL.size, all.size)
            assertEquals(StartIdeas.ALL.toSet(), all.toSet())
            assertEquals(all, StartIdeas.pick(seed, Int.MAX_VALUE))
            assertTrue(StartIdeas.pick(seed, 0).isEmpty())
            assertTrue(StartIdeas.pick(seed, Int.MIN_VALUE).isEmpty())
        }
    }

    @Test
    fun ideaTitlesAndDraftsAreDistinct() {
        assertEquals(StartIdeas.ALL.size, StartIdeas.ALL.map { it.title }.toSet().size)
        assertEquals(StartIdeas.ALL.size, StartIdeas.ALL.map { it.draft }.toSet().size)
    }

    @Test
    fun whatsNewShowsExactlyForARecordedOrEvidencedUpgrade() {
        for (last in 0..5) {
            for (current in 0..5) {
                for (saved in listOf(false, true)) {
                    val expected = last < current && (last > 0 || saved)
                    assertEquals("$last -> $current saved=$saved", expected, WhatsNew.shouldShow(last, current, saved))
                }
            }
        }
    }

    @Test
    fun releaseMetadataStringsAgreeWithEachOther() {
        assertTrue(AboutOrbit.ORBIT_LICENSE_LINE, AboutOrbit.ORBIT_LICENSE_LINE.startsWith(AboutOrbit.NAME))
        assertTrue(AboutOrbit.ORBIT_LICENSE_LINE, AboutOrbit.ORBIT_LICENSE_LINE.contains(AboutOrbit.APACHE_2))
        assertTrue(AboutOrbit.READ_LICENSE, AboutOrbit.READ_LICENSE.contains(AboutOrbit.APACHE_2))
        assertTrue(AboutOrbit.LICENSES_INTRO, AboutOrbit.LICENSES_INTRO.startsWith(AboutOrbit.NAME))
        assertTrue(WhatsNew.TITLE, WhatsNew.TITLE.startsWith("${AboutOrbit.WHATS_NEW} in ${AboutOrbit.NAME} "))
        assertEquals("Version 1.0.0-rc1", AboutOrbit.versionLine("1.0.0-rc1"))

        val modules = AboutOrbit.LIBRARIES.flatMap { it.modules }
        assertEquals(modules.size, modules.toSet().size)
        assertEquals(AboutOrbit.LIBRARIES.size, AboutOrbit.LIBRARIES.map { it.name }.toSet().size)
        assertEquals(AboutOrbit.APACHE_2, AboutOrbit.Library("Synthetic", "Example authors", emptyList()).license)
    }

    @Test
    fun emptyChatCopyFollowsTheSharedHouseRules() {
        val greetings = (0..23).flatMap { listOf(StartGreeting.greeting(it), StartGreeting.greeting(it, "Sam")) }
        val copy = greetings + StartGreeting.SUBLINES +
            StartIdeas.ALL.flatMap { listOf(it.title, it.detail) }
        copy.forEach { line ->
            assertTrue(line, line.isNotEmpty())
            assertEquals(line, line.trim(), line)
            assertFalse(line, line.contains('!'))
            assertFalse(line, line.contains('—'))
            assertFalse(line, line.contains('–'))
            assertFalse(line, line.contains("ChatGPT", ignoreCase = true))
            assertFalse(line, line.contains("Claude", ignoreCase = true))
        }
        assertEquals(StartGreeting.SUBLINES.size, StartGreeting.SUBLINES.toSet().size)
        StartGreeting.SUBLINES.forEach { assertTrue(it, it.endsWith("?") || it.endsWith(".")) }
    }

    @Test
    fun reflowedLicenseParagraphsAreStableWhenReflowedAgain() {
        val synthetic = "Title\r\n\r\nLine one\n  line two\n \t \nLast   word  here"
        val paragraphs = AboutOrbit.reflow(synthetic)
        assertEquals(listOf("Title", "Line one line two", "Last word here"), paragraphs)
        assertEquals(paragraphs, AboutOrbit.reflow(paragraphs.joinToString("\n\n")))
        assertEquals(paragraphs, AboutOrbit.reflow(paragraphs.joinToString("\r\n\r\n")))
        assertTrue(AboutOrbit.reflow("").isEmpty())
        assertTrue(AboutOrbit.reflow("\n\n\n").isEmpty())
    }
}
