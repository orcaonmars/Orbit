package com.hydrogen.ai.ui

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.ToolCallRecord
import com.hydrogen.ai.model.VerificationState
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.PreflightAssessment
import com.hydrogen.ai.network.ReplyPricing
import com.hydrogen.ai.network.StreamDelta
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

// What a reply does to its chat: streamed text, the final result, a stop.

private const val STREAM_CHECKPOINT_INTERVAL_MS = 2_000L

internal data class StreamCheckpoint(
    val atEpochMs: Long,
    val contentLength: Int
)

/** What the service sent, shown at most once a frame however fast it comes. */
internal suspend fun ChatViewModel.applyStreamDelta(
    conversationId: String,
    assistantMessageId: String,
    delta: StreamDelta
) {
    // Late words after Stop have nowhere to go.
    val reply = _uiState.value.conversations.firstOrNull { it.id == conversationId }
        ?.messages?.firstOrNull { it.id == assistantMessageId }
    if (reply?.status != MessageStatus.DISPATCHED && reply?.status != MessageStatus.STREAMING) return
    streamBuffers.getOrPut(assistantMessageId) {
        StreamBuffer(viewModelScope, clock) { showStreamDelta(conversationId, assistantMessageId, it) }
    }.add(delta)
}

private suspend fun ChatViewModel.showStreamDelta(
    conversationId: String,
    assistantMessageId: String,
    delta: StreamDelta
) {
    if (delta.notice != null) {
        _uiState.update { it.copy(replyWait = ReplyWait(assistantMessageId, delta.notice)) }
        return
    }
    if (_uiState.value.replyWait?.replyId == assistantMessageId) {
        _uiState.update { if (it.replyWait?.replyId == assistantMessageId) it.copy(replyWait = null) else it }
    }
    if (delta.textDelta.isEmpty() &&
        delta.thinkingDelta.isEmpty() &&
        delta.thoughtSignature.isNullOrBlank() &&
        delta.toolCalls.isEmpty() &&
        delta.finishReason.isNullOrBlank()
    ) {
        return
    }
    val now = clock()
    if (delta.thinkingDelta.isNotBlank()) thinkingStartedAt.putIfAbsent(assistantMessageId, now)
    val thoughtSince = thinkingStartedAt[assistantMessageId]
    var checkpointCandidate: Pair<Boolean, Int>? = null
    _uiState.update { state ->
        checkpointCandidate = null
        val conversation = state.conversations.firstOrNull { it.id == conversationId } ?: return@update state
        var modified = false
        var updatedContentLength = 0
        val updatedMessages = conversation.messages.map { msg ->
            if (msg.id != assistantMessageId) {
                msg
            } else if (msg.status != MessageStatus.DISPATCHED && msg.status != MessageStatus.STREAMING) {
                msg
            } else {
                modified = true
                val updatedContent = msg.content + delta.textDelta
                updatedContentLength = updatedContent.length
                msg.copy(
                    status = MessageStatus.STREAMING,
                    content = updatedContent,
                    photoCoverage = delta.photoCoverage ?: msg.photoCoverage,
                    turnMetadata = mergeTurnMetadata(msg.turnMetadata, delta),
                    // The thinking ends with the answer's first word.
                    thinkingMs = msg.thinkingMs ?: if (thoughtSince != null && delta.textDelta.isNotBlank()) {
                        (now - thoughtSince).coerceAtLeast(0)
                    } else {
                        null
                    }
                )
            }
        }
        if (!modified) return@update state
        checkpointCandidate = conversation.temporary to updatedContentLength
        val updatedConversation = conversation.copy(
            updatedAtEpochMs = now,
            messages = updatedMessages
        )
        state.copy(conversations = upsertConversation(state.conversations, updatedConversation))
    }
    val (isTemporary, contentLength) = checkpointCandidate ?: return
    if (isTemporary || contentLength == 0) return
    // Checkpoint the first visible chunk immediately: a stream may pause without another delta.
    val previous = streamCheckpoints.putIfAbsent(assistantMessageId, StreamCheckpoint(now, 0))
    val previousContentLength = previous?.contentLength ?: 0
    val charsSinceCheckpoint = contentLength - previousContentLength
    val checkpointDue = previous == null || now - previous.atEpochMs >= STREAM_CHECKPOINT_INTERVAL_MS
    if (charsSinceCheckpoint > 0 && checkpointDue) {
        // Bound attempts too: a full disk must not trigger another write for every incoming token.
        streamCheckpoints[assistantMessageId] = StreamCheckpoint(now, previousContentLength)
        checkpoint(assistantMessageId)
    }
}

/**
 * Saves the reply so far without holding up its words. Words that come due while a save runs wait for the next one, which
 * writes the newest state. So a slow disk means fewer saves, never a line of them.
 */
private fun ChatViewModel.checkpoint(replyId: String) = viewModelScope.launch {
    nextCheckpoint = replyId
    if (checkpointing) return@launch
    checkpointing = true
    try {
        while (true) {
            val id = nextCheckpoint ?: break
            nextCheckpoint = null
            saveCheckpoint(id)
        }
    } finally {
        checkpointing = false
    }
}

private suspend fun ChatViewModel.saveCheckpoint(replyId: String) = historySaveLock.withLock {
    val state = _uiState.value
    // A finished or stopped reply saves itself.
    if (!streamCheckpoints.containsKey(replyId) || state.isDeletingLocalData) return@withLock
    val length = state.conversations.firstNotNullOfOrNull { chat -> chat.messages.firstOrNull { it.id == replyId } }
        ?.content?.length ?: return@withLock
    if (persistConversations(state.conversations)) {
        streamCheckpoints.computeIfPresent(replyId) { _, last -> last.copy(contentLength = length) }
    }
}

internal suspend fun ChatViewModel.markMessageCancelled(
    conversationId: String,
    assistantMessageId: String
) {
    streamBuffers.remove(assistantMessageId)?.finish()
    val now = clock()
    thinkingStartedAt.remove(assistantMessageId)
    replyStartedAt.remove(assistantMessageId)
    streamCheckpoints.remove(assistantMessageId)
    var changed = false
    _uiState.update { state ->
        changed = false
        val conversation = state.conversations.firstOrNull { it.id == conversationId } ?: return@update state
        val target = conversation.messages.firstOrNull { it.id == assistantMessageId } ?: return@update state
        if (target.status !in setOf(MessageStatus.DISPATCHED, MessageStatus.STREAMING)) return@update state
        val updated = conversation.copy(updatedAtEpochMs = now, messages = conversation.messages.map {
            if (it.id == assistantMessageId) it.copy(status = MessageStatus.CANCELLED) else it
        })
        changed = true
        val newerRequest = activeSendTarget != null && activeSendTarget != (conversationId to assistantMessageId)
        state.copy(
            conversations = upsertConversation(state.conversations, updated),
            isSending = newerRequest,
            readiness = if (!newerRequest && state.activeConversationId == conversationId) state.readiness.copy(
                lastVerifiedAtEpochMs = now, statusDetail = "Stopped. Anything already written is kept."
            ) else state.readiness
        )
    }
    if (changed) persistLiveHistory()
}

internal suspend fun ChatViewModel.applyDispatchResult(
    conversationId: String,
    assistantMessageId: String,
    dispatchConfig: RelayConfig,
    result: ChatDispatchResult,
    hadAttachments: Boolean
) {
    streamBuffers.remove(assistantMessageId)?.finish()
    val now = clock()
    val thoughtSince = thinkingStartedAt.remove(assistantMessageId)
    val sentAt = replyStartedAt.remove(assistantMessageId)
    streamCheckpoints.remove(assistantMessageId)
    var completedConversation: Conversation? = null
    var completedModelId: String? = null
    _uiState.update { currentState ->
        completedConversation = null
        completedModelId = null
        val conversation = currentState.conversations.firstOrNull { it.id == conversationId } ?: return@update currentState
        val target = conversation.messages.firstOrNull { it.id == assistantMessageId } ?: return@update currentState
        if (target.status !in setOf(MessageStatus.DISPATCHED, MessageStatus.STREAMING)) return@update currentState
        val updatedMessages = conversation.messages.map { msg ->
            if (msg.id != assistantMessageId) {
                msg
            } else {
                when (result) {
                    is ChatDispatchResult.Success -> msg.copy(
                        status = MessageStatus.COMPLETED,
                        content = result.assistantText,
                        modelId = result.modelId,
                        spend = msg.spend + ReplyPricing.capture(dispatchConfig, result, now),
                        photoCoverage = result.photoCoverage,
                        turnMetadata = result.turnMetadata,
                        error = null,
                        replyMs = sentAt?.let { (now - it).coerceAtLeast(0) },
                        // A reply that thought but wrote no words (only tool calls) thought until the end.
                        thinkingMs = if (result.turnMetadata?.thinkingSummary.isNullOrBlank()) {
                            null
                        } else {
                            msg.thinkingMs ?: thoughtSince?.let { (now - it).coerceAtLeast(0) }
                        }
                    )
                    is ChatDispatchResult.Failure -> msg.copy(
                        status = MessageStatus.FAILED,
                        content = msg.content,
                        error = result.error
                    )
                }
            }
        }

        val updatedConversation = conversation.copy(
            updatedAtEpochMs = now,
            messages = updatedMessages
        )
        val updatedList = upsertConversation(currentState.conversations, updatedConversation)
        val updatedReadiness = if (currentState.relayConfig != dispatchConfig) currentState.readiness else when (result) {
            is ChatDispatchResult.Success -> {
                val verifiedFeatures = buildList {
                    add("text")
                    if (result.wasStreamed) add("streaming")
                    if (result.usedVision) add("vision")
                    if (!result.turnMetadata?.toolCalls.isNullOrEmpty()) add("tools")
                }.joinToString(", ")
                val attachmentNote = if (hadAttachments && !result.usedVision) {
                    " Attachments exceeded route limits and were preserved locally."
                } else {
                    ""
                }
                currentState.readiness.copy(
                    configured = currentState.relayConfig.isConfigured &&
                        credentialReady(currentState.relayConfig, currentState.hasToken),
                    relayReachable = VerificationState.PASS,
                    // A local loopback/emulator server (e.g. LM Studio) may ignore Authorization entirely, so its answer proves
                    // reachability, not that a (placeholder) token was verified; keep the health result, as /v1/models does.
                    authenticated = if (currentState.hasToken && !isLocalRelay(currentState.relayConfig)) {
                        VerificationState.PASS
                    } else {
                        currentState.readiness.authenticated
                    },
                    textGeneration = VerificationState.PASS,
                    vision = if (result.usedVision) VerificationState.PASS else currentState.readiness.vision,
                    streaming = if (result.wasStreamed) VerificationState.PASS else currentState.readiness.streaming,
                    tools = if (!result.turnMetadata?.toolCalls.isNullOrEmpty()) VerificationState.PASS else currentState.readiness.tools,
                    lastVerifiedAtEpochMs = now,
                    statusDetail = "Verified $verifiedFeatures on ${result.modelId}.$attachmentNote"
                )
            }
            is ChatDispatchResult.Failure -> updateReadinessForError(
                current = currentState.readiness,
                config = currentState.relayConfig,
                hasToken = currentState.hasToken,
                error = result.error,
                now = now
            )
        }
        completedConversation = conversation
        completedModelId = target.modelId
        currentState.copy(
            isSending = activeSendTarget != null && activeSendTarget != (conversationId to assistantMessageId),
            conversations = updatedList,
            readiness = updatedReadiness
        )
    }
    val completed = completedConversation ?: return
    val saved = persistLiveHistory()
    // A complete, saved answer no longer needs its photo notes. A gap in the photos can still be retried.
    if (saved && !completed.temporary && result is ChatDispatchResult.Success && result.photoCoverage == null) {
        completed.messages.takeWhile { it.id != assistantMessageId }.lastOrNull { it.role == MessageRole.USER }
            ?.takeIf { it.attachments.isNotEmpty() }?.let { photoNotes?.forgetQuestion(conversationId, it.id) }
    }
    if (result is ChatDispatchResult.Failure) {
        recordError(
            error = result.error,
            config = dispatchConfig,
            modelId = completedModelId?.ifBlank { null } ?: dispatchConfig.modelId,
            temporary = completed.temporary
        )
    }
}

private fun mergeTurnMetadata(
    previous: GeminiTurnMetadata?,
    delta: StreamDelta
): GeminiTurnMetadata? {
    val mergedThinking = listOfNotNull(
        previous?.thinkingSummary?.takeIf { it.isNotEmpty() },
        delta.thinkingDelta.takeIf { it.isNotEmpty() }
    ).joinToString("").ifBlank { null }
    val mergedSignature = delta.thoughtSignature?.takeIf { it.isNotBlank() } ?: previous?.thoughtSignature
    val mergedTools = mergeToolCalls(previous?.toolCalls.orEmpty(), delta.toolCalls)
    val mergedFinish = delta.finishReason?.takeIf { it.isNotBlank() } ?: previous?.finishReason
    val truncated = previous?.isTruncated == true ||
        mergedFinish == "MAX_TOKENS" ||
        mergedFinish.equals("length", ignoreCase = true)
    if (mergedSignature == null && mergedThinking == null && mergedTools.isEmpty() && mergedFinish == null && !truncated) {
        return null
    }
    return GeminiTurnMetadata(
        thoughtSignature = mergedSignature,
        thinkingSummary = mergedThinking,
        toolCalls = mergedTools,
        finishReason = mergedFinish,
        isTruncated = truncated
    )
}

private fun mergeToolCalls(
    existing: List<ToolCallRecord>,
    incoming: List<ToolCallRecord>
): List<ToolCallRecord> {
    if (incoming.isEmpty()) return existing
    val result = existing.toMutableList()
    for (item in incoming) {
        val idx = result.indexOfFirst { it.id == item.id }
        if (idx >= 0) result[idx] = item else result += item
    }
    return result
}

internal fun applyOmittedAttachmentMarks(
    messages: List<ChatMessage>,
    preflight: PreflightAssessment
): List<ChatMessage> {
    val omittedById = preflight.omittedImages.associateBy { it.id }
    return messages.map { msg ->
        if (msg.attachments.isEmpty()) {
            msg
        } else {
            msg.copy(
                attachments = msg.attachments.map { att ->
                    val omitted = omittedById[att.id]
                    if (omitted != null) {
                        att.copy(
                            omittedFromRemote = true,
                            omissionReason = omitted.omissionReason
                        )
                    } else if (att.omittedFromRemote) {
                        att.copy(omittedFromRemote = false, omissionReason = null)
                    } else {
                        att
                    }
                }
            )
        }
    }
}
