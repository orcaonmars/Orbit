package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.LiveModel
import com.hydrogen.ai.model.LiveProtocol
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.PhotoJobCost
import com.hydrogen.ai.model.PictureHistory
import com.hydrogen.ai.model.ReasoningMode
import com.hydrogen.ai.ui.voice.LiveTalk
import com.hydrogen.ai.ui.voice.LiveTurn
import com.hydrogen.ai.ui.voice.acceptsVoiceTurn
import java.util.UUID
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// Live voice: what a conversation starts with, and its finished turns.

/** Checks the chat and collects what the live model gets. Null, with a notice, when it can't start. */
internal fun ChatViewModel.startLiveTalk(): LiveTalk? {
    val state = _uiState.value
    val config = state.relayConfig
    fun no(notice: String): LiveTalk? {
        _uiState.update { it.copy(notice = notice) }
        return null
    }
    if (state.needsConnectionChoice) return no("Choose a model for this chat first. Nothing was sent.")
    if (LiveModel.offered(config).isEmpty()) return null
    val key = credentialStore.getToken(config)
    if (key.isNullOrBlank()) return no("Add your API key for this provider first. Nothing was sent.")
    if (state.activeConversation != null && !state.acceptsVoiceTurn(state.activeConversationId)) return null
    val now = clock()
    val chat = (state.activeConversation ?: newBlankConversation(now)).let {
        if (it.messages.isEmpty() && it.preferredConnection == null) it.copy(preferredConnection = ChatConnectionPreference.capture(config)) else it
    }.copy(archived = false)
    val spent = PhotoJobCost.spentNanoUsd(chat.messages)
    if (PhotoJobCost.reachesCap(spent, null, chat.costCapNanoUsd)) return no("This chat has reached its spending cap. Raise it in Chat info first.")
    _uiState.update { it.copy(conversations = upsertConversation(it.conversations, chat), activeConversationId = chat.id) }
    return LiveTalk(chat.id, key, instructionsFor(chat, state), LiveProtocol.history(PictureHistory.asText(chat.messages)), spent, chat.costCapNanoUsd)
}

/** Adds one finished turn to its chat. False when that chat is gone. */
internal fun ChatViewModel.addLiveTurn(chatId: String, model: LiveModel, turn: LiveTurn): Boolean {
    var found = false
    val now = clock()
    val id = UUID.randomUUID().toString()
    val fresh = UUID.randomUUID().toString()
    _uiState.update { state ->
        val chat = state.conversations.firstOrNull { it.id == chatId && !state.isDeletingLocalData }
        found = chat != null
        if (chat == null) return@update state
        val receipts = listOfNotNull(turn.receipt)
        val last = chat.messages.lastOrNull()
        // A cost without words belongs to the answer before it. Without one, a stopped reply holds it.
        val messages = if (turn.text.isEmpty() && last?.role == MessageRole.ASSISTANT && last.modelId == model.id)
            chat.messages.dropLast(1) + last.copy(spend = last.spend + receipts)
        else chat.messages + ChatMessage(
            id = id,
            correlationId = if (turn.role == MessageRole.ASSISTANT && last?.role == MessageRole.USER) last.correlationId else fresh,
            role = turn.role, content = turn.text, createdAtEpochMs = now, modelId = model.id,
            status = if (turn.text.isEmpty()) MessageStatus.CANCELLED else MessageStatus.COMPLETED,
            requestProfile = if (turn.role == MessageRole.USER) null else state.requestProfileFor(
                state.relayConfig.copy(modelId = model.id, webSearchEnabled = false, reasoningMode = ReasoningMode.AUTO)),
            spend = receipts
        )
        val title = if (turn.role == MessageRole.USER) deriveTitle(chat, turn.text) else chat.title
        state.copy(conversations = upsertConversation(state.conversations, chat.copy(title = title, updatedAtEpochMs = now, messages = messages)))
    }
    if (found) viewModelScope.launch { persistLiveHistory() }
    return found
}
