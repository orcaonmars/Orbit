package com.hydrogen.ai.behavior

import com.hydrogen.ai.model.AboutOrbit
import com.hydrogen.ai.model.StartIdeas
import com.hydrogen.ai.model.WhatsNew
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingBoundaryTest {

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
    fun firstRunCopyUsesStraightQuotes() {
        val copy = StartIdeas.ALL.flatMap { listOf(it.title, it.detail, it.draft) } +
            listOf(WhatsNew.TITLE, WhatsNew.SUBTITLE, WhatsNew.DONE, AboutOrbit.WHATS_NEW)
        val curly = listOf('\u2018', '\u2019', '\u201C', '\u201D')
        copy.forEach { line -> assertFalse(line, line.any { it in curly }) }
    }
}
