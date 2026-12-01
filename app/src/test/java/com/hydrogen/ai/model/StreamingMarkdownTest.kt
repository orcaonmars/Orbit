package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Test

class StreamingMarkdownTest {
    @Test fun hidesBareHeadingMarks() = assertEquals("Day 1\n- walk", StreamingMarkdown.settled("Day 1\n- walk\n\n##"))
    @Test fun hidesBareListMarker() = assertEquals("Intro", StreamingMarkdown.settled("Intro\n- "))
    @Test fun hidesNumberedMarkerAndFence() {
        assertEquals("A", StreamingMarkdown.settled("A\n2."))
        assertEquals("A", StreamingMarkdown.settled("A\n```kotlin"))
    }
    @Test fun hidesTildeFenceAndPunctuatedLanguage() {
        assertEquals("A", StreamingMarkdown.settled("A\n~~~python"))
        assertEquals("A", StreamingMarkdown.settled("A\n```c++"))
        assertEquals("A", StreamingMarkdown.settled("A\n```objective-c"))
    }
    @Test fun keepsThematicBreaksButHidesEmphasisOpeners() {
        assertEquals("A", StreamingMarkdown.settled("A\n**"))
        assertEquals("A", StreamingMarkdown.settled("A\n__"))
        for (rule in listOf("***", "___", "---", "* * *")) {
            val content = "A\n$rule"
            assertEquals(content, StreamingMarkdown.settled(content))
        }
    }
    @Test fun regionMatcherKeepsTrailingContentEquivalent() {
        assertEquals("prefix", StreamingMarkdown.settled("prefix\n  ##  "))
        assertEquals("prefix\n  ## text  ", StreamingMarkdown.settled("prefix\n  ## text  "))
        assertEquals("prefix\n##\n", StreamingMarkdown.settled("prefix\n##\n"))
        assertEquals("prefix", StreamingMarkdown.settled("prefix\n\t~~~python\t"))
    }

    @Test fun keepsLiteralMarkersInsideUnfinishedFencesAcrossChunks() {
        for (fence in listOf("```kotlin", "~~~python", "    ```kotlin")) {
            var content = "A\n$fence\n"
            for (chunk in listOf("#", "#", "\n", "-", " ", "\n", "`", "`", "\n", ">")) {
                content += chunk
                assertEquals(content, StreamingMarkdown.settled(content))
            }
        }
    }

    @Test fun keepsClosingFenceAndResumesHidingMarkersAfterIt() {
        for (fence in listOf("```", "~~~")) {
            val content = "A\n$fence\n##\n$fence"
            assertEquals(content, StreamingMarkdown.settled(content))
            assertEquals(content, StreamingMarkdown.settled("$content\n##"))
        }
    }

    @Test fun respectsFenceLengthTypeAndInlineFenceSyntax() {
        val longFence = "A\n````kt\n```\n~~~\n##"
        assertEquals(longFence, StreamingMarkdown.settled(longFence))
        val closed = "A\n````kt\n`````"
        assertEquals(closed, StreamingMarkdown.settled("$closed\n##"))
        val inline = "A\n```inline```"
        assertEquals(inline, StreamingMarkdown.settled("$inline\n##"))
        val tildeInline = "A\n~~~inline~~~"
        assertEquals(tildeInline, StreamingMarkdown.settled("$tildeInline\n##"))
    }

    @Test fun handlesCrLfAndLongPrefixWithoutDroppingCode() {
        val content = ("line of prose\n".repeat(10_000)) + "~~~python\r\n#"
        assertEquals(content, StreamingMarkdown.settled(content))
    }

    @Test fun keepsCompleteInlineCodeAndLongTrailingLine() {
        assertEquals("A\n`code`", StreamingMarkdown.settled("A\n`code`"))
        val longLine = "A\n" + "word ".repeat(2_000)
        assertEquals(longLine, StreamingMarkdown.settled(longLine))
    }
    @Test fun keepsLinesWithWords() = assertEquals("A\n## Day 2", StreamingMarkdown.settled("A\n## Day 2"))
    @Test fun keepsPlainText() = assertEquals("Hello", StreamingMarkdown.settled("Hello"))
    @Test fun singleLineMarkerBecomesEmpty() = assertEquals("", StreamingMarkdown.settled("#"))
}
