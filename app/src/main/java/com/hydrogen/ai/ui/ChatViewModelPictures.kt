package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.AttachmentImportResult
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.MessageVersions
import com.hydrogen.ai.model.PictureJob
import com.hydrogen.ai.model.PictureModel
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SpendReceipt
import com.hydrogen.ai.network.PictureResult
import com.hydrogen.ai.network.SecretRedactor
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Making a picture: the quote on screen, the one request and its cost.

/** Opens the picture sheet: from the attach menu with the draft, or from a picture's Try again with its request. */
fun ChatViewModel.openPictures(messageId: String? = null) {
    val state = _uiState.value
    if (pictureMaker == null || state.isLoading || state.isSending || state.isDeletingLocalData || state.editingMessageId != null) return
    if (state.needsConnectionChoice) {
        _uiState.update { it.copy(notice = "Choose a model for this chat first. Nothing was sent.") }
        return
    }
    val offered = PictureModel.offered(state.relayConfig)
    if (offered.isEmpty()) {
        _uiState.update { it.copy(notice = "To make pictures, choose OpenAI or Google Gemini with your own API key.") }
        return
    }
    val messages = state.activeConversation?.messages.orEmpty()
    val index = messages.indexOfFirst { it.id == messageId }
    if (messageId != null && index < 0) return
    val old = messages.getOrNull(index)?.picture?.takeIf { job -> offered.any { it.id == job.model && job.detail in it.details } }
    val prompt = if (index < 0) state.draftText.trim() else messages.requestBefore(index)
    val first = offered.first()
    _uiState.update { it.copy(pictureSheet = PictureSheet(prompt, old ?: PictureJob(first.id, detail = first.details.keys.first()), offered, messageId)) }
}

fun ChatViewModel.closePictures() = _uiState.update { it.copy(pictureSheet = null) }

/** What this picture would cost right now, or null when it can't be made. Only a quote that was shown can be sent. */
fun ChatViewModel.quotePicture(prompt: String, job: PictureJob, state: ChatUiState = _uiState.value): PictureQuote? {
    val words = prompt.trim().takeIf { it.isNotEmpty() && it.length <= PictureModel.MAX_PROMPT } ?: return null
    val model = PictureModel.offered(state.relayConfig).firstOrNull { it.id == job.model } ?: return null
    val cost = model.estimateNanoUsd(words, job) ?: return null
    val chat = state.activeConversation
    val spent = com.hydrogen.ai.model.PhotoJobCost.spentNanoUsd(chat?.messages.orEmpty())
    return PictureQuote(words, job, cost, model.service.title, chat?.id, spent, chat?.costCapNanoUsd)
}

/** The person saw [quote] and tapped the button under its price. */
fun ChatViewModel.makePicture(quote: PictureQuote) {
    val state = _uiState.value
    val maker = pictureMaker ?: return
    val store = pictureStore ?: return
    val sheet = state.pictureSheet ?: return
    if (state.isLoading || state.isSending || state.isDeletingLocalData || state.editingMessageId != null) return
    // Another chat, service, price or cap since the price was shown: the sheet shows the new one instead.
    if (quotePicture(quote.prompt, quote.job, state) != quote) return
    val config = state.relayConfig
    val key = credentialStore.getToken(config)
    if (key.isNullOrBlank()) {
        _uiState.update { it.copy(pictureSheet = null, notice = "Add your API key for this provider first. Nothing was sent.") }
        return
    }
    val now = clock()
    val active = (state.activeConversation ?: newBlankConversation(now)).let {
        if (it.messages.isEmpty() && it.preferredConnection == null)
            it.copy(preferredConnection = ChatConnectionPreference.capture(config)) else it
    }
    val turnId = UUID.randomUUID().toString()
    val reply = ChatMessage(
        id = UUID.randomUUID().toString(), correlationId = turnId, role = MessageRole.ASSISTANT, content = "",
        createdAtEpochMs = now + 1, modelId = quote.job.model, status = MessageStatus.DISPATCHED, picture = quote.job,
        requestProfile = state.requestProfileFor(config.copy(modelId = quote.job.model, webSearchEnabled = false,
            reasoningMode = com.hydrogen.ai.model.ReasoningMode.AUTO))
    )
    // Try again with the same words takes the old one's place, and keeps it as an earlier version.
    val again = active.messages.indexOfFirst { it.id == sheet.replaces }
        .takeIf { it > 0 && active.messages.requestBefore(it).trim() == quote.prompt }
    val messages = if (again != null) MessageVersions.addVersionKeepingRest(active.messages, again, reply)
        else active.messages + ChatMessage(id = UUID.randomUUID().toString(), correlationId = turnId, role = MessageRole.USER,
            content = quote.prompt, createdAtEpochMs = now, modelId = quote.job.model, status = MessageStatus.COMPLETED) + reply
    val staged = active.copy(title = deriveTitle(active, quote.prompt), updatedAtEpochMs = now, messages = messages, archived = false)
    _uiState.update {
        it.copy(isSending = true, pictureSheet = null, conversations = upsertConversation(state.conversations, staged),
            activeConversationId = staged.id, draftText = if (it.draftText.trim() == quote.prompt) "" else it.draftText)
    }
    val target = staged.id to reply.id
    activeSendTarget = target
    activeSendJob = viewModelScope.launch {
        // True while a request is out whose cost isn't written down yet.
        var open = false
        try {
            checkpointSend(staged.id, reply.id)
            open = true
            val result = maker.make(quote.prompt, quote.job, config, key)
            // Paid for from here on, whatever happens to the picture.
            result.receipt?.let { addReceipt(target, it) }
            open = false
            when (result) {
                is PictureResult.Failure -> settlePicture(target, config, null, result.error.copy(
                    userMessage = SecretRedactor.redact(result.error.userMessage, listOf(key)),
                    technicalDetail = SecretRedactor.redact(result.error.technicalDetail, listOf(key))))
                is PictureResult.Made -> {
                    val name = "orbit-picture." + result.mimeType.substringAfter('/').replace("jpeg", "jpg")
                    when (val saved = store.importFromStream(name, result.mimeType, result.bytes.size.toLong()) { result.bytes.inputStream() }) {
                        is com.hydrogen.ai.data.AttachmentImportResult.Success -> settlePicture(target, config, saved.item, null)
                        is com.hydrogen.ai.data.AttachmentImportResult.Failure -> settlePicture(target, config, null, ProviderError(
                            category = ProviderErrorCategory.UNKNOWN_PROTOCOL, sourceLayer = "client",
                            userMessage = "The picture was made, but Pagoda couldn’t save it on this phone. Free up some space first."))
                    }
                }
            }
        } catch (_: CancellationException) {
            withContext(NonCancellable) {
                // The service may finish, and charge for, a picture nobody waits for.
                if (open) addReceipt(target, SpendReceipt(quote.service, unfinished = true))
                markMessageCancelled(staged.id, reply.id)
                persistLiveHistory()
            }
        } catch (e: Exception) {
            withContext(NonCancellable) {
                if (open) addReceipt(target, SpendReceipt(quote.service, unfinished = true))
                settlePicture(target, config, null, ProviderError(category = ProviderErrorCategory.UNKNOWN_PROTOCOL,
                    userMessage = CLIENT_FAILURE_MESSAGE, technicalDetail = e::class.java.simpleName, sourceLayer = "client"))
            }
        } finally {
            if (activeSendTarget == target) {
                activeSendJob = null
                activeSendTarget = null
            }
        }
    }
}

private fun List<ChatMessage>.requestBefore(index: Int): String = take(index).lastOrNull { it.role == MessageRole.USER }?.content.orEmpty()

/** Unlike [recordRequest], this also counts a request that was stopped. */
private fun ChatViewModel.addReceipt(target: Pair<String, String>, receipt: SpendReceipt) = _uiState.update { state ->
    state.copy(conversations = state.conversations.map { chat ->
        if (chat.id != target.first) chat else chat.copy(messages = chat.messages.map {
            if (it.id == target.second) it.copy(spend = it.spend + receipt) else it
        })
    })
}

private suspend fun ChatViewModel.settlePicture(
    target: Pair<String, String>, config: RelayConfig, picture: com.hydrogen.ai.model.AttachmentManifestItem?, error: ProviderError?
) {
    var settled: ChatMessage? = null
    var temporary = false
    _uiState.update { state ->
        settled = null
        val chat = state.conversations.firstOrNull { it.id == target.first } ?: return@update state
        val waiting = chat.messages.firstOrNull { it.id == target.second && it.status == MessageStatus.DISPATCHED } ?: return@update state
        val done = waiting.copy(status = if (error == null) MessageStatus.COMPLETED else MessageStatus.FAILED,
            attachments = listOfNotNull(picture), error = error)
        settled = done
        temporary = chat.temporary
        state.copy(
            isSending = activeSendTarget != null && activeSendTarget != target,
            conversations = upsertConversation(state.conversations, chat.copy(updatedAtEpochMs = clock(),
                messages = chat.messages.map { if (it.id == done.id) done else it }))
        )
    }
    val reply = settled
    if (reply == null) {
        // Stopped or deleted while the file was being written: nothing points to it any more.
        picture?.let { onDeleteLocalAttachment(it.localUri) }
        return
    }
    persistLiveHistory()
    error?.let { recordError(error = it, config = config, modelId = reply.modelId, temporary = temporary) }
}
