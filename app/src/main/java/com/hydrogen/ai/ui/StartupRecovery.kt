package com.hydrogen.ai.ui

import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory

/** Keep an outer history snapshot; only copy message lists that need interrupted-reply recovery. */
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
                        userMessage = if (msg.requestProfile?.providerLabel == "Local server") {
                            "Pagoda closed before this reply finished. Tap Try again to resend it."
                        } else {
                            "Pagoda closed before this reply finished. The provider may still count it. Tap Try again to send it again."
                        },
                        technicalDetail = if (msg.content.isBlank()) "The reply stopped when Pagoda closed. None of it had arrived."
                            else "The reply stopped when Pagoda closed. The text above is what arrived.",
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
    return (updatedConversations ?: conversations.toList()) to (updatedConversations != null)
}
