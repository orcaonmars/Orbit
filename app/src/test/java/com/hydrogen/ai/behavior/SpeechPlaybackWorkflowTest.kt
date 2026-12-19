package com.hydrogen.ai.behavior

import com.hydrogen.ai.model.Dictation
import com.hydrogen.ai.model.PlaybackGeneration
import com.hydrogen.ai.model.ReplyPlaybackPolicy
import com.hydrogen.ai.model.SpeakableText
import com.hydrogen.ai.model.TtsVoiceRanker
import com.hydrogen.ai.model.VoiceInputPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechPlaybackWorkflowTest {

    private val extB0 = "\uD840\uDC00" // U+20000, CJK Extension B
    private val extB1 = "\uD840\uDC01" // U+20001, CJK Extension B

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

    private fun fourSentenceReplyChunks(): List<String> =
        SpeakableText.chunk(SpeakableText.fromMarkdown("第一句. 第二句! 第三句? 第四句."), max = 4)

    @Test
    fun dictationAndRecognizerCapsAgreeOnSupplementaryBoundary() {
        // A whole dictation and one recognizer stretch have different caps, cut by the same rule.
        for ((max, cap) in listOf<Pair<Int, (String) -> String?>>(
            Dictation.MAX_TRANSCRIPT_CHARS to { Dictation.transcript(it, "") },
            VoiceInputPolicy.MAX_TRANSCRIPT_CHARS to { VoiceInputPolicy.bestTranscript(listOf(it)) }
        )) {
            val pairStraddlesCap = "a".repeat(max - 1) + extB0
            val pairFitsCap = "a".repeat(max - 2) + extB0 + "b"
            val bmpCjkOverCap = "字".repeat(max + 1)
            for (input in listOf(pairStraddlesCap, pairFitsCap, bmpCjkOverCap)) {
                val kept = cap(input)!!
                assertFalse(hasLoneSurrogate(kept))
                assertTrue(kept.length <= max)
            }
            assertEquals("a".repeat(max - 1), cap(pairStraddlesCap))
            assertTrue(cap(pairFitsCap)!!.endsWith(extB0))
            assertEquals("字".repeat(max), cap(bmpCjkOverCap))
        }
    }

    @Test
    fun dictatedExtensionBTextJoinsChineseDraftAndIsSpokenUnchanged() {
        val transcript = VoiceInputPolicy.bestTranscript(listOf(" ", "$extB0${extB1}是古字。 "))
        assertEquals("$extB0${extB1}是古字。", transcript)

        val merged = VoiceInputPolicy.mergeIntoDraft("我想读", transcript!!)
        assertEquals("我想读$extB0${extB1}是古字。", merged)
        assertEquals("${extB0}世界", VoiceInputPolicy.mergeIntoDraft(extB0, "世界"))

        val withLatin = VoiceInputPolicy.mergeIntoDraft(merged, "OK")
        assertEquals("$merged OK", withLatin)

        val spoken = SpeakableText.fromMarkdown(withLatin)
        assertEquals(withLatin, spoken)
        val chunks = SpeakableText.chunk(spoken)
        assertEquals(listOf(withLatin), chunks)
        assertFalse(chunks.any { hasLoneSurrogate(it) })
    }

    @Test
    fun cjkMarkdownListSpeaksOneItemPerUtteranceAndResumesAtPausedItem() {
        val spoken = SpeakableText.fromMarkdown("## 标题\n- **第一项**\n- 第二项")
        assertEquals("标题\n第一项\n第二项", spoken)

        assertEquals(listOf("标题 第一项 第二项"), SpeakableText.chunk(spoken))

        val chunks = SpeakableText.chunk(spoken, max = 3)
        assertEquals(listOf("标题", "第一项", "第二项"), chunks)

        val generation = PlaybackGeneration()
        generation.advance()
        val ids = chunks.indices.map { generation.utteranceId(it) }
        val pausedAt = generation.indexOf(ids[1])
        assertEquals(1, pausedAt)
        assertEquals(listOf("第一项", "第二项"), ReplyPlaybackPolicy.remaining(chunks, pausedAt!!))
    }

    @Test
    fun ideographicSpaceAfterAsciiStopEndsSentenceButNotAfterFullWidthStop() {
        val asciiStop = SpeakableText.fromMarkdown("你好.\u3000世界.")
        assertEquals("你好.\u3000世界.", asciiStop)
        assertEquals(listOf("你好.", "世界."), SpeakableText.chunk(asciiStop, max = 3))
        assertEquals(listOf("你好. 世界."), SpeakableText.chunk(asciiStop, max = 7))

        val fullWidthStop = "你好。\u3000世界"
        assertEquals(listOf(fullWidthStop), SpeakableText.chunk(fullWidthStop, max = 20))
        assertEquals(listOf("你好。", "世界"), SpeakableText.chunk(fullWidthStop, max = 3))
    }

    @Test
    fun nestedPauseResumeAcrossGenerationsComposesChunkOffsets() {
        val chunks = fourSentenceReplyChunks()
        assertEquals(listOf("第一句.", "第二句!", "第三句?", "第四句."), chunks)

        val generation = PlaybackGeneration()
        generation.advance()
        val firstIds = chunks.indices.map { generation.utteranceId(it) }
        val firstPause = generation.indexOf(firstIds[1])!!
        val secondQueue = ReplyPlaybackPolicy.remaining(chunks, firstPause)

        generation.advance()
        assertNull(generation.indexOf(firstIds[1]))
        val secondIds = secondQueue.indices.map { generation.utteranceId(it) }
        val secondPause = generation.indexOf(secondIds[1])!!
        val thirdQueue = ReplyPlaybackPolicy.remaining(secondQueue, secondPause)

        assertEquals(ReplyPlaybackPolicy.remaining(chunks, firstPause + secondPause), thirdQueue)
        assertEquals(listOf("第三句?", "第四句."), thirdQueue)
    }

    @Test
    fun currentGenerationIndexPastQueueEndReplaysOnlyFinalChunk() {
        val chunks = fourSentenceReplyChunks()
        val generation = PlaybackGeneration()
        generation.advance()
        val staleId = generation.utteranceId(0)
        generation.advance()

        assertNull(generation.indexOf(staleId))

        val farIndex = generation.indexOf(generation.utteranceId(99))
        assertEquals(99, farIndex)
        assertEquals(listOf("第四句."), ReplyPlaybackPolicy.remaining(chunks, farIndex!!))

        val justPast = generation.indexOf(generation.utteranceId(chunks.size))!!
        assertEquals(
            ReplyPlaybackPolicy.remaining(chunks, chunks.lastIndex),
            ReplyPlaybackPolicy.remaining(chunks, justPast)
        )
    }

    @Test
    fun japaneseReplyGetsLowLatencyOnDeviceVoiceAndExclamationBreak() {
        val voices = listOf(
            TtsVoiceRanker.Candidate("ja-cloud", "ja", "JP", 500, 100, needsNetwork = true, notInstalled = false),
            TtsVoiceRanker.Candidate("ja-missing", "ja", "JP", 500, 100, needsNetwork = false, notInstalled = true),
            TtsVoiceRanker.Candidate("ja-b", "ja", "JP", 300, 200, needsNetwork = false, notInstalled = false),
            TtsVoiceRanker.Candidate("ja-a", "ja", "JP", 300, 400, needsNetwork = false, notInstalled = false),
            TtsVoiceRanker.Candidate("ko-1", "ko", "KR", 500, 100, needsNetwork = false, notInstalled = false)
        )
        assertEquals("ja-b", TtsVoiceRanker.pick(voices, "JA", "jp")?.name)
        assertEquals("ko-1", TtsVoiceRanker.pick(voices, "ko", "")?.name)
        assertNull(TtsVoiceRanker.pick(voices, "zh", "CN"))

        val spoken = SpeakableText.fromMarkdown("**こんにちは**!\nカタカナです。")
        assertEquals("こんにちは!\nカタカナです。", spoken)
        assertEquals(listOf("こんにちは! カタカナです。"), SpeakableText.chunk(spoken))
        assertEquals(listOf("こんにちは!", "カタカナです。"), SpeakableText.chunk(spoken, max = 7))
    }

    @Test
    fun cjkEllipsisStaysOneUtteranceUntilBudgetForcesSpaceCut() {
        val ellipsis = SpeakableText.fromMarkdown("等等... 好的.")
        assertEquals(listOf("等等... 好的."), SpeakableText.chunk(ellipsis, max = 9))
        assertEquals(listOf("等等...", "好的."), SpeakableText.chunk(ellipsis, max = 8))

        val interrobang = SpeakableText.fromMarkdown("等等?! 好的.")
        assertEquals(listOf("等等?! 好的."), SpeakableText.chunk(interrobang, max = 9))
        assertEquals(listOf("等等?!", "好的."), SpeakableText.chunk(interrobang, max = 4))
    }
}
