package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.PlaybackGeneration
import com.hydrogen.ai.model.ReplyPlaybackPolicy
import com.hydrogen.ai.model.SpeakableText
import com.hydrogen.ai.model.TtsVoiceRanker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit05SpeechPlaybackContractAcceptanceTest {

    private val extB0 = "\uD840\uDC00" // U+20000, CJK Extension B
    private val extB1 = "\uD840\uDC01" // U+20001
    private val extB2 = "\uD840\uDC02" // U+20002

    private fun isWellFormedUtf16(s: String): Boolean {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c.isHighSurrogate()) {
                if (i + 1 >= s.length || !s[i + 1].isLowSurrogate()) return false
                i += 2
            } else if (c.isLowSurrogate()) {
                return false
            } else {
                i++
            }
        }
        return true
    }

    @Test
    fun unpunctuatedBmpCjkIsHardSplitAtExactLimitWithoutLoss() {
        val text = "你好世界今天天气很好"
        val chunks = SpeakableText.chunk(text, max = 4)
        assertEquals(listOf("你好世界", "今天天气", "很好"), chunks)
        assertTrue(chunks.all { it.length <= 4 })
        assertEquals(text, chunks.joinToString(""))
    }

    @Test
    fun fullWidthStopsAreNotBoundariesButLineBreaksAre() {
        assertEquals(listOf("你好。世界！"), SpeakableText.chunk("你好。世界！", max = 6))
        assertEquals(
            listOf("你好。世界！", "再见。"),
            SpeakableText.chunk("你好。世界！\n再见。", max = 6)
        )
        assertEquals(
            listOf("你好。世界！ 再见。"),
            SpeakableText.chunk("你好。世界！\n\n再见。", max = 20)
        )
    }

    @Test
    fun supplementaryIdeographsStayWholeAcrossAsciiSentenceBoundaries() {
        val text = "$extB0$extB1 one. Two $extB2."
        val split = SpeakableText.chunk(text, max = 9)
        assertEquals(listOf("$extB0$extB1 one.", "Two $extB2."), split)
        assertTrue(split.all { isWellFormedUtf16(it) })

        assertEquals(listOf(text), SpeakableText.chunk(text, max = 20))
    }

    @Test
    fun spaceCutHardSplitKeepsSupplementaryPairsIntact() {
        val piece = "$extB0$extB0 $extB0$extB0 $extB0$extB0"
        val chunks = SpeakableText.chunk(piece, max = 9)
        assertEquals(listOf("$extB0$extB0 $extB0$extB0", "$extB0$extB0"), chunks)
        assertTrue(chunks.all { isWellFormedUtf16(it) && it.length <= 9 })
    }

    @Test
    fun hardSplitCutsAfterAsciiPunctuationAndEmDashButNotFullWidthComma() {
        assertEquals(
            listOf("一二三四\u2014", "五六七八九十"),
            SpeakableText.chunk("一二三四\u2014五六七八九十", max = 8)
        )
        assertEquals(
            listOf("一二三四,", "五六七八九十"),
            SpeakableText.chunk("一二三四,五六七八九十", max = 8)
        )
        assertEquals(
            listOf("一二三四\uFF0C五六七", "八九十"),
            SpeakableText.chunk("一二三四\uFF0C五六七八九十", max = 8)
        )
        // A punctuation mark before max / 3 is ignored and the cut falls back to max.
        assertEquals(
            listOf("一,二三四五六七", "八九十"),
            SpeakableText.chunk("一,二三四五六七八九十", max = 8)
        )
    }

    @Test
    fun mixedPunctuationRunsSplitButGluedAsciiPeriodDoesNot() {
        assertEquals(
            listOf("真的?!", "是的!!", "好."),
            SpeakableText.chunk("真的?! 是的!! 好.", max = 5)
        )
        assertEquals(
            listOf("第一句.第二句.", "第三句."),
            SpeakableText.chunk("第一句.第二句. 第三句.", max = 8)
        )
    }

    @Test
    fun markdownReplyStripsEmojiButKeepsExtensionBIdeographsThroughChunking() {
        val spoken = SpeakableText.fromMarkdown(
            "**重要** \uD83D\uDC4D\uD83C\uDFFD $extB0 ready! 下一步 \u2705"
        )
        assertEquals("重要 $extB0 ready! 下一步", spoken)
        assertTrue(isWellFormedUtf16(spoken))

        val chunks = SpeakableText.chunk(spoken, max = 12)
        assertEquals(listOf("重要 $extB0 ready!", "下一步"), chunks)
        assertTrue(chunks.all { isWellFormedUtf16(it) })
    }

    @Test
    fun longMixedScriptReplyChunksLosslesslyOnSentenceBoundaries() {
        val sentences = (1..60).map { "第${it}句$extB0 ok." }
        val text = sentences.joinToString(" ")
        val chunks = SpeakableText.chunk(text)

        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= SpeakableText.MAX_SENTENCE_CHUNK })
        assertTrue(chunks.all { isWellFormedUtf16(it) })
        assertTrue(chunks.all { it.startsWith("第") && it.endsWith("ok.") })
        assertEquals(text, chunks.joinToString(" "))
        assertEquals(
            text.codePointCount(0, text.length) - (chunks.size - 1),
            chunks.sumOf { it.codePointCount(0, it.length) }
        )
    }

    @Test
    fun replyPlaybackPauseResumeAndReplaceWorkflow() {
        val spoken = SpeakableText.fromMarkdown("## 总结\n\n**第一点** 很重要. Second point is here! 第三点?")
        assertEquals("总结\n\n第一点 很重要. Second point is here! 第三点?", spoken)

        val chunks = SpeakableText.chunk(spoken, max = 21)
        assertEquals(listOf("总结 第一点 很重要.", "Second point is here!", "第三点?"), chunks)

        val generation = PlaybackGeneration()
        generation.advance()
        val ids = chunks.indices.map { generation.utteranceId(it) }
        assertEquals(listOf("1:0", "1:1", "1:2"), ids)
        assertEquals(0, generation.indexOf(ids[0]))
        assertEquals(1, generation.indexOf(ids[1]))

        // Pause during chunk 1: resume must restart that chunk, not skip it.
        val resumeQueue = ReplyPlaybackPolicy.remaining(chunks, 1)
        assertEquals(listOf("Second point is here!", "第三点?"), resumeQueue)

        generation.advance() // flushed queue
        assertNull(generation.indexOf(ids[1]))
        val resumedIds = resumeQueue.indices.map { generation.utteranceId(it) }
        assertEquals(listOf("2:0", "2:1"), resumedIds)
        assertEquals("第三点?", resumeQueue[generation.indexOf(resumedIds[1])!!])

        generation.advance() // a new reply replaces the resumed queue
        assertNull(generation.indexOf(resumedIds[0]))
        assertNull(generation.indexOf(resumedIds[1]))
    }

    @Test
    fun generationIdsRejectPrefixCollisionsAndMalformedTails() {
        val generation = PlaybackGeneration()
        assertEquals(0, generation.indexOf(generation.utteranceId(0)))

        generation.advance()
        val early = generation.utteranceId(3)
        assertEquals("1:3", early)
        repeat(9) { generation.advance() }

        assertEquals("10:3", generation.utteranceId(3))
        assertEquals(3, generation.indexOf("10:3"))
        assertNull(generation.indexOf(early))
        assertNull(generation.indexOf("0:0"))
        assertNull(generation.indexOf("100:3"))
        assertNull(generation.indexOf(":3"))
        assertNull(generation.indexOf("10:3:1"))
        assertNull(generation.indexOf("10:"))
        assertNull(generation.indexOf("10:x"))
        assertNull(generation.indexOf("10:2147483648"))
        assertEquals(Int.MAX_VALUE, generation.indexOf(generation.utteranceId(Int.MAX_VALUE)))
    }

    @Test
    fun speedChangesNormalizeExactlyAndNeverAlterResumedChunks() {
        val chunks = listOf("第一段。", "Second $extB0 part.", "第三段！")

        assertEquals(1.5f, ReplyPlaybackPolicy.normalizeSpeed(1.5f), 0f)
        assertEquals(1f, ReplyPlaybackPolicy.normalizeSpeed(Math.nextUp(1.25f)), 0f)
        assertEquals(1f, ReplyPlaybackPolicy.normalizeSpeed(Math.nextDown(2f)), 0f)
        assertEquals(1f, ReplyPlaybackPolicy.normalizeSpeed(Float.POSITIVE_INFINITY), 0f)
        assertEquals(1f, ReplyPlaybackPolicy.normalizeSpeed(-1.5f), 0f)

        for (i in chunks.indices) {
            val rest = ReplyPlaybackPolicy.remaining(chunks, i)
            assertEquals(chunks.size - i, rest.size)
            assertSame(chunks[i], rest.first())
            assertEquals(chunks.drop(i), rest)
        }
        assertTrue(ReplyPlaybackPolicy.remaining(chunks, 1).all { isWellFormedUtf16(it) })
    }

    @Test
    fun chineseVoiceSelectionFollowsLocaleChange() {
        fun voice(name: String, lang: String, country: String, quality: Int, network: Boolean = false, missing: Boolean = false) =
            TtsVoiceRanker.Candidate(
                name = name, language = lang, country = country, quality = quality,
                latency = 200, needsNetwork = network, notInstalled = missing
            )

        val voices = listOf(
            voice("zh-TW-rich", "zh", "TW", 500),
            voice("zh-CN-cloud", "zh", "CN", 500, network = true),
            voice("zh-CN-missing", "zh", "CN", 500, missing = true),
            voice("zh-CN-local-b", "ZH", "cn", 300),
            voice("zh-CN-local-a", "zh", "CN", 350)
        )

        assertEquals("zh-CN-local-a", TtsVoiceRanker.pick(voices, "zh", "CN")?.name)
        assertEquals("zh-CN-local-a", TtsVoiceRanker.pick(voices, "ZH", "cn")?.name)
        // Locale without a country: quality decides, so the Taiwan voice wins.
        assertEquals("zh-TW-rich", TtsVoiceRanker.pick(voices, "zh", "")?.name)
        assertNull(TtsVoiceRanker.pick(voices, "ja", "JP"))
    }
}
