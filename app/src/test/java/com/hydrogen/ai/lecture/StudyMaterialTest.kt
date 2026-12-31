package com.hydrogen.ai.lecture

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyMaterialTest {
    @Test fun emptyAndDamagedSegmentsProduceNoDrafts() {
        val damaged = listOf(
            LectureSegment(-1, 2000, "Negative time"),
            LectureSegment(9000, 8000, "Reversed time"),
            LectureSegment(9000, 9000, "Missing interval"),
            LectureSegment(1000, 2000, " \n\t "),
            LectureSegment(1000, 2000, "。？！"),
            LectureSegment(1000, 2000, "Invalid\u0000text"),
            LectureSegment(1000, 2000, "Invalid\uD800text")
        )
        val empty = StudyMaterials(emptyList(), emptyList())
        assertEquals(empty, StudyMaterial.generate(emptyList()))
        assertEquals(empty, StudyMaterial.generate(damaged))
    }

    @Test fun extractsOnlySourceWordsWithTheirOriginalTimestamps() {
        val source = listOf(
            LectureSegment(92_000, 96_000, "Cells produce ATP during cellular respiration."),
            LectureSegment(2000, 7000, "  Plants convert light into chemical energy.  "),
            LectureSegment(24_000, 30_000, "Water moves across a semipermeable membrane.")
        )
        val drafts = StudyMaterial.generate(source)
        assertEquals(
            listOf(
                LectureNote(2000, "Plants convert light into chemical energy."),
                LectureNote(24_000, source[2].text),
                LectureNote(92_000, source[0].text)
            ),
            drafts.notes
        )
        assertEquals(3, drafts.flashcards.size)
        assertGrounded(drafts)
        assertEquals(drafts, StudyMaterial.generate(source))
    }

    @Test fun multilingualClozeDoesNotInventAnAnswerOrTranslateTheLecture() {
        val source = listOf(
            LectureSegment(1000, 4000, "光合作用需要水、二氧化碳和光。"),
            LectureSegment(5000, 8000, "Café et molécules : l'énergie se transforme."),
            LectureSegment(10_000, 14_000, "DNA 🧬 stores genetic information.")
        )
        val drafts = StudyMaterial.generate(source)
        assertEquals(source.map { it.text }, drafts.notes.map { it.text })
        assertEquals(3, drafts.flashcards.size)
        assertGrounded(drafts)
    }

    @Test fun sparseOrAlreadyBlankTextStaysANoteRatherThanAMisleadingCard() {
        val drafts = StudyMaterial.generate(
            listOf(
                LectureSegment(100, 150, "ATP"),
                LectureSegment(200, 250, "水"),
                LectureSegment(300, 600, "The speaker paused… before continuing.")
            )
        )
        assertEquals(3, drafts.notes.size)
        assertTrue(drafts.flashcards.isEmpty())
    }

    @Test fun longLectureDraftsAreBoundedAndCoverTheBeginningAndEnd() {
        val source = (0..200).map { i ->
            LectureSegment(i * 1000L, i * 1000L + 800, "Topic ${i + 1}: chemical reactions conserve matter.")
        }
        val drafts = StudyMaterial.generate(source)
        assertEquals(40, drafts.notes.size)
        assertEquals(40, drafts.flashcards.size)
        assertEquals(0L, drafts.notes.first().timestampMs)
        assertEquals(source.last().startMs, drafts.notes.last().timestampMs)
        assertTrue(drafts.notes.zipWithNext().all { (a, b) -> a.timestampMs < b.timestampMs })
        assertGrounded(drafts)
    }

    @Test fun clipsLongExcerptsWithoutSplittingAnEmojiOrMakingUpWords() {
        val source = LectureSegment(100, 200, "a".repeat(999) + "😀 extra information.")
        val drafts = StudyMaterial.generate(listOf(source))
        val note = drafts.notes.single().text
        assertTrue(note.length <= 1000)
        assertTrue(note.isNotEmpty())
        assertTrue(source.text.startsWith(note))
        assertFalse(note.last().isHighSurrogate())
        assertGrounded(drafts)
    }

    @Test fun longLeadingNoiseCannotLeaveAnExcerptWithOnlyPunctuation() {
        val word = "\uD801\uDC00 useful words"
        val source = LectureSegment(100, 200, ".".repeat(999) + word)
        val note = StudyMaterial.generate(listOf(source)).notes.single()
        assertEquals(word, note.text)
        assertEquals(100L, note.timestampMs)
    }

    @Test fun storedStudyDraftsKeepTheirTimestampAndExactWords() {
        val drafts = StudyMaterial.generate(
            listOf(LectureSegment(12_500, 15_000, "Cells contain inherited genetic instructions."))
        )
        val stored = Json.encodeToString(StudyMaterials.serializer(), drafts)
        assertEquals(drafts, Json.decodeFromString(StudyMaterials.serializer(), stored))
        val segment = LectureSegment(12_500, 15_000, "Cells contain inherited genetic instructions.")
        assertEquals(segment, Json.decodeFromString(LectureSegment.serializer(), Json.encodeToString(LectureSegment.serializer(), segment)))
    }

    /** The only alteration is the visible blank. A learner can always find the source excerpt. */
    private fun assertGrounded(drafts: StudyMaterials) {
        drafts.flashcards.forEach { card ->
            assertTrue(card.question.count { it == '…' } == 1)
            assertTrue(card.answer.isNotBlank())
            assertTrue(card.question.length <= 1000)
            assertTrue(card.answer.length <= 1000)
            assertTrue(drafts.notes.any {
                it.timestampMs == card.timestampMs && it.text == card.question.replace("…", card.answer)
            })
        }
    }
}
