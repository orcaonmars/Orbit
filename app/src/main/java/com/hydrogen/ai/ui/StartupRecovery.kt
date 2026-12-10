package com.hydrogen.ai.ui

import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory

/** Completed histories are the common path: reuse existing lists instead of copying every message. */
internal fun reconcileInterruptedConversations(
    conversations: List<Conversation>,
    now: Long
): Pair<List<Conversation>, Boolean> {
    var updatedConversations: MutableList<Conversation>? = null
    conversations.forEachIndexed { index, conv ->
        var updatedMessages: MutableList<ChatMessage>? = null
        conv.messages.forEachIndexed { messageIndex, msg ->
            if (msg.role == MessageRole.ASSISTANT &&
                (msg.status == MessageStatus.DISPATCHED || msg.status == MessageStatus.STREAMING)
            ) {
                val messages = updatedMessages ?: conv.messages.toMutableList().also { updatedMessages = it }
                messages[messageIndex] = msg.copy(
                    status = MessageStatus.FAILED,
                    error = ProviderError(
                        category = ProviderErrorCategory.NETWORK_TIMEOUT,
                        userMessage = "Orbit closed before this reply finished. Tap Retry to ask again.",
                        technicalDetail = "Previous status was "+msg.status.name+"; partial response preserved without fabrication.",
                        sourceLayer = "local_lifecycle"
                    )
                )
            }
        }
        updatedMessages?.let { messages ->
            val result = updatedConversations ?: conversations.toMutableList().also { updatedConversations = it }
            result[index] = conv.copy(updatedAtEpochMs = maxOf(conv.updatedAtEpochMs, now), messages = messages)
        }
    }
    return (updatedConversations ?: conversations) to (updatedConversations != null)
}
