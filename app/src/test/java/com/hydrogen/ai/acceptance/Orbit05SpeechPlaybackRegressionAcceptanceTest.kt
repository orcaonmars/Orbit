package com.hydrogen.ai.acceptance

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

class Orbit05SpeechPlaybackRegressionAcceptanceTest {

    private val extB = "\uD840\uDC00" // U+20000, a CJK Extension B ideograph (one surrogate pair)

    private fun noBrokenPairs(chunks: List<String>): Boolean =
        chunks.none { it.first().isLowSurrogate() || it.last().isHighSurrogate() }

    @Test
    fun earlyCommaBelowOneThirdOfBudgetIsIgnoredWhenHardSplittingCjk() {
        // max = 9, so a comma only counts as a cut point at index >= 3.
        val early = SpeakableText.fromMarkdown("甲,乙丙丁戊己庚辛壬癸子丑")
        val earlyChunks = SpeakableText.chunk(early, max = 9)
        assertEquals(listOf("甲,乙丙丁戊己庚辛", "壬癸子丑"), earlyChunks)
        assertEquals(early, earlyChunks.joinToString(""))

        val atThreshold = SpeakableText.fromMarkdown("甲乙丙,丁戊己庚辛壬癸子丑")
        val thresholdChunks = SpeakableText.chunk(atThreshold, max = 9)
        assertEquals(listOf("甲乙丙,", "丁戊己庚辛壬癸子丑"), thresholdChunks)
        assertEquals(atThreshold, thresholdChunks.joinToString(""))
    }

    @Test
    fun semicolonCutKeepsExtensionBPairsWholeWhenSentenceOverflows() {
        // The 6-unit head ends on a high surrogate; the semicolon cut at index 5 must win.
        val reply = "$extB$extB;$extB$extB$extB"
        val spoken = SpeakableText.fromMarkdown(reply)
        assertEquals(reply, spoken)

        val chunks = SpeakableText.chunk(spoken, max = 6)
        assertEquals(listOf("$extB$extB;", "$extB$extB$extB"), chunks)
        assertTrue(chunks.all { it.length <= 6 })
        assertTrue(noBrokenPairs(chunks))
        assertEquals(reply, chunks.joinToString(""))
    }

    @Test
    fun adjacentCjkLinesPackIntoOneUtteranceOnlyWhenJoinSpaceFits() {
        val spoken = SpeakableText.fromMarkdown("第一行\n\n第二行\n第三行")
        assertEquals("第一行\n\n第二行\n第三行", spoken)

        // 3 + 1 joining space + 3 = 7 fits exactly; the third line no longer fits.
        assertEquals(listOf("第一行 第二行", "第三行"), SpeakableText.chunk(spoken, max = 7))
        assertEquals(listOf("第一行", "第二行", "第三行"), SpeakableText.chunk(spoken, max = 6))
        assertEquals(listOf("第一行 第二行 第三行"), SpeakableText.chunk(spoken))
    }

    @Test
    fun asciiParenthesisAndQuoteDelimitAbbreviationInsideChineseSentence() {
        assertEquals(
            listOf("见(Dr. Wang)的说明.", "好."),
            SpeakableText.chunk(SpeakableText.fromMarkdown("见(Dr. Wang)的说明. 好."), max = 15)
        )
        assertEquals(
            listOf("见\"Mr. Li\"的话.", "好."),
            SpeakableText.chunk(SpeakableText.fromMarkdown("见\"Mr. Li\"的话. 好."), max = 12)
        )
    }

    @Test
    fun hardSplitTailStartsFreshUtteranceBeforeFollowingCjkSentence() {
        val spoken = SpeakableText.fromMarkdown("好. 一二三四五六七八. 再见.")
        // "八." + " 再见." would fit in 7, but hard-split output is never packed with later sentences.
        val chunks = SpeakableText.chunk(spoken, max = 7)
        assertEquals(listOf("好.", "一二三四五六七", "八.", "再见."), chunks)
        assertEquals(listOf("好. 一二三四五六七八. 再见."), SpeakableText.chunk(spoken))

        val generation = PlaybackGeneration()
        generation.advance()
        val pausedAt = generation.indexOf(generation.utteranceId(2))!!
        assertEquals(listOf("八.", "再见."), ReplyPlaybackPolicy.remaining(chunks, pausedAt))
    }

    @Test
    fun cjkTableRowsSpeakAsCommaListsAndSplitOnlyWhenBudgetForces() {
        val spoken = SpeakableText.fromMarkdown("| 名称 | 数值 |\n|---|---|\n| 苹果 | 3 |")
        assertEquals("名称, 数值\n\n苹果, 3", spoken)

        assertEquals(listOf("名称, 数值 苹果, 3"), SpeakableText.chunk(spoken))
        assertEquals(listOf("名称, 数值", "苹果, 3"), SpeakableText.chunk(spoken, max = 6))
        assertEquals(listOf("名称,", "数值", "苹果,", "3"), SpeakableText.chunk(spoken, max = 4))
    }

    @Test
    fun streamingCjkReplyKeepsEarlierChunksStableWhenFenceCloses() {
        val note = SpeakableText.CODE_BLOCK_NOTE
        val partial = "第一句. 看代码:\n```kotlin\nval x = 1"
        val complete = "$partial\n```\n完成了."

        val spokenPartial = SpeakableText.fromMarkdown(partial)
        val spokenComplete = SpeakableText.fromMarkdown(complete)
        assertEquals("第一句. 看代码:\n$note", spokenPartial)
        assertEquals("第一句. 看代码:\n$note\n完成了.", spokenComplete)

        val max = note.length
        val first = SpeakableText.chunk(spokenPartial, max)
        val second = SpeakableText.chunk(spokenComplete, max)
        assertEquals(listOf("第一句. 看代码:", note), first)
        assertEquals(listOf("第一句. 看代码:", note, "完成了."), second)
        assertEquals(first, second.take(first.size))
        assertTrue(second.none { it.contains("val x") })

        val generation = PlaybackGeneration()
        generation.advance()
        val speakingId = generation.utteranceId(1)
        val resumeAt = generation.indexOf(speakingId)!!
        generation.advance()
        assertEquals(listOf(note, "完成了."), ReplyPlaybackPolicy.remaining(second, resumeAt))
        assertNull(generation.indexOf(speakingId))
        assertEquals(1, generation.indexOf(generation.utteranceId(1)))
    }

    @Test
    fun dictatedCornerBracketQuestionMergesTightAndSpaceCutKeepsQuoteWhole() {
        var draft = ""
        for (result in listOf("「", " 真的 ", "吗", "？", "」", "Yes.")) {
            val heard = VoiceInputPolicy.bestTranscript(listOf(null, "  ", result))!!
            draft = VoiceInputPolicy.mergeIntoDraft(draft, heard)
        }
        assertEquals("「真的吗？」 Yes.", draft)

        val spoken = SpeakableText.fromMarkdown(draft)
        assertEquals(draft, spoken)
        assertEquals(listOf("「真的吗？」 Yes."), SpeakableText.chunk(spoken))
        // The full-width question mark is not a boundary; the space cut keeps the quoted clause whole.
        assertEquals(listOf("「真的吗？」", "Yes."), SpeakableText.chunk(spoken, max = 7))
    }

    @Test
    fun dictatedKoreanSentencesSplitAndUseHigherQualityVoiceOverLowerLatency() {
        val draft = VoiceInputPolicy.mergeIntoDraft(
            VoiceInputPolicy.mergeIntoDraft("", VoiceInputPolicy.bestTranscript(listOf("안녕하세요."))!!),
            VoiceInputPolicy.bestTranscript(listOf(" 반갑습니다. "))!!
        )
        assertEquals("안녕하세요. 반갑습니다.", draft)

        val spoken = SpeakableText.fromMarkdown(draft)
        assertEquals(listOf("안녕하세요. 반갑습니다."), SpeakableText.chunk(spoken))
        val chunks = SpeakableText.chunk(spoken, max = 10)
        assertEquals(listOf("안녕하세요.", "반갑습니다."), chunks)

        val voice = TtsVoiceRanker.pick(
            listOf(
                TtsVoiceRanker.Candidate("ko-fast-flat", "ko", "KR", 300, 100, needsNetwork = false, notInstalled = false),
                TtsVoiceRanker.Candidate("ko-slow-rich", "ko", "KR", 400, 500, needsNetwork = false, notInstalled = false),
                TtsVoiceRanker.Candidate("ko-cloud", "ko", "KR", 500, 100, needsNetwork = true, notInstalled = false),
                TtsVoiceRanker.Candidate("ja-best", "ja", "JP", 500, 100, needsNetwork = false, notInstalled = false)
            ),
            "ko", "KR"
        )
        assertEquals("ko-slow-rich", voice?.name)

        val generation = PlaybackGeneration()
        generation.advance()
        val ids = chunks.indices.map { generation.utteranceId(it) }
        assertEquals(listOf(0, 1), ids.map { generation.indexOf(it) })
        assertFalse(ids.toSet().size != chunks.size)
    }
}
