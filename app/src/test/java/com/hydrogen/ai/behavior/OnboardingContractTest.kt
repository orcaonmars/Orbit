package com.hydrogen.ai.behavior

import com.hydrogen.ai.model.AboutOrbit
import com.hydrogen.ai.model.StartIdeas
import com.hydrogen.ai.model.WhatsNew
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingContractTest {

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
        assertTrue(AboutOrbit.ORBIT_LICENSE_LINE, AboutOrbit.ORBIT_LICENSE_LINE.contains(AboutOrbit.AGPL_3))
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
        val copy = StartIdeas.ALL.flatMap { listOf(it.title, it.detail) }
        copy.forEach { line ->
            assertTrue(line, line.isNotEmpty())
            assertEquals(line, line.trim(), line)
            assertFalse(line, line.contains('!'))
            assertFalse(line, line.contains('—'))
            assertFalse(line, line.contains('–'))
            assertFalse(line, line.contains("ChatGPT", ignoreCase = true))
            assertFalse(line, line.contains("Claude", ignoreCase = true))
        }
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
