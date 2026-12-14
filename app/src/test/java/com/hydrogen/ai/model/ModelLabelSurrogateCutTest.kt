package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelLabelSurrogateCutTest {
    private val emoji = "😀"

    private fun hasLoneSurrogate(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c.isHighSurrogate()) {
                if (i + 1 >= text.length || !text[i + 1].isLowSurrogate()) return true
                i += 2
                continue
            }
            if (c.isLowSurrogate()) return true
            i++
        }
        return false
    }

    /** [max] - 1 plain chars, then an emoji whose two halves straddle the limit. */
    private fun across(max: Int, fill: Char = 'x') = fill.toString().repeat(max - 1) + emoji + "tail"

    @Test
    fun savedConnectionLabelKeepsWholeEmoji() {
        val item = SavedConnection(
            route = ProviderRoute.ANTHROPIC_MESSAGES,
            baseUrl = "https://api.example.com",
            modelId = "model-x"
        )
        val renamed = SavedConnections.rename(listOf(item), item, across(SavedConnections.MAX_LABEL)).single()
        assertFalse(hasLoneSurrogate(renamed.label))
        assertEquals("x".repeat(SavedConnections.MAX_LABEL - 1), renamed.label)

        val stored = SavedConnections.encode(listOf(item.copy(label = across(SavedConnections.MAX_LABEL))))
        SavedConnections.decode(stored).forEach { assertFalse(hasLoneSurrogate(it.label)) }
    }

    @Test
    fun errorLogFieldsKeepWholeEmoji() {
        val error = ProviderError(
            category = ProviderErrorCategory.OVERLOADED,
            userMessage = across(ErrorLog.MAX_MESSAGE_LENGTH),
            technicalDetail = across(ErrorLog.MAX_DETAIL_LENGTH),
            sourceLayer = across(ErrorLog.MAX_SOURCE_LAYER_LENGTH)
        )
        val logged = ErrorLog.entryFor(
            "id", error, 1L, service = across(ErrorLog.MAX_SERVICE_LENGTH), baseUrl = "", modelId = "m"
        )
        assertEquals("x".repeat(ErrorLog.MAX_MESSAGE_LENGTH - 1), logged.message)
        assertEquals("x".repeat(ErrorLog.MAX_DETAIL_LENGTH - 1), logged.detail)
        assertEquals("x".repeat(ErrorLog.MAX_SOURCE_LAYER_LENGTH - 1), logged.sourceLayer)
        assertEquals("x".repeat(ErrorLog.MAX_SERVICE_LENGTH - 1), logged.service)

        val stored = ErrorLogEntry(
            id = "stored",
            atEpochMs = 2L,
            category = ProviderErrorCategory.OVERLOADED,
            service = across(ErrorLog.MAX_SERVICE_LENGTH),
            message = across(ErrorLog.MAX_MESSAGE_LENGTH),
            detail = across(ErrorLog.MAX_DETAIL_LENGTH),
            sourceLayer = across(ErrorLog.MAX_SOURCE_LAYER_LENGTH)
        )
        val decoded = ErrorLog.decode(ErrorLog.encode(listOf(stored))).single()
        assertFalse(hasLoneSurrogate(decoded.message))
        assertFalse(hasLoneSurrogate(decoded.detail))
        assertFalse(hasLoneSurrogate(decoded.sourceLayer))
        assertFalse(hasLoneSurrogate(decoded.service.orEmpty()))
    }

    @Test
    fun attachedFileTextAndNameKeepWholeEmoji() {
        val draft = FileAttachPolicy.formatForDraft("a.txt", across(FileAttachPolicy.MAX_TEXT_CHARS), false)
        assertFalse(hasLoneSurrogate(draft))
        assertTrue(draft.contains("(File truncated"))

        val longName = "n".repeat(119) + emoji + ".txt"
        assertFalse(hasLoneSurrogate(FileAttachPolicy.formatForDraft(longName, "hi", false)))
        assertFalse(hasLoneSurrogate(FileAttachPolicy.unsupportedMessage("n".repeat(119) + emoji + ".xyz")))
    }

    @Test
    fun photoRoundNotesKeepWholeEmoji() {
        val notes = across(PhotoReadingPlan.MAX_ROUND_NOTES_CHARS, fill = 'a')
        val block = PhotoReadingPlan.notesBlock(1, listOf(PhotoReadingPlan.RoundNotes(1, 1, notes)))
        assertFalse(hasLoneSurrogate(block))
        assertTrue(block.contains("a".repeat(PhotoReadingPlan.MAX_ROUND_NOTES_CHARS - 1) + " [cut for length]"))
    }
}
