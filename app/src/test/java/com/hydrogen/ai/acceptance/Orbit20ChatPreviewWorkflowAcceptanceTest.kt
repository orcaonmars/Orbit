package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatFind
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.CodeFileName
import com.hydrogen.ai.model.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit20ChatPreviewWorkflowAcceptanceTest {

    private fun message(id: String, role: MessageRole, text: String) =
        ChatMessage(id, "corr-$id", role, text, 1L)

    private fun assertWholeCodePoints(preview: String) {
        for (i in preview.indices) {
            val ch = preview[i]
            if (Character.isHighSurrogate(ch)) {
                assertTrue("Dangling high surrogate at $i in '$preview'",
                    i + 1 < preview.length && Character.isLowSurrogate(preview[i + 1]))
            } else if (Character.isLowSurrogate(ch)) {
                assertTrue("Orphaned low surrogate at $i in '$preview'",
                    i > 0 && Character.isHighSurrogate(preview[i - 1]))
            }
        }
    }

    @Test
    fun findBarStepsThroughDisplayedMatchesAndPreviewsEachSelection() {
        val conversation = listOf(
            message("m0", MessageRole.SYSTEM, "deploy checklist orbit"),
            message("m1", MessageRole.USER, "Please review the deploy plan"),
            message("m2", MessageRole.ASSISTANT, "Nothing relevant here"),
            message("m3", MessageRole.ASSISTANT, "The deploy finished cleanly")
        )
        val hits = ChatFind.matches(conversation, "deploy")
        assertEquals(listOf(1, 3), hits)

        var selection = 0
        assertEquals("Please review the deploy plan", ChatFind.preview(conversation[hits[selection]], "deploy"))
        selection = ChatFind.step(selection, 1, hits.size)
        assertEquals(1, selection)
        assertEquals("The deploy finished cleanly", ChatFind.preview(conversation[hits[selection]], "deploy"))
        selection = ChatFind.step(selection, 1, hits.size)
        assertEquals(0, selection)
        selection = ChatFind.step(selection, -1, hits.size)
        assertEquals(1, selection)
    }

    @Test
    fun newMatchingReplyAppendedKeepsSelectedMessageStable() {
        val before = listOf(
            message("a", MessageRole.USER, "orbit release notes"),
            message("b", MessageRole.ASSISTANT, "release checklist ready"),
            message("c", MessageRole.USER, "ship it")
        )
        val firstHits = ChatFind.matches(before, "release")
        assertEquals(listOf(0, 1), firstHits)
        val selection = ChatFind.step(0, 1, firstHits.size)
        assertEquals(1, firstHits[selection])

        val after = before + message("d", MessageRole.ASSISTANT, "release approved")
        val secondHits = ChatFind.matches(after, "release")
        assertEquals(listOf(0, 1, 3), secondHits)

        val retained = ChatFind.step(selection, 0, secondHits.size)
        assertEquals(selection, retained)
        assertEquals(firstHits[selection], secondHits[retained])

        val next = ChatFind.step(retained, 1, secondHits.size)
        assertEquals(3, secondHits[next])
        assertEquals("release approved", ChatFind.preview(after[secondHits[next]], "release"))
    }

    @Test
    fun emojiSurroundedMatchIsFoundCaseInsensitivelyAndPreviewedOnWholeCodePoints() {
        val content = "\uD83D\uDE80".repeat(80) + " launch window " + "\uD83C\uDF19".repeat(80)
        val reply = message("e", MessageRole.ASSISTANT, content)
        assertEquals(listOf(0), ChatFind.matches(listOf(reply), "LAUNCH window"))

        val preview = ChatFind.preview(reply, "LAUNCH window")
        assertTrue(preview.contains("launch window"))
        assertTrue(preview.startsWith("..."))
        assertTrue(preview.endsWith("..."))
        assertTrue(preview.length <= 150 + 6)
        assertWholeCodePoints(preview)
    }

    @Test
    fun tailClampedPreviewDropsOrphanedLowSurrogateAtStart() {
        val content = "\uD83D\uDE00".repeat(100) + " omega!"
        val reply = message("t", MessageRole.ASSISTANT, content)
        assertEquals(listOf(0), ChatFind.matches(listOf(reply), "omega"))

        val preview = ChatFind.preview(reply, "omega")
        assertEquals("..." + "\uD83D\uDE00".repeat(71) + " omega!", preview)
        assertEquals(152, preview.length)
        assertWholeCodePoints(preview)
    }

    @Test
    fun compactPreviewSizeIsHonouredForEveryMatchInFullNavigationCycle() {
        val conversation = listOf(
            message("p0", MessageRole.ASSISTANT, "filler ".repeat(20) + "beacon signal " + "tail ".repeat(40)),
            message("p1", MessageRole.USER, "unrelated question"),
            message("p2", MessageRole.ASSISTANT, "beacon at the very start " + "tail ".repeat(30)),
            message("p3", MessageRole.ASSISTANT, "filler ".repeat(50) + "final beacon")
        )
        val hits = ChatFind.matches(conversation, "beacon")
        assertEquals(listOf(0, 2, 3), hits)

        val visited = mutableListOf<Int>()
        var selection = 0
        repeat(hits.size) {
            visited += hits[selection]
            val preview = ChatFind.preview(conversation[hits[selection]], "beacon", maxChars = 60)
            assertTrue(preview.contains("beacon"))
            assertTrue("Preview too long: ${preview.length}", preview.length <= 60 + 6)
            selection = ChatFind.step(selection, 1, hits.size)
        }
        assertEquals(0, selection)
        assertEquals(hits, visited)
    }

    @Test
    fun searchedKotlinSnippetIsPreviewedAndNamedAfterItsTopLevelClass() {
        val code = "class OrbitLauncher {\n}"
        val conversation = listOf(
            message("q", MessageRole.USER, "Write the launcher"),
            message("r", MessageRole.ASSISTANT, "Here is the helper:\n$code")
        )
        val hits = ChatFind.matches(conversation, "orbitlauncher")
        assertEquals(listOf(1), hits)

        val selected = conversation[hits[ChatFind.step(0, 0, hits.size)]]
        assertEquals("Here is the helper: class OrbitLauncher { }", ChatFind.preview(selected, "orbitlauncher"))
        assertEquals("OrbitLauncher.kt", CodeFileName.suggest("kotlin", code))
    }

    @Test
    fun accentedClassNameIsFoundByFoldedQueryButFileNameFallsBackSafely() {
        val code = "class Résumé {\n}"
        val reply = message("s", MessageRole.ASSISTANT, code)
        assertEquals(listOf(0), ChatFind.matches(listOf(reply), "resume"))
        assertTrue(ChatFind.preview(reply, "resume").contains("Résumé"))
        assertEquals("orbit-snippet-2.kt", CodeFileName.suggest("kotlin", code, index = 2))
    }

    @Test
    fun queryHittingOnlySystemPromptLeavesNoMatchesAndResetsSelection() {
        val conversation = listOf(
            message("sys", MessageRole.SYSTEM, "internal guardrail phrase"),
            message("u", MessageRole.USER, "hello there"),
            message("a", MessageRole.ASSISTANT, "hi, how can I help")
        )
        val hits = ChatFind.matches(conversation, "guardrail")
        assertTrue(hits.isEmpty())
        assertEquals(0, ChatFind.step(2, 1, hits.size))
        assertEquals(0, ChatFind.step(2, -1, hits.size))
    }

    @Test
    fun cjkPhraseSpanningCollapsedWhitespaceMatchesAndPreviewsNormalizedText() {
        val reply = message("c", MessageRole.ASSISTANT, "第一行\n\n订单\t编号 42")
        assertEquals(listOf(0), ChatFind.matches(listOf(reply), "订单 编号"))
        assertEquals("第一行 订单 编号 42", ChatFind.preview(reply, "  订单   编号 "))
    }
}
