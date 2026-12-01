package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationMarkdownExporter
import com.hydrogen.ai.model.GroundingSources
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.StreamingMarkdown
import com.hydrogen.ai.model.WebSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit16RenderExportContractAcceptanceTest {

    private fun chunk(uri: String, title: String): String =
        """{"web":{"uri":"$uri","title":"$title"}}"""

    private fun candidate(vararg chunks: String): String =
        """{"groundingMetadata":{"groundingChunks":[${chunks.joinToString(",")}]}}"""

    private fun event(vararg chunks: String): String =
        """{"candidates":[${candidate(*chunks)}]}"""

    private fun msg(
        id: String,
        role: MessageRole,
        content: String,
        status: MessageStatus = MessageStatus.COMPLETED,
        attachments: List<AttachmentManifestItem> = emptyList()
    ) = ChatMessage(
        id = id,
        correlationId = "c-$id",
        role = role,
        content = content,
        createdAtEpochMs = 1L,
        modelId = "local-model",
        status = status,
        attachments = attachments
    )

    private fun conv(id: String, title: String, updated: Long, messages: List<ChatMessage>) = Conversation(
        id = id,
        title = title,
        createdAtEpochMs = 1L,
        updatedAtEpochMs = updated,
        modelId = "local-model",
        messages = messages
    )

    @Test
    fun collectKeepsSourcesStableAcrossTextTruncatedAndUnusableStreamEvents() {
        val textOnly = """{"candidates":[{"content":{"parts":[{"text":"Orbit is"}]}}]}"""
        var sources = GroundingSources.collect(textOnly)
        assertTrue(sources.isEmpty())

        sources = GroundingSources.collect(event(chunk("https://docs.example.com/a", "Alpha")), sources)
        assertEquals(listOf(WebSource("Alpha", "https://docs.example.com/a", "docs.example.com")), sources)
        val footer = GroundingSources.toMarkdownFooter(sources)

        val truncated = """{"candidates":[{"groundingMetadata":{"groundingChunks":[{"web":{"uri":"https://docs.exa"""
        val unusable = event(chunk("javascript:alert(1)", "Script"))

        assertSame(sources, GroundingSources.collect(truncated, sources))
        assertSame(sources, GroundingSources.collect(textOnly, sources))
        assertSame(sources, GroundingSources.collect(unusable, sources))
        assertEquals(footer, GroundingSources.toMarkdownFooter(GroundingSources.collect(truncated, sources)))
    }

    @Test
    fun collectMergesLaterEventByNormalizedUrlKeepingFirstCitation() {
        val first = GroundingSources.collect(event(chunk("https://docs.example.com/a", "Alpha")))
        val batched = "[" + event(
            chunk("HTTPS://DOCS.EXAMPLE.COM:443/a", "Alpha Mirror"),
            chunk("https://docs.example.com/b", "Beta"),
            chunk("https://docs.example.com/A", "Alpha Caps")
        ) + "]"

        val merged = GroundingSources.collect(batched, first)

        assertEquals(listOf("Alpha", "Beta", "Alpha Caps"), merged.map { it.title })
        assertEquals("https://docs.example.com/a", merged.first().url)
        assertEquals(listOf("docs.example.com"), merged.map { it.domain }.distinct())
    }

    @Test
    fun collectCapsMergedSourcesAtMaxAcrossEvents() {
        val firstEvent = event(*(1..6).map { chunk("https://cite.example/$it", "S$it") }.toTypedArray())
        val previous = GroundingSources.collect(firstEvent)
        assertEquals(6, previous.size)

        val secondEvent = event(
            chunk("https://cite.example/5", "S5 again"),
            *(7..10).map { chunk("https://cite.example/$it", "S$it") }.toTypedArray()
        )
        val merged = GroundingSources.collect(secondEvent, previous)

        assertEquals(GroundingSources.MAX_SOURCES, merged.size)
        assertEquals((1..8).map { "S$it" }, merged.map { it.title })
    }

    @Test
    fun collectReadsOnlyFirstCandidateOfEachBatchedResponse() {
        val payload = "[1," +
            """{"candidates":[${candidate(chunk("https://x.example/first", "X"))},""" +
            """${candidate(chunk("https://y.example/second", "Y"))}]},""" +
            """{"candidates":[]},""" +
            """{"candidates":[${candidate(chunk("https://z.example/third", "Z"))}]}]"""

        val sources = GroundingSources.collect(payload)

        assertEquals(listOf("X", "Z"), sources.map { it.title })
        assertEquals(listOf("x.example", "z.example"), sources.map { it.domain })
    }

    @Test
    fun footerFromStreamedSourcesFallsBackToDomainAndEncodesUrlPunctuation() {
        val streamed = GroundingSources.collect(
            event(
                chunk("https://www.orbit.example/wiki/Orbit_(app)", "  "),
                chunk("https://news.example.net/r", "Release [1.0]")
            )
        )
        val sources = streamed + WebSource("   ", "https://x.example/p q", "x.example")

        val expected = "\n\n**Sources**\n" +
            "1. [orbit.example](https://www.orbit.example/wiki/Orbit_%28app%29)\n" +
            "2. [Release \\[1.0\\]](https://news.example.net/r)\n" +
            "3. [x.example](https://x.example/p%20q)"
        assertEquals(expected, GroundingSources.toMarkdownFooter(sources))
    }

    @Test
    fun longTitleTruncationKeepsSurrogatePairsAndTrimsBeforeEllipsis() {
        val emojiTitle = "A".repeat(78) + "\uD83D\uDE00" + "B".repeat(10)
        val spacedTitle = "C".repeat(70) + " ".repeat(15) + "D"
        val exactTitle = "E".repeat(GroundingSources.MAX_TITLE)

        val sources = GroundingSources.collect(
            event(
                chunk("https://t.example/1", emojiTitle),
                chunk("https://t.example/2", spacedTitle),
                chunk("https://t.example/3", exactTitle)
            )
        )

        assertEquals("A".repeat(78) + "…", sources[0].title)
        assertEquals("C".repeat(70) + "…", sources[1].title)
        assertEquals(exactTitle, sources[2].title)
        assertTrue(
            GroundingSources.toMarkdownFooter(sources)
                .contains("1. [" + "A".repeat(78) + "…](https://t.example/1)\n")
        )
    }

    @Test
    fun settledTracksHeadingListAndQuoteMarkersChunkByChunk() {
        val steps = listOf(
            "Plan" to "Plan",
            "\n" to "Plan\n",
            "#" to "Plan",
            "#" to "Plan",
            " Step" to "Plan\n## Step",
            "\n" to "Plan\n## Step\n",
            "1." to "Plan\n## Step",
            " Go" to "Plan\n## Step\n1. Go",
            "\n" to "Plan\n## Step\n1. Go\n",
            ">" to "Plan\n## Step\n1. Go",
            " note" to "Plan\n## Step\n1. Go\n> note"
        )
        var content = ""
        for ((chunk, expected) in steps) {
            content += chunk
            assertEquals(expected, StreamingMarkdown.settled(content))
        }
    }

    @Test
    fun settledHidesFenceOpenerKeepsFenceBodyAndResumesHidingAfterClose() {
        assertEquals("Intro", StreamingMarkdown.settled("Intro\n```kotlin"))

        val body = "Intro\n```kotlin\nval x = 1\n-"
        assertEquals(body, StreamingMarkdown.settled(body))

        val closed = "Intro\n```kotlin\nval x = 1\n```"
        assertEquals(closed, StreamingMarkdown.settled(closed))
        assertEquals(closed, StreamingMarkdown.settled("$closed\n*"))
        assertEquals("$closed\n* done", StreamingMarkdown.settled("$closed\n* done"))
    }

    @Test
    fun exportClosesUnclosedTildeFenceAndNormalizesCrLf() {
        val conversation = conv(
            "c1", "Log review", 2L,
            listOf(
                msg("1", MessageRole.USER, "Here is my log:\r\n~~~text\r\nERROR 1\r\n"),
                msg("2", MessageRole.USER, "Thanks")
            )
        )

        val expected = "# Log review\n\n_Exported from Orbit, model: local-model_\n" +
            "\n## You\n\nHere is my log:\n~~~text\nERROR 1\n~~~\n" +
            "\n## You\n\nThanks\n"
        assertEquals(expected, ConversationMarkdownExporter.export(conversation))
    }

    @Test
    fun exportLeavesIndentedAndBacktickInfoLinesUnfencedButClosesTildeInfo() {
        val conversation = conv(
            "c2", "Snippets", 2L,
            listOf(
                msg("1", MessageRole.USER, "Example:\n    ```\nindented\n```not`fence\ndone"),
                msg("2", MessageRole.USER, "Tilde:\n~~~ a`b\nx")
            )
        )

        val expected = "# Snippets\n\n_Exported from Orbit, model: local-model_\n" +
            "\n## You\n\nExample:\n    ```\nindented\n```not`fence\ndone\n" +
            "\n## You\n\nTilde:\n~~~ a`b\nx\n~~~\n"
        assertEquals(expected, ConversationMarkdownExporter.export(conversation))
    }

    @Test
    fun exportMarksInProgressReplyUntilCompletedAndDropsEmptyDispatched() {
        val question = msg("1", MessageRole.USER, "Outline please")
        val marker = "_(response still in progress)_"
        fun snapshot(reply: ChatMessage) = ConversationMarkdownExporter.export(conv("c3", "Outline", 2L, listOf(question, reply)))

        val dispatched = snapshot(msg("2", MessageRole.ASSISTANT, "", MessageStatus.DISPATCHED))
        assertEquals(1, Regex("^## ", RegexOption.MULTILINE).findAll(dispatched).count())
        assertFalse(dispatched.contains(marker))

        val streaming = snapshot(msg("2", MessageRole.ASSISTANT, "Drafting", MessageStatus.STREAMING))
        assertTrue(streaming.endsWith("## Assistant (local-model)\n\nDrafting\n\n$marker\n"))

        val completed = snapshot(msg("2", MessageRole.ASSISTANT, "Drafting done", MessageStatus.COMPLETED))
        assertFalse(completed.contains(marker))
        assertTrue(completed.endsWith("## Assistant (local-model)\n\nDrafting done\n"))
    }

    @Test
    fun exportAllBundlesAttachmentOnlyChatsNewestFirstAndSkipsTemporaryAndSystemOnly() {
        val report = AttachmentManifestItem(
            id = "a1",
            displayName = "report [final].pdf",
            mimeType = "application/pdf",
            sizeBytes = 10L,
            localUri = "content://synthetic/private/report.pdf"
        )
        val unnamed = AttachmentManifestItem(
            id = "a2",
            displayName = "  ",
            mimeType = "image/png",
            sizeBytes = 5L,
            localUri = "content://synthetic/private/blank.png"
        )
        val budget = conv("a", "Budget", 100L, listOf(msg("1", MessageRole.USER, "Q1")))
        val scans = conv("b", "Scans", 300L, listOf(msg("2", MessageRole.USER, "", attachments = listOf(report, unnamed))))
        val temp = conv("c", "Temp", 500L, listOf(msg("3", MessageRole.USER, "temporary note"))).copy(temporary = true)
        val systemOnly = conv("d", "System", 400L, listOf(msg("4", MessageRole.SYSTEM, "hidden prompt")))

        val md = ConversationMarkdownExporter.exportAll(listOf(budget, temp, scans, systemOnly))

        val expected = "# Scans\n\n_Exported from Orbit, model: local-model_\n\n## You\n\n" +
            "Attachments: report \\[final\\].pdf, attachment" +
            "\n\n---\n\n" +
            "# Budget\n\n_Exported from Orbit, model: local-model_\n\n## You\n\nQ1\n"
        assertEquals(expected, md)
        assertFalse(md.contains("content://"))
    }
}
