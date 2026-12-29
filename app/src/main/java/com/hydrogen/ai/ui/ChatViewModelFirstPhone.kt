package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.SpendReceipt
import java.util.UUID
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Record a local question and its completed answer together, never against another chat after a switch. */
internal fun ChatViewModel.acceptFirstPhoneAnswer(target: String?, question: String, answer: String): Boolean {
    if (question.isBlank() || answer.isBlank()) return false
    val now = clock()
    val model = "Gemini Nano"
    val turn = UUID.randomUUID().toString()
    val pair = listOf(MessageRole.USER to question, MessageRole.ASSISTANT to answer).map { (role, content) ->
        ChatMessage(id = UUID.randomUUID().toString(), correlationId = turn, role = role, content = content,
            createdAtEpochMs = now, modelId = model,
            spend = if (role == MessageRole.ASSISTANT) listOf(SpendReceipt("Offline", estimatedNanoUsd = 0L)) else emptyList())
    }
    var accepted = false
    _uiState.update { state ->
        accepted = false
        if (state.isLoading || state.isDeletingLocalData || state.isSending || state.readiness.configured ||
            state.activeConversationId != target || state.activeConversation?.messages?.isNotEmpty() == true) return@update state
        val chat = state.activeConversation ?: if (target == null) newBlankConversation(now) else return@update state
        val saved = chat.copy(title = deriveTitle(chat, question), messages = pair, updatedAtEpochMs = now,
            modelId = model, route = ProviderRoute.LOCAL_OFFLINE, preferredConnection = null)
        accepted = true
        state.copy(activeConversationId = chat.id, conversations = upsertConversation(state.conversations, saved))
    }
    if (accepted) viewModelScope.launch { persistLiveHistory() }
    return accepted
}
