package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatListGrouping
import com.hydrogen.ai.model.ChatListGrouping.Group
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.ChatSearch
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationListTools
import com.hydrogen.ai.model.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import kotlin.random.Random

class Orbit02ConversationSearchBoundaryAcceptanceTest {

    private val utc = ZoneOffset.UTC
    private val now = Instant.parse("2026-11-20T12:00:00Z").toEpochMilli()
    private val hourMs = 3_600_000L

    private fun cp(vararg codePoints: Int): String =
        codePoints.joinToString("") { String(Character.toChars(it)) }

    private fun conv(id: String, title: String, vararg texts: String) = Conversation(
        id = id,
        title = title,
        createdAtEpochMs = 1L,
        updatedAtEpochMs = 1L,
        messages = texts.mapIndexed { i, text ->
            ChatMessage(
                id = "$id-$i",
                correlationId = "c",
                role = MessageRole.USER,
                content = text,
                createdAtEpochMs = 1L
            )
        }
    )

    @Test
    fun emptyCorpusAndUnicodeWhitespaceQueriesProduceNoResults() {
        val ideographicSpace = "\u3000"
        assertEquals(emptyList<IntRange>(), ChatSearch.matchRanges("orbit", ideographicSpace))
        assertEquals(emptyList<IntRange>(), ChatSearch.matchRanges("", "\u00E9"))
        assertFalse(ChatSearch.hasMatch("orbit", ideographicSpace))
        assertNull(ChatSearch.snippet("orbit", "\t\n"))
        assertNull(ChatSearch.snippet("", "orbit"))
        assertEquals("", ChatSearch.plain(""))
        assertEquals("", ChatSearch.plain("```\n```"))

        assertEquals(emptyList<Conversation>(), ConversationListTools.filter(emptyList(), "orbit"))
        assertEquals(emptyList<Conversation>(), ConversationListTools.searchable(emptyList()))
        assertEquals(emptyList<Conversation>(), ConversationListTools.forDrawer(emptyList()))

        val list = listOf(conv("a", "Orbit", "hello"), conv("b", "Other", "world"))
        assertEquals(list, ConversationListTools.filter(list, ideographicSpace))
        assertNull(ConversationListTools.preview(list[0], ideographicSpace))
    }

    @Test
    fun mathematicalAndFullwidthLettersFoldToAsciiWithWholeCodePointRanges() {
        // Mathematical bold "Orbit": five supplementary code points, ten UTF-16 chars.
        val bold = cp(0x1D40E, 0x1D42B, 0x1D41B, 0x1D422, 0x1D42D)
        assertEquals(10, bold.length)
        val text = "$bold plan"

        assertEquals(listOf(0..9), ChatSearch.matchRanges(text, "orbit"))
        assertEquals(bold, text.substring(0..9))
        assertEquals(listOf(0..14), ChatSearch.matchRanges(text, "ORBIT plan"))
        assertTrue(ChatSearch.hasMatch(text, "Orbit"))
        assertEquals(listOf(3..7), ChatSearch.matchRanges("my orbit", bold))

        val fullwidth = "\uFF2F\uFF32\uFF22\uFF29\uFF34"
        assertEquals(listOf(0..4), ChatSearch.matchRanges(fullwidth, "orbit"))
    }

    @Test
    fun unpairedSurrogatesNeitherThrowNorShiftLaterRanges() {
        val text = "\uD83D orbit \uDE80 orbit"
        assertEquals(15, text.length)
        assertEquals(listOf(2..6, 10..14), ChatSearch.matchRanges(text, "ORBIT"))
        assertTrue(ChatSearch.hasMatch(text, "orbit"))
        assertEquals(text, ChatSearch.snippet(text, "orbit"))
    }

    @Test
    fun partialExpansionMatchHighlightsWholeSourceLetter() {
        val thor = "\u00DE\u00F3r"
        assertEquals(listOf(0..0), ChatSearch.matchRanges(thor, "h"))
        assertEquals(listOf(0..1), ChatSearch.matchRanges(thor, "ho"))
        assertEquals(listOf(0..2), ChatSearch.matchRanges(thor, "thor"))

        val strasse = "Stra\u00DFe"
        assertEquals(listOf(0..4), ChatSearch.matchRanges(strasse, "stras"))
        assertEquals("Stra\u00DF", strasse.substring(0..4))
        assertEquals(listOf(4..5), ChatSearch.matchRanges(strasse, "se"))
    }

    @Test
    fun foldedLengthDecidesWhenQueryIsLongerThanSourceText() {
        assertEquals(listOf(0..0), ChatSearch.matchRanges("\u00DF", "ss"))
        assertTrue(ChatSearch.hasMatch("\u00DF", "SS"))
        assertEquals(emptyList<IntRange>(), ChatSearch.matchRanges("\u00DF", "sss"))
        assertEquals(listOf(0..0), ChatSearch.matchRanges("\uFB03", "ffi"))
        assertEquals(emptyList<IntRange>(), ChatSearch.matchRanges("\uFB03", "ffis"))
        assertEquals(listOf(0..0), ChatSearch.matchRanges("\u00E6", "AE"))
        assertEquals(emptyList<IntRange>(), ChatSearch.matchRanges("ab", "abc"))
    }

    @Test
    fun cjkTextWithoutSpacesGetsExactBoundedSnippet() {
        val han = "\u4E2D"
        val target = "\u76EE\u6807"
        val md = han.repeat(150) + target + han.repeat(150)
        assertTrue(ChatSearch.hasMatch(md, target))

        // No spaces to widen to: SNIPPET_RADIUS (40) plus the 24-char widening window on each side.
        val s = ChatSearch.snippet(md, target)!!
        val e = ChatSearch.ELLIPSIS
        assertEquals(e + han.repeat(64) + target + han.repeat(64) + e, s)
        assertEquals(listOf(65..66), ChatSearch.snippetRanges(s, target))
    }

    @Test
    fun mixedComposedAndDecomposedSpellingsInLongTextGetExactRanges() {
        val tokens = (0 until 1_000).map { if (it % 2 == 0) "caf\u00E9" else "cafe\u0301" }
        val text = tokens.joinToString(" ")
        val expected = mutableListOf<IntRange>()
        var offset = 0
        for (token in tokens) {
            expected += offset until offset + token.length
            offset += token.length + 1
        }

        assertEquals(expected, ChatSearch.matchRanges(text, "CAF\u00C9"))
        assertEquals(expected, ChatSearch.matchRanges(text, "cafe"))
        assertTrue(ChatSearch.hasMatch(text, "CAF\u00C9"))
    }

    @Test
    fun groupingPassesUnicodeAndDuplicateIdsThroughVerbatim() {
        val today = now - hourMs
        val yesterday = now - 24 * hourMs
        val decomposed = "Re\u0301sume\u0301"
        val rocket = "\uD83D\uDE80"
        val items = listOf(
            "" to today,
            rocket to today,
            decomposed to yesterday,
            rocket to today,
            "\u540D\u524D" to 0L
        )

        assertEquals(
            listOf(
                Group("Today", listOf("", rocket, rocket)),
                Group("Yesterday", listOf(decomposed)),
                Group("Older", listOf("\u540D\u524D"))
            ),
            ChatListGrouping.group(items, now, utc)
        )
        assertEquals(8, decomposed.length)
    }

    @Test
    fun groupingLongHistoryWithDistinctTimestampsIgnoresInputPermutation() {
        // Generated newest first, 7 hours apart, reaching back about 875 days. All timestamps are distinct.
        val items = (0 until 3_000).map { "chat-$it" to now - 1_000L - it * 7 * hourMs }
        val groups = ChatListGrouping.group(items, now, utc)

        assertEquals(items.map { it.first }, groups.flatMap { it.conversationIds })
        assertEquals("Today", groups.first().title)
        assertTrue(groups.all { it.conversationIds.isNotEmpty() })
        assertEquals(groups.size, groups.map { it.title }.toSet().size)

        assertEquals(groups, ChatListGrouping.group(items.shuffled(Random(2026)), now, utc))
        assertEquals(groups, ChatListGrouping.group(items.asReversed(), now, utc))
    }

    @Test
    fun filterOverLongHistoryReturnsInputOrderedSubsequenceAndIsIdempotent() {
        val expectedIds = mutableSetOf<String>()
        val built = (0 until 2_100).map { i ->
            val id = "c$i"
            val title = if (i % 7 == 0) "Ky\u014Dto trip $i" else "Notes $i"
            // Markdown splits the word, so only the plain-text path can find it.
            val message = if (i % 11 == 0) "Visit **Ky\u014D**to temples" else "ordinary words $i"
            if (i % 7 == 0 || i % 11 == 0) expectedIds += id
            conv(id, title, message)
        }
        val input = built.shuffled(Random(7))
        val query = "ky\u014Cto"

        val result = ConversationListTools.filter(input, query)
        assertEquals(input.filter { it.id in expectedIds }, result)
        assertEquals(result, ConversationListTools.filter(result, query))
        assertEquals(result, ConversationListTools.filter(input, query))
    }
}
