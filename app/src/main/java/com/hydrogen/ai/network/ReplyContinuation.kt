package com.hydrogen.ai.network

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus

/** Asks for the rest of a reply that ended early, and joins the two parts. */
internal object ReplyContinuation {
    const val REQUEST = "Continue this interrupted reply. Write only the missing text, " +
        "starting immediately after the last character. Do not repeat the earlier reply."

    /** The written part and the request for the rest, for this one request only. They are never saved. */
    fun turns(reply: ChatMessage): List<ChatMessage> = listOf(
        ChatMessage("${reply.id}-written", reply.correlationId, MessageRole.ASSISTANT, reply.content,
            reply.createdAtEpochMs, reply.modelId, MessageStatus.COMPLETED),
        ChatMessage("${reply.id}-rest", reply.correlationId, MessageRole.USER, REQUEST,
            reply.createdAtEpochMs, reply.modelId, MessageStatus.COMPLETED)
    )

    /** The rest as one reply with [written]. Thoughts from before the stop stay above the ones that followed. */
    fun join(written: ChatMessage, result: ChatDispatchResult): ChatDispatchResult {
        if (result !is ChatDispatchResult.Success) return result
        val before = written.turnMetadata?.thinkingSummary.orEmpty()
        val after = result.turnMetadata
        val thoughts = before + after?.thinkingSummary.orEmpty()
        return result.copy(
            assistantText = written.content + rest(written.content, result.assistantText),
            turnMetadata = if (before.isEmpty()) after else (after ?: GeminiTurnMetadata()).copy(thinkingSummary = thoughts)
        )
    }

    /** What [answer] adds to [written], for a model that repeats all or the end of it anyway. */
    fun rest(written: String, answer: String): String = when {
        answer.startsWith(written) -> answer.drop(written.length)
        written.endsWith(answer) -> ""
        else -> answer.drop(overlap(written, answer))
    }

    // Linear suffix/prefix overlap. Never eat an incidental shared letter at a word boundary.
    private fun overlap(prefix: String, answer: String): Int {
        val size = minOf(prefix.length, answer.length)
        if (size < 8) return 0
        val matched = IntArray(size)
        var count = 0
        for (i in 1 until size) {
            while (count > 0 && answer[i] != answer[count]) count = matched[count - 1]
            if (answer[i] == answer[count]) count++
            matched[i] = count
        }
        count = 0
        for (i in prefix.length - size until prefix.length) {
            while (count > 0 && prefix[i] != answer[count]) count = matched[count - 1]
            if (prefix[i] == answer[count]) count++
        }
        return if (count >= 8) count else 0
    }
}
