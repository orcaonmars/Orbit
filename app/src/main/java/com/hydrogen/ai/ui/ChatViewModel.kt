package com.hydrogen.ai.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.BuildConfig
import com.hydrogen.ai.companion.CompanionClient
import com.hydrogen.ai.companion.CompanionSessionStore
import com.hydrogen.ai.companion.HttpCompanionClient
import com.hydrogen.ai.companion.InMemoryCompanionSessionStore
import com.hydrogen.ai.data.AppVersionStore
import com.hydrogen.ai.data.AttachmentImportResult
import com.hydrogen.ai.data.ChatDraftStore
import com.hydrogen.ai.data.CompositeRelayCredentialStore
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.ErrorLogStore
import com.hydrogen.ai.data.InMemoryAppVersionStore
import com.hydrogen.ai.data.InMemoryChatDraftStore
import com.hydrogen.ai.data.InMemoryErrorLogStore
import com.hydrogen.ai.data.InMemoryPersonalStore
import com.hydrogen.ai.data.InMemoryProjectStore
import com.hydrogen.ai.data.InMemoryUserMemoryStore
import com.hydrogen.ai.data.PendingDraftMessage
import com.hydrogen.ai.data.PersonalStore
import com.hydrogen.ai.data.ProjectStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.data.RelayCredentialStore
import com.hydrogen.ai.data.SavedChatsOnly
import com.hydrogen.ai.data.StoredChatDraft
import com.hydrogen.ai.data.UserMemoryState
import com.hydrogen.ai.data.UserMemoryStore
import com.hydrogen.ai.data.maskSecretToken
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.CompareModelsPolicy
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.EditResendPolicy
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.MessageVersions
import com.hydrogen.ai.model.PastedText
import com.hydrogen.ai.model.PersonalProfile
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.ShareIntentParser
import com.hydrogen.ai.model.SharedContent
import com.hydrogen.ai.model.VerificationState
import com.hydrogen.ai.model.WebSearch
import com.hydrogen.ai.model.WhatsNew
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.PreflightValidator
import com.hydrogen.ai.network.RelayHealthResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class CompanionPollConfig(
    val approvalPollIntervalMs: Long = 1_500L,
    val maxApprovalPollAttempts: Int = 120,
    val workTaskPollIntervalMs: Long = 250L,
    val maxWorkTaskPollAttempts: Int = 60
)

/** Shown when sending fails inside the app itself; the exception text goes to technicalDetail, never the headline. */
internal const val CLIENT_FAILURE_MESSAGE = "Something went wrong on this phone. Your message is saved; tap Try again."

/** Failures where another key for the same service can help: limits, credits and a key that is turned down. */
internal val KEY_RELAY_CATEGORIES = setOf(
    // Never rate limits: a second key to get past a service's limits can break its terms and multiplies spend.
    ProviderErrorCategory.OUT_OF_CREDITS,
    ProviderErrorCategory.BILLING_NOT_VERIFIED,
    ProviderErrorCategory.UNAUTHORIZED_UPSTREAM_401,
    ProviderErrorCategory.UNAUTHORIZED_RELAY_401
)

private const val TYPING_PAUSE_MS = 300L
private const val DELETE_ALL_NOT_SAVED_NOTICE =
    "Couldn't delete your chats because they couldn't be saved. Saved keys and model settings were cleared."
private const val SAVE_FAILED_NOTICE = "Couldn't save your chats. Free up storage and try again."
private const val DRAFT_LOAD_FAILED_NOTICE = "Couldn't restore unsent drafts. Restart Orbit before saving new drafts."
private const val DRAFT_SAVE_FAILED_NOTICE = "Couldn't save unsent drafts. Free up storage or shorten very large drafts and try again."

/**
 * The state of the chat screen and the work behind it. This file keeps the state, startup, saving and the entry points;
 * `ChatViewModel*.kt` hold the rest by subject. Members are `internal` only for those files.
 */
class ChatViewModel(
    conversationStore: ConversationStore,
    internal val configStore: RelayConfigStore,
    internal val credentialStore: RelayCredentialStore,
    internal val backend: ChatBackend,
    internal val companionClient: CompanionClient = HttpCompanionClient(),
    internal val companionSessionStore: CompanionSessionStore = InMemoryCompanionSessionStore(),
    internal val onDeleteLocalAttachment: (String) -> Unit = {},
    internal val companionPollConfig: CompanionPollConfig = CompanionPollConfig(),
    internal val memoryStore: UserMemoryStore = InMemoryUserMemoryStore(),
    val toolServers: com.hydrogen.ai.mcp.McpServers? = null,
    internal val personalStore: PersonalStore = InMemoryPersonalStore(),
    internal val projectStore: ProjectStore = InMemoryProjectStore(),
    private val appVersionStore: AppVersionStore = InMemoryAppVersionStore(),
    private val currentVersionCode: Int = BuildConfig.VERSION_CODE,
    internal val errorLogStore: ErrorLogStore = InMemoryErrorLogStore(),
    /** Draws photos beyond the service's image limit into numbered grids; null sends only what fits. */
    imageSheetComposer: com.hydrogen.ai.network.ImageSheetComposer? = null,
    private val draftStore: ChatDraftStore = InMemoryChatDraftStore(),
    internal val relayOrderStore: com.hydrogen.ai.data.RelayOrderStore = com.hydrogen.ai.data.InMemoryRelayOrderStore(),
    /** Notes from finished photo parts of an unanswered question, so closing Orbit doesn't pay for them twice. */
    internal val photoNotes: com.hydrogen.ai.data.PhotoNotesStore? = null,
    /** Monotonic time for service waits; wall-clock changes must not end a wait early. */
    elapsedMillis: () -> Long = { android.os.SystemClock.elapsedRealtime() },
    internal val pictureMaker: com.hydrogen.ai.network.PictureMaker? = null,
    internal val pictureStore: com.hydrogen.ai.data.LocalAttachmentStorage? = null,
    // Keep the clock last: tests pass it as a trailing lambda.
    internal val clock: () -> Long = { System.currentTimeMillis() }
) : ViewModel() {

    internal val relayDispatch = com.hydrogen.ai.network.ProviderRelayDispatch(com.hydrogen.ai.network.RelayCooldowns(elapsedMillis))
    internal var relayOrder: com.hydrogen.ai.data.RelayOrder = runCatching { relayOrderStore.load() }
        .getOrDefault(com.hydrogen.ai.data.RelayOrder())
    // The dispatcher compares plans by identity, so one plan lives until the order, carry or model changes.
    internal var relayPlanCache: Pair<Any, com.hydrogen.ai.network.RelayPlan>? = null
    internal var relayAnswer: kotlinx.coroutines.CompletableDeferred<Boolean>? = null
    internal var toolAnswer: kotlinx.coroutines.CompletableDeferred<com.hydrogen.ai.mcp.ToolPermit>? = null
    /** Services and models that turned tools down since Orbit started. */
    internal val withoutTools = mutableSetOf<String>()

    internal val imagePacker = com.hydrogen.ai.network.DispatchImagePacker(imageSheetComposer)

    /** Reads a message's photos in parts first when there are too many to send readably in one request. */
    internal val photoReader = com.hydrogen.ai.network.PhotoBatchReader(imagePacker, photoNotes)

    /** Every save goes through this wrapper, so a temporary chat never reaches storage. */
    private val conversationStore: ConversationStore = SavedChatsOnly(conversationStore)

    internal val _uiState = MutableStateFlow(ChatUiState(relayOrder = relayOrder))
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()
    internal val photoImportLock = Mutex()
    internal val photoImports = mutableMapOf<Job, String>()
    internal val historySaveLock = Mutex()
    internal var savingHistory = 0
    private val draftSaveLock = Mutex()
    internal var lastSavedDrafts: Map<String, StoredChatDraft>? = null
    private var draftsLoaded = false
    private var durableConversations: Map<String, Conversation> = emptyMap()
    private val durableUserCache = mutableMapOf<String, Pair<List<ChatMessage>, Map<String, List<ChatMessage>>>>()
    internal val discardedDraftIds = mutableSetOf<String>()
    internal val memorySaveLock = Mutex()
    internal val personalSaveLock = Mutex()
    internal val projectSaveLock = Mutex()
    internal val errorLogLock = Mutex()
    internal var activeSendJob: Job? = null
    /** The waiting message that goes as soon as the stopped reply has ended. */
    internal var sendNext: String? = null
    /** False until the first look at the queue, so messages kept from an earlier run wait for a tap. */
    internal var queueStarted = false
    internal var activeSendTarget: Pair<String, String>? = null
    /** When each streaming reply's first thinking text arrived, for "Thought for N seconds". */
    internal val thinkingStartedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    internal val replyStartedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** Last persisted stream checkpoint per in-flight assistant message, bounding disk writes during streaming. */
    internal val streamBuffers = java.util.concurrent.ConcurrentHashMap<String, StreamBuffer>()
    internal val streamCheckpoints = java.util.concurrent.ConcurrentHashMap<String, StreamCheckpoint>()
    /** True while a reply that is being written is saved, and the reply to save after that. Main thread only. */
    internal var checkpointing = false
    internal var nextCheckpoint: String? = null
    internal var approvalPollJob: Job? = null
    internal var workTaskPollJob: Job? = null
    internal var companionConnectionJob: Job? = null
    // Ignore replies from pairing operations invalidated by privacy or local removal.
    internal var companionSessionEpoch = 0L
    init {
        loadInitialState()
        observeDrafts()
        observeQueue()
    }

    private data class DraftInput(val activeId: String?, val current: ParkedChatDraft,
        val parked: Map<String, ParkedChatDraft>, val sending: Boolean, val edits: List<Any?>)

    private fun observeDrafts() {
        viewModelScope.launch {
            var saved: DraftInput? = null
            _uiState.filter { !it.isLoading && !it.isDeletingLocalData }
                .map { DraftInput(it.activeConversationId,
                    it.draftBeforeEdit ?: ParkedChatDraft(it.draftText, it.stagedAttachments), it.parkedDrafts, it.isSending,
                    listOf(it.unsentEdits, it.queued, it.activeConversationId?.let(it::editsOf))) }
                .distinctUntilChanged()
                .collectLatest { next ->
                    val typing = saved?.let { it.current.text != next.current.text && it == next.copy(current = next.current.copy(text = it.current.text)) }
                    // Each letter would write the file again. A write that has begun is always finished.
                    if (typing == true) delay(TYPING_PAUSE_MS)
                    withContext(NonCancellable) { persistDrafts() }
                    saved = next
                }
        }
    }

    private fun rememberDurableConversations(conversations: List<Conversation>) {
        durableConversations = conversations.associateBy { it.id }
        durableUserCache.entries.removeAll { (id, value) -> value.first !== durableConversations[id]?.messages }
    }

    private fun userMessageIsDurable(conversationId: String, id: String, text: String,
        attachments: List<AttachmentManifestItem>): Boolean {
        val source = durableConversations[conversationId]?.messages ?: return false
        val cached = durableUserCache[conversationId]
        val users = if (cached?.first === source) cached.second else {
            MessageVersions.everyMessage(source).filter { it.role == MessageRole.USER }.groupBy { it.id }
                .also { durableUserCache[conversationId] = source to it }
        }
        return users[id].orEmpty().any { it.content == text && it.attachments == attachments }
    }

    private fun restoreDraft(conversationId: String, stored: StoredChatDraft): ParkedChatDraft {
        val pending = stored.pendingMessages.filterNot { userMessageIsDurable(conversationId, it.id, it.text, it.attachments) }
        val text = if (pending.isEmpty()) stored.text else
            (pending.map { it.text } + stored.text).filter { it.isNotEmpty() }.joinToString("\n\n")
        return ParkedChatDraft(text, (pending.flatMap { it.attachments } + stored.attachments).distinctBy { it.id })
    }

    private fun draftSnapshot(state: ChatUiState): Map<String, StoredChatDraft> {
        val conversations = state.conversations.associateBy { it.id }
        val candidates = state.parkedDrafts.toMutableMap()
        state.activeConversationId?.let { id ->
            candidates[id] = state.draftBeforeEdit ?: ParkedChatDraft(state.draftText, state.stagedAttachments)
        }
        val changed = state.conversations.filter { it.messages !== durableConversations[it.id]?.messages }.map { it.id }
        val queued = state.queued.groupBy({ it.chatId }, { it.text })
        val ids = candidates.keys + queued.keys + state.unsentEdits.keys + lastSavedDrafts.orEmpty().keys + changed
        return buildMap {
            for (id in ids) {
                if (id in discardedDraftIds) continue
                val conversation = conversations[id]
                if (conversation == null) {
                    // A damaged/missing history must not erase a recoverable draft belonging to it.
                    lastSavedDrafts?.get(id)?.let { put(id, it) }
                    continue
                }
                if (conversation.temporary) continue
                val current = candidates[id] ?: ParkedChatDraft("", emptyList())
                // Unchanged snapshots cannot contain a new send. Avoid walking their rows
                // (and building a user-message index) on every keystroke in any chat.
                val pending = if (conversation.messages === durableConversations[id]?.messages) {
                    emptyList()
                } else {
                    conversation.messages.filter { it.role == MessageRole.USER &&
                        !userMessageIsDurable(id, it.id, it.content, it.attachments) }
                        .map { PendingDraftMessage(it.id, it.content, it.attachments.toList()) }
                }
                val edits = state.editsOf(id).stored()
                if (current.text.isNotEmpty() || current.attachments.isNotEmpty() || pending.isNotEmpty() || edits.isNotEmpty() ||
                    id in queued
                ) {
                    put(id, StoredChatDraft(current.text, current.attachments.toList(), pending, edits, queued[id].orEmpty()))
                }
            }
        }
    }

    internal suspend fun persistDrafts() = draftSaveLock.withLock {
        val state = _uiState.value
        if (state.isLoading || state.isDeletingLocalData) return@withLock
        if (!draftsLoaded) {
            _uiState.update { if (it.notice == null) it.copy(notice = DRAFT_LOAD_FAILED_NOTICE) else it }
            return@withLock
        }
        val snapshot = draftSnapshot(state)
        if (snapshot == lastSavedDrafts) return@withLock
        try {
            draftStore.save(snapshot)
            lastSavedDrafts = snapshot
            _uiState.update { if (it.notice == DRAFT_SAVE_FAILED_NOTICE) it.copy(notice = null) else it }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            _uiState.update { if (it.notice == null || it.notice == DRAFT_SAVE_FAILED_NOTICE || it.notice == DRAFT_LOAD_FAILED_NOTICE)
                it.copy(notice = draftStore.lastLoadNotice() ?: DRAFT_SAVE_FAILED_NOTICE) else it }
        }
    }

    override fun onCleared() {
        cancelCompanionPollingJobs()
        super.onCleared()
    }

    private fun loadInitialState() {
        viewModelScope.launch {
            val savedConfig = configStore.loadConfig()
            (credentialStore as? CompositeRelayCredentialStore)?.persistEnabled = savedConfig.rememberTokenInKeystore
            val companionConfig = companionSessionStore.loadConfig()
            val companionSession = companionSessionStore.loadSession()
            val loaded = conversationStore.loadConversations()
            rememberDurableConversations(loaded)
            // The store preserves damaged bytes before any write; a failed preservation blocks saving until a retry.
            // A successful recovery writes a clean file so the next start doesn't keep another copy.
            val loadProblem = conversationStore.lastLoadProblem()
            val now = clock()
            val (reconciled, didReconcile) = reconcileInterruptedConversations(loaded, now)
            // Opening on an archived chat would undo archiving it, so start on the newest chat in the list instead.
            val initialList = if (reconciled.none { !it.archived }) {
                listOf(newBlankConversation(now, savedConfig)) + reconciled
            } else {
                reconciled
            }
            if (loaded.isEmpty() || didReconcile || loadProblem != null) {
                persistConversations(initialList, fromInitialLoad = true)
            }
            val loadedDrafts = try { draftStore.load().also { draftsLoaded = true } } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) { draftsLoaded = false; emptyMap() }
            lastSavedDrafts = loadedDrafts
            // The saved-chat index already covers all restorable drafts, including archived chats.
            val restoredDrafts = loadedDrafts.filterKeys { id -> durableConversations[id]?.temporary == false }
                .mapValues { (id, draft) -> restoreDraft(id, draft) }
            val restoredEdits = loadedDrafts.filter { (id, draft) -> draft.edits.isNotEmpty() && id in restoredDrafts }
                .mapValues { (_, draft) -> draft.edits.restored() }
            val initialActive = initialList.first { !it.archived }.id
            val initialDraft = restoredDrafts[initialActive]
            val recoveredSend = loadedDrafts.any { (id, draft) -> draft.pendingMessages.any {
                !userMessageIsDurable(id, it.id, it.text, it.attachments)
            } }
            val initialConfig = initialList.first { !it.archived }.preferredConnection?.applyTo(savedConfig) ?: savedConfig
            val token = credentialStore.getToken(initialConfig)
            val hasToken = !token.isNullOrBlank()
            val initialCompanion = CompanionUiState(
                config = companionConfig,
                session = companionSession
            )
            val panels = SavedPanel.entries.fold(_uiState.value) { snapshot, panel ->
                readPanel(panel)(snapshot)
            }
            val hadSavedData = loaded.isNotEmpty() || loadProblem != null || savedConfig.isConfigured ||
                panels.memoryItems.isNotEmpty() || !panels.personal.isEmpty || panels.projects.isNotEmpty()
            val lastSeenVersion = runCatching { appVersionStore.lastSeenVersion() }.getOrDefault(currentVersionCode)
            val showWhatsNew = WhatsNew.shouldShow(lastSeenVersion, currentVersionCode, hadSavedData)
            if (!showWhatsNew) recordVersionSeen()
            _uiState.update {
                it.copy(
                    whatsNew = showWhatsNew,
                    notice = conversationStore.lastLoadProblem()?.notice ?: loadProblem?.notice ?: draftStore.lastLoadNotice() ?: (if (!draftsLoaded) DRAFT_LOAD_FAILED_NOTICE else null) ?:
                        (if (recoveredSend) "An unsaved message was recovered in its chat's draft. Review it before sending." else null) ?: it.notice,
                    personal = panels.personal,
                    projects = panels.projects,
                    errorLog = panels.errorLog,
                    panelProblems = panels.panelProblems,
                    isLoading = false,
                    conversations = initialList,
                    activeConversationId = initialActive,
                    draftText = if (it.draftText.isNotEmpty()) it.draftText else initialDraft?.text.orEmpty(),
                    stagedAttachments = it.stagedAttachments.ifEmpty { initialDraft?.attachments.orEmpty() },
                    parkedDrafts = restoredDrafts - initialActive,
                    unsentEdits = restoredEdits,
                    queued = restoredDrafts.keys.flatMap { id ->
                        loadedDrafts.getValue(id).queued.map { text -> QueuedMessage(java.util.UUID.randomUUID().toString(), id, text) }
                    },
                    relayConfig = initialConfig,
                    hasToken = hasToken,
                    maskedTokenLabel = maskSecretToken(token),
                    backupKeyLabels = backupLabels(initialConfig),
                backupKeysEnabled = credentialStore.backupKeysEnabled(initialConfig),
                    capabilities = initialConfig.capabilities(),
                    readiness = buildBaselineReadiness(initialConfig, hasToken, computeWorkMode(initialCompanion)),
                    companion = initialCompanion,
                    memoryItems = panels.memoryItems,
                    memoryEnabled = panels.memoryEnabled
                ).withEditReopened(initialActive)
            }
            if (loaded.isNotEmpty() && loadProblem == null && draftsLoaded && draftStore.lastLoadNotice() == null) sweepStrayAttachments()
        }
    }

    /**
     * Except for initial load, callers hold historySaveLock through snapshot and publication.
     * A failed write (full disk, locked file) must neither crash the app
     * nor go unnoticed: the chats stay in memory and the person is told once.
     */
    internal suspend fun persistConversations(conversations: List<Conversation>, fromInitialLoad: Boolean = false,
        forPrivacyReset: Boolean = false): Boolean {
        // A pre-load UI snapshot does not contain the existing history and must never replace it.
        if (_uiState.value.isLoading && !fromInitialLoad) return false
        savingHistory++
        return try {
            if (forPrivacyReset) conversationStore.resetForPrivacy(conversations)
            else conversationStore.saveConversations(conversations)
            rememberDurableConversations(conversations)
            // Clear a pending send only after the history file contains it. This also completes crash recovery.
            if (_uiState.value.conversations === conversations) persistDrafts()
            true
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            _uiState.update { it.copy(notice = SAVE_FAILED_NOTICE) }
            false
        } finally {
            savingHistory--
        }
    }

    /** Changes already visible in the chat must snapshot after any pending delete has published. */
    internal suspend fun persistLiveHistory(): Boolean = historySaveLock.withLock {
        if (_uiState.value.isDeletingLocalData) return@withLock false
        persistConversations(_uiState.value.conversations)
    }

    fun clearNotice() {
        _uiState.update { it.copy(notice = null) }
    }

    /** Closes the "What's new" sheet for good: it shows once per update, however it was closed. */
    fun dismissWhatsNew() {
        _uiState.update { it.copy(whatsNew = false) }
        recordVersionSeen()
    }

    /** Never moves the recorded version backwards, so going back to an older build can't replay newer notes. */
    private fun recordVersionSeen() {
        runCatching {
            if (appVersionStore.lastSeenVersion() < currentVersionCode) appVersionStore.recordSeen(currentVersionCode)
        }
    }

    /**
     * Privacy & data → "Delete all local data". Stops any reply, then wipes chats (and their attachments through
     * [onDeleteLocalAttachment]), memory, saved API keys, the connection settings and the PC pairing. Files the
     * screen owns (saved prompts, personas, saved connections) are removed by the caller.
     */
    fun deleteAllLocalData(
        onDeleteScreenData: suspend () -> Unit = {},
        onFinished: (Boolean) -> Unit = {}
    ) {
        if (_uiState.value.isDeletingLocalData || _uiState.value.isLoading) {
            onFinished(false)
            return
        }
        cancelEditing()
        historyImport.cancel()
        _uiState.update { it.copy(isDeletingLocalData = true) }
        val imports = photoImports.keys.toList().asReversed()
        imports.forEach { it.cancel() }
        invalidateCompanionConnection()
        val job = activeSendJob
        activeSendJob = null
        activeSendTarget = null
        job?.cancel()
        cancelCompanionPollingJobs()
        (credentialStore as? CompositeRelayCredentialStore)?.persistEnabled = false
        val freshConfig = RelayConfig()
        viewModelScope.launch {
            try {
                // Wait for cancellation finalizers before writing a new, empty chat snapshot.
                job?.join()
                imports.forEach { it.join() }
                val failures = mutableListOf<String>()
                suspend fun attempt(label: String, block: suspend () -> Unit) {
                    try {
                        block()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        failures.add(label)
                    }
                }
                attempt("PC pairing") { companionSessionStore.clearSessionForPrivacy() }
                clearLocalCompanionState(resetConfig = true)
                attempt("API keys") { credentialStore.clearAllTokensForPrivacy() }
                attempt("tool servers") { toolServers?.clear() }
                attempt("model settings") { configStore.resetForPrivacy() }
                attempt("model settings") {
                    val none = com.hydrogen.ai.data.RelayOrder()
                    relayOrderStore.save(none)
                    relayOrder = none
                    relayPlanCache = null
                    _uiState.update { it.copy(relayOrder = none) }
                }
                val current = _uiState.value
                val attachmentUris = (
                    current.conversations.flatMap { c ->
                        MessageVersions.everyMessage(c.messages).flatMap { m -> m.attachments.map { it.localUri } }.toList()
                    } +
                        current.stagedAttachments.map { it.localUri } +
                        current.parkedDrafts.values.flatMap { it.attachments }.map { it.localUri } +
                        current.draftBeforeEdit?.attachments.orEmpty().map { it.localUri } +
                        current.unsentEdits.values.flatMap { it.edits.values }.flatMap { it.attachments }.map { it.localUri } +
                        lastSavedDrafts.orEmpty().values.flatMap { draft ->
                            draft.attachments + draft.edits.flatMap { it.attachments } + draft.pendingMessages.flatMap { it.attachments }
                        }.map { it.localUri }
                    ).distinct()
                val fresh = listOf(newBlankConversation(clock(), freshConfig))
                if (!historySaveLock.withLock { persistConversations(fresh, forPrivacyReset = true) }) {
                    // The old chats are still on disk, so do not wipe the rest or claim they are gone.
                    // Keys and connection settings were already cleared above; show that in the screen.
                    _uiState.update {
                        it.copy(
                            isSending = false,
                            relayConfig = freshConfig,
                            hasToken = false,
                            maskedTokenLabel = maskSecretToken(null),
                            backupKeyLabels = emptyList(),
                            backupKeysEnabled = false,
                            capabilities = freshConfig.capabilities(),
                            readiness = buildBaselineReadiness(freshConfig, false, computeWorkMode(it.companion)),
                            notice = if (failures.isEmpty()) DELETE_ALL_NOT_SAVED_NOTICE
                            else "Couldn't delete your chats or clear all model settings. Free up storage and try again."
                        )
                    }
                    onFinished(false)
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        personal = PersonalProfile(),
                        temporaryProfileGrant = null,
                        panelProblems = emptyMap(),
                        projects = emptyList(),
                        errorLog = emptyList(),
                        isSending = false,
                        conversations = fresh,
                        activeConversationId = fresh.first().id,
                        draftText = "",
                        pastes = emptyList(),
                        queued = emptyList(),
                        parkedDrafts = emptyMap(),
                        draftBeforeEdit = null,
                        editingMessageId = null,
                        unsentEdits = emptyMap(),
                        stagedAttachments = emptyList(),
                        preflightWarnings = emptyList(),
                        memoryItems = emptyList(),
                        memoryEnabled = true,
                        relayConfig = freshConfig,
                        hasToken = false,
                        maskedTokenLabel = maskSecretToken(null),
                        backupKeyLabels = emptyList(),
                        backupKeysEnabled = false,
                        capabilities = freshConfig.capabilities(),
                        readiness = buildBaselineReadiness(freshConfig, false, computeWorkMode(it.companion)),
                        notice = null
                    )
                }
                attempt("unsent drafts") {
                    draftSaveLock.withLock { draftStore.clearForPrivacy(); lastSavedDrafts = emptyMap(); draftsLoaded = true; discardedDraftIds.clear() }
                }
                attempt("recovery copies") { conversationStore.deleteKeptCopies() }
                attempt("recovery copies") { photoNotes?.clearForPrivacy() }
                attempt("memory") { memorySaveLock.withLock { memoryStore.save(UserMemoryState()) } }
                attempt("personal profile") { personalSaveLock.withLock { personalStore.save(PersonalProfile()) } }
                attempt("projects") { projectSaveLock.withLock { projectStore.save(emptyList()) } }
                attempt("error log") { errorLogLock.withLock { errorLogStore.save(emptyList()) } }
                attachmentUris.forEach { uri -> attempt("attachments") { onDeleteLocalAttachment(uri) } }
                attempt("saved models, prompts, assistants or cached files") { onDeleteScreenData() }
                val complete = failures.isEmpty()
                val notice = if (complete) "All local data deleted."
                else "Some local data couldn't be deleted: ${failures.distinct().joinToString(", ")}. Retry in Privacy and data."
                _uiState.update { it.copy(notice = notice) }
                onFinished(complete)
            } finally {
                _uiState.update { it.copy(isDeletingLocalData = false) }
            }
        }
    }

    /**
     * Stops what is running and saves every chat, draft and setting, so the app can end. False when a backup or import
     * is still at work, or when something could not be saved: ending now would lose it.
     */
    suspend fun finishForRestart(): Boolean {
        val state = _uiState.value
        if (state.isLoading || state.isDeletingLocalData || restoringBackup || backupExport.active || historyImport.active) return false
        val sending = activeSendJob
        if (state.isSending) cancelActiveSend()
        sending?.join()
        photoImports.keys.toList().onEach { it.cancel() }.forEach { it.join() }
        if (!persistLiveHistory()) return false
        persistDrafts()
        // Each panel saves in order behind its own lock, so taking the lock waits for the last save.
        SavedPanel.entries.forEach { panelLock(it).withLock {} }
        val saved = _uiState.value
        return draftSnapshot(saved) == lastSavedDrafts.orEmpty() && saved.panelProblems.values.none { !it.read }
    }

    /** The composer's context preview, exposed for behavioral verification against dispatch. */
    fun contextUsage(): com.hydrogen.ai.model.ContextUsage {
        val state = _uiState.value
        val active = state.activeConversation
        val editIndex = state.editingMessageId?.let { id -> active?.messages?.indexOfFirst { it.id == id } }
            ?.takeIf { it >= 0 }
        val history = if (editIndex != null) active!!.messages.take(editIndex) else active?.messages.orEmpty()
        val draft = state.draftText.trim()
        val preview = if (draft.isNotEmpty() || state.stagedAttachments.isNotEmpty()) history + ChatMessage(
            id = "context-preview", correlationId = "context-preview", role = MessageRole.USER,
            content = draft, createdAtEpochMs = 0L, status = MessageStatus.COMPLETED,
            attachments = state.stagedAttachments
        ) else history
        val turnConfig = WebSearch.forTurn(state.relayConfig, preview)
        val messages = com.hydrogen.ai.network.HistoryImages.withMissingFilesNoted(
            if (active == null) preview else withInstructions(preview, active, turnConfig)
        )
        val assessment = PreflightValidator.assess(messages, state.relayConfig)
        val sendable = com.hydrogen.ai.model.CompareModelsPolicy.context(messages).filter(com.hydrogen.ai.model.ContextMeter::isSent)
        // Omission marks describe the previous send. Recompute them exactly as the next dispatch will. Photos that go
        // inside grids or as notes don't count as images of their own here either.
        val measured = sendable.map { message -> message.copy(attachments = message.attachments.map { attachment ->
            attachment.copy(
                omittedFromRemote = attachment.id in assessment.omittedAttachmentIds ||
                    attachment.id in assessment.groupedAttachmentIds
            )
        }) }
        val usage = com.hydrogen.ai.model.ContextMeter.measure(
            messages = measured,
            systemPrompt = "",
            route = state.relayConfig.route,
            budgetChars = minOf(
                com.hydrogen.ai.model.ContextWindowTrimmer.budgetFor(state.relayConfig).toLong(),
                state.relayConfig.maxContextTokensBudget.toLong() * com.hydrogen.ai.model.ContextMeter.CHARS_PER_TOKEN
            ).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
        )
        return usage.copy(
            droppedMessages = sendable.size - assessment.dispatchMessages.size,
            webSearchPaused = WebSearch.enabled(state.relayConfig) && !turnConfig.webSearchEnabled,
            overLimit = PreflightValidator.overLimitShown(
                assessment, usage.overLimit, state.relayConfig.maxContextTokensBudget
            )
        )
    }

    fun updateDraft(text: String) {
        if (_uiState.value.isDeletingLocalData) return
        _uiState.update { it.copy(draftText = text) }
    }

    /** Puts long pasted text at the end of the draft, behind a card. */
    internal fun paste(typed: String, text: String) {
        if (_uiState.value.isDeletingLocalData) return
        _uiState.update {
            val before = PastedText.fold(it.draftText, it.pastes).pastes
            it.copy(draftText = PastedText.join(typed, before + text), pastes = (it.pastes - text + text).takeLast(PastedText.MAX_KEPT))
        }
    }

    /** Shows a pasted text as ordinary words in the message box again. */
    internal fun unfoldPaste(text: String) = _uiState.update { it.copy(pastes = it.pastes - text) }

    /** Called when Orbit leaves the screen, so the last words don't wait for the pause in typing. */
    internal fun saveDraftNow() { viewModelScope.launch { persistDrafts() } }

    /** Accept the share before the first screen can rotate, but apply it only after restoring history. */
    internal fun receiveShare(
        shared: SharedContent, importFiles: suspend (target: String, uris: List<String>) -> Unit = { _, _ -> },
        read: suspend (Int) -> AttachmentImportResult
    ) {
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            val state = uiState.first { !it.isLoading }
            val target = state.activeConversationId ?: return@launch
            if (state.isDeletingLocalData) return@launch
            // A share is not part of a message being edited: it goes to the chat's own draft.
            val editing = state.editingMessageId != null
            if (!shared.text.isNullOrBlank()) appendImportedText(target, shared.text, intoDraft = true)
            if (shared.imageUris.isNotEmpty()) importPhotos(target, shared.imageUris.size, intoDraft = true, read = read)
            val parts = buildList {
                if (!shared.text.isNullOrBlank()) add(if (editing) "text added to your draft" else "text added to the message box")
                if (shared.imageUris.isNotEmpty()) add("adding photos to the draft")
                if (shared.droppedItems > 0) add("${shared.droppedItems} unsupported item(s) skipped")
                if (shared.repeated > 0) add("${shared.repeated} repeated photo(s) left out")
                if (shared.overLimit > 0) add("${shared.overLimit} photo(s) over the ${ShareIntentParser.MAX_SHARED_IMAGES}-photo limit skipped")
            }
            if (parts.isNotEmpty()) {
                _uiState.update { it.copy(notice = it.notice ?: "Shared: " + parts.joinToString(", ") + ".") }
            }
            if (shared.fileUris.isNotEmpty()) importFiles(target, shared.fileUris)
        }
    }

    /**
     * The target is captured before opening a picker or starting asynchronous file I/O. With [intoDraft], an item for
     * the open chat skips a message being edited and joins the draft that returns when the edit ends.
     */
    fun addStagedAttachment(
        item: AttachmentManifestItem,
        targetId: String? = _uiState.value.activeConversationId,
        intoDraft: Boolean = false
    ): Boolean {
        var accepted = false
        _uiState.update { state ->
            accepted = !state.isDeletingLocalData && targetId != null && state.conversations.any { it.id == targetId }
            if (!accepted || targetId == null) return@update state
            val saved = state.draftBeforeEdit
            if (intoDraft && saved != null && targetId == state.activeConversationId) {
                return@update state.copy(draftBeforeEdit = saved.copy(attachments = saved.attachments + item))
            }
            if (targetId != state.activeConversationId) {
                if (!intoDraft) state.withOpenEditChanged(targetId) { it.copy(attachments = it.attachments + item) }
                    ?.let { return@update it }
                val before = state.parkedDrafts[targetId] ?: ParkedChatDraft("", emptyList())
                return@update state.copy(parkedDrafts = state.parkedDrafts +
                    (targetId to before.copy(attachments = before.attachments + item)))
            }
            val updated = state.stagedAttachments + item
            val preview = state.activeConversation?.messages.orEmpty() + ChatMessage(
                id = "preview",
                correlationId = "preview",
                role = MessageRole.USER,
                content = state.draftText,
                createdAtEpochMs = clock(),
                attachments = updated
            )
            val preflight = PreflightValidator.assess(preview, state.relayConfig)
            state.copy(stagedAttachments = updated, preflightWarnings = preflight.warningsWhileStaging)
        }
        if (!accepted) {
            val current = _uiState.value
            if (!isAttachmentUriReferenced(item.localUri, current.conversations, current.stagedAttachments)) {
                onDeleteLocalAttachment(item.localUri)
            }
        }
        return accepted
    }

    fun removeStagedAttachment(attachmentId: String) {
        var removedUri: String? = null
        _uiState.update { state ->
            val removed = state.stagedAttachments.firstOrNull { it.id == attachmentId }
            removedUri = removed?.localUri
            val remainingStaged = state.stagedAttachments.filterNot { it.id == attachmentId }
            val stillReferenced = isAttachmentUriReferenced(
                uri = removedUri,
                conversations = state.conversations,
                staged = remainingStaged
            )
            if (stillReferenced) removedUri = null
            val warnings = if (remainingStaged.isEmpty()) {
                emptyList()
            } else {
                val preview = state.activeConversation?.messages.orEmpty() + ChatMessage(
                    id = "preview",
                    correlationId = "preview",
                    role = MessageRole.USER,
                    content = state.draftText,
                    createdAtEpochMs = clock(),
                    attachments = remainingStaged
                )
                PreflightValidator.assess(preview, state.relayConfig).warningsWhileStaging
            }
            state.copy(
                stagedAttachments = remainingStaged,
                preflightWarnings = warnings
            )
        }
        removedUri?.let(onDeleteLocalAttachment)
    }

    /** Loads one of your sent messages (text and attachments) into the composer to change and resend. */
    fun startEditingMessage(messageId: String) {
        val state = _uiState.value
        val messages = state.activeConversation?.messages.orEmpty()
        if (state.importingPhotos || !EditResendPolicy.canEdit(messages, messageId, state.isSending)) return
        val message = messages.first { it.id == messageId }
        val original = state.draftBeforeEdit ?: ParkedChatDraft(state.draftText, state.stagedAttachments)
        // Preserve unrelated draft files before clearing the edit composer.
        _uiState.update { it.withEditParked().copy(draftBeforeEdit = original) }
        clearStagedAttachments()
        _uiState.update {
            val chat = it.activeConversationId.orEmpty()
            val kept = it.unsentEdits[chat]?.edits.orEmpty()
            val unsent = kept[messageId]
            it.withEdits(chat, ChatEdits(null, kept - messageId)).copy(
                editingMessageId = messageId,
                draftText = unsent?.text ?: message.content,
                stagedAttachments = unsent?.attachments ?: message.attachments.map { att -> att.copy(omittedFromRemote = false) },
                preflightWarnings = emptyList()
            )
        }
    }

    /** The saved chat that was open when the temporary one started, so turning it off goes back there. */
    internal var chatBeforeTemporary: String? = null

    fun createNewConversation() = startConversation(projectId = null)

    internal var restoringBackup = false
    internal val backupExport: ChatBackupExport =
        ChatBackupExport({ _uiState.value }, { restoringBackup || historyImport.active }, clock)

    internal val historyImport = ChatHistoryImport(viewModelScope, this::historyForImport, clock, this::saveImportedChats)

    /** The chats as sync with a paired PC sees them. It waits while a chat is being answered or edited. */
    internal val syncChats = object : com.hydrogen.ai.desktop.SyncChats {
        override fun all(): List<Conversation>? = _uiState.value
            .takeUnless { it.isLoading || it.isDeletingLocalData || conversationStore.lastLoadProblem() != null }?.conversations

        override fun busy(chat: String): Boolean {
            val state = _uiState.value
            return activeSendTarget?.first == chat || restoringBackup || historyImport.active ||
                (state.editingMessageId != null && state.activeConversationId == chat)
        }

        override suspend fun save(seen: Conversation?, next: Conversation, conflict: Conversation?): Boolean = historySaveLock.withLock {
            fun current() = all() != null && !busy(next.id) && _uiState.value.conversations.firstOrNull { it.id == next.id } === seen &&
                (conflict == null || _uiState.value.conversations.none { it.id == conflict.id })
            fun updated(chats: List<Conversation>) = upsertConversation(if (conflict == null) chats else chats + conflict, next)
            if (!current() || !persistConversations(updated(_uiState.value.conversations))) return@withLock false
            if (!current()) {
                // A new message was sent during the write. Its own save puts the live chat back.
                persistConversations(_uiState.value.conversations)
                return@withLock false
            }
            discardedDraftIds.remove(next.id)
            _uiState.update { it.copy(conversations = updated(it.conversations)) }
            true
        }
    }

    internal val _restoreReview = MutableStateFlow<RestoreReview?>(null)
    internal val restoreReview: StateFlow<RestoreReview?> = _restoreReview.asStateFlow()

    internal var modelListGeneration = 0L

    fun checkRelayHealth() {
        val state = _uiState.value
        if (state.isCheckingHealth) return
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingHealth = true) }
            val checkedToken = credentialStore.getToken(state.relayConfig)
            val result = backend.checkHealth(state.relayConfig, checkedToken)
            if (_uiState.value.relayConfig != state.relayConfig || credentialStore.getToken(state.relayConfig) != checkedToken) {
                // The connection changed while this check was in flight. Its answer is about the old
                // service, so it must not overwrite the new service's readiness.
                _uiState.update { it.copy(isCheckingHealth = false) }
                return@launch
            }
            val now = clock()
            val workMode = computeWorkMode(_uiState.value.companion)
            val updated = when (result) {
                is RelayHealthResult.Reachable -> ProviderReadiness(
                    configured = state.relayConfig.isConfigured &&
                        credentialReady(state.relayConfig, credentialStore.hasToken(state.relayConfig)),
                    relayReachable = VerificationState.PASS,
                    authenticated = if (result.authenticated) VerificationState.PASS else VerificationState.UNKNOWN,
                    workMode = workMode,
                    lastVerifiedAtEpochMs = now,
                    statusDetail = result.detail
                )
                is RelayHealthResult.Failure -> {
                    val hasToken = credentialStore.hasToken(state.relayConfig)
                    updateReadinessForError(
                        current = buildBaselineReadiness(state.relayConfig, hasToken, workMode),
                        config = state.relayConfig,
                        hasToken = hasToken,
                        error = result.error,
                        now = now
                    )
                }
            }
            _uiState.update { it.copy(isCheckingHealth = false, readiness = updated) }
        }
    }

    /** One idempotency key per card, so a retry after a failure can't create a second request on the PC. */
    internal val askPcKeys = mutableMapOf<String, String>()

    /** The person approved the send that [ChatUiState.photoJobPrompt] asked about. */
    fun confirmPhotoJob(prompt: PhotoJobPrompt? = _uiState.value.photoJobPrompt) {
        if (prompt == null) return
        val state = _uiState.getAndUpdate { if (it.photoJobPrompt === prompt) it.copy(photoJobPrompt = null) else it }
        if (state.photoJobPrompt !== prompt || !prompt.matches(state)) return
        when (val action = prompt.action) {
            ChatSend.Draft -> sendMessage(prompt)
            is ChatSend.Retry -> retryMessage(action.messageId, prompt, action.continuing)
            is ChatSend.Compare -> compareWith(action.modelId, prompt)
        }
    }

    fun sendMessage() = sendMessage(null)

    fun cancelActiveSend() {
        val job = activeSendJob
        val target = activeSendTarget
        activeSendJob = null
        activeSendTarget = null
        val state = _uiState.value
        val resolvedTarget = target ?: state.activeConversation?.let { active ->
            active.messages.lastOrNull {
                it.role == MessageRole.ASSISTANT &&
                    (it.status == MessageStatus.DISPATCHED || it.status == MessageStatus.STREAMING)
            }?.let { active.id to it.id }
        }
        if (resolvedTarget != null) {
            viewModelScope.launch {
                markMessageCancelled(resolvedTarget.first, resolvedTarget.second)
            }
        } else {
            _uiState.update { it.copy(isSending = false) }
        }
        job?.cancel()
    }

    /** Retries the selected reply in place, or keeps the previous version when regenerating it. */
    fun retryMessage(messageId: String) = retryMessage(messageId, null)

    /** Asks for the rest of a stopped reply and adds it to what is already written. */
    fun continueMessage(messageId: String) = retryMessage(messageId, null, continuing = true)

    class Factory(
        private val conversationStore: ConversationStore,
        private val configStore: RelayConfigStore,
        private val credentialStore: RelayCredentialStore,
        private val backend: ChatBackend,
        private val companionClient: CompanionClient = HttpCompanionClient(),
        private val companionSessionStore: CompanionSessionStore = InMemoryCompanionSessionStore(),
        private val onDeleteLocalAttachment: (String) -> Unit = {},
        private val companionPollConfig: CompanionPollConfig = CompanionPollConfig(),
        private val memoryStore: UserMemoryStore = InMemoryUserMemoryStore(),
        private val toolServers: com.hydrogen.ai.mcp.McpServers? = null,
        private val personalStore: PersonalStore = InMemoryPersonalStore(),
        private val projectStore: ProjectStore = InMemoryProjectStore(),
        private val appVersionStore: AppVersionStore = InMemoryAppVersionStore(),
        private val errorLogStore: ErrorLogStore = InMemoryErrorLogStore(),
        private val imageSheetComposer: com.hydrogen.ai.network.ImageSheetComposer? = null,
        private val draftStore: ChatDraftStore = InMemoryChatDraftStore(),
        private val relayOrderStore: com.hydrogen.ai.data.RelayOrderStore = com.hydrogen.ai.data.InMemoryRelayOrderStore(),
        private val photoNotes: com.hydrogen.ai.data.PhotoNotesStore? = null,
        private val pictureMaker: com.hydrogen.ai.network.PictureMaker? = null,
        private val pictureStore: com.hydrogen.ai.data.LocalAttachmentStorage? = null,
        private val clock: () -> Long = { System.currentTimeMillis() }
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(ChatViewModel::class.java)) {
                return ChatViewModel(
                    conversationStore = conversationStore,
                    configStore = configStore,
                    credentialStore = credentialStore,
                    backend = backend,
                    companionClient = companionClient,
                    companionSessionStore = companionSessionStore,
                    onDeleteLocalAttachment = onDeleteLocalAttachment,
                    companionPollConfig = companionPollConfig,
                    clock = clock,
                    memoryStore = memoryStore,
                    toolServers = toolServers,
                    personalStore = personalStore,
                    projectStore = projectStore,
                    appVersionStore = appVersionStore,
                    errorLogStore = errorLogStore,
                    imageSheetComposer = imageSheetComposer,
                    draftStore = draftStore,
                    relayOrderStore = relayOrderStore,
                    photoNotes = photoNotes,
                    pictureMaker = pictureMaker,
                    pictureStore = pictureStore
                ) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
