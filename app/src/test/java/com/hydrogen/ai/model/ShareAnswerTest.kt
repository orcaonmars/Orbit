package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareAnswerTest {

    private fun msg(id: String, role: MessageRole, content: String, status: MessageStatus = MessageStatus.COMPLETED) =
        ChatMessage(id = id, correlationId = id, role = role, content = content, createdAtEpochMs = 0, status = status)

    @Test
    fun answer_is_shared_with_its_question() {
        val chat = listOf(msg("1", MessageRole.USER, " Why is the sky blue? "), msg("2", MessageRole.ASSISTANT, "Rayleigh scattering.\n"))
        assertEquals("Q: Why is the sky blue?\n\nA: Rayleigh scattering.", ShareAnswer.text(chat, 1))
    }

    @Test
    fun the_closest_earlier_question_is_used() {
        val chat = listOf(
            msg("1", MessageRole.USER, "First"),
            msg("2", MessageRole.ASSISTANT, "One"),
            msg("3", MessageRole.USER, "Second"),
            msg("4", MessageRole.ASSISTANT, "Two"),
            msg("5", MessageRole.ASSISTANT, "Two, by another model")
        )
        assertEquals("Q: Second\n\nA: Two, by another model", ShareAnswer.text(chat, 4))
    }

    @Test
    fun image_only_question_does_not_leak_an_earlier_unrelated_prompt() {
        val chat = listOf(msg("1", MessageRole.USER, "Hi"), msg("2", MessageRole.USER, "  "), msg("3", MessageRole.ASSISTANT, "A cat"))
        assertEquals("A cat", ShareAnswer.text(chat, 2))
    }

    @Test
    fun answer_without_a_question_is_shared_alone() {
        assertEquals("Hello!", ShareAnswer.text(listOf(msg("1", MessageRole.ASSISTANT, "Hello!")), 0))
    }

    @Test
    fun only_finished_non_empty_answers_can_be_shared() {
        val chat = listOf(
            msg("1", MessageRole.USER, "Q"),
            msg("2", MessageRole.ASSISTANT, "partial", MessageStatus.STREAMING),
            msg("3", MessageRole.ASSISTANT, "   "),
            msg("4", MessageRole.ASSISTANT, "err", MessageStatus.FAILED)
        )
        assertNull(ShareAnswer.text(chat, 0))
        assertNull(ShareAnswer.text(chat, 1))
        assertNull(ShareAnswer.text(chat, 2))
        assertNull(ShareAnswer.text(chat, 3))
        assertNull(ShareAnswer.text(chat, 9))
        assertNull(ShareAnswer.text(chat, -1))
    }

    @Test
    fun long_question_and_answer_are_capped() {
        val chat = listOf(msg("1", MessageRole.USER, "q".repeat(2_000)), msg("2", MessageRole.ASSISTANT, "a".repeat(100_000)))
        val text = ShareAnswer.text(chat, 1)!!
        assertEquals(ShareAnswer.MAX_TOTAL, text.length)
        assertTrue(text.endsWith(marker))
        val question = text.substringAfter("Q: ").substringBefore("\n\nA: ")
        assertEquals(ShareAnswer.MAX_QUESTION, question.length)
        assertTrue(question.endsWith("…"))
    }

    @Test fun sharingAnswerOmitsHiddenPcPayload() {
        val answer = msg("a", MessageRole.ASSISTANT, "Visible\n\n```orbit-pc\nPRIVATE ACTION\n```")
        assertEquals("Visible", ShareAnswer.text(listOf(answer), 0))
    }

    @Test fun truncationDoesNotSplitSupplementaryUnicodeCharacters() {
        val question = "q".repeat(ShareAnswer.MAX_QUESTION - 2) + "\uD83D\uDE00" + "end"
        val chat = listOf(msg("u", MessageRole.USER, question), msg("a", MessageRole.ASSISTANT, "Answer"))
        val result = ShareAnswer.text(chat, 1)!!
        assertTrue(result.none { Character.isSurrogate(it) })
    }

    private val marker = "\n\n… (shortened)"

    private fun shared(body: String, question: String? = null): String {
        val chat = listOfNotNull(question?.let { msg("u", MessageRole.USER, it) }, msg("a", MessageRole.ASSISTANT, body))
        return ShareAnswer.text(chat, chat.lastIndex)!!
    }

    private fun fenceLines(text: String, fence: String): Int = text.lineSequence().count { it.trimEnd() == fence }

    @Test
    fun text_that_fits_is_unchanged_and_has_no_marker() {
        val body = "Use this:\n\n```kotlin\nval x = 1\n```\nDone."
        assertEquals("Q: How?\n\nA: $body", shared(body, "How?"))
        val exactFit = "b".repeat(ShareAnswer.MAX_TOTAL)
        assertEquals(exactFit, shared(exactFit))
        assertFalse(shared(exactFit).contains("(shortened)"))
    }

    @Test
    fun question_of_exactly_max_length_is_unchanged() {
        val exact = "q".repeat(ShareAnswer.MAX_QUESTION - 10) + " last word"
        assertEquals("Q: $exact\n\nA: Answer", shared("Answer", exact))
    }

    @Test
    fun long_question_is_cut_at_a_word_boundary_near_the_end() {
        val words = "a".repeat(ShareAnswer.MAX_QUESTION - 15) + " supercalifragilisticexpialidocious"
        val q = shared("Answer", words).substringAfter("Q: ").substringBefore("\n\nA: ")
        assertEquals("a".repeat(ShareAnswer.MAX_QUESTION - 15) + "…", q)
        // No space in the last 40 chars: the plain surrogate-safe cut stays.
        val far = "a ".repeat(100) + "b".repeat(1_000)
        val q2 = shared("Answer", far).substringAfter("Q: ").substringBefore("\n\nA: ")
        assertEquals(ShareAnswer.MAX_QUESTION, q2.length)
        assertTrue(q2.endsWith("b…"))
    }

    @Test
    fun single_huge_line_is_cut_within_the_limit_with_marker() {
        val result = shared("x".repeat(60_000))
        assertEquals(ShareAnswer.MAX_TOTAL, result.length)
        assertTrue(result.endsWith(marker))
        assertEquals(1, Regex.escape(marker).toRegex().findAll(result).count())
    }

    @Test
    fun answer_is_cut_at_a_line_break() {
        val body = (1..10_000).joinToString("\n") { "line number $it" }
        val result = shared(body, "List")
        assertTrue(result.length <= ShareAnswer.MAX_TOTAL)
        assertTrue(result.endsWith(marker))
        val lastLine = result.removeSuffix(marker).substringAfterLast('\n')
        assertTrue(lastLine, Regex("line number \\d+").matches(lastLine))
    }

    @Test
    fun cut_inside_a_code_block_closes_the_fence() {
        val body = "Intro\n\n```kotlin\n" + "val x = 1\n".repeat(6_000) + "```\nOutro"
        val result = shared(body, "Code?")
        assertTrue(result.length <= ShareAnswer.MAX_TOTAL)
        assertTrue(result.endsWith("val x = 1\n```$marker"))
        assertEquals(1, fenceLines(result, "```"))
        assertEquals(1, result.lineSequence().count { it == "```kotlin" })
    }

    @Test
    fun cut_inside_a_four_backtick_block_with_inner_three_backtick_lines_uses_four() {
        val body = "````markdown\n" + "```kotlin\nval x = 1\n```\n".repeat(3_000) + "````"
        val result = shared(body)
        assertTrue(result.length <= ShareAnswer.MAX_TOTAL)
        assertTrue(result.endsWith("\n````$marker"))
        assertEquals(1, fenceLines(result, "````"))
    }

    @Test
    fun cut_inside_a_tilde_block_closes_with_tildes() {
        val body = "~~~~\n" + "~~~\nline of code\n".repeat(4_000) + "~~~~"
        val result = shared(body)
        assertTrue(result.length <= ShareAnswer.MAX_TOTAL)
        assertTrue(result.endsWith("\n~~~~$marker"))
    }

    @Test
    fun cut_right_after_a_closing_fence_adds_no_fence() {
        val block = "```\n" + "a".repeat(49_970) + "\n```"
        val result = shared("$block\n" + "trailing ".repeat(100))
        assertTrue(result.length <= ShareAnswer.MAX_TOTAL)
        assertEquals("$block$marker", result)
        assertEquals(2, fenceLines(result, "```"))
    }

    @Test
    fun closing_fence_and_marker_still_fit_when_the_cut_is_mid_line() {
        val body = "```\n" + "y".repeat(70_000)
        val result = shared(body, "q".repeat(ShareAnswer.MAX_QUESTION))
        assertEquals(ShareAnswer.MAX_TOTAL, result.length)
        assertTrue(result.endsWith("y\n```$marker"))
    }

    @Test
    fun answer_cut_never_splits_a_surrogate_pair() {
        val body = "a".repeat(ShareAnswer.MAX_TOTAL - marker.length - 1) + "😀" + "z".repeat(100)
        val result = shared(body)
        assertTrue(result.length <= ShareAnswer.MAX_TOTAL)
        assertTrue(result.endsWith("a$marker"))
        assertTrue(result.none { Character.isSurrogate(it) })
    }
}
