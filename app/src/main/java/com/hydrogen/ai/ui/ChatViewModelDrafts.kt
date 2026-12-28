package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.AttachmentImportResult
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageVersions
import com.hydrogen.ai.model.PastedText
import com.hydrogen.ai.model.ShareIntentParser
import com.hydrogen.ai.model.VoiceInputPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

// What is in the message box: imported photos, documents, dictated words.

/** Characters that could break or reorder a line when a file name is shown inside it. */
private val NOT_IN_A_NAME = Regex("[\\p{Cc}\\p{Zl}\\p{Zp}\\u061C\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]")

/** Dictated words join the message box of the chat they were spoken in, open or not. */
internal fun ChatViewModel.appendDictation(targetId: String?, heard: String) {
    _uiState.update { state ->
        when {
            targetId == null || state.isDeletingLocalData -> state
            targetId == state.activeConversationId ->
                PastedText.fold(state.draftText, state.pastes).let { folded ->
                    state.copy(draftText = PastedText.join(VoiceInputPolicy.mergeIntoDraft(folded.typed, heard), folded.pastes))
                }
            state.conversations.none { it.id == targetId } -> state
            else -> state.withOpenEditChanged(targetId) { it.copy(text = VoiceInputPolicy.mergeIntoDraft(it.text, heard)) } ?: run {
                val before = state.parkedDrafts[targetId] ?: ParkedChatDraft("", emptyList())
                state.copy(parkedDrafts = state.parkedDrafts +
                    (targetId to before.copy(text = VoiceInputPolicy.mergeIntoDraft(before.text, heard))))
            }
        }
    }
}

internal fun ChatViewModel.stageFollowUp(choice: FollowUp): Boolean {
    val state = _uiState.value
    val draft = choice.draftFor(state) ?: return false
    return _uiState.compareAndSet(state, state.copy(draftText = draft))
}

/** Adds [text] below what is in the message box. Nothing is sent. */
internal fun ChatViewModel.addToDraft(text: String) =
    updateDraft(listOf(_uiState.value.draftText.trimEnd(), text).filter { it.isNotEmpty() }.joinToString("\n\n"))

/**
 * Receive the selection once, outside the Activity's lifetime. Keep only file references in
 * the draft; if the process dies, a fresh screen restores completed copies without reusing
 * an expired picker grant or sending a partial selection. Never retain an Activity in [read].
 */
internal fun ChatViewModel.importPhotos(
    targetId: String,
    count: Int,
    intoDraft: Boolean = false,
    read: suspend (Int) -> AttachmentImportResult
): Job = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
    if (count <= 0 || _uiState.value.isDeletingLocalData) return@launch
    val job = coroutineContext.job
    photoImports[job] = targetId
    publishPhotoImports()
    try {
        // A second selection queues behind the first, even when a provider is slow.
        photoImportLock.withLock {
            uiState.first { !it.isLoading }
            var skipped = 0
            var lastReason = ""
            val failedNames = mutableListOf<String>()
            repeat(count) { index ->
                coroutineContext.ensureActive()
                if (_uiState.value.conversations.none { it.id == targetId }) return@withLock
                val imported = try {
                    read(index)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    AttachmentImportResult.Failure("Couldn’t open this photo. Choose it again or check file access.")
                }
                when (imported) {
                    is AttachmentImportResult.Success -> {
                        if (!job.isActive) {
                            onDeleteLocalAttachment(imported.item.localUri)
                            return@withLock
                        }
                        addStagedAttachment(imported.item, targetId, intoDraft)
                    }
                    is AttachmentImportResult.Failure -> {
                        skipped++
                        lastReason = imported.reason
                        imported.name?.let(failedNames::add)
                    }
                }
            }
            coroutineContext.ensureActive()
            if (skipped > 0) {
                val detail = if (skipped == 1) lastReason
                    else photosNotAdded(skipped, failedNames)
                if (_uiState.value.activeConversationId == targetId) reportAttachmentImportFailure(detail)
                else _uiState.update { it.copy(notice = "Some photos couldn’t be added to the original chat.") }
            }
        }
    } finally {
        photoImports.remove(job)
        publishPhotoImports()
    }
}

/** Names the first few, so the person can find them again. "…" stands for the rest and needs no translation. */
private fun photosNotAdded(count: Int, names: List<String>): String {
    val shown = names.map { name ->
        val short = name.replace(NOT_IN_A_NAME, " ").trim().take(40)
        if (short.lastOrNull()?.isHighSurrogate() == true) short.dropLast(1) else short
    }.filter(String::isNotEmpty).take(3)
    val which = if (shown.isEmpty()) "" else ": " + shown.joinToString(", ") + if (count > shown.size) "…" else ""
    return "Couldn’t add $count photos$which. Check file access and available storage."
}

private fun ChatViewModel.publishPhotoImports() {
    val pending = photoImports.filterKeys { it.isActive }.values.toSet()
    _uiState.update { it.copy(importingPhotoChats = pending) }
}

internal fun ChatViewModel.cancelPhotoImports(id: String?) {
    // Cancel queued jobs before releasing the lock. A slow provider can finish closing
    // in the background; Clear must release the composer immediately.
    photoImports.filterValues { it == id }.keys.toList().asReversed().forEach { it.cancel() }
    publishPhotoImports()
}

/** Imported text is merged into the originating draft, never whichever chat happens to be open. */
fun ChatViewModel.appendImportedText(targetId: String?, text: String, intoDraft: Boolean = false): Boolean {
    var accepted = false
    _uiState.update { state ->
        accepted = !state.isDeletingLocalData && targetId != null && state.conversations.any { it.id == targetId }
        if (!accepted || targetId == null) return@update state
        val saved = state.draftBeforeEdit
        if (intoDraft && saved != null && targetId == state.activeConversationId) {
            state.copy(draftBeforeEdit = saved.copy(text = ShareIntentParser.mergeIntoDraft(saved.text, text)))
        } else if (targetId == state.activeConversationId) {
            state.copy(draftText = ShareIntentParser.mergeIntoDraft(state.draftText, text))
        } else {
            if (!intoDraft) state.withOpenEditChanged(targetId) {
                it.copy(text = ShareIntentParser.mergeIntoDraft(it.text, text))
            }?.let { return@update it }
            val before = state.parkedDrafts[targetId] ?: ParkedChatDraft("", emptyList())
            state.copy(parkedDrafts = state.parkedDrafts +
                (targetId to before.copy(text = ShareIntentParser.mergeIntoDraft(before.text, text))))
        }
    }
    return accepted
}

fun ChatViewModel.clearStagedAttachments() {
    cancelPhotoImports(_uiState.value.activeConversationId)
    val removedUris = mutableListOf<String>()
    _uiState.update { state ->
        if (state.stagedAttachments.isEmpty()) return@update state
        state.stagedAttachments
            .map { it.localUri }
            .distinct()
            .filterNot { uri ->
                isAttachmentUriReferenced(uri, state.conversations, emptyList())
            }
            .forEach { removedUris += it }
        state.copy(
            stagedAttachments = emptyList(),
            preflightWarnings = emptyList()
        )
    }
    removedUris.forEach(onDeleteLocalAttachment)
}

fun ChatViewModel.reportAttachmentImportFailure(reason: String) {
    if (reason.isBlank()) return
    _uiState.update { state ->
        state.copy(preflightWarnings = (state.preflightWarnings + reason).distinct())
    }
}

internal fun ChatViewModel.isAttachmentUriReferenced(
    uri: String?,
    conversations: List<Conversation>,
    staged: List<AttachmentManifestItem>
): Boolean {
    if (uri.isNullOrBlank()) return false
    if (lastSavedDrafts.orEmpty().any { (id, draft) ->
            id !in discardedDraftIds && conversations.none { it.id == id } &&
                (draft.attachments + draft.pendingMessages.flatMap { it.attachments } + draft.edits.flatMap { it.attachments }).any { it.localUri == uri }
        }) return true
    if (staged.any { it.localUri == uri }) return true
    if (_uiState.value.draftBeforeEdit?.attachments.orEmpty().any { it.localUri == uri }) return true
    if (_uiState.value.parkedDrafts.values.any { draft -> draft.attachments.any { it.localUri == uri } }) return true
    if (_uiState.value.unsentEdits.values.any { chat -> chat.edits.values.any { edit -> edit.attachments.any { it.localUri == uri } } }) return true
    // Hidden versions count: flipping back to one must still find its files.
    return conversations.any { conv ->
        MessageVersions.everyMessage(conv.messages).any { msg ->
            msg.attachments.any { it.localUri == uri }
        }
    }
}
