package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.maskSecretToken
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationBranch
import com.hydrogen.ai.model.ConversationBranchTree
import com.hydrogen.ai.model.ConversationListTools
import com.hydrogen.ai.model.ConversationTitler
import com.hydrogen.ai.model.MessageVersions
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SystemPromptPolicy
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

// Opening, starting, changing and deleting chats.

/** Park text AND files together. State is immutable so retries of StateFlow.update cannot mutate a side map. */
private fun ChatUiState.withDraftSwappedTo(nextConversationId: String): ChatUiState {
    val currentId = activeConversationId
    if (currentId == nextConversationId) return this
    if (editingMessageId != null) return withEditParked().withDraftSwappedTo(nextConversationId)
    val next = parkedDrafts[nextConversationId]
    val parked = parkedDrafts.toMutableMap()
    parked.remove(nextConversationId)
    if (currentId != null) {
        if (draftText.isBlank() && stagedAttachments.isEmpty()) parked.remove(currentId)
        else parked[currentId] = ParkedChatDraft(draftText, stagedAttachments)
    }
    return copy(
        photoJobPrompt = null,
        draftText = next?.text.orEmpty(),
        stagedAttachments = next?.attachments.orEmpty(),
        parkedDrafts = parked.toMap()
    ).withEditReopened(nextConversationId)
}

fun ChatViewModel.selectConversation(conversationId: String) {
    if (_uiState.value.conversations.none { it.id == conversationId }) return
    discardTemporaryChat(keepId = conversationId)
    _uiState.update {
        it.withDraftSwappedTo(conversationId)
            .copy(activeConversationId = conversationId, preflightWarnings = emptyList())
    }
    restoreChatConnection()
}

/** Switching chats restores only a trusted, device-local target, and resolves its own credentials. */
private fun ChatViewModel.restoreChatConnection() {
    val state = _uiState.value
    val chosen = state.activeConversation?.preferredConnection?.applyTo(state.relayConfig) ?: return
    if (chosen == state.relayConfig) return
    modelListGeneration++
    val token = credentialStore.getToken(chosen)
    val hasToken = !token.isNullOrBlank()
    _uiState.update {
        it.copy(
            relayConfig = chosen,
            modelList = ModelListUiState(),
            hasToken = hasToken,
            maskedTokenLabel = maskSecretToken(token),
            backupKeyLabels = backupLabels(chosen),
            backupKeysEnabled = credentialStore.backupKeysEnabled(chosen),
            capabilities = chosen.capabilities(),
            readiness = buildBaselineReadiness(chosen, hasToken, computeWorkMode(it.companion))
        )
    }
}

/** The person chose to go on with the current model in a chat whose saved one is missing or can't be used. */
fun ChatViewModel.keepCurrentConnection() {
    val state = _uiState.value
    if (!state.isSending && (state.unavailableConnection != null || state.needsConnectionChoice)) rememberChatConnection(state.relayConfig)
}

/** Save a selection on the current chat only. Temporary chats remain in memory. */
internal fun ChatViewModel.rememberChatConnection(config: RelayConfig) {
    val preferred = ChatConnectionPreference.capture(config)
    val active = _uiState.value.activeConversation ?: return
    if (active.preferredConnection == preferred) return
    _uiState.update { state ->
        state.copy(conversations = state.conversations.map { conversation ->
            if (conversation.id == active.id) conversation.copy(preferredConnection = preferred) else conversation
        })
    }
    if (!active.temporary) viewModelScope.launch { persistLiveHistory() }
}

/** What the composer held before "Edit" filled it, restored if the edit is cancelled. */
// The pre-edit draft is held in immutable UI state, including its attachments.

/** Drops the edit in the message box. Leaving the chat or the app keeps it instead. */
fun ChatViewModel.cancelEditing() {
    if (_uiState.value.editingMessageId == null) return
    clearStagedAttachments()
    _uiState.update {
        it.copy(editingMessageId = null, draftBeforeEdit = null,
            draftText = it.draftBeforeEdit?.text.orEmpty(),
            stagedAttachments = it.draftBeforeEdit?.attachments.orEmpty())
    }
}

/**
 * Shows version [target] (from 0) of the turn that starts with [messageId], the "< 2 / 3 >" arrows. Waits while a
 * reply is on its way or a message is being edited, since either would be pulled out from under you.
 */
fun ChatViewModel.showVersion(messageId: String, target: Int) {
    val state = _uiState.value
    if (state.isSending || state.editingMessageId != null) return
    val active = state.activeConversation ?: return
    val index = active.messages.indexOfFirst { it.id == messageId }
    if (index < 0) return
    val switched = MessageVersions.switchTo(active.messages, index, target)
    if (switched === active.messages) return
    // Flipping between versions is reading, not a change, so the chat keeps its place in the list.
    val updatedList = upsertConversation(state.conversations, active.copy(messages = switched))
    _uiState.update { it.copy(conversations = updatedList) }
    viewModelScope.launch { persistLiveHistory() }
}

/** Opens a search result. When only an earlier version holds [query], that version is shown. */
fun ChatViewModel.openSearchResult(conversationId: String, query: String) {
    selectConversation(conversationId)
    val state = _uiState.value
    val needle = query.trim()
    // A reply on its way into this chat, or an edit, keeps the path it belongs to.
    if (needle.isEmpty() || activeSendTarget?.first == conversationId || state.editingMessageId != null) return
    val chat = state.conversations.firstOrNull { it.id == conversationId } ?: return
    val shown = MessageVersions.revealing(chat.messages) {
        com.hydrogen.ai.model.ConversationListTools.holds(it, needle)
    } ?: return
    if (shown === chat.messages) return
    _uiState.update { it.copy(conversations = upsertConversation(it.conversations, chat.copy(messages = shown))) }
    viewModelScope.launch { persistLiveHistory() }
}

/** A delayed dialog must not grant access to the next chat or change a request already in flight. */
internal fun ChatViewModel.setTemporaryProfile(chatId: String, include: Boolean) {
    _uiState.update { state ->
        if (state.activeConversationId != chatId || !state.isTemporaryChat || state.isLoading ||
            state.isSending || state.isDeletingLocalData || include == (state.temporaryProfileGrant != null) ||
            (include && (state.personal.isEmpty || state.relayConfig.webSearchEnabled))
        ) state else state.copy(temporaryProfileGrant = if (include) UUID.randomUUID().toString() else null)
    }
}

/** A temporary chat starts without a profile and is discarded on leaving. It never uses saved memory. */
fun ChatViewModel.startTemporaryChat() {
    val state = _uiState.value
    if (state.isTemporaryChat && state.activeConversation?.messages.isNullOrEmpty()) return
    if (!state.isTemporaryChat) chatBeforeTemporary = state.activeConversationId
    discardTemporaryChat()
    val fresh = newBlankConversation(clock(), _uiState.value.relayConfig).copy(temporary = true)
    _uiState.update {
        it.withDraftSwappedTo(fresh.id).copy(
            conversations = listOf(fresh) + it.conversations,
            activeConversationId = fresh.id,
            temporaryProfileGrant = null,
            preflightWarnings = emptyList()
        )
    }
}

/** Ends the temporary chat (discarding it) and returns to the chat that was open before, or a new one. */
fun ChatViewModel.leaveTemporaryChat() {
    if (!_uiState.value.isTemporaryChat) return
    val back = chatBeforeTemporary?.takeIf { id -> _uiState.value.savedConversations.any { it.id == id } }
    chatBeforeTemporary = null
    if (back != null) selectConversation(back) else createNewConversation()
}

/**
 * Drops the temporary chat unless it is [keepId]: stops its reply if one is on the way and deletes files only it
 * used. There is nothing to unsave, since it was never written.
 */
private fun ChatViewModel.discardTemporaryChat(keepId: String? = null) {
    val temp = _uiState.value.conversations.firstOrNull { it.temporary && it.id != keepId } ?: return
    cancelPhotoImports(temp.id)
    val stoppingReply = activeSendTarget?.first == temp.id
    if (stoppingReply) {
        val job = activeSendJob
        activeSendJob = null
        activeSendTarget = null
        job?.cancel()
    }
    // Files attached in the temporary chat but not sent go with it, like its unsent text, so they can't follow
    // you into a saved chat.
    val unsentFiles = mutableListOf<String>()
    _uiState.update { state ->
        val wasOpen = state.activeConversationId == temp.id
        unsentFiles.clear()
        if (wasOpen) unsentFiles += state.stagedAttachments.map { it.localUri }
        if (wasOpen) unsentFiles += state.draftBeforeEdit?.attachments.orEmpty().map { it.localUri }
        unsentFiles += state.parkedDrafts[temp.id]?.attachments.orEmpty().map { it.localUri }
        unsentFiles += state.unsentEdits[temp.id]?.edits.orEmpty().values.flatMap { it.attachments }.map { it.localUri }
        state.copy(
            isSending = if (stoppingReply) false else state.isSending,
            conversations = state.conversations.filterNot { it.id == temp.id },
            temporaryProfileGrant = null,
            parkedDrafts = state.parkedDrafts - temp.id,
            unsentEdits = state.unsentEdits - temp.id,
            editingMessageId = if (wasOpen) null else state.editingMessageId,
            draftBeforeEdit = if (wasOpen) null else state.draftBeforeEdit,
            // Null, so the draft swap that follows drops the temporary chat's unsent text instead of keeping it.
            activeConversationId = if (wasOpen) null else state.activeConversationId,
            draftText = if (wasOpen) "" else state.draftText,
            stagedAttachments = if (wasOpen) emptyList() else state.stagedAttachments,
            preflightWarnings = if (wasOpen) emptyList() else state.preflightWarnings
        )
    }
    val after = _uiState.value
    (MessageVersions.everyMessage(temp.messages).flatMap { it.attachments.asSequence() }.map { it.localUri } +
        unsentFiles.asSequence())
        .distinct()
        .filterNot { uri -> isAttachmentUriReferenced(uri, after.conversations, after.stagedAttachments) }
        .toList()
        .forEach(onDeleteLocalAttachment)
}

/** A new chat inside a project, so the project's instructions and files apply from its first message. */
fun ChatViewModel.newChatInProject(projectId: String) {
    if (_uiState.value.projects.none { it.id == projectId }) return
    startConversation(projectId)
}

internal fun ChatViewModel.startConversation(projectId: String?): Job {
    // The history write can wait behind another job. Retire the old dialog immediately.
    dismissPhotoJob()
    discardTemporaryChat()
    val requestedId = _uiState.value.activeConversationId
    val loading = _uiState.value.isLoading
    return launchHistoryChange {
        val current = _uiState.first { !it.isLoading }
        if (current.isDeletingLocalData || (!loading && current.activeConversationId != requestedId)) {
            return@launchHistoryChange
        }
        if (projectId != null && current.projects.none { it.id == projectId }) return@launchHistoryChange
        openNewChat(newBlankConversation(clock(), current.relayConfig).copy(projectId = projectId))
    }
}

/** Publish before suspending: a later selection or reply must never be replaced by this write. */
private suspend fun ChatViewModel.openNewChat(chat: Conversation) {
    _uiState.update { state ->
        state.withDraftSwappedTo(chat.id).copy(
            conversations = listOf(chat) + state.conversations,
            activeConversationId = chat.id,
            preflightWarnings = emptyList()
        )
    }
    persistConversations(_uiState.value.conversations)
}

/**
 * "Branch from here": opens a new chat holding the active chat up to [messageId], placed at the top of the
 * list; the original chat is left untouched. Attachment files are shared, and deleting either chat keeps
 * files the other still uses.
 */
fun ChatViewModel.branchFrom(messageId: String) {
    // A branch would be a saved copy of a chat that promised not to be saved.
    val state = _uiState.value
    if (state.isSending || state.isTemporaryChat || state.isDeletingLocalData || state.editingMessageId != null) return
    val requestedId = state.activeConversationId
    launchHistoryChange {
        val current = _uiState.value
        if (current.isDeletingLocalData || current.isSending || current.isTemporaryChat || current.editingMessageId != null ||
            current.activeConversationId != requestedId) return@launchHistoryChange
        val source = current.activeConversation ?: return@launchHistoryChange
        val branch = ConversationBranch.forkAt(
            source, messageId, UUID.randomUUID().toString(), clock()
        ) { UUID.randomUUID().toString() } ?: return@launchHistoryChange
        dismissPhotoJob()
        openNewChat(branch.copy(title = ConversationBranch.availableTitle(source.title, current.conversations.map { it.title }.toSet())))
    }
}

/** Navigate the current family only. Never copy, send or apply a pending action when switching. */
fun ChatViewModel.switchBranch(conversationId: String) {
    val state = _uiState.value
    val active = state.activeConversationId ?: return
    if (state.isDeletingLocalData || state.isTemporaryChat || active == conversationId) return
    if (ConversationBranchTree.rows(state.conversations, active).none { it.chatId == conversationId }) return
    selectConversation(conversationId)
}

/** Deletes one message of the open chat, and what [com.hydrogen.ai.model.DeleteMessagePolicy] says goes with it. The chat stays. */
fun ChatViewModel.deleteMessage(messageId: String) {
    if (_uiState.value.isSending || _uiState.value.editingMessageId != null) return
    val chatId = _uiState.value.activeConversationId ?: return
    launchHistoryChange {
        val current = _uiState.value
        if (current.isSending || current.editingMessageId != null) return@launchHistoryChange
        val chat = current.conversations.firstOrNull { it.id == chatId } ?: return@launchHistoryChange
        val removed = com.hydrogen.ai.model.DeleteMessagePolicy.removed(chat.messages, messageId)
        if (removed.isEmpty()) return@launchHistoryChange
        val ids = removed.mapTo(HashSet()) { it.id }
        fun without(chats: List<Conversation>) = chats.map { chat ->
            if (chat.id == chatId) chat.copy(messages = chat.messages.filterNot { it.id in ids }) else chat
        }
        // On failure the message and its files are still on disk. Keep them in memory too.
        if (!persistConversations(without(current.conversations))) return@launchHistoryChange
        _uiState.update { live ->
            live.copy(
                conversations = without(live.conversations),
                unsentEdits = live.unsentEdits[chatId]?.let { live.unsentEdits + (chatId to it.copy(edits = it.edits - ids)) } ?: live.unsentEdits
            )
        }
        removed.filter { it.role == com.hydrogen.ai.model.MessageRole.USER }.forEach { photoNotes?.forgetQuestion(chatId, it.id) }
        persistDrafts()
        val after = _uiState.value
        val unsent = current.unsentEdits[chatId]?.edits.orEmpty().filterKeys { it in ids }.values.flatMap { it.attachments }
        (MessageVersions.everyMessage(removed).flatMap { it.attachments.asSequence() } + unsent.asSequence()).map { it.localUri }.distinct()
            .filterNot { uri -> isAttachmentUriReferenced(uri, after.conversations, after.stagedAttachments) }
            .toList().forEach(onDeleteLocalAttachment)
    }
}

/** Renames a conversation locally; blank titles are ignored and list order is unchanged. */
fun ChatViewModel.renameConversation(conversationId: String, newTitle: String) {
    val title = ConversationListTools.normalizeTitle(newTitle) ?: return
    launchHistoryChange {
        val current = _uiState.value
        if (current.conversations.none { it.id == conversationId }) return@launchHistoryChange
        val updated = current.conversations.map {
            if (it.id == conversationId) it.copy(title = title, syncConflict = false) else it
        }
        persistConversations(updated)
        _uiState.update { state ->
            state.copy(
                conversations = state.conversations.map {
                    if (it.id == conversationId) it.copy(title = title, syncConflict = false) else it
                }
            )
        }
    }
}

/** Sets or clears (blank) a chat's instructions; they apply to the next send or retry. */
fun ChatViewModel.setSystemPrompt(conversationId: String, text: String) {
    val prompt = SystemPromptPolicy.normalize(text)
    launchHistoryChange {
        val current = _uiState.value
        if (current.conversations.none { it.id == conversationId }) return@launchHistoryChange
        val updated = current.conversations.map {
            if (it.id == conversationId) it.copy(systemPrompt = prompt) else it
        }
        persistConversations(updated)
        _uiState.update { state ->
            state.copy(
                conversations = state.conversations.map {
                    if (it.id == conversationId) it.copy(systemPrompt = prompt) else it
                }
            )
        }
    }
}

/** Pins a chat to the top of the list, or unpins it. Order within each section is unchanged. */
fun ChatViewModel.togglePinned(conversationId: String) {
    launchHistoryChange {
        val current = _uiState.value
        if (current.conversations.none { it.id == conversationId }) return@launchHistoryChange
        val flip: (Conversation) -> Conversation = {
            if (it.id == conversationId) it.copy(pinned = !it.pinned) else it
        }
        persistConversations(current.conversations.map(flip))
        _uiState.update { state -> state.copy(conversations = state.conversations.map(flip)) }
    }
}

/**
 * Archives a chat (out of the list, still on this device, still found by search) or brings it back. Archiving
 * unpins it. Archiving the open chat moves you to a new one, like closing it. A temporary chat has nothing to keep.
 */
fun ChatViewModel.setArchived(conversationId: String, archived: Boolean) {
    val target = _uiState.value.conversations.firstOrNull { it.id == conversationId } ?: return
    if (target.temporary || target.archived == archived) return
    val change: (Conversation) -> Conversation = {
        if (it.id == conversationId) it.copy(archived = archived, pinned = if (archived) false else it.pinned) else it
    }
    launchHistoryChange {
        val current = _uiState.value
        val live = current.conversations.firstOrNull { it.id == conversationId } ?: return@launchHistoryChange
        if (live.temporary || live.archived == archived) return@launchHistoryChange
        if (!persistConversations(current.conversations.map(change))) return@launchHistoryChange
        _uiState.update { state ->
            state.copy(
                conversations = state.conversations.map(change),
                notice = if (archived) "Chat archived. Find it under Archived chats." else "Chat moved back to your list."
            )
        }
        if (archived && _uiState.value.activeConversationId == conversationId) {
            val project = live.projectId?.takeIf { id -> _uiState.value.projects.any { it.id == id } }
            startConversation(project)
        }
    }
}

/** Photos that were left behind when Orbit closed. Only called after chats and drafts were both read without a problem. */
internal fun ChatViewModel.sweepStrayAttachments() {
    val store = pictureStore ?: return
    viewModelScope.launch(Dispatchers.IO) { store.sweepStray { attachmentsInUse() } }
}

/** Every photo this screen knows of, or null while it can't say. */
private fun ChatViewModel.attachmentsInUse(): List<AttachmentManifestItem>? {
    val state = _uiState.value
    if (state.isLoading || state.isDeletingLocalData || state.importingPhotoChats.isNotEmpty()) return null
    return state.conversations.flatMap { chat -> MessageVersions.everyMessage(chat.messages).flatMap { it.attachments }.toList() } +
        state.stagedAttachments +
        state.draftBeforeEdit?.attachments.orEmpty() +
        state.parkedDrafts.values.flatMap { it.attachments } +
        state.unsentEdits.values.flatMap { chat -> chat.edits.values.flatMap { it.attachments } } +
        lastSavedDrafts.orEmpty().values.flatMap { draft ->
            draft.attachments + draft.pendingMessages.flatMap { it.attachments } + draft.edits.flatMap { it.attachments }
        }
}

/** Serialize snapshot creation through publication, not just the disk writes. */
internal fun ChatViewModel.launchHistoryChange(change: suspend () -> Unit) = viewModelScope.launch {
    historySaveLock.withLock {
        if (!_uiState.value.isDeletingLocalData) change()
    }
}

fun ChatViewModel.deleteConversation(conversationId: String) {
    if (_uiState.value.activeConversationId == conversationId) dismissPhotoJob()
    val cancellingActiveSend = activeSendTarget?.first == conversationId
    val jobToCancel = if (cancellingActiveSend) activeSendJob else null
    if (cancellingActiveSend) {
        activeSendJob = null
        activeSendTarget = null
        jobToCancel?.cancel()
    }
    launchHistoryChange {
        val current = _uiState.value
        if (current.conversations.none { it.id == conversationId }) return@launchHistoryChange
        // Prepare a saved fallback once, even if a temporary chat is currently open.
        val remaining = current.conversations.filterNot { it.id == conversationId }
        val fallback = if (remaining.none { !it.archived && !it.temporary }) {
            newBlankConversation(clock(), current.relayConfig)
        } else null
        val nextList = if (fallback == null) remaining else listOf(fallback) + remaining
        // On failure the original and its files are still on disk. Keep them in memory too.
        if (!persistConversations(nextList)) {
            if (cancellingActiveSend && activeSendTarget == null) _uiState.update { it.copy(isSending = false) }
            return@launchHistoryChange
        }
        // Only once the chat is really gone: a failed delete keeps the photos still being added to it.
        // Photos that finished during the write are removed with the rest of its unsent files below.
        cancelPhotoImports(conversationId)
        photoNotes?.forgetChat(conversationId)
        discardedDraftIds += conversationId

        // Navigation and typing continue during the write. Only remove this ID from the
        // live state: never pair a newer editor with the selection from before the save.
        val before = _uiState.getAndUpdate { live ->
            var survivors = if (live.conversations === current.conversations) nextList else {
                val kept = live.conversations.filterNot { it.id == conversationId }
                if (fallback == null) kept else listOf(fallback) + kept
            }
            val deletingOpen = live.activeConversationId == conversationId
            // The other chats may have been archived during the write: open a new one rather than an archived one.
            val next = if (!deletingOpen) null else {
                survivors.firstOrNull { !it.archived && !it.temporary }?.id
                    ?: newBlankConversation(clock(), live.relayConfig).also { survivors = listOf(it) + survivors }.id
            }
            val updated = live.copy(
                conversations = survivors,
                parkedDrafts = live.parkedDrafts - conversationId,
                unsentEdits = live.unsentEdits - conversationId,
                queued = live.queued.filterNot { it.chatId == conversationId },
                // The user could have sent a message while the delete was saving. Its
                // checkpoint will reject the missing target; a different chat stays busy.
                isSending = live.isSending && activeSendTarget?.let { it.first != conversationId } == true
            )
            if (next == null) return@getAndUpdate updated
            updated.copy(
                activeConversationId = null,
                draftText = "",
                stagedAttachments = emptyList(),
                editingMessageId = null,
                draftBeforeEdit = null,
                preflightWarnings = emptyList()
            ).withDraftSwappedTo(next).copy(activeConversationId = next)
        }
        val deletingActive = before.activeConversationId == conversationId
        if (deletingActive) restoreChatConnection()
        persistDrafts()
        // Include files added during the write. A surviving draft or version still owns its files.
        val deleted = before.conversations.firstOrNull { it.id == conversationId }
        val unsent = (if (deletingActive) before.stagedAttachments + before.draftBeforeEdit?.attachments.orEmpty()
            else before.parkedDrafts[conversationId]?.attachments.orEmpty()) +
            before.unsentEdits[conversationId]?.edits.orEmpty().values.flatMap { it.attachments }
        val after = _uiState.value
        (MessageVersions.everyMessage(deleted?.messages.orEmpty()).flatMap { it.attachments.asSequence() } +
            unsent.asSequence())
            .map { it.localUri }
            .distinct()
            .filterNot { uri -> isAttachmentUriReferenced(uri, after.conversations, after.stagedAttachments) }
            .forEach(onDeleteLocalAttachment)
    }
}

// "New Chat" is the pre-Nov-19 placeholder still stored in older saved chats.
private val PLACEHOLDER_TITLES = setOf(ConversationTitler.DEFAULT_TITLE, "New Chat")

/**
 * Auto-titles a chat from its first meaningful prompt (Markdown, code fences, URLs and attachment
 * labels are skipped). A placeholder title keeps waiting for a later prompt; user renames are kept.
 */
internal fun deriveTitle(conversation: Conversation, firstPrompt: String): String {
    if (conversation.title !in PLACEHOLDER_TITLES || firstPrompt.isBlank()) return conversation.title
    return ConversationTitler.titleFor(firstPrompt)
}

internal fun upsertConversation(
    existing: List<Conversation>,
    updated: Conversation
): List<Conversation> {
    val replaced = if (existing.any { it.id == updated.id }) {
        existing.map { if (it.id == updated.id) updated else it }
    } else {
        listOf(updated) + existing
    }
    return replaced.sortedByDescending { it.updatedAtEpochMs }
}

internal fun ChatViewModel.newBlankConversation(
    now: Long,
    config: RelayConfig = _uiState.value.relayConfig
): Conversation = Conversation(
    id = UUID.randomUUID().toString(),
    title = ConversationTitler.DEFAULT_TITLE,
    createdAtEpochMs = now,
    updatedAtEpochMs = now,
    modelId = config.modelId,
    route = config.route,
    preferredConnection = ChatConnectionPreference.capture(config)
)
