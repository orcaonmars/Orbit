package com.hydrogen.ai.ui

import android.content.res.Resources
import com.hydrogen.ai.R
import com.hydrogen.ai.companion.AskPcProposals
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ScreenshotPreset

internal val ChatUiState.canDraftFollowUp: Boolean
    get() = readiness.configured && !isLoading && !isSending && !isDeletingLocalData && !importingPhotos &&
        draftText.isEmpty() && stagedAttachments.isEmpty() && editingMessageId == null

/** Only Orbit's own questions are selectable. No quotes, URLs, tools or provider calls. */
internal class FollowUp private constructor(
    private val chatId: String,
    private val index: Int,
    private val prompt: ChatMessage,
    private val answer: ChatMessage,
    val question: String,
    private val resources: Resources? = null
) {
    /** A retained press from another chat, version or draft must not affect the current one. */
    fun draftFor(state: ChatUiState): String? {
        val active = state.activeConversation ?: return null
        val messages = active.messages
        if (!state.canDraftFollowUp || active.temporary || active.id != chatId ||
            messages.getOrNull(index) != answer || messages.getOrNull(index - 1) != prompt) return null

        // Count only on tap. Comparison answers are read-only and not part of the next request.
        val later = (index + 1 until messages.size).count {
            val item = messages[it]
            item.role == MessageRole.ASSISTANT && item.status == MessageStatus.COMPLETED && !item.comparison
        }
        return if (later == 0) question else resources?.getString(R.string.ui_looking_back_1_d_replies, later + 1, question)
            ?: "Looking back ${later + 1} replies: $question"
    }

    companion object {
        private val travel = Regex("""\b(?:itinerar(?:y|ies)|trips?|flights?)\b""")

        fun forAnswer(chat: Conversation, index: Int, resources: Resources? = null): List<FollowUp> {
            if (chat.temporary) return emptyList()
            val answer = chat.messages.getOrNull(index) ?: return emptyList()
            val prompt = chat.messages.getOrNull(index - 1) ?: return emptyList()
            val meta = answer.turnMetadata
            if (answer.role != MessageRole.ASSISTANT || answer.status != MessageStatus.COMPLETED ||
                answer.comparison || answer.error != null || answer.hasSideEffectsInProgress ||
                meta?.isTruncated == true || !meta?.toolCalls.isNullOrEmpty() ||
                meta?.finishReason?.lowercase() !in setOf(null, "stop", "end_turn", "stop_sequence") ||
                prompt.role != MessageRole.USER || prompt.status != MessageStatus.COMPLETED ||
                prompt.attachments.any { it.isFromToolResult } ||
                ScreenshotPreset.fromQuestion(prompt.content) != null ||
                answer.content.contains(AskPcProposals.FENCE_TAG, ignoreCase = true)) return emptyList()

            // Bounded cues choose a pair. Never echo arbitrary answer, attachment or profile data.
            val sample = answer.content.take(1_024)
            if (sample.isBlank()) return emptyList()
            val cue = (prompt.content.take(160) + "\n" + sample).lowercase()
            fun question(id: Int, english: String) = english to (resources?.getString(id) ?: english)
            val questions = when {
                prompt.attachments.isNotEmpty() -> listOf(question(R.string.ui_what_stands_out, "What stands out?"), question(R.string.ui_what_s_hard_to_read, "What’s hard to read?"))
                "```" in sample -> listOf(question(R.string.ui_how_do_i_test_it, "How do I test it?"), question(R.string.ui_what_could_break, "What could break?"))
                "compare" in cue || " vs " in cue || " | " in sample ->
                    listOf(question(R.string.ui_which_would_you_pick, "Which would you pick?"), question(R.string.ui_what_s_the_trade_off, "What’s the trade-off?"))
                "translate" in cue || "rewrite" in cue || "rephrase" in cue ->
                    listOf(question(R.string.ui_can_it_be_shorter, "Can it be shorter?"), question(R.string.ui_what_sounds_more_natural, "What sounds more natural?"))
                travel.containsMatchIn(cue) ->
                    listOf(question(R.string.ui_what_should_i_book, "What should I book?"), question(R.string.ui_where_can_i_save, "Where can I save?"))
                "step 1" in cue || sample.startsWith("1. ") || "\n1. " in sample ->
                    listOf(question(R.string.ui_what_do_i_need_first, "What do I need first?"), question(R.string.ui_what_can_i_skip, "What can I skip?"))
                "equation" in cue || " = " in sample ->
                    listOf(question(R.string.ui_how_can_i_check_it, "How can I check it?"), question(R.string.ui_can_i_try_another, "Can I try another?"))
                else -> listOf(question(R.string.ui_what_s_an_example, "What’s an example?"), question(R.string.ui_why_does_that_matter, "Why does that matter?"))
            }
            return questions.map { (english, localized) ->
                val text = if (prompt.content.endsWith(english) || prompt.content.endsWith(localized))
                    question(R.string.ui_what_am_i_missing, "What am I missing?").second
                else localized
                FollowUp(chat.id, index, prompt, answer, text, resources)
            }
        }
    }
}
