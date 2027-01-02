package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.companion.AskPcProposals
import com.hydrogen.ai.data.maskSecretToken
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.CompareModelsPolicy
import com.hydrogen.ai.model.ContinuePolicy
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ImageLimits
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.MessageVersions
import com.hydrogen.ai.model.OrbitInstructions
import com.hydrogen.ai.model.Personal
import com.hydrogen.ai.model.PersonalProfile
import com.hydrogen.ai.model.Projects
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RegeneratePolicy
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.ReplyRequestProfile
import com.hydrogen.ai.model.SpendReceipt
import com.hydrogen.ai.model.UserMemory
import com.hydrogen.ai.model.WebSearch
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.PreflightValidator
import com.hydrogen.ai.network.ReplyContinuation
import com.hydrogen.ai.network.ReplyPricing
import com.hydrogen.ai.network.SecretRedactor
import com.hydrogen.ai.network.StreamDelta
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Sending a message, answering it again and comparing models, with the questions asked on the way.

internal suspend fun ChatViewModel.checkpointSend(chatId: String, replyId: String) {
    persistLiveHistory()
    currentCoroutineContext().ensureActive()
    val state = _uiState.value
    val pending = state.conversations.firstOrNull { it.id == chatId }?.messages?.lastOrNull { it.id == replyId }
    if (state.isDeletingLocalData || activeSendTarget != (chatId to replyId) ||
        pending?.status != MessageStatus.DISPATCHED) {
        throw CancellationException("The pending reply was removed.")
    }
    val now = clock()
    replyStartedAt[replyId] = now
    _uiState.update { it.copy(replyAsked = ReplyAsked(replyId, now)) }
}

/** The current model first, then the saved backups on other services. Null keeps the ordinary single-service path. */
private fun ChatViewModel.relayPlanFor(selected: RelayConfig): com.hydrogen.ai.network.RelayPlan? {
    val order = relayOrder
    if (selected.route == ProviderRoute.LOCAL_OFFLINE || selected.route == ProviderRoute.PC_MODEL || !order.enabled || order.backups.isEmpty()) return null
    val first = ChatConnectionPreference.capture(selected) ?: return null
    val carry = runCatching { com.hydrogen.ai.network.RelayCarry.valueOf(order.carry) }
        .getOrDefault(com.hydrogen.ai.network.RelayCarry.BALANCED)
    val key = Triple(first, order.backups, carry)
    relayPlanCache?.let { (cached, plan) -> if (cached == key) return plan }
    val primary = com.hydrogen.ai.network.RelayTarget(first)
    val targets = (listOf(primary) + order.backups.filter { it != first }.map { com.hydrogen.ai.network.RelayTarget(it) })
        .filter { it.valid() }.distinctBy { it.service }.take(com.hydrogen.ai.network.ProviderRelayTurn.MAX_SERVICES)
    if (targets.size < 2 || targets.first() != primary) return null
    return com.hydrogen.ai.network.RelayPlan(targets, carry).also { relayPlanCache = key to it }
}

/** Shows exactly what would go to the next service and waits for the person. Stop or leaving cancels it. */
private suspend fun ChatViewModel.reviewHandoff(chatId: String, preview: com.hydrogen.ai.network.RelayPreview): Boolean {
    val from = preview.offer.from.config()
    val to = preview.offer.to.config() ?: return false
    // The person may have opened another chat while this one was sending.
    fun spending() = _uiState.value.conversations.firstOrNull { it.id == chatId }?.let { reviewFor(it, to, photos = 0) }
    if (_uiState.value.conversations.none { it.id == chatId }) return false
    val answer = kotlinx.coroutines.CompletableDeferred<Boolean>()
    relayAnswer?.cancel()
    relayAnswer = answer
    val prompt = RelayReviewPrompt(
        chatId = chatId,
        from = from?.let { currentServiceName(it) } ?: preview.offer.from.service.orEmpty(),
        to = currentServiceName(to) ?: preview.offer.to.service.orEmpty(),
        toModel = to.modelId,
        reason = preview.offer.reason.label,
        carry = preview.carry.label,
        previousTurns = preview.payload.previousTurns,
        estimatedTokens = preview.payload.estimatedTokens,
        summarized = preview.payload.hasDigest,
        photoCount = preview.payload.photoCount,
        continuing = preview.payload.continuing,
        messages = preview.payload.messages.map { it.role to it.content },
        // Only text goes to the backup, even when that text includes photo notes.
        spendReview = spending()
    )
    _uiState.update { it.copy(relayReview = prompt) }
    return try {
        // Never send on an approval that showed a different spend or cap.
        answer.await() && _uiState.value.conversations.any { it.id == chatId } && spending() == prompt.spendReview
    } finally {
        if (relayAnswer === answer) relayAnswer = null
        _uiState.update { if (it.relayReview === prompt) it.copy(relayReview = null) else it }
    }
}

fun ChatViewModel.answerRelayReview(approved: Boolean) {
    relayAnswer?.complete(approved)
}

/** Shows what a model wants to do with a tool and waits. Stop, or removing the chat, takes the question away. */
private suspend fun ChatViewModel.askAboutTool(chatId: String, ask: com.hydrogen.ai.mcp.ToolAsk): com.hydrogen.ai.mcp.ToolPermit {
    val answer = kotlinx.coroutines.CompletableDeferred<com.hydrogen.ai.mcp.ToolPermit>()
    toolAnswer?.cancel()
    toolAnswer = answer
    _uiState.update { it.copy(toolAsk = ask) }
    return try {
        answer.await().takeIf { _uiState.value.conversations.any { it.id == chatId } } ?: com.hydrogen.ai.mcp.ToolPermit.NO
    } finally {
        if (toolAnswer === answer) toolAnswer = null
        _uiState.update { if (it.toolAsk === ask) it.copy(toolAsk = null) else it }
    }
}

/** [ask] is the question that was on screen, so a late tap can't answer the next one. */
fun ChatViewModel.answerToolAsk(ask: com.hydrogen.ai.mcp.ToolAsk, permit: com.hydrogen.ai.mcp.ToolPermit) {
    if (_uiState.value.toolAsk === ask) toolAnswer?.complete(permit)
}

/** How one reply may use tools. [askAll]: an earlier attempt already ran one. [pastCap]: the person agreed to go over the cap. */
private class ToolTurn(val askAll: Boolean, val pastCap: Boolean)

private fun ChatViewModel.toolLoop(target: Pair<String, String>, config: RelayConfig, turn: ToolTurn): com.hydrogen.ai.mcp.ToolLoop? {
    // The link to the PC's own models carries words only.
    if (config.route == ProviderRoute.PC_MODEL) return null
    // A hosted web search and tools can't share a request on every service.
    val servers = toolServers.takeUnless { config.webSearchEnabled } ?: return null
    return com.hydrogen.ai.mcp.ToolLoop(
        servers = servers,
        ask = { askAboutTool(target.first, it) },
        keep = { persistLiveHistory() },
        paid = { step ->
            recordRequest(target, ReplyPricing.capture(config, step, clock()))
            viewModelScope.launch { persistLiveHistory() }
        },
        mayGoOn = {
            val chat = _uiState.value.conversations.firstOrNull { it.id == target.first }
            turn.pastCap || chat == null || !com.hydrogen.ai.model.PhotoJobCost.run { reachesCap(spentNanoUsd(chat.messages), null, chat.costCapNanoUsd) }
        },
        askAll = turn.askAll,
        without = withoutTools,
        turnedDown = { _uiState.update { it.copy(notice = "This model can’t use tools, so it answers without them.") } }
    )
}

internal fun ChatUiState.requestProfileFor(config: RelayConfig): ReplyRequestProfile {
    val profile = ReplyRequestProfile.from(normalizeReasoning(config))
    val grant = activeTemporaryGrant ?: return profile
    return if (profile.webSearchEnabled) profile else profile.copy(temporaryProfileGrant = grant)
}

/** Saved profile is opt-in per temporary chat. Memory and projects are never attached to one. */
internal fun ChatViewModel.instructionsFor(conversation: Conversation, state: ChatUiState): String {
    val personal = if (conversation.temporary &&
        (conversation.id != state.activeConversationId || state.activeTemporaryGrant == null)
    ) PersonalProfile() else state.personal
    val memory = if (conversation.temporary || !state.memoryEnabled) null else UserMemory.systemBlock(state.memoryItems)
    val project = if (conversation.temporary) null else Projects.systemBlock(Projects.projectOf(conversation, state.projects))
    return OrbitInstructions.compose(personal, memory, conversation.systemPrompt, project)
}

/** Personal details, saved memory, project files and PC capabilities stay out of web-enabled turns. */
internal fun ChatViewModel.withInstructions(
    history: List<ChatMessage>, conversation: Conversation, turnConfig: RelayConfig
): List<ChatMessage> {
    val state = _uiState.value
    val messages = com.hydrogen.ai.model.PictureHistory.asText(history)
    val createdAt = conversation.createdAtEpochMs
    if (WebSearch.enabled(turnConfig)) {
        return OrbitInstructions.applyTo(messages, OrbitInstructions.WEB_STYLE, createdAt)
    }
    val withSystem = OrbitInstructions.applyTo(messages, instructionsFor(conversation, state), createdAt)
    return AskPcProposals.applySystemHint(withSystem, askPcHintEnabled(state), createdAt)
}

private fun ChatViewModel.askPcHintEnabled(state: ChatUiState): Boolean =
    AskPcProposals.hintEnabled(state.companion.isPaired, state.companion.health?.workEnabled)

private fun ChatViewModel.reviewFor(
    chat: Conversation?,
    config: RelayConfig,
    photos: Int,
    recoveringPhotos: Boolean = false,
    missingFiles: Int = 0
): SendReview? {
    val cap = com.hydrogen.ai.model.ImageLimits.batchCap(config).coerceAtLeast(1)
    val reading = com.hydrogen.ai.model.PhotoReadingPlan.needsReading(photos, cap, imagePacker.canCombine)
    val capNano = chat?.costCapNanoUsd
    if (!reading && capNano == null && !recoveringPhotos && missingFiles == 0) return null
    val estimate = com.hydrogen.ai.model.PhotoJobCost.estimate(
        photos, cap, com.hydrogen.ai.model.ImageLimits.tokensPerPhoto(config), ReplyPricing.rates(config, clock()),
        imagePacker.canCombine
    )
    val spent = com.hydrogen.ai.model.PhotoJobCost.spentNanoUsd(chat?.messages.orEmpty())
    val reaches = com.hydrogen.ai.model.PhotoJobCost.reachesCap(spent, estimate.nanoUsd, capNano)
    if (!reading && !reaches && !recoveringPhotos && missingFiles == 0) return null
    return SendReview(photos, estimate.requests, estimate.nanoUsd, spent, capNano, reaches, recoveringPhotos,
        destination = currentServiceName(config)
            ?: com.hydrogen.ai.model.PrivacySummary.hostOf(config.effectiveBaseUrl).orEmpty(),
        modelId = config.modelId,
        unencrypted = com.hydrogen.ai.model.LocalServerPresets.isWifiServer(config.effectiveBaseUrl),
        unpricedRequests = com.hydrogen.ai.model.PhotoJobCost.unpricedRequests(
            chat?.messages.orEmpty(), chat?.createdAtEpochMs ?: 0L),
        missingFiles = missingFiles)
}

/** Run before staging a turn or changing a reply. Only confirmation can resume this exact action. */
private fun ChatViewModel.canDispatch(
    state: ChatUiState,
    action: ChatSend,
    config: RelayConfig,
    photos: Int,
    approved: PhotoJobPrompt?,
    recoveringPhotos: Boolean = false,
    question: ChatMessage? = null
): Boolean {
    if (state.photoJobPrompt != null) return false
    if (state.needsConnectionChoice) {
        _uiState.update { it.copy(notice = "Choose a model for this chat first. Nothing was sent.") }
        return false
    }
    // Asking a restored question again would go without the files a backup can't carry.
    val missingFiles = question?.missingFiles.orEmpty().size
    if (missingFiles > 0 && question?.content.isNullOrBlank() && photos == 0) {
        _uiState.update { it.copy(notice = "The photos or files in this question aren't on this phone, so there's nothing to send. Add them to a new message.") }
        return false
    }
    val review = reviewFor(state.activeConversation, config, photos, recoveringPhotos, missingFiles) ?: return true
    if (approved?.action == action && approved.review == review) return true
    val prompt = PhotoJobPrompt(state, action, review)
    _uiState.update { it.copy(photoJobPrompt = prompt) }
    return false
}

/** Not now: the draft and its photos stay as they were. */
fun ChatViewModel.dismissPhotoJob(prompt: PhotoJobPrompt? = _uiState.value.photoJobPrompt) {
    if (prompt == null) return
    _uiState.update { if (it.photoJobPrompt === prompt) it.copy(photoJobPrompt = null) else it }
}

/** Sets or clears this chat's spending cap; null or zero means no cap. */
fun ChatViewModel.setSpendCap(conversationId: String, nanoUsd: Long?) {
    val cap = nanoUsd?.takeIf { it > 0 }
    launchHistoryChange {
        val current = _uiState.value
        if (current.conversations.none { it.id == conversationId }) return@launchHistoryChange
        val updated = current.conversations.map {
            if (it.id == conversationId) it.copy(costCapNanoUsd = cap) else it
        }
        persistConversations(updated)
        _uiState.update { state ->
            state.copy(conversations = state.conversations.map {
                if (it.id == conversationId) it.copy(costCapNanoUsd = cap) else it
            })
        }
    }
}

internal fun ChatViewModel.sendMessage(approved: PhotoJobPrompt?) {
    val state = _uiState.value
    if (state.isLoading || state.isSending || state.isDeletingLocalData || state.importingPhotos) return
    val trimmedDraft = state.draftText.trim()
    val attachments = state.stagedAttachments
    if (trimmedDraft.isEmpty() && attachments.isEmpty()) return

    // "Remember that …" saves a memory note on this device; nothing is sent to the provider. A temporary chat
    // never writes memory, so there it goes to the model as an ordinary message.
    val rememberText = if (attachments.isEmpty() && state.editingMessageId == null && !state.isTemporaryChat) {
        UserMemory.rememberCommand(trimmedDraft)
    } else {
        null
    }
    if (rememberText != null) {
        if (state.panelProblems[SavedPanel.MEMORY]?.read == true) {
            // Keep the draft. Never send a local command to the model or mistake a failed read for a duplicate.
            _uiState.update { it.copy(notice = "Couldn’t open your notes. Try again in Settings, Memory.") }
            return
        }
        val cleaned = UserMemory.clean(rememberText)
        val saved = addMemory(rememberText)
        val notice = when {
            _uiState.value.panelProblems[SavedPanel.MEMORY] == PanelProblem.NOT_SAVED -> SavedPanel.MEMORY.saveError
            saved && state.memoryEnabled -> "Saved to memory: $cleaned"
            saved -> "Saved to memory (turn memory on to use it): $cleaned"
            else -> "Already in memory: $cleaned"
        }
        _uiState.update { it.copy(draftText = "", notice = notice, preflightWarnings = emptyList()) }
        return
    }

    if (!canDispatch(state, ChatSend.Draft, state.relayConfig, attachments.size, approved)) return

    // Writing in an archived chat brings it back to the list, as in other chat apps.
    val active = (state.activeConversation ?: newBlankConversation(clock())).let {
        if (it.archived) it.copy(archived = false) else it
    }.let {
        // The first message settles the service, for an empty chat made before one was set up.
        if (it.messages.isEmpty() && it.preferredConnection == null)
            it.copy(preferredConnection = ChatConnectionPreference.capture(state.relayConfig)) else it
    }
    // Edit and resend: the edited message becomes a new version of its turn. What was there (the old message and
    // everything after it) stays as an earlier version behind the "< 1 / 2 >" arrows, files and all.
    val editIndex = state.editingMessageId
        ?.let { id -> active.messages.indexOfFirst { it.id == id } }
        ?.takeIf { it >= 0 }
    if (state.editingMessageId != null) {
        _uiState.update { it.copy(editingMessageId = null) }
        // Restore the original draft below, once the edited turn is staged.
    }
    val now = clock()
    val correlationId = UUID.randomUUID().toString()
    val userMessage = ChatMessage(
        id = UUID.randomUUID().toString(),
        correlationId = correlationId,
        role = MessageRole.USER,
        content = trimmedDraft,
        createdAtEpochMs = now,
        modelId = state.relayConfig.modelId,
        status = MessageStatus.COMPLETED,
        attachments = attachments
    )

    val historyWithUser = if (editIndex != null) {
        MessageVersions.addVersion(active.messages, editIndex, userMessage)
    } else {
        active.messages + userMessage
    }
    val turnConfig = WebSearch.forTurn(state.relayConfig, historyWithUser)
    val preflight = PreflightValidator.assess(withInstructions(historyWithUser, active, turnConfig), turnConfig)
    val markedHistoryWithUser = applyOmittedAttachmentMarks(historyWithUser, preflight)

    if (preflight.blockingError != null) {
        val blockedReply = ChatMessage(
            id = UUID.randomUUID().toString(),
            correlationId = correlationId,
            role = MessageRole.ASSISTANT,
            content = "",
            createdAtEpochMs = now + 1,
            modelId = state.relayConfig.modelId,
            status = MessageStatus.FAILED,
            requestProfile = state.requestProfileFor(turnConfig),
            error = preflight.blockingError
        )
        val updatedConversation = active.copy(
            title = deriveTitle(active, trimmedDraft),
            updatedAtEpochMs = now,
            modelId = state.relayConfig.modelId,
            route = state.relayConfig.route,
            messages = markedHistoryWithUser + blockedReply
        )
        val updatedList = upsertConversation(state.conversations, updatedConversation)
        _uiState.update {
            it.copy(
                conversations = updatedList,
                activeConversationId = updatedConversation.id,
                draftText = state.draftBeforeEdit?.text.orEmpty(),
                stagedAttachments = state.draftBeforeEdit?.attachments.orEmpty(),
                draftBeforeEdit = null,
                preflightWarnings = preflight.warnings
            )
        }
        viewModelScope.launch {
            persistLiveHistory()
        }
        return
    }

    val pendingAssistant = ChatMessage(
        id = UUID.randomUUID().toString(),
        correlationId = correlationId,
        role = MessageRole.ASSISTANT,
        content = "",
        createdAtEpochMs = now + 1,
        modelId = state.relayConfig.modelId,
        status = MessageStatus.DISPATCHED,
        requestProfile = state.requestProfileFor(turnConfig)
    )

    val stagedConversation = active.copy(
        title = deriveTitle(active, trimmedDraft),
        updatedAtEpochMs = now,
        // The chat's model is the one that answers this message, not the default it was created with.
        modelId = state.relayConfig.modelId,
        route = state.relayConfig.route,
        messages = markedHistoryWithUser + pendingAssistant
    )
    val stagedList = upsertConversation(state.conversations, stagedConversation)

    _uiState.update {
        it.copy(
            isSending = true,
            conversations = stagedList,
            activeConversationId = stagedConversation.id,
            draftText = state.draftBeforeEdit?.text.orEmpty(),
            stagedAttachments = state.draftBeforeEdit?.attachments.orEmpty(),
            draftBeforeEdit = null,
            preflightWarnings = preflight.warnings
        )
    }

    activeSendTarget = stagedConversation.id to pendingAssistant.id
    activeSendJob = viewModelScope.launch {
        try {
            checkpointSend(stagedConversation.id, pendingAssistant.id)
            val dispatchMessages = preflight.dispatchMessages
            val request = ChatDispatchRequest(
                correlationId = correlationId,
                modelId = state.relayConfig.modelId,
                messages = dispatchMessages,
                attachments = preflight.includedImages,
                omittedAttachmentIds = preflight.omittedAttachmentIds,
                stream = state.relayConfig.streamingEnabled
            )
            val forward: suspend (StreamDelta) -> Unit = { delta ->
                applyStreamDelta(
                    conversationId = stagedConversation.id,
                    assistantMessageId = pendingAssistant.id,
                    delta = delta
                )
            }
            val tools = ToolTurn(askAll = false, pastCap = approved?.review?.reachesCap == true)
            // With backup services turned on, a busy or exhausted service can offer the next one after a review.
            var backupReply: Pair<RelayConfig, ChatDispatchResult.Success>? = null
            val relayed = relayDispatch.send(
                selected = turnConfig,
                // The handoff carries the history up to this question, not the empty reply placeholder.
                chat = stagedConversation.copy(messages = markedHistoryWithUser),
                currentPlan = { relayPlanFor(turnConfig) },
                primary = { notes, receive -> sendWithKeyRelay(request, turnConfig, receive, notes, tools) },
                review = { preview -> reviewHandoff(stagedConversation.id, preview) },
                alternate = { _, next, nextConfig, receive -> sendWithKeyRotation(next, nextConfig, onStreamDelta = receive)
                    .also { if (it is ChatDispatchResult.Success) backupReply = nextConfig to it } },
                onDelta = forward
            )
            val result = relayed?.result ?: sendWithKeyRelay(request, turnConfig, forward, tools = tools)
            // A full reply that couldn't be joined to the first part is shown as a failure, but it was paid for.
            if (result is ChatDispatchResult.Failure) backupReply?.let { (paidConfig, reply) ->
                activeSendTarget?.let { recordRequest(it, ReplyPricing.capture(paidConfig, reply, clock())) }
            }
            val answeredBy = relayed?.config?.takeIf { it != turnConfig }
            if (answeredBy != null) {
                _uiState.update { it.copy(notice = "${currentServiceName(answeredBy) ?: "Another provider"} " +
                    "answered this message. Your chosen model is unchanged for the next one.") }
            }
            applyDispatchResult(
                conversationId = stagedConversation.id,
                assistantMessageId = pendingAssistant.id,
                dispatchConfig = answeredBy ?: state.relayConfig,
                result = result,
                hadAttachments = attachments.isNotEmpty()
            )
        } catch (_: CancellationException) {
            withContext(NonCancellable) {
                markMessageCancelled(stagedConversation.id, pendingAssistant.id)
            }
        } catch (e: Exception) {
            withContext(NonCancellable) {
                applyDispatchResult(
                    conversationId = stagedConversation.id,
                    assistantMessageId = pendingAssistant.id,
                    dispatchConfig = state.relayConfig,
                    result = ChatDispatchResult.Failure(
                        ProviderError(
                            category = ProviderErrorCategory.UNKNOWN_PROTOCOL,
                            userMessage = CLIENT_FAILURE_MESSAGE,
                            technicalDetail = "${e::class.java.simpleName}: ${e.message.orEmpty()}",
                            sourceLayer = "client"
                        )
                    ),
                    hadAttachments = attachments.isNotEmpty()
                )
            }
        } finally {
            if (activeSendTarget == (stagedConversation.id to pendingAssistant.id)) {
                activeSendJob = null
                activeSendTarget = null
            }
        }
    }
}

/**
 * Sends with the service's main key. If that key hits a limit, runs out of credits or is turned down before any
 * part of the reply arrives, the very same request (same messages, same context) goes out again with the next
 * backup key saved for this service. Keys are only ever tried on the service they were saved for. The key that
 * worked becomes the main key, and the ones that failed move to the end of the list.
 */
private suspend fun ChatViewModel.sendWithKeyRelay(
    request: ChatDispatchRequest,
    config: RelayConfig,
    onStreamDelta: suspend (StreamDelta) -> Unit,
    onPhotoNotes: (com.hydrogen.ai.network.PhotoBatchReader.Outcome.Ready) -> Unit = {},
    /** Null when this reply may not use tools. The requests that only read photos never do. */
    tools: ToolTurn? = null
): ChatDispatchResult {
    val cap = com.hydrogen.ai.model.ImageLimits.batchCap(config)
    // Too many photos to send readably in one request: read them in parts first, each part its own request,
    // and send the answer request with every part's notes. The reply shows which part is being read.
    currentCoroutineContext().ensureActive()
    val target = activeSendTarget
    val replyId = target?.second
    val reading = try {
        photoReader.prepare(
            request = request,
            cap = cap,
            cacheScope = "${config.route}|${config.effectiveBaseUrl}|${config.modelId}",
            send = { part ->
                val photoConfig = config.copy(webSearchEnabled = false)
                sendWithKeyRotation(part, photoConfig, photoRead = true) {}.also { sent ->
                    if (target != null && sent is ChatDispatchResult.Success) {
                        recordRequest(target, ReplyPricing.capture(photoConfig, sent, clock(), photoRead = true))
                        // This part is paid for, so its receipt outlives the app too. Never hold up its notes.
                        viewModelScope.launch { persistLiveHistory() }
                    }
                }
            },
            chatId = target?.first?.takeIf { id -> _uiState.value.conversations.any { it.id == id && !it.temporary } },
            ownServer = config.route == ProviderRoute.GEMINI_HYDROGEN_RELAY &&
                com.hydrogen.ai.model.LocalServerPresets.isPrivateServer(config.effectiveBaseUrl),
            onProgress = { progress ->
                if (replyId != null) {
                    _uiState.update {
                        it.copy(photoReading = PhotoReadingStatus(replyId, progress.first, progress.last, progress.total, progress.fraction))
                    }
                }
            }
        )
    } finally {
        if (replyId != null) {
            _uiState.update { if (it.photoReading?.replyId == replyId) it.copy(photoReading = null) else it }
        }
    }
    val toSend = when (reading) {
        is com.hydrogen.ai.network.PhotoBatchReader.Outcome.NotNeeded -> request
        is com.hydrogen.ai.network.PhotoBatchReader.Outcome.Failed ->
            return com.hydrogen.ai.network.NetworkErrorClassifier.countedOnce(reading.failure)
        is com.hydrogen.ai.network.PhotoBatchReader.Outcome.Ready -> reading.also(onPhotoNotes).request
    }
    val notesCoverAll = reading is com.hydrogen.ai.network.PhotoBatchReader.Outcome.Ready && reading.roundsMissed == 0
    // Photos beyond the service's limit go into numbered grids for this request only.
    val packed = imagePacker.pack(toSend, cap, notesCoverAll = notesCoverAll,
        skipUnreadable = reading is com.hydrogen.ai.network.PhotoBatchReader.Outcome.Ready)
    try {
        photoReader.nothingToAnswerFrom(reading, packed)?.let { return it }
        val rounds = (reading as? com.hydrogen.ai.network.PhotoBatchReader.Outcome.Ready)?.notes
        var pending = packed.coverage(null, rounds)
        val receive: suspend (StreamDelta) -> Unit = { delta ->
            if (pending != null && delta.textDelta.isNotBlank()) {
                onStreamDelta(delta.copy(photoCoverage = pending))
                pending = null
            } else onStreamDelta(delta)
        }
        val loop = if (tools != null && target != null) toolLoop(target, config, tools) else null
        val result = loop?.run(packed.request, "${config.route}|${config.effectiveBaseUrl}|${config.modelId}", receive) { step, each ->
            sendWithKeyRotation(step, config, onStreamDelta = each)
        } ?: sendWithKeyRotation(packed.request, config, onStreamDelta = receive)
        return if (result is ChatDispatchResult.Success)
            result.copy(photoCoverage = packed.coverage(result, rounds)) else result
    } finally {
        imagePacker.discard(packed)
    }
}

// Record each request before the next one can suspend. Stop keeps a finished read's notes for
// retry, and a cache hit does not run the callback a second time.
private fun ChatViewModel.recordRequest(target: Pair<String, String>, receipt: SpendReceipt) {
    _uiState.update { state ->
        if (activeSendTarget !== target) return@update state
        state.copy(conversations = state.conversations.map { chat ->
            if (chat.id != target.first) chat else chat.copy(messages = chat.messages.map { message ->
                if (message.id == target.second && message.status in setOf(MessageStatus.DISPATCHED, MessageStatus.STREAMING))
                    message.copy(spend = message.spend + receipt) else message
            })
        })
    }
}

private suspend fun ChatViewModel.sendWithKeyRotation(
    request: ChatDispatchRequest,
    config: RelayConfig,
    photoRead: Boolean = false,
    onStreamDelta: suspend (StreamDelta) -> Unit
): ChatDispatchResult {
    currentCoroutineContext().ensureActive()
    val target = activeSendTarget
    val main = credentialStore.getToken(config)
    // Backup keys are opt-in per service; with the switch off only the main key is ever sent.
    val backups = if (main.isNullOrBlank() || !credentialStore.backupKeysEnabled(config)) emptyList()
        else credentialStore.getBackupTokens(config)
    val keys: List<String?> = listOf(main) + backups
    var index = 0
    while (true) {
        currentCoroutineContext().ensureActive()
        var streamed = false
        val received = try {
            backend.sendChat(request, config, keys[index]) { delta ->
                // "The service is busy. Trying again" is Pagoda's own line, not part of a reply.
                if (delta != StreamDelta(notice = delta.notice)) streamed = true
                onStreamDelta(delta)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            ChatDispatchResult.Failure(ProviderError(
                category = ProviderErrorCategory.UNKNOWN_PROTOCOL,
                userMessage = CLIENT_FAILURE_MESSAGE,
                technicalDetail = "${failure::class.java.simpleName}: ${failure.message.orEmpty()}",
                sourceLayer = "client"
            ))
        }
        currentCoroutineContext().ensureActive()
        // Use this request's captured keys, even if saved credentials changed while it ran.
        // Sanitize before failures reach UI state, chat persistence or the diagnostic log.
        val result = if (received is ChatDispatchResult.Failure) received.copy(error = received.error.copy(
            userMessage = SecretRedactor.redact(received.error.userMessage, keys),
            technicalDetail = SecretRedactor.redact(received.error.technicalDetail, keys),
            sourceLayer = SecretRedactor.redact(received.error.sourceLayer, keys)
        )) else received
        if (target != null && result is ChatDispatchResult.Failure && result.mayBeCharged) {
            recordRequest(target, ReplyPricing.unfinished(config, photoRead))
            viewModelScope.launch { persistLiveHistory() }
        }
        // Never a second key after a request the service may charge for.
        val tryNext = result is ChatDispatchResult.Failure && !streamed && !result.unsafeToRepeat && !result.mayBeCharged &&
            index < keys.lastIndex && result.error.category in KEY_RELAY_CATEGORIES
        if (tryNext) {
            index++
            continue
        }
        if (index == 0) return result
        if (result is ChatDispatchResult.Success) {
            // Keys deleted, added or replaced while this request ran win over the new order.
            if (listOf(credentialStore.getToken(config)) + credentialStore.getBackupTokens(config) != keys) return result
            val order = keys.drop(index) + keys.take(index)
            credentialStore.setToken(config, order.first())
            credentialStore.setBackupTokens(config, order.drop(1).filterNotNull())
            _uiState.update {
                if (it.relayConfig != config) it else it.copy(
                    maskedTokenLabel = maskSecretToken(order.first()),
                    backupKeyLabels = backupLabels(config),
            backupKeysEnabled = credentialStore.backupKeysEnabled(config),
                    notice = "Your main key for ${currentServiceName(config) ?: "this provider"} hit a limit or " +
                        "stopped working, so Pagoda used backup key $index. It is now your main key."
                )
            }
            return result
        }
        if (result is ChatDispatchResult.Failure && index == keys.lastIndex &&
            result.error.category in KEY_RELAY_CATEGORIES
        ) {
            return result.copy(
                error = result.error.copy(
                    userMessage = result.error.userMessage +
                        " Pagoda also tried your ${keys.size - 1} backup ${if (keys.size == 2) "key" else "keys"}."
                )
            )
        }
        return result
    }
}

internal fun ChatViewModel.retryMessage(
    messageId: String, approved: PhotoJobPrompt?, continuing: Boolean = false
) {
    val state = _uiState.value
    if (state.isLoading || state.isSending || state.isDeletingLocalData) return
    val active = state.activeConversation ?: return
    val targetIndex = active.messages.indexOfFirst { it.id == messageId }
    if (targetIndex < 0) return
    val failedMessage = active.messages[targetIndex]
    // A picture has its own price, so asking again goes through the same question as the first time.
    if (failedMessage.picture != null) return openPictures(messageId)
    val mode = RegeneratePolicy.modeFor(active.messages, messageId) ?: return
    if (continuing && !ContinuePolicy.canContinue(active.messages, messageId, ImageLimits.batchCap(state.relayConfig))) return
    val now = clock()
    val regenerating = mode == RegeneratePolicy.Mode.REGENERATE
    // What a stopped attempt did with tools stays readable as an earlier version, and is asked about from now on.
    val usedTools = failedMessage.usedTools()
    val preservePartial = !regenerating && !continuing && failedMessage.role == MessageRole.ASSISTANT && (usedTools ||
        failedMessage.content.isNotBlank() && failedMessage.turnMetadata?.toolCalls.isNullOrEmpty())
    val historyBeforeFailed = active.messages.take(targetIndex)
    // A comparison can be retried long after its question. Never append it to a newer turn or
    // send the other answers as context. Keep the chat's own model and attachment marks intact.
    val comparison = failedMessage.comparison
    val requestHistory = if (comparison) {
        if (!CompareModelsPolicy.canCompare(historyBeforeFailed)) return
        CompareModelsPolicy.promptHistory(historyBeforeFailed)
    } else historyBeforeFailed
    val previous = failedMessage.requestProfile
    val targetConfig = if (comparison) {
        val model = (previous?.requestedModel ?: failedMessage.modelId).trim()
        if (model.isEmpty()) return
        normalizeReasoning(state.relayConfig.copy(modelId = model, webSearchEnabled = false))
    } else state.relayConfig
    val turnConfig = when {
        comparison -> targetConfig
        // The rest of an answer is written from the same knowledge as its start, without a new search.
        continuing -> targetConfig.copy(webSearchEnabled = false)
        else -> WebSearch.forTurn(targetConfig, requestHistory)
    }
    val profile = state.requestProfileFor(turnConfig)
    if (comparison && previous != null && (previous.route != profile.route ||
        previous.endpointFingerprint != profile.endpointFingerprint || previous.openAiProtocol != profile.openAiProtocol)) {
        _uiState.update { it.copy(notice = "Switch back to the provider used for this comparison, then try again.") }
        return
    }
    val question = requestHistory.lastOrNull { it.role == MessageRole.USER }
    val photos = question?.attachments.orEmpty()
    val recovery = failedMessage.photoCoverage != null
    if (recovery && photos.isEmpty()) return
    if (!canDispatch(state, ChatSend.Retry(messageId, continuing), turnConfig, photos.size, approved, recovery, question)) return
    val sentHistory = if (continuing) requestHistory + ReplyContinuation.turns(failedMessage) else requestHistory
    val preflight = PreflightValidator.assess(withInstructions(sentHistory, active, turnConfig), turnConfig)
    val changedTarget = failedMessage.requestProfile?.let { !it.sameRequestTarget(profile) } ?: false
    val retryingAssistant = failedMessage.copy(
        // A stopped job may still be closing its socket. Give each attempt a distinct local target
        // so late output and cleanup cannot reach its retry. Only the wire id is reused for a retry.
        id = UUID.randomUUID().toString(),
        correlationId = if (regenerating || continuing || changedTarget) UUID.randomUUID().toString() else failedMessage.correlationId,
        modelId = targetConfig.modelId,
        requestProfile = profile,
        // A new version has its own requests. Retrying in place keeps what the failed attempt cost.
        spend = if (regenerating || preservePartial) emptyList() else failedMessage.spend,
        photoCoverage = null,
        createdAtEpochMs = if (regenerating) now else failedMessage.createdAtEpochMs,
        status = MessageStatus.DISPATCHED,
        content = if (continuing) failedMessage.content else "",
        turnMetadata = if (continuing) failedMessage.turnMetadata else null,
        error = null,
        thinkingMs = if (continuing) failedMessage.thinkingMs else null,
        replyMs = null
    )
    val markedHistoryBeforeFailed = if (comparison) historyBeforeFailed else applyOmittedAttachmentMarks(historyBeforeFailed, preflight)
    if (preflight.blockingError != null) {
        val blocked = failedMessage.copy(error = preflight.blockingError)
        val blockedMessages = (markedHistoryBeforeFailed + blocked + active.messages.drop(targetIndex + 1))
        val updatedConversation = active.copy(updatedAtEpochMs = now, messages = blockedMessages)
        val updatedList = upsertConversation(state.conversations, updatedConversation)
        _uiState.update { it.copy(conversations = updatedList, preflightWarnings = preflight.warnings) }
        viewModelScope.launch { persistLiveHistory() }
        return
    }

    val updatedMessages = if (regenerating || preservePartial) {
        // The old answer stays as an earlier version of this turn, behind the "< 1 / 2 >" arrows.
        MessageVersions.addVersionKeepingRest(
            markedHistoryBeforeFailed + active.messages.drop(targetIndex), targetIndex, retryingAssistant)
    } else {
        markedHistoryBeforeFailed + retryingAssistant + active.messages.drop(targetIndex + 1)
    }
    val stagedConversation = active.copy(updatedAtEpochMs = now, messages = updatedMessages,
        modelId = if (comparison) active.modelId else targetConfig.modelId,
        route = if (comparison) active.route else targetConfig.route)
    val stagedList = upsertConversation(state.conversations, stagedConversation)

    _uiState.update {
        it.copy(
            isSending = true,
            conversations = stagedList,
            preflightWarnings = preflight.warnings
        )
    }

    activeSendTarget = stagedConversation.id to retryingAssistant.id
    activeSendJob = viewModelScope.launch {
        try {
            checkpointSend(stagedConversation.id, retryingAssistant.id)
            val dispatchMessages = preflight.dispatchMessages
            val result = sendWithKeyRelay(
                request = ChatDispatchRequest(
                    correlationId = retryingAssistant.correlationId,
                    modelId = targetConfig.modelId,
                    messages = dispatchMessages,
                    attachments = preflight.includedImages,
                    omittedAttachmentIds = preflight.omittedAttachmentIds,
                    stream = targetConfig.streamingEnabled
                ),
                config = turnConfig,
                onStreamDelta = { delta ->
                    applyStreamDelta(
                        conversationId = stagedConversation.id,
                        assistantMessageId = retryingAssistant.id,
                        delta = delta
                    )
                },
                tools = if (comparison || continuing) null else ToolTurn(
                    askAll = MessageVersions.everyMessage(listOf(failedMessage)).any { it.usedTools() },
                    pastCap = approved?.review?.reachesCap == true
                )
            )
            applyDispatchResult(
                conversationId = stagedConversation.id,
                assistantMessageId = retryingAssistant.id,
                dispatchConfig = targetConfig,
                result = if (continuing) ReplyContinuation.join(failedMessage, result) else result,
                hadAttachments = requestHistory.lastOrNull()?.attachments?.isNotEmpty() == true
            )
        } catch (_: CancellationException) {
            withContext(NonCancellable) {
                markMessageCancelled(stagedConversation.id, retryingAssistant.id)
            }
        } catch (e: Exception) {
            withContext(NonCancellable) {
                applyDispatchResult(
                    conversationId = stagedConversation.id,
                    assistantMessageId = retryingAssistant.id,
                    dispatchConfig = targetConfig,
                    result = ChatDispatchResult.Failure(
                        ProviderError(
                            category = ProviderErrorCategory.UNKNOWN_PROTOCOL,
                            userMessage = CLIENT_FAILURE_MESSAGE,
                            technicalDetail = "${e::class.java.simpleName}: ${e.message.orEmpty()}",
                            sourceLayer = "client"
                        )
                    ),
                    hadAttachments = requestHistory.lastOrNull()?.attachments?.isNotEmpty() == true
                )
            }
        } finally {
            if (activeSendTarget == (stagedConversation.id to retryingAssistant.id)) {
                activeSendJob = null
                activeSendTarget = null
            }
        }
    }
}

/**
 * Asks [modelId] the latest question again and adds its answer after the existing ones, marked as a
 * comparison (shown, never sent as context). Uses the same provider and key as the chat.
 */
fun ChatViewModel.compareWith(modelId: String) = compareWith(modelId, null)

internal fun ChatViewModel.compareWith(modelId: String, approved: PhotoJobPrompt?) {
    val model = modelId.trim()
    val state = _uiState.value
    if (model.isEmpty() || state.isLoading || state.isSending || state.isDeletingLocalData) return
    val active = state.activeConversation ?: return
    if (!CompareModelsPolicy.canCompare(active.messages)) return
    val question = CompareModelsPolicy.promptHistory(active.messages)
    // The comparison model has no independent search opt-in.
    val config = normalizeReasoning(state.relayConfig.copy(modelId = model, webSearchEnabled = false))
    val photos = question.lastOrNull()?.attachments.orEmpty()
    if (!canDispatch(state, ChatSend.Compare(model), config, photos.size, approved, question = question.lastOrNull())) return
    val now = clock()
    val preflight = PreflightValidator.assess(withInstructions(question, active, config), config)
    val answer = ChatMessage(
        id = UUID.randomUUID().toString(),
        correlationId = UUID.randomUUID().toString(),
        role = MessageRole.ASSISTANT,
        content = "",
        createdAtEpochMs = now,
        modelId = model,
        status = if (preflight.blockingError != null) MessageStatus.FAILED else MessageStatus.DISPATCHED,
        error = preflight.blockingError,
        comparison = true,
        requestProfile = state.requestProfileFor(config)
    )
    val stagedConversation = active.copy(updatedAtEpochMs = now, messages = active.messages + answer)
    val stagedList = upsertConversation(state.conversations, stagedConversation)
    if (preflight.blockingError != null) {
        _uiState.update { it.copy(conversations = stagedList, preflightWarnings = preflight.warnings) }
        viewModelScope.launch { persistLiveHistory() }
        return
    }
    _uiState.update { it.copy(isSending = true, conversations = stagedList, preflightWarnings = preflight.warnings) }
    val hadAttachments = question.lastOrNull()?.attachments?.isNotEmpty() == true

    activeSendTarget = stagedConversation.id to answer.id
    activeSendJob = viewModelScope.launch {
        try {
            checkpointSend(stagedConversation.id, answer.id)
            val dispatchMessages = preflight.dispatchMessages
            val result = sendWithKeyRelay(
                request = ChatDispatchRequest(
                    correlationId = answer.correlationId,
                    modelId = model,
                    messages = dispatchMessages,
                    attachments = preflight.includedImages,
                    omittedAttachmentIds = preflight.omittedAttachmentIds,
                    stream = config.streamingEnabled
                ),
                config = config,
                onStreamDelta = { delta ->
                    applyStreamDelta(conversationId = stagedConversation.id, assistantMessageId = answer.id, delta = delta)
                }
            )
            applyDispatchResult(
                conversationId = stagedConversation.id,
                assistantMessageId = answer.id,
                dispatchConfig = config,
                result = result,
                hadAttachments = hadAttachments
            )
        } catch (_: CancellationException) {
            withContext(NonCancellable) { markMessageCancelled(stagedConversation.id, answer.id) }
        } catch (e: Exception) {
            withContext(NonCancellable) {
                applyDispatchResult(
                    conversationId = stagedConversation.id,
                    assistantMessageId = answer.id,
                    dispatchConfig = config,
                    result = ChatDispatchResult.Failure(
                        ProviderError(
                            category = ProviderErrorCategory.UNKNOWN_PROTOCOL,
                            userMessage = CLIENT_FAILURE_MESSAGE,
                            technicalDetail = "${e::class.java.simpleName}: ${e.message.orEmpty()}",
                            sourceLayer = "client"
                        )
                    ),
                    hadAttachments = hadAttachments
                )
            }
        } finally {
            _uiState.update { if (it.replyWait?.replyId == answer.id) it.copy(replyWait = null) else it }
            if (activeSendTarget == (stagedConversation.id to answer.id)) {
                activeSendJob = null
                activeSendTarget = null
            }
        }
    }
}

private fun ChatMessage.usedTools() = turnMetadata?.toolCalls.orEmpty().any { it.executed }
