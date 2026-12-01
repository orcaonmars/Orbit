package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceInputPolicyTest {

    @Test
    fun picksFirstNonBlankResultTrimmedAndCapped() {
        assertEquals("hello world", VoiceInputPolicy.bestTranscript(listOf("  ", null, " hello world ", "other")))
        assertNull(VoiceInputPolicy.bestTranscript(null))
        assertNull(VoiceInputPolicy.bestTranscript(listOf("", "   ")))
        val long = "a".repeat(VoiceInputPolicy.MAX_TRANSCRIPT_CHARS + 10)
        assertEquals(VoiceInputPolicy.MAX_TRANSCRIPT_CHARS, VoiceInputPolicy.bestTranscript(listOf(long))!!.length)
    }

    @Test
    fun bestTranscriptDoesNotSplitSurrogatePairAtCap() {
        val splitAtBoundary = "a".repeat(VoiceInputPolicy.MAX_TRANSCRIPT_CHARS - 1) + "\uD83D\uDE00"
        val capped = VoiceInputPolicy.bestTranscript(listOf(splitAtBoundary))!!
        assertEquals(VoiceInputPolicy.MAX_TRANSCRIPT_CHARS - 1, capped.length)
        assertFalse(capped.last().isHighSurrogate())

        val fitsAtBoundary = "a".repeat(VoiceInputPolicy.MAX_TRANSCRIPT_CHARS - 2) + "\uD83D\uDE00b"
        val intact = VoiceInputPolicy.bestTranscript(listOf(fitsAtBoundary))!!
        assertEquals(VoiceInputPolicy.MAX_TRANSCRIPT_CHARS, intact.length)
        assertTrue(intact.endsWith("\uD83D\uDE00"))
    }

    @Test
    fun appendsToDraftWithOneSpace() {
        assertEquals("hi there", VoiceInputPolicy.mergeIntoDraft("", " hi there "))
        assertEquals("hi there", VoiceInputPolicy.mergeIntoDraft("   ", "hi there"))
        assertEquals("Summarize this and more", VoiceInputPolicy.mergeIntoDraft("Summarize this", "and more"))
        assertEquals("line one\nmore", VoiceInputPolicy.mergeIntoDraft("line one\n", "more"))
    }

    @Test
    fun mergeIntoDraftOmitsSpaceBeforeClosingPunctuation() {
        listOf(",", ".", "?", "!", ":", ";", ")", "]", "}", "”", "’", "，", "。").forEach { punct ->
            assertEquals("Hello$punct", VoiceInputPolicy.mergeIntoDraft("Hello", punct))
        }
    }

    @Test
    fun mergeIntoDraftOmitsSpaceAfterOpeningBracketsAndQuotes() {
        listOf("(", "[", "{", "“", "‘").forEach { open ->
            assertEquals("${open}text", VoiceInputPolicy.mergeIntoDraft(open, "text"))
        }
    }

    @Test
    fun mergeIntoDraftOmitsSpaceBetweenCjkScripts() {
        assertEquals("你好世界", VoiceInputPolicy.mergeIntoDraft("你好", "世界"))
        assertEquals("こんにちは世界", VoiceInputPolicy.mergeIntoDraft("こんにちは", "世界"))
        assertEquals("カタカナテスト", VoiceInputPolicy.mergeIntoDraft("カタカナ", "テスト"))
    }

    @Test
    fun mergeIntoDraftOmitsSpaceAcrossCjkPunctuationAndMarks() {
        assertEquals("你好。世界", VoiceInputPolicy.mergeIntoDraft("你好。", "世界"))
        assertEquals("はい、そうです", VoiceInputPolicy.mergeIntoDraft("はい、", "そうです"))
        assertEquals("真的！好", VoiceInputPolicy.mergeIntoDraft("真的！", "好"))
        assertEquals("コーヒーください", VoiceInputPolicy.mergeIntoDraft("コーヒー", "ください"))
        assertEquals("他说「好」", VoiceInputPolicy.mergeIntoDraft("他说", "「好」"))
        assertEquals("Hello 世界", VoiceInputPolicy.mergeIntoDraft("Hello", "世界"))
    }

    @Test
    fun mergeIntoDraftKeepsSpaceForKoreanHangul() {
        assertEquals("안녕 하세요", VoiceInputPolicy.mergeIntoDraft("안녕", "하세요"))
    }

    @Test
    fun mergeIntoDraftHandlesSupplementaryEmojiAtDraftEnd() {
        assertEquals("Hello \uD83D\uDE00 world", VoiceInputPolicy.mergeIntoDraft("Hello \uD83D\uDE00", "world"))
        assertEquals("Hello \uD83D\uDE00!", VoiceInputPolicy.mergeIntoDraft("Hello \uD83D\uDE00", "!"))
    }

    @Test
    fun emptyTranscriptLeavesDraftUntouched() {
        assertEquals("keep me ", VoiceInputPolicy.mergeIntoDraft("keep me ", "   "))
    }

    @Test
    fun micOnlyReplacesSendWhenThereIsNothingToSend() {
        assertTrue(VoiceInputPolicy.showMicInsteadOfSend(true, false, "", false))
        assertFalse(VoiceInputPolicy.showMicInsteadOfSend(false, false, "", false))
        assertFalse(VoiceInputPolicy.showMicInsteadOfSend(true, true, "", false))
        assertFalse(VoiceInputPolicy.showMicInsteadOfSend(true, false, "draft", false))
        assertFalse(VoiceInputPolicy.showMicInsteadOfSend(true, false, "", true))
    }
}
