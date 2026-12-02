package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickRepliesTest {

    @Test
    fun consecutive_trailing_code_blocks_do_not_turn_code_questions_into_offers() {
        val blocks = "```python\n# Should I retry here?\n```\n\n```text\noutput\n```"
        val answer = "Here are the script and its output:\n$blocks"
        assertFalse(QuickReplies.endsWithOffer(answer))
        assertEquals(listOf(QuickReplies.EXPLAIN_CODE, QuickReplies.MORE), QuickReplies.suggest(answer))
        assertEquals(
            listOf(QuickReplies.YES, QuickReplies.NO, QuickReplies.EXPLAIN_CODE),
            QuickReplies.suggest("Can I show an example?\n$blocks")
        )
    }

    @Test
    fun blank_answer_has_no_replies() {
        assertTrue(QuickReplies.suggest("  \n").isEmpty())
    }

    @Test
    fun offer_gets_yes_and_no_first() {
        assertEquals(
            listOf("Yes, please", "No, thanks", "Tell me more"),
            QuickReplies.suggest("Here is the plan. Would you like me to add tests?")
        )
        assertEquals(listOf("Yes, please", "No, thanks"), QuickReplies.suggest("Done.\nShall I continue?").take(2))
    }

    @Test
    fun offer_detection_is_case_insensitive_and_skips_lead_ins_and_markdown() {
        assertTrue(QuickReplies.endsWithOffer("WOULD YOU like a summary?"))
        assertTrue(QuickReplies.endsWithOffer("That's it. So, should I write the email?"))
        assertTrue(QuickReplies.endsWithOffer("**Want me to make a table?**"))
    }

    @Test
    fun ordinary_questions_are_not_offers() {
        assertFalse(QuickReplies.endsWithOffer("What is 2+2?"))
        assertFalse(QuickReplies.endsWithOffer("Would you like more? Here it is anyway."))
        assertFalse(QuickReplies.suggest("Which city do you mean?").contains("Yes, please"))
    }

    @Test
    fun offer_before_a_trailing_code_block_is_still_found() {
        val answer = "Can I show an example?\n\n```kotlin\nprintln(\"hi\")\n```"
        assertEquals(listOf("Yes, please", "No, thanks", "Explain this code"), QuickReplies.suggest(answer))
    }

    @Test
    fun question_inside_trailing_code_block_is_not_an_offer() {
        val answer = "Here is the script:\n```python\n# Should I retry here?\n```"
        assertFalse(QuickReplies.endsWithOffer(answer))
        assertEquals(listOf(QuickReplies.EXPLAIN_CODE, QuickReplies.MORE), QuickReplies.suggest(answer))
    }

    @Test
    fun code_answers_offer_an_explanation() {
        assertTrue(QuickReplies.suggest("Use this:\n```\nls -la\n```\nIt lists files.").contains("Explain this code"))
    }

    @Test
    fun long_answers_offer_a_shorter_version() {
        assertTrue(QuickReplies.suggest("word ".repeat(150)).contains("Make it shorter"))
        assertFalse(QuickReplies.suggest("Short.").contains("Make it shorter"))
    }

    @Test
    fun short_plain_answer_gets_tell_me_more() {
        assertEquals(listOf("Tell me more"), QuickReplies.suggest("Paris is the capital of France."))
    }

    @Test
    fun never_more_than_three_and_no_duplicates() {
        val answer = "x".repeat(700) + "\n```\ncode\n```\nWould you like me to continue?"
        val replies = QuickReplies.suggest(answer)
        assertEquals(listOf("Yes, please", "No, thanks", "Explain this code"), replies)
        assertEquals(replies.size, replies.distinct().size)
    }

    @Test
    fun offer_detection_requires_word_boundary() {
        assertFalse(QuickReplies.endsWithOffer("Should it be sorted ascending or descending?"))
        assertFalse(QuickReplies.endsWithOffer("Can it run offline?"))
        assertFalse(QuickReplies.endsWithOffer("Would your team prefer option A or B?"))
        assertFalse(QuickReplies.suggest("Should it be public or private?").contains(QuickReplies.YES))
        assertTrue(QuickReplies.endsWithOffer("Should I add tests?"))
    }

    @Test
    fun either_or_offers_do_not_suggest_yes_or_no() {
        val replies = QuickReplies.suggest("Would you like the Python or the JavaScript version?")
        assertFalse(replies.contains(QuickReplies.YES))
        assertFalse(replies.contains(QuickReplies.NO))
        assertEquals(listOf(QuickReplies.MORE), replies)
    }

    @Test
    fun or_not_and_or_so_offers_still_suggest_yes_and_no() {
        assertEquals(
            listOf(QuickReplies.YES, QuickReplies.NO, QuickReplies.MORE),
            QuickReplies.suggest("Would you like me to continue or not?")
        )
        assertTrue(QuickReplies.endsWithOffer("Should I add 5 examples or so?"))
    }

    @Test
    fun trailing_decorations_do_not_defeat_offer_detection() {
        assertTrue(QuickReplies.endsWithOffer("Shall I continue? 😊"))
        assertTrue(QuickReplies.endsWithOffer("Want me to add tests?\""))
        assertTrue(QuickReplies.endsWithOffer("(Should I go on?)"))
    }

    @Test
    fun list_quote_and_numbered_prefixes_work() {
        assertTrue(QuickReplies.endsWithOffer("- Would you like a summary?"))
        assertTrue(QuickReplies.endsWithOffer("> Shall I proceed?"))
        assertTrue(QuickReplies.endsWithOffer("3. Shall I proceed?"))
    }

    @Test
    fun inline_backticks_do_not_suggest_explain_code() {
        assertFalse(QuickReplies.suggest("Wrap code in ``` to format it.").contains(QuickReplies.EXPLAIN_CODE))
        assertTrue(QuickReplies.suggest("Example:\n```kotlin\nval x = 1\n```").contains(QuickReplies.EXPLAIN_CODE))
    }

    @Test
    fun rhetorical_questions_are_not_offers() {
        assertFalse(QuickReplies.endsWithOffer("Isn't that interesting?"))
        assertFalse(QuickReplies.suggest("Who wouldn't want that?").contains(QuickReplies.YES))
    }

    @Test
    fun decorated_code_questions_stay_out_of_replies_across_chat_operations() {
        fun message(id: String, role: MessageRole, content: String) =
            ChatMessage(
                id = id,
                correlationId = id,
                role = role,
                content = content,
                createdAtEpochMs = 1L
            )

        val script = "Here is the script:\n```python\n# Should I retry here?\n```"
        for (decoration in listOf(" 😊", "\n😊  ", "**", "\"")) {
            val answer = script + decoration
            val chat = listOf(
                message("u1", MessageRole.USER, "Show a script"),
                message("a1", MessageRole.ASSISTANT, script),
                message("u2", MessageRole.USER, "Show it again"),
                message("a2", MessageRole.ASSISTANT, answer)
            )
            repeat(2) {
                assertEquals(
                    QuickAction.NEW_CHAT,
                    QuickAction.fromIntentAction(" ${QuickAction.SYSTEM_ASSIST} ")
                )
                assertEquals(null, QuickAction.fromIntentAction("NEW_CHAT"))
                assertEquals(null, RegeneratePolicy.modeFor(emptyList(), "a2"))
                assertEquals(null, RegeneratePolicy.modeFor(chat, "missing"))
                assertEquals(null, RegeneratePolicy.modeFor(chat, "a1"))
                assertEquals(
                    RegeneratePolicy.Mode.REGENERATE,
                    RegeneratePolicy.modeFor(chat, "a2")
                )
                assertFalse(EditResendPolicy.canEdit(chat, "missing", isSending = false))
                assertTrue(EditResendPolicy.canEdit(chat, "u2", isSending = false))
                val history = EditResendPolicy.historyBefore(chat, "u2")!!
                assertEquals(listOf("u1", "a1"), history.map { it.id })
                assertEquals(
                    RegeneratePolicy.Mode.REGENERATE,
                    RegeneratePolicy.modeFor(history, "a1")
                )
                for (reply in listOf(history.last(), chat.last())) {
                    assertFalse(QuickReplies.endsWithOffer(reply.content))
                    assertEquals(
                        listOf(QuickReplies.EXPLAIN_CODE, QuickReplies.MORE),
                        QuickReplies.suggest(reply.content)
                    )
                }
            }
        }
    }
}
