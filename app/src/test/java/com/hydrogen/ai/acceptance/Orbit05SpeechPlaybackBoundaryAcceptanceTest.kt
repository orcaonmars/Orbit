package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.PlaybackGeneration
import com.hydrogen.ai.model.ReplyPlaybackPolicy
import com.hydrogen.ai.model.SpeakableText
import com.hydrogen.ai.model.TtsVoiceRanker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class Orbit05SpeechPlaybackBoundaryAcceptanceTest {

    private val extB0 = "\uD840\uDC00" // U+20000
    private val extB1 = "\uD840\uDC01" // U+20001

    private fun hasLoneSurrogate(s: String): Boolean {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= s.length || !Character.isLowSurrogate(s[i + 1])) return true
                i += 2
                continue
            }
            if (Character.isLowSurrogate(c)) return true
            i++
        }
        return false
    }

    private fun withoutWhitespace(s: String): String = s.filter { !it.isWhitespace() }

    @Test
    fun chunkRejectsNonPositiveLimitsEvenForEmptyText() {
        for (max in listOf(0, -1, Int.MIN_VALUE)) {
            for (text in listOf("", "中文")) {
                try {
                    SpeakableText.chunk(text, max)
                    fail("chunk accepted max=$max for text of length ${text.length}")
                } catch (expected: IllegalArgumentException) {
                    // require(max > 0) runs before the empty-text shortcut.
                }
            }
        }
        assertEquals(listOf("中"), SpeakableText.chunk("中", 1))
    }

    @Test
    fun unicodeWhitespaceOnlyInputYieldsNoSpeech() {
        val blank = "\u3000\t\n \u2003\r\n\u3000"
        assertTrue(SpeakableText.chunk(blank).isEmpty())
        assertTrue(SpeakableText.chunk(blank, max = 1).isEmpty())
        assertEquals("", SpeakableText.fromMarkdown(blank))
        assertEquals("", SpeakableText.fromMarkdown(""))
        assertTrue(SpeakableText.chunk(SpeakableText.fromMarkdown("")).isEmpty())
    }

    @Test
    fun utf16UnitBudgetCountsSupplementaryIdeographsAsTwo() {
        val first = "$extB0$extB0."
        val second = "$extB0."
        assertEquals(5, first.length)
        assertEquals(3, second.length)
        val text = "$first $second"

        // 5 + 1 + 3 == 9 UTF-16 units: fits exactly, so both sentences share one utterance.
        assertEquals(listOf(text), SpeakableText.chunk(text, max = 9))
        // One unit less forces a sentence-boundary flush with both pairs intact.
        val split = SpeakableText.chunk(text, max = 8)
        assertEquals(listOf(first, second), split)
        assertFalse(split.any { hasLoneSurrogate(it) })
    }

    @Test
    fun curlyClosingQuoteEndsSentenceButCjkCornerBracketDoesNot() {
        // The closing-character skip set includes U+201D, so the boundary falls after it
        // and the tab run is collapsed to the single joining space.
        val curly = "他说\u201C走!\u201D\t\t然后离开\u3002"
        assertEquals(
            listOf("他说\u201C走!\u201D 然后离开\u3002"),
            SpeakableText.chunk(curly, max = 100)
        )
        // U+300D is not in the skip set, so '!' is followed by a non-space and no boundary
        // is found. The original tabs survive inside the single utterance.
        val corner = "他说\u300C走!\u300D\t\t然后离开\u3002"
        assertEquals(listOf(corner), SpeakableText.chunk(corner, max = 100))
    }

    @Test
    fun carriageReturnVariantsBecomeUtteranceBoundaries() {
        val spoken = SpeakableText.fromMarkdown("第一行\r第二行\r\n第三行")
        assertEquals("第一行\n第二行\n第三行", spoken)
        assertEquals(listOf("第一行", "第二行", "第三行"), SpeakableText.chunk(spoken, max = 3))
        assertEquals(listOf("第一行 第二行 第三行"), SpeakableText.chunk(spoken, max = 100))
    }

    @Test
    fun emojiSequencesStripWholeCodePointsLeavingCjkJoined() {
        val keycap = SpeakableText.fromMarkdown("第1\uFE0F\u20E3名")
        val zwjFamily = SpeakableText.fromMarkdown("家\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67人")
        val flag = SpeakableText.fromMarkdown("中国\uD83C\uDDE8\uD83C\uDDF3队")
        val sunWithSelector = SpeakableText.fromMarkdown("晴\u2600\uFE0F天")

        assertEquals("第1名", keycap)
        assertEquals("家人", zwjFamily)
        assertEquals("中国队", flag)
        assertEquals("晴天", sunWithSelector)
        for (spoken in listOf(keycap, zwjFamily, flag, sunWithSelector)) {
            assertFalse(hasLoneSurrogate(spoken))
            assertEquals(listOf(spoken), SpeakableText.chunk(spoken))
        }
    }

    @Test
    fun cjkGluedToAbbreviationDefeatsAbbreviationGuard() {
        // CJK characters are not token delimiters, so the token is "上海St", not "St",
        // and the period counts as a sentence end.
        assertEquals(
            listOf("上海St. 下一句\u3002"),
            SpeakableText.chunk("上海St.\t下一句\u3002", max = 100)
        )
        // With a space before "St" the token is the abbreviation and no boundary is found.
        val spaced = "上海 St.\t下一句\u3002"
        assertEquals(listOf(spaced), SpeakableText.chunk(spaced, max = 100))
    }

    @Test
    fun cjkEmphasisMarkersAreStrippedAroundNonWordCharacters() {
        val spoken = SpeakableText.fromMarkdown("**重要**\uFF1A请*注意*\u3002")
        assertEquals("重要\uFF1A请注意\u3002", spoken)
        assertFalse(spoken.contains('*'))
        assertEquals(listOf(spoken), SpeakableText.chunk(spoken))
    }

    @Test
    fun boundedLimitSweepKeepsEveryChunkWithinLimitWithoutLosingText() {
        val text = "Orbit 1.0 发布了! 请检查语音播放\uFF0C然后重试\u3002\n" +
            "Dr. Lee said: wait\u2014then go? 好的\t\t继续\n\n最后一句\u3002"
        val expectedContent = withoutWhitespace(text)
        for (max in 1..40) {
            val chunks = SpeakableText.chunk(text, max)
            assertTrue("max=$max produced no chunks", chunks.isNotEmpty())
            for (chunk in chunks) {
                assertTrue("max=$max chunk too long: $chunk", chunk.length <= max)
                assertTrue("max=$max empty chunk", chunk.isNotEmpty())
                assertEquals("max=$max chunk not trimmed", chunk.trim(), chunk)
            }
            assertEquals("max=$max lost or reordered text", expectedContent, withoutWhitespace(chunks.joinToString("")))
            if (max == 1) assertTrue(chunks.all { it.length == 1 })
        }
    }

    @Test
    fun everyUtteranceIdResumesExactSuffixOfChunkedReply() {
        val text = "你好. $extB0$extB1 see. 再见!"
        val chunks = SpeakableText.chunk(text, max = 9)
        assertEquals(listOf("你好.", "$extB0$extB1 see.", "再见!"), chunks)
        assertFalse(chunks.any { hasLoneSurrogate(it) })

        val generation = PlaybackGeneration()
        generation.advance()
        val ids = chunks.indices.map { generation.utteranceId(it) }
        for ((i, id) in ids.withIndex()) {
            val index = generation.indexOf(id)
            assertEquals(i, index)
            assertEquals(chunks.subList(i, chunks.size), ReplyPlaybackPolicy.remaining(chunks, index!!))
        }

        generation.advance()
        for (id in ids) assertNull(generation.indexOf(id))
    }

    @Test
    fun generationIdsRoundTripIntExtremesAndRejectOverflow() {
        val generation = PlaybackGeneration()
        assertEquals("0:0", generation.utteranceId(0))
        assertEquals(0, generation.indexOf("0:0"))
        assertEquals("0:2147483647", generation.utteranceId(Int.MAX_VALUE))
        assertEquals(Int.MAX_VALUE, generation.indexOf(generation.utteranceId(Int.MAX_VALUE)))
        assertNull(generation.indexOf("0:2147483648"))
        assertNull(generation.indexOf("0:"))
        assertNull(generation.indexOf(":0"))
        assertNull(generation.indexOf(""))
        assertNull(generation.indexOf("00:1"))

        generation.advance()
        assertEquals("1:2147483647", generation.utteranceId(Int.MAX_VALUE))
        assertNull(generation.indexOf("0:2147483647"))
        assertEquals(Int.MAX_VALUE, generation.indexOf("1:2147483647"))
    }

    @Test
    fun cjkVoicePickFoldsCaseAndPrefersRegionOverQuality() {
        fun voice(
            name: String,
            language: String,
            country: String,
            quality: Int,
            needsNetwork: Boolean = false,
            notInstalled: Boolean = false
        ) = TtsVoiceRanker.Candidate(
            name = name,
            language = language,
            country = country,
            quality = quality,
            latency = 200,
            needsNetwork = needsNetwork,
            notInstalled = notInstalled
        )

        val voices = listOf(
            voice("cn-rich", "zh", "CN", 500),
            voice("tw-cloud", "zh", "TW", 500, needsNetwork = true),
            voice("tw-absent", "zh", "TW", 500, notInstalled = true),
            voice("ja-rich", "ja", "JP", 500),
            voice("tw-basic", "Zh", "tw", 300)
        )
        assertEquals("tw-basic", TtsVoiceRanker.pick(voices, "ZH", "TW")?.name)
        assertEquals("cn-rich", TtsVoiceRanker.pick(voices, "zh", "cn")?.name)
        assertNull(TtsVoiceRanker.pick(voices, "ko", "KR"))
        assertNull(TtsVoiceRanker.pick(emptyList(), "zh", "CN"))
    }
}
