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
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit16RenderExportRegressionAcceptanceTest {

    private fun msg(
        id: String,
        role: MessageRole,
        content: String,
        status: MessageStatus = MessageStatus.COMPLETED,
        modelId: String = "local-model",
        attachments: List<AttachmentManifestItem> = emptyList()
    ) = ChatMessage(
        id = id,
        correlationId = "c-$id",
        role = role,
        content = content,
        createdAtEpochMs = 1L,
        modelId = modelId,
        status = status,
        attachments = attachments
    )

    private fun conversation(messages: List<ChatMessage>, modelId: String = "local-model") = Conversation(
        id = "conv",
        title = "Synthetic",
        createdAtEpochMs = 1L,
        updatedAtEpochMs = 2L,
        modelId = modelId,
        messages = messages
    )

    @Test
    fun footerFromCollectedEventStripsControlCharsAndEscapesBracketsAfterPreviousSources() {
        val previous = listOf(WebSource(title = "Earlier", url = "https://earlier.example/a", domain = "earlier.example"))
        val event = """{"candidates":[{"groundingMetadata":{"groundingChunks":[
            {"web":{"uri":"https://example.com/spec","title":"Spec [RFC] (draft)\u0007"}}
        ]}}]}"""

        val merged = GroundingSources.collect(event, previous)

        val expected = "\n\n**Sources**\n" +
            "1. [Earlier](https://earlier.example/a)\n" +
            "2. [Spec \\[RFC\\] \\(draft\\)](https://example.com/spec)"
        assertEquals(expected, GroundingSources.toMarkdownFooter(merged))
    }

    @Test
    fun collectKeepsPathCaseQueryFragmentSchemeAndPortVariantsAsDistinctSources() {
        val first = GroundingSources.collect(
            """{"candidates":[{"groundingMetadata":{"groundingChunks":[
                {"web":{"uri":"https://example.com/a","title":"Base"}}
            ]}}]}"""
        )
        val second = """{"candidates":[{"groundingMetadata":{"groundingChunks":[
            {"web":{"uri":"https://EXAMPLE.com/a","title":"Host case duplicate"}},
            {"web":{"uri":"https://example.com/A","title":"Path case"}},
            {"web":{"uri":"https://example.com/a?x=1","title":"Query"}},
            {"web":{"uri":"https://example.com/a#frag","title":"Fragment"}},
            {"web":{"uri":"http://example.com/a","title":"Http"}},
            {"web":{"uri":"https://example.com:8443/a","title":"Port"}}
        ]}}]}"""

        val merged = GroundingSources.collect(second, first)

        assertEquals(listOf("Base", "Path case", "Query", "Fragment", "Http", "Port"), merged.map { it.title })
        assertEquals("https://example.com/a", merged.first().url)
    }

    @Test
    fun settledKeepsThematicBreaksButHidesBareEmphasisOpeners() {
        assertEquals("A", StreamingMarkdown.settled("A\n**"))
        assertEquals("A", StreamingMarkdown.settled("A\n__"))
        for (rule in listOf("***", "___", "---", "* * *", "- - -")) {
            val content = "A\n$rule"
            assertEquals(content, StreamingMarkdown.settled(content))
        }
    }

    @Test
    fun settledHidesOnlyMarkerRunsWithinHeadingAndOrderedListLimits() {
        assertEquals("A", StreamingMarkdown.settled("A\n######"))
        assertEquals("A\n#######", StreamingMarkdown.settled("A\n#######"))
        assertEquals("A", StreamingMarkdown.settled("A\n7."))
        assertEquals("A", StreamingMarkdown.settled("A\n999)"))
        assertEquals("A\n1000.", StreamingMarkdown.settled("A\n1000."))
    }

    @Test
    fun fourBacktickFenceStaysOpenWhileStreamingAndIsClosedWithMatchingRunOnExport() {
        val body = "intro\n````md\n```\ninner\n```\nstill open"

        val streaming = "$body\n##"
        assertEquals(streaming, StreamingMarkdown.settled(streaming))
        val closed = "$body\n````"
        assertEquals(closed, StreamingMarkdown.settled("$closed\n##"))

        val md = ConversationMarkdownExporter.export(
            conversation(
                listOf(
                    msg("1", MessageRole.USER, body, status = MessageStatus.STREAMING),
                    msg("2", MessageRole.USER, "next question")
                )
            )
        )

        assertTrue(md.contains("still open\n````\n\n_(response still in progress)_\n\n## You\n\nnext question\n"))
        assertEquals(2, Regex("^## ", RegexOption.MULTILINE).findAll(md).count())
    }

    @Test
    fun exportPlacesFailedAndCancelledMarkersAfterRepairedBacktickFence() {
        val md = ConversationMarkdownExporter.export(
            conversation(
                listOf(
                    msg("1", MessageRole.USER, "```\nboom", status = MessageStatus.FAILED),
                    msg("2", MessageRole.USER, "partial\n```kotlin\nval x = 1", status = MessageStatus.CANCELLED)
                )
            )
        )

        assertTrue(md.contains("## You\n\n```\nboom\n```\n\n_(request failed)_\n"))
        assertTrue(md.contains("val x = 1\n```\n\n_(cancelled; partial output)_\n"))
    }

    @Test
    fun exportTreatsClosingFenceWithTrailingTextAsCodeButAcceptsTrailingWhitespace() {
        val md = ConversationMarkdownExporter.export(
            conversation(
                listOf(
                    msg("1", MessageRole.USER, "```\ncode\n``` not a close\nmore"),
                    msg("2", MessageRole.USER, "```\ncode\n```  \t\nafter")
                )
            )
        )

        assertTrue(md.contains("``` not a close\nmore\n```\n\n## You\n\n```\ncode\n```  \t\nafter\n"))
        assertTrue(md.endsWith("after\n"))
    }

    @Test
    fun exportEscapesModelIdsInAssistantHeadingAndExportLine() {
        val md = ConversationMarkdownExporter.export(
            conversation(
                listOf(msg("1", MessageRole.ASSISTANT, "Answer", modelId = "## evil\nmodel_v2")),
                modelId = "gem*ini <b>"
            )
        )

        assertTrue(md.contains("_Exported from Orbit, model: gem\\*ini &lt;b&gt;_\n"))
        assertTrue(md.contains("## Assistant (evil model\\_v2)\n\nAnswer\n"))
        assertFalse(md.contains("<b>"))
        assertFalse(md.contains("\n## evil"))
    }

    @Test
    fun exportEscapesAttachmentNamesAndFallsBackForBlankNamesWithoutLocalUris() {
        fun item(id: String, name: String) = AttachmentManifestItem(
            id = id,
            displayName = name,
            mimeType = "application/pdf",
            sizeBytes = 10L,
            localUri = "content://synthetic/private/$id"
        )
        val md = ConversationMarkdownExporter.export(
            conversation(
                listOf(
                    msg(
                        "1", MessageRole.USER, "",
                        attachments = listOf(item("a", "report[1].pdf"), item("b", "   "), item("c", "a\nb_c.txt"))
                    )
                )
            )
        )

        assertTrue(md.contains("## You\n\nAttachments: report\\[1\\].pdf, attachment, a b\\_c.txt\n"))
        assertFalse(md.contains("content://"))
        assertFalse(md.contains("private"))
    }
}
