package com.hydrogen.ai.model

import com.hydrogen.ai.companion.AskPcProposals

/**
 * Decides whether a stopped reply can be picked up where it ended. The part already written goes back to the model with
 * a request for the rest, so it has to be plain text that the model can carry on from.
 */
object ContinuePolicy {
    /** A longer reply would leave little room for the rest. It can still be asked again. */
    const val MAX_WRITTEN_CHARS = 32_000

    /** [photoLimit] is how many photos fit in one request: more were read in parts or as grids, which can't be repeated here. */
    fun canContinue(messages: List<ChatMessage>, messageId: String, photoLimit: Int): Boolean {
        val reply = messages.lastOrNull()?.takeIf { it.id == messageId } ?: return false
        val question = messages.dropLast(1).lastOrNull { it.role == MessageRole.USER } ?: return false
        return reply.role == MessageRole.ASSISTANT && reply.status == MessageStatus.CANCELLED &&
            reply.content.isNotBlank() && reply.content.length <= MAX_WRITTEN_CHARS &&
            !reply.comparison && reply.picture == null && reply.photoCoverage == null &&
            reply.turnMetadata?.toolCalls.isNullOrEmpty() &&
            // Sources are tied to places in one answer, and a continued one would shift them.
            reply.requestProfile?.webSearchEnabled != true && reply.turnMetadata?.webSearch == null &&
            AskPcProposals.displayText(reply.content) == reply.content &&
            question.attachments.size <= photoLimit
    }
}
