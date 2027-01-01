package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeakableTextTest {

    @Test
    fun hardSplitKeepsSupplementaryCjkIntact() {
        val han = "\uD840\uDC00"
        val text = "a${han}b"
        assertEquals(text, SpeakableText.fromMarkdown(text))
        assertEquals(listOf("a", han, "b"), SpeakableText.chunk(text, max = 2))

        val prefix = "a".repeat(SpeakableText.MAX_SENTENCE_CHUNK - 1)
        assertEquals(
            listOf(prefix, "${han}b"),
            SpeakableText.chunk(SpeakableText.fromMarkdown("${prefix}${han}b"))
        )
    }

    @Test
    fun oneCharacterChunksStillAcceptBmpText() {
        assertEquals(listOf("a", "你", "b"), SpeakableText.chunk("a你b", max = 1))
    }

    @Test(expected = IllegalArgumentException::class)
    fun oneCharacterLimitRejectsSupplementaryCodePoint() {
        SpeakableText.chunk("\uD840\uDC00", max = 1)
    }

    @Test
    fun mixedReplyKeepsCjkAfterUrlsAcrossStopAndRestart() {
        val markdown = "你好\uD83D\uDE00！看[指南](https://docs.example)。\n" +
            "访问 https://example.com。继续！！\n" +
            "再看 www.example.com！完成？？\n" +
            "```kotlin\nsecret()\n```\n结束 `ok`。"
        val spoken = SpeakableText.fromMarkdown(markdown, codeNote = null)
        assertEquals(
            "你好！看指南。\n访问 链接。继续！！\n再看 链接！完成？？\n" +
                "（代码块见屏幕）\n结束 ok。",
            spoken
        )
        val chunks = SpeakableText.chunk(spoken, max = 18)
        val expected = listOf(
            "你好！看指南。 访问 链接。继续！！",
            "再看 链接！完成？？",
            "（代码块见屏幕） 结束 ok。"
        )
        assertEquals(expected, chunks)

        val generation = PlaybackGeneration()
        generation.advance()
        val firstIds = chunks.indices.map { generation.utteranceId(it) }
        firstIds.forEachIndexed { index, id -> assertEquals(index, generation.indexOf(id)) }
        val resumeIndex = generation.indexOf(firstIds[1]) ?: error("Missing current utterance")
        assertEquals(expected.drop(1), ReplyPlaybackPolicy.remaining(chunks, resumeIndex))

        generation.advance() // Stop flushes the current queue.
        firstIds.forEach { assertNull(generation.indexOf(it)) }
        generation.advance() // Restart owns a new queue.
        val resumed = ReplyPlaybackPolicy.remaining(chunks, resumeIndex)
        assertEquals(expected.drop(1), resumed)
        resumed.forEachIndexed { offset, text ->
            val index = resumeIndex + offset
            val id = generation.utteranceId(index)
            assertEquals(index, generation.indexOf(id))
            assertEquals(expected[index], text)
            assertEquals(expected.drop(index), ReplyPlaybackPolicy.remaining(chunks, index))
        }
        firstIds.forEach { assertNull(generation.indexOf(it)) }
    }

    @Test
    fun stripsMarkdownSymbols() {
        val spoken = SpeakableText.fromMarkdown("## Title\n\n**Bold** and *italic* with `code` and ~~old~~.\n- one\n- two")
        assertEquals("Title\n\nBold and italic with code and old.\none\ntwo", spoken)
    }

    @Test
    fun replacesCodeBlocksAndUrls() {
        val spoken = SpeakableText.fromMarkdown(
            "Run this:\n```python\nprint('hi')\n```\nSee [the docs](https://example.com) or https://x.y/z"
        )
        assertTrue(spoken.contains(SpeakableText.CODE_BLOCK_NOTE))
        assertFalse(spoken.contains("print"))
        assertFalse(spoken.contains("https"))
        assertTrue(spoken.contains("See the docs or link"))
    }

    @Test
    fun keepsUnderscoresInsideWords() {
        assertEquals("use snake_case_names here", SpeakableText.fromMarkdown("use snake_case_names here"))
    }

    @Test
    fun tablesBecomeCommaLists() {
        val spoken = SpeakableText.fromMarkdown("| A | B |\n|---|---|\n| 1 | 2 |")
        assertEquals("A, B\n\n1, 2", spoken)
    }

    @Test
    fun chunksStayUnderLimitAndKeepAllWords() {
        val sentence = "This is a fairly ordinary sentence. "
        val text = sentence.repeat(400)
        val chunks = SpeakableText.chunk(text, max = 500)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 500 })
        assertEquals(text.trim().split(Regex("\\s+")).size, chunks.sumOf { it.split(Regex("\\s+")).size })
    }

    @Test
    fun hugeSentenceIsHardSplit() {
        val chunks = SpeakableText.chunk("word ".repeat(300), max = 100)
        assertTrue(chunks.all { it.length <= 100 })
        assertEquals(300, chunks.sumOf { it.split(' ').size })
    }

    @Test
    fun emptyTextHasNoChunks() {
        assertTrue(SpeakableText.chunk("   ").isEmpty())
    }

    @Test
    fun linksKeepSpokenTextAndDropDestinations() {
        val spoken = SpeakableText.fromMarkdown(
            "See [the docs](https://example.com/a_(b) \"Docs\") and " +
                "[site](<https://example.com/x y>) or https://x.y/z?q=1&b=2."
        )
        assertEquals("See the docs and site or link.", spoken)
    }

    @Test
    fun referenceLinksAndImagesKeepTheirLabels() {
        val spoken = SpeakableText.fromMarkdown(
            "Read [the guide][g] and ![diagram](img.png).\n\n[g]: https://example.com"
        )
        assertEquals("Read the guide and diagram.", spoken)
    }

    @Test
    fun fencedCodeHandlesTildesUnclosedFencesAndInlineRuns() {
        val spoken = SpeakableText.fromMarkdown(
            "Before\n~~~kotlin\nval x = 1\n~~~\nBetween\n```\nstreaming"
        )
        assertEquals(
            "Before\n${SpeakableText.CODE_BLOCK_NOTE}\nBetween\n${SpeakableText.CODE_BLOCK_NOTE}",
            spoken
        )
        assertFalse(spoken.contains("val x"))
        assertFalse(spoken.contains("streaming"))

        // Triple backticks on one line are inline code, not a fence.
        assertEquals("use x here", SpeakableText.fromMarkdown("use ```x``` here"))
    }

    @Test
    fun tablesHandleEscapedPipesAndRowsWithoutOuterPipes() {
        assertEquals(
            "Name, Value\n\nA | B, 3",
            SpeakableText.fromMarkdown("Name | Value\n--- | ---\nA \\| B | 3")
        )
        assertEquals(
            "Step\n\nInstall",
            SpeakableText.fromMarkdown("| Step |\n| --- |\n| Install |")
        )
    }

    @Test
    fun commonSymbolsAndEmojiAreSpoken() {
        assertEquals(
            "Save 50 percent and go to next",
            SpeakableText.fromMarkdown("Save 50% & go -> next \uD83D\uDE00")
        )
        assertEquals(
            "A to B, C from D, 2 times 3",
            SpeakableText.fromMarkdown("A -> B, C <- D, 2 \u00D7 3")
        )
        assertEquals("Tom and Jerry", SpeakableText.fromMarkdown("Tom &amp; Jerry"))
        assertEquals("R and D", SpeakableText.fromMarkdown("R&D"))
    }

    @Test
    fun chunkKeepsAbbreviationsAndInitialsTogether() {
        assertEquals(
            listOf("Use e.g. this one.", "Dr. Smith agrees."),
            SpeakableText.chunk("Use e.g. this one. Dr. Smith agrees.", max = 20)
        )
        assertEquals(
            listOf("J. K. Rowling wrote it.", "Next sentence."),
            SpeakableText.chunk("J. K. Rowling wrote it. Next sentence.", max = 30)
        )
    }

    @Test
    fun chunkDoesNotSplitDecimalsOrUrls() {
        assertEquals(
            listOf("Pi is 3.14 today.", "Next."),
            SpeakableText.chunk("Pi is 3.14 today. Next.", max = 18)
        )
        assertEquals(
            listOf("Go to https://example.com/a.b now.", "Then stop."),
            SpeakableText.chunk("Go to https://example.com/a.b now. Then stop.", max = 40)
        )
    }

    @Test
    fun defaultChunksAreShortAndKeepEveryWord() {
        val text = "This is a short sentence. ".repeat(40)
        val chunks = SpeakableText.chunk(text)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= SpeakableText.MAX_SENTENCE_CHUNK })
        assertEquals(200, chunks.sumOf { it.split(Regex("\\s+")).size })
    }

    @Test
    fun symbolsAreReadInTheLanguageOfTheReply() {
        fun read(text: String, chinesePhone: Boolean) = SpeakableText.fromMarkdown(text, chinesePhone, codeNote = null)
        for (phone in listOf(true, false)) {
            assertEquals("折扣 百分之50，见 链接。", read("折扣 50%，见 https://example.com/a?b=1。", phone))
            assertEquals("北京 到 上海，3 乘以 4，猫 和 狗", read("北京 → 上海，3 × 4，猫 & 狗", phone))
            assertEquals("先运行： （代码块见屏幕） 再重启。", read("先运行：\n```\nnpm install left right up down\n```\n再重启。", phone).replace("\n", " ").replace("  ", " "))
            assertEquals("Up 50 percent, see link", read("Up 50%, see https://example.com/中文页面", phone))
            assertEquals("The word 你好 means hello, 5 percent of the time", read("The word 你好 means hello, 5% of the time", phone))
            // Japanese shares characters with Chinese but not its words.
            assertEquals("割引は50 percentです", read("割引は50%です", phone))
        }
        // Chinese with product names is still Chinese.
        assertEquals("用 Android Studio 打开项目，进度 百分之12.5", read("用 Android Studio 打开项目，进度 12.5%", false))
        // No words at all: the phone decides.
        assertEquals("百分之50 到 百分之60", read("50% → 60%", true))
        assertEquals("50 percent to 60 percent", read("50% → 60%", false))
    }

    @Test
    fun aLabelCanNameCodeItsOwnWay() {
        assertEquals("Run: (code)", SpeakableText.fromMarkdown("Run:\n```\nls\n```", false, "(code)").replace("\n", " ").replace("  ", " "))
    }
}
