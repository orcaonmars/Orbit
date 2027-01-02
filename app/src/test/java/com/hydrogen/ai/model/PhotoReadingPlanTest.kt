package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a message's photos are read in parts first, how the parts are cut, and what the model and the person see. */
class PhotoReadingPlanTest {

    @Test fun oneRequestCarriesTheLimitTimesAReadableGrid() {
        assertEquals(32, PhotoReadingPlan.perRequest(8))
        assertEquals(8, PhotoReadingPlan.perRequest(8, canCombine = false))
        assertEquals(0, PhotoReadingPlan.perRequest(0))
        assertFalse(PhotoReadingPlan.needsReading(32, 8))
        assertTrue(PhotoReadingPlan.needsReading(33, 8))
        assertTrue(PhotoReadingPlan.needsReading(9, 8, canCombine = false))
        // A connection that takes no photos never reads in parts; the usual "can't take photos" path applies.
        assertFalse(PhotoReadingPlan.needsReading(500, 0))
    }

    @Test fun roundsAreEvenInOrderAndCoverEveryPhotoOnce() {
        assertEquals(listOf(0 until 20, 20 until 40), PhotoReadingPlan.rounds(40, 8))
        for (total in listOf(1, 33, 97, 500, 1001)) {
            for (cap in listOf(1, 3, 5, 8, 20)) {
                val rounds = PhotoReadingPlan.rounds(total, cap)
                assertEquals((0 until total).toList(), rounds.flatMap { it.toList() })
                assertTrue(rounds.all { it.count() <= PhotoReadingPlan.perRequest(cap) })
                val sizes = rounds.map { it.count() }
                assertTrue("uneven for $total at $cap: $sizes", sizes.max() - sizes.min() <= 1)
            }
        }
        assertTrue(PhotoReadingPlan.rounds(10, 0).isEmpty())
        assertTrue(PhotoReadingPlan.rounds(0, 8).isEmpty())
    }

    @Test fun theReadingPromptNumbersThePartAndQuotesTheMessage() {
        val prompt = PhotoReadingPlan.readingPrompt("Which receipt is the most expensive?", 21, 40, 60)
        assertTrue(prompt.contains("60 photos"))
        assertTrue(prompt.contains("photos 21 to 40"))
        assertTrue(prompt.contains("Which receipt is the most expensive?"))
        assertTrue(prompt.contains("\"Photo 21:\""))
        assertTrue(prompt.contains("Don't answer my message yet"))
        assertTrue(PhotoReadingPlan.readingPrompt("  ", 1, 5, 10).contains("(No words, just the photos.)"))
    }

    @Test fun theNotesBlockKeepsOrderAndSaysWhatCouldNotBeRead() {
        val block = PhotoReadingPlan.notesBlock(
            60,
            listOf(
                PhotoReadingPlan.RoundNotes(1, 20, "Photo 1: a cat."),
                PhotoReadingPlan.RoundNotes(21, 40, null),
                PhotoReadingPlan.RoundNotes(41, 60, "Photo 41: a dog.")
            )
        )
        assertTrue(block.startsWith("[Pagoda note: this message has 60 photos"))
        assertTrue(block.contains("read them in 3 parts"))
        val first = block.indexOf("Photos 1 to 20:\nPhoto 1: a cat.")
        val second = block.indexOf("Photos 21 to 40:\nThese couldn't be read this time.")
        val third = block.indexOf("Photos 41 to 60:\nPhoto 41: a dog.")
        assertTrue(first in 0 until second && second < third)
        assertTrue(block.contains("rely on the overview images"))
        assertTrue(block.endsWith("[End of Pagoda's photo notes]"))

        val allRead = PhotoReadingPlan.notesBlock(2, listOf(PhotoReadingPlan.RoundNotes(2, 2, "x")))
        assertTrue(allRead.contains("Photo 2:\nx"))
        assertTrue(allRead.contains("smaller overview of the same photos"))
    }

    @Test fun overlongNotesAreCut() {
        val long = "a".repeat(PhotoReadingPlan.MAX_ROUND_NOTES_CHARS + 500)
        val block = PhotoReadingPlan.notesBlock(1, listOf(PhotoReadingPlan.RoundNotes(1, 1, long)))
        assertTrue(block.contains("[cut for length]"))
        assertTrue(block.length < long.length)
    }

    @Test fun peopleSeePlainWords() {
        assertEquals("Reading photos 21 to 40 of 60", PhotoReadingPlan.progressLabel(21, 40, 60))
        assertEquals("Reading photo 7 of 7", PhotoReadingPlan.progressLabel(7, 7, 7))
        assertEquals(
            "40 photos in 2 rounds. Each round fits 8 grids of up to 4 photos. That's 2 extra requests.",
            PhotoReadingPlan.trayText(40, 8, 2)
        )
        listOf(
            PhotoReadingPlan.trayText(40, 8, 2),
            PhotoReadingPlan.sendNote(40, 2),
            PhotoReadingPlan.progressLabel(1, 2, 3),
            PhotoReadingPlan.notesBlock(3, listOf(PhotoReadingPlan.RoundNotes(1, 3, "n")))
        ).forEach { text ->
            assertFalse(text, text.contains("!") || text.contains("—") || text.contains("–") || text.contains("·"))
        }
    }

    @Test fun trayDistinguishesPhotoNumbersFromGridCapacityAndExtraRequests() {
        fun label(total: Int, cap: Int, combine: Boolean = true): String =
            PhotoReadingPlan.trayText(total, cap, PhotoReadingPlan.rounds(total, cap, combine).size)

        assertEquals("200 photos in 5 rounds. Each round fits 10 grids of up to 4 photos. That's 5 extra requests.",
            label(200, 10))
        assertEquals("214 photos in 6 rounds. Each round fits 10 grids of up to 4 photos. That's 6 extra requests.",
            label(214, 10))
        assertEquals("5 photos in 2 rounds. Each round fits 1 grid of up to 4 photos. That's 2 extra requests.",
            label(5, 1))
        assertEquals("11 photos in 2 rounds. Each round fits 10 photos. That's 2 extra requests.",
            label(11, 10, combine = false))
        assertEquals("2 photos in 2 rounds. Each round fits 1 photo. That's 2 extra requests.",
            label(2, 1, combine = false))
        assertEquals("", label(40, 10))
        assertEquals("", label(1, 10))
        assertEquals("", label(2, 0))
    }

    @Test fun notesAreCountedOnlyWhenPhotosAreReadInParts() {
        // 30 photos on 8 fit in grids: no notes.
        assertEquals(0, PhotoReadingPlan.notesTokens(30, 8))
        // 40 photos: about 100 tokens a note, plus the heading.
        assertEquals(40 * 100 + 100, PhotoReadingPlan.notesTokens(40, 8))
        // 1,000 photos: each part's notes are clipped, so the parts bound the total.
        val parts = PhotoReadingPlan.rounds(1_000, 8, true).size
        assertTrue(PhotoReadingPlan.notesTokens(1_000, 8) <= parts * 2_300 + 100)
    }
}
