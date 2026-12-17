package com.hydrogen.ai.ui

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
    val question: String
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
        return if (later == 0) question else "Looking back ${later + 1} replies: $question"
    }

    companion object {
        private val travel = Regex("""\b(?:itinerar(?:y|ies)|trips?|flights?)\b""")

        fun forAnswer(chat: Conversation, index: Int): List<FollowUp> {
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
            val questions = when {
                prompt.attachments.isNotEmpty() -> listOf("What stands out?", "What’s hard to read?")
                "```" in sample -> listOf("How do I test it?", "What could break?")
                "compare" in cue || " vs " in cue || " | " in sample ->
                    listOf("Which would you pick?", "What’s the trade-off?")
                "translate" in cue || "rewrite" in cue || "rephrase" in cue ->
                    listOf("Can it be shorter?", "What sounds more natural?")
                travel.containsMatchIn(cue) ->
                    listOf("What should I book?", "Where can I save?")
                "step 1" in cue || sample.startsWith("1. ") || "\n1. " in sample ->
                    listOf("What do I need first?", "What can I skip?")
                "equation" in cue || " = " in sample ->
                    listOf("How can I check it?", "Can I try another?")
                else -> listOf("What’s an example?", "Why does that matter?")
            }
            return questions.map {
                val text = if (prompt.content.endsWith(it)) "What am I missing?" else it
                FollowUp(chat.id, index, prompt, answer, text)
            }
        }
    }
}
