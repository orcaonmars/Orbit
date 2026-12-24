package com.hydrogen.ai.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.companion.AskPcProposals
import com.hydrogen.ai.companion.CompanionClient
import com.hydrogen.ai.companion.CompanionConfig
import com.hydrogen.ai.companion.CompanionDefaults
import com.hydrogen.ai.companion.CompanionPairingInputParser
import com.hydrogen.ai.companion.CompanionPathHelper
import com.hydrogen.ai.companion.CompanionResult
import com.hydrogen.ai.companion.CompanionSession
import com.hydrogen.ai.companion.CompanionSessionStore
import com.hydrogen.ai.companion.CompanionUrlSafety
import com.hydrogen.ai.companion.HttpCompanionClient
import com.hydrogen.ai.companion.InMemoryCompanionSessionStore
import com.hydrogen.ai.companion.WorkActionType
import com.hydrogen.ai.BuildConfig
import com.hydrogen.ai.data.AttachmentImportResult
import com.hydrogen.ai.data.AppVersionStore
import com.hydrogen.ai.data.CompositeRelayCredentialStore
import com.hydrogen.ai.data.CredentialBinding
import com.hydrogen.ai.data.ChatDraftStore
import com.hydrogen.ai.data.InMemoryChatDraftStore
import com.hydrogen.ai.data.PendingDraftMessage
import com.hydrogen.ai.data.StoredChatDraft
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.ErrorLogStore
import com.hydrogen.ai.data.InMemoryAppVersionStore
import com.hydrogen.ai.data.InMemoryErrorLogStore
import com.hydrogen.ai.model.ErrorLog
import com.hydrogen.ai.model.WhatsNew
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.data.RelayCredentialStore
import com.hydrogen.ai.data.InMemoryPersonalStore
import com.hydrogen.ai.data.InMemoryProjectStore
import com.hydrogen.ai.data.ProjectStore
import com.hydrogen.ai.model.Project
import com.hydrogen.ai.model.ProjectFile
import com.hydrogen.ai.model.ProjectFileMove
import com.hydrogen.ai.model.Projects
import com.hydrogen.ai.data.InMemoryUserMemoryStore
import com.hydrogen.ai.data.PersonalStore
import com.hydrogen.ai.data.SavedChatsOnly
import com.hydrogen.ai.data.UserMemoryState
import com.hydrogen.ai.data.UserMemoryStore
import com.hydrogen.ai.data.maskSecretToken
import com.hydrogen.ai.data.cleanBackupTokens
import com.hydrogen.ai.model.OrbitInstructions
import com.hydrogen.ai.model.Personal
import com.hydrogen.ai.model.PersonalProfile
import com.hydrogen.ai.model.ReplyRequestProfile
import com.hydrogen.ai.model.PictureJob
import com.hydrogen.ai.model.PictureModel
import com.hydrogen.ai.model.SpendReceipt
import com.hydrogen.ai.network.PictureResult
import com.hydrogen.ai.network.ReplyPricing
import com.hydrogen.ai.model.SharedContent
import com.hydrogen.ai.model.ShareIntentParser
import com.hydrogen.ai.model.UserMemory
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.WebSearch
import com.hydrogen.ai.model.allowsPcProposal
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.data.BackupCopies
import com.hydrogen.ai.data.ChatBackupCodec
import com.hydrogen.ai.model.CompareModelsPolicy
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationTitler
import com.hydrogen.ai.model.ConversationListTools
import com.hydrogen.ai.model.ProviderPresets
import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.HydrogenDefaults
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.EditResendPolicy
import com.hydrogen.ai.model.MessageVersions
import com.hydrogen.ai.model.RegeneratePolicy
import com.hydrogen.ai.model.SystemPromptPolicy
import com.hydrogen.ai.model.ToolCallRecord
import com.hydrogen.ai.model.VerificationState
import com.hydrogen.ai.model.VoiceInputPolicy
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.HttpGeminiHydrogenRelayBackend
import com.hydrogen.ai.network.PreflightAssessment
import com.hydrogen.ai.network.PreflightValidator
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.network.SecretRedactor
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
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

private const val DELETE_ALL_NOT_SAVED_NOTICE =
    "Couldn't delete your chats because they couldn't be saved. Saved keys and connection settings were cleared."
private const val SAVE_FAILED_NOTICE = "Couldn't save your chats. Free up storage and try again."
private const val DRAFT_LOAD_FAILED_NOTICE = "Couldn't restore unsent drafts. Restart Orbit before saving new drafts."
private const val DRAFT_SAVE_FAILED_NOTICE = "Couldn't save unsent drafts. Free up storage or shorten very large drafts and try again."
private const val STREAM_CHECKPOINT_INTERVAL_MS = 2_000L

/** Characters that could break or reorder a line when a file name is shown inside it. */
private val NOT_IN_A_NAME = Regex("[\\p{Cc}\\p{Zl}\\p{Zp}\\u061C\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]")

class ChatViewModel(
    conversationStore: ConversationStore,
    private val configStore: RelayConfigStore,
    private val credentialStore: RelayCredentialStore,
    private val backend: ChatBackend,
    private val companionClient: CompanionClient = HttpCompanionClient(),
    private val companionSessionStore: CompanionSessionStore = InMemoryCompanionSessionStore(),
    private val onDeleteLocalAttachment: (String) -> Unit = {},
    private val companionPollConfig: CompanionPollConfig = CompanionPollConfig(),
    private val memoryStore: UserMemoryStore = InMemoryUserMemoryStore(),
    val toolServers: com.hydrogen.ai.mcp.McpServers? = null,
    private val personalStore: PersonalStore = InMemoryPersonalStore(),
    private val projectStore: ProjectStore = InMemoryProjectStore(),
    private val appVersionStore: AppVersionStore = InMemoryAppVersionStore(),
    private val currentVersionCode: Int = BuildConfig.VERSION_CODE,
    private val errorLogStore: ErrorLogStore = InMemoryErrorLogStore(),
    /** Draws photos beyond the service's image limit into numbered grids; null sends only what fits. */
    imageSheetComposer: com.hydrogen.ai.network.ImageSheetComposer? = null,
    private val draftStore: ChatDraftStore = InMemoryChatDraftStore(),
    private val relayOrderStore: com.hydrogen.ai.data.RelayOrderStore = com.hydrogen.ai.data.InMemoryRelayOrderStore(),
    /** Notes from finished photo parts of an unanswered question, so closing Orbit doesn't pay for them twice. */
    private val photoNotes: com.hydrogen.ai.data.PhotoNotesStore? = null,
    /** Monotonic time for service waits; wall-clock changes must not end a wait early. */
    elapsedMillis: () -> Long = { android.os.SystemClock.elapsedRealtime() },
    private val pictureMaker: com.hydrogen.ai.network.PictureMaker? = null,
    private val pictureStore: com.hydrogen.ai.data.LocalAttachmentStorage? = null,
    // Keep the clock last: tests pass it as a trailing lambda.
    private val clock: () -> Long = { System.currentTimeMillis() }
) : ViewModel() {

    private val relayDispatch = com.hydrogen.ai.network.ProviderRelayDispatch(com.hydrogen.ai.network.RelayCooldowns(elapsedMillis))
    private var relayOrder: com.hydrogen.ai.data.RelayOrder = runCatching { relayOrderStore.load() }
        .getOrDefault(com.hydrogen.ai.data.RelayOrder())
    // The dispatcher compares plans by identity, so one plan lives until the order, carry or model changes.
    private var relayPlanCache: Pair<Any, com.hydrogen.ai.network.RelayPlan>? = null
    private var relayAnswer: kotlinx.coroutines.CompletableDeferred<Boolean>? = null
    private var toolAnswer: kotlinx.coroutines.CompletableDeferred<com.hydrogen.ai.mcp.ToolPermit>? = null
    /** Services and models that turned tools down since Orbit started. */
    private val withoutTools = mutableSetOf<String>()

    private val imagePacker = com.hydrogen.ai.network.DispatchImagePacker(imageSheetComposer)

    /** Reads a message's photos in parts first when there are too many to send readably in one request. */
    private val photoReader = com.hydrogen.ai.network.PhotoBatchReader(imagePacker, photoNotes)

    /** Every save goes through this wrapper, so a temporary chat never reaches storage. */
    private val conversationStore: ConversationStore = SavedChatsOnly(conversationStore)

    private val _uiState = MutableStateFlow(ChatUiState(relayOrder = relayOrder))
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()
    private val photoImportLock = Mutex()
    private val photoImports = mutableMapOf<Job, String>()
    private val historySaveLock = Mutex()
    private var savingHistory = 0
    private val draftSaveLock = Mutex()
    private var lastSavedDrafts: Map<String, StoredChatDraft>? = null
    private var draftsLoaded = false
    private var durableConversations: Map<String, Conversation> = emptyMap()
    private val durableUserCache = mutableMapOf<String, Pair<List<ChatMessage>, Map<String, List<ChatMessage>>>>()
    private val discardedDraftIds = mutableSetOf<String>()
    private val memorySaveLock = Mutex()
    private val personalSaveLock = Mutex()
    private val projectSaveLock = Mutex()
    private val errorLogLock = Mutex()
    private var activeSendJob: Job? = null
    private var activeSendTarget: Pair<String, String>? = null
    /** When each streaming reply's first thinking text arrived, for "Thought for N seconds". */
    private val thinkingStartedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** Last persisted stream checkpoint per in-flight assistant message, bounding disk writes during streaming. */
    private val streamCheckpoints = java.util.concurrent.ConcurrentHashMap<String, StreamCheckpoint>()
    private var approvalPollJob: Job? = null
    private var workTaskPollJob: Job? = null
    private var companionConnectionJob: Job? = null
    // Ignore replies from pairing operations invalidated by privacy or local removal.
    private var companionSessionEpoch = 0L
    private fun companionOperationCurrent(epoch: Long): Boolean =
        epoch == companionSessionEpoch && !_uiState.value.isDeletingLocalData

    private data class StreamCheckpoint(
        val atEpochMs: Long,
        val contentLength: Int
    )

    init {
        loadInitialState()
        observeDrafts()
    }

    private data class DraftInput(val activeId: String?, val current: ParkedChatDraft,
        val parked: Map<String, ParkedChatDraft>, val sending: Boolean, val edits: List<Any?>)

    private fun observeDrafts() {
        viewModelScope.launch {
            _uiState.filter { !it.isLoading && !it.isDeletingLocalData }
                .map { DraftInput(it.activeConversationId,
                    it.draftBeforeEdit ?: ParkedChatDraft(it.draftText, it.stagedAttachments), it.parkedDrafts, it.isSending,
                    listOf(it.unsentEdits, it.activeConversationId?.let(it::editsOf))) }
                .distinctUntilChanged()
                .collect { persistDrafts() }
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
        val ids = candidates.keys + state.unsentEdits.keys + lastSavedDrafts.orEmpty().keys + changed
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
                if (current.text.isNotEmpty() || current.attachments.isNotEmpty() || pending.isNotEmpty() || edits.isNotEmpty()) {
                    put(id, StoredChatDraft(current.text, current.attachments.toList(), pending, edits))
                }
            }
        }
    }

    private suspend fun persistDrafts() = draftSaveLock.withLock {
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

    private fun cancelCompanionPollingJobs() {
        approvalPollJob?.cancel()
        approvalPollJob = null
        workTaskPollJob?.cancel()
        workTaskPollJob = null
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
        }
    }

    // ---- Memory you control (device-local; sent only inside the chosen provider's system message) ----

    /** Adds a note (newest first; past [UserMemory.MAX_ITEMS] the oldest drops). False when blank or a duplicate. */
    fun addMemory(text: String): Boolean {
        if (_uiState.value.panelProblems[SavedPanel.MEMORY]?.read == true) return false
        val before = _uiState.value.memoryItems
        val after = UserMemory.add(before, text, UUID.randomUUID().toString(), clock())
        if (after == before) return false
        _uiState.update { it.copy(memoryItems = after) }
        savePanel(SavedPanel.MEMORY)
        return true
    }

    fun updateMemory(id: String, text: String): Boolean {
        val before = _uiState.value.memoryItems
        val after = UserMemory.update(before, id, text)
        if (after == before) return false
        _uiState.update { it.copy(memoryItems = after) }
        savePanel(SavedPanel.MEMORY)
        return true
    }

    fun setMemoryPinned(id: String, pinned: Boolean) {
        val before = _uiState.value.memoryItems
        val after = UserMemory.setPinned(before, id, pinned)
        if (after == before) return
        _uiState.update { it.copy(memoryItems = after) }
        savePanel(SavedPanel.MEMORY)
    }

    fun removeMemory(id: String) {
        _uiState.update { it.copy(memoryItems = UserMemory.remove(it.memoryItems, id)) }
        savePanel(SavedPanel.MEMORY)
    }

    fun clearMemory() {
        _uiState.update { it.copy(memoryItems = emptyList()) }
        savePanel(SavedPanel.MEMORY)
    }

    fun setMemoryEnabled(enabled: Boolean) {
        _uiState.update { it.copy(memoryEnabled = enabled) }
        savePanel(SavedPanel.MEMORY)
    }

    /**
     * Except for initial load, callers hold historySaveLock through snapshot and publication.
     * A failed write (full disk, locked file) must neither crash the app
     * nor go unnoticed: the chats stay in memory and the person is told once.
     */
    private suspend fun persistConversations(conversations: List<Conversation>, fromInitialLoad: Boolean = false,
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
    private suspend fun persistLiveHistory(): Boolean = historySaveLock.withLock {
        if (_uiState.value.isDeletingLocalData) return@withLock false
        persistConversations(_uiState.value.conversations)
    }

    private suspend fun checkpointSend(chatId: String, replyId: String) {
        persistLiveHistory()
        currentCoroutineContext().ensureActive()
        val state = _uiState.value
        val pending = state.conversations.firstOrNull { it.id == chatId }?.messages?.lastOrNull { it.id == replyId }
        if (state.isDeletingLocalData || activeSendTarget != (chatId to replyId) ||
            pending?.status != MessageStatus.DISPATCHED) {
            throw CancellationException("The pending reply was removed.")
        }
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

    // ---- Personal (device-local; optional in temporary chats) ----

    /** Settings → Personal → Save. Blank fields are simply left out of the system message. */
    fun savePersonal(profile: PersonalProfile) {
        if (_uiState.value.panelProblems[SavedPanel.PERSONAL]?.read == true) return
        val cleaned = Personal.clean(profile)
        _uiState.update { if (it.personal == cleaned) it else it.copy(personal = cleaned, temporaryProfileGrant = null) }
        savePanel(SavedPanel.PERSONAL)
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
                attempt("connection settings") { configStore.resetForPrivacy() }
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
                            else "Couldn't delete your chats or clear all connection data. Free up storage and try again."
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
                attempt("saved connections, prompts, personas or cached files") { onDeleteScreenData() }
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

    // ---- Error log (device-local; what failed and where, never chat text or keys) ----

    /** Settings → Error log → Clear. */
    fun clearErrorLog() {
        _uiState.update { it.copy(errorLog = emptyList()) }
        savePanel(SavedPanel.DIAGNOSTICS)
    }

    /** Saves the person's backup order. Any edit replaces the plan, so a review shown for the old order can't be used. */
    fun setRelayOrder(order: com.hydrogen.ai.data.RelayOrder) {
        val cleaned = order.copy(backups = order.backups.distinct().take(com.hydrogen.ai.data.RelayOrder.MAX_BACKUPS))
        relayOrder = cleaned
        relayPlanCache = null
        runCatching { relayOrderStore.save(cleaned) }
        _uiState.update { it.copy(relayOrder = cleaned) }
    }

    /** The current model first, then the saved backups on other services. Null keeps the ordinary single-service path. */
    private fun relayPlanFor(selected: RelayConfig): com.hydrogen.ai.network.RelayPlan? {
        val order = relayOrder
        if (!order.enabled || order.backups.isEmpty()) return null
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
    private suspend fun reviewHandoff(chatId: String, preview: com.hydrogen.ai.network.RelayPreview): Boolean {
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

    fun answerRelayReview(approved: Boolean) {
        relayAnswer?.complete(approved)
    }

    /** Shows what a model wants to do with a tool and waits. Stop, or removing the chat, takes the question away. */
    private suspend fun askAboutTool(chatId: String, ask: com.hydrogen.ai.mcp.ToolAsk): com.hydrogen.ai.mcp.ToolPermit {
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
    fun answerToolAsk(ask: com.hydrogen.ai.mcp.ToolAsk, permit: com.hydrogen.ai.mcp.ToolPermit) {
        if (_uiState.value.toolAsk === ask) toolAnswer?.complete(permit)
    }

    /** How one reply may use tools. [askAll]: an earlier attempt already ran one. [pastCap]: the person agreed to go over the cap. */
    private class ToolTurn(val askAll: Boolean, val pastCap: Boolean)

    private fun toolLoop(target: Pair<String, String>, config: RelayConfig, turn: ToolTurn): com.hydrogen.ai.mcp.ToolLoop? {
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
            turnedDown = { _uiState.update { it.copy(notice = "This model can't use tools, so it answers without them.") } }
        )
    }

    /** The hosted service the current connection talks to ("Anthropic"), or null for your own server. */
    fun currentServiceName(config: RelayConfig = _uiState.value.relayConfig): String? =
        ProviderPresets.serviceNameFor(config.route, config.effectiveBaseUrl)

    /**
     * Adds a failure to the error log. A temporary chat leaves no trace, so its failures are skipped; a stopped reply
     * isn't a problem, so it is skipped too. Keys this phone knows are hidden again on top of the pattern redaction.
     */
    private fun recordError(error: ProviderError, config: RelayConfig, modelId: String, temporary: Boolean) {
        if (temporary || !ErrorLog.shouldRecord(error) ||
            _uiState.value.panelProblems[SavedPanel.DIAGNOSTICS]?.read == true) return
        val entry = ErrorLog.entryFor(
            id = UUID.randomUUID().toString(),
            error = error,
            atEpochMs = clock(),
            service = currentServiceName(config),
            baseUrl = config.effectiveBaseUrl,
            modelId = modelId,
            knownSecrets = listOf(runCatching { credentialStore.getToken(config) }.getOrNull()) +
                runCatching { credentialStore.getBackupTokens(config) }.getOrDefault(emptyList())
        )
        _uiState.update { it.copy(errorLog = ErrorLog.add(it.errorLog, entry)) }
        savePanel(SavedPanel.DIAGNOSTICS)
    }

    private fun panelLock(panel: SavedPanel): Mutex = when (panel) {
        SavedPanel.MEMORY -> memorySaveLock
        SavedPanel.PERSONAL -> personalSaveLock
        SavedPanel.PROJECTS -> projectSaveLock
        SavedPanel.DIAGNOSTICS -> errorLogLock
    }

    /** Apply only the requested fields after I/O: a retry must not roll back a live draft or a reply. */
    private suspend fun readPanel(panel: SavedPanel): (ChatUiState) -> ChatUiState {
        val apply: (ChatUiState) -> ChatUiState = try {
            when (panel) {
                SavedPanel.MEMORY -> memoryStore.readForDisplay().let { notes ->
                    { state -> state.copy(memoryItems = notes.items, memoryEnabled = notes.enabled) }
                }
                SavedPanel.PERSONAL -> personalStore.readForDisplay().let { profile ->
                    { state -> state.copy(personal = profile, temporaryProfileGrant = null) }
                }
                SavedPanel.PROJECTS -> projectStore.readForDisplay().let { projects ->
                    { state -> state.copy(projects = projects) }
                }
                SavedPanel.DIAGNOSTICS -> errorLogStore.readForDisplay().let { reports ->
                    { state -> state.copy(errorLog = reports) }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return { state -> state.withPanelProblem(panel, PanelProblem.UNREADABLE) }
        }
        return { state -> apply(state).withPanelProblem(panel, null) }
    }

    fun retryPanel(panel: SavedPanel) {
        val state = _uiState.value
        val problem = state.panelProblems[panel] ?: return
        if (state.isDeletingLocalData || problem.busy) return
        _uiState.update { it.withPanelProblem(panel, if (problem.read) PanelProblem.READING else PanelProblem.SAVING) }
        if (!problem.read) {
            savePanel(panel)
            return
        }
        viewModelScope.launch {
            panelLock(panel).withLock {
                val apply = readPanel(panel)
                _uiState.update {
                    if (it.isDeletingLocalData || it.panelProblems[panel] != PanelProblem.READING) it else apply(it)
                }
            }
        }
    }

    /** Keep writes ordered, retain unsaved edits in memory, and never replace an unreadable snapshot. */
    private fun savePanel(panel: SavedPanel) {
        viewModelScope.launch {
            panelLock(panel).withLock {
                val state = _uiState.value
                if (state.isDeletingLocalData || state.panelProblems[panel]?.read == true) return@withLock
                val issue = try {
                    when (panel) {
                        SavedPanel.MEMORY -> memoryStore.save(UserMemoryState(state.memoryItems, state.memoryEnabled))
                        SavedPanel.PERSONAL -> personalStore.save(state.personal)
                        SavedPanel.PROJECTS -> projectStore.save(state.projects)
                        SavedPanel.DIAGNOSTICS -> errorLogStore.save(state.errorLog)
                    }
                    null
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    PanelProblem.NOT_SAVED
                }
                _uiState.update { current ->
                    if (current.isDeletingLocalData) return@update current
                    val updated = current.withPanelProblem(panel, issue)
                    if (issue != null && current.panelProblems[panel] != issue) {
                        updated.copy(notice = panel.saveError)
                    } else if (issue == null && updated.notice == panel.saveError) {
                        updated.copy(notice = null)
                    } else updated
                }
            }
        }
    }

    private fun ChatUiState.requestProfileFor(config: RelayConfig): ReplyRequestProfile {
        val profile = ReplyRequestProfile.from(normalizeReasoning(config))
        val grant = activeTemporaryGrant ?: return profile
        return if (profile.webSearchEnabled) profile else profile.copy(temporaryProfileGrant = grant)
    }

    /** Saved profile is opt-in per temporary chat. Memory and projects are never attached to one. */
    private fun instructionsFor(conversation: Conversation, state: ChatUiState): String {
        val personal = if (conversation.temporary &&
            (conversation.id != state.activeConversationId || state.activeTemporaryGrant == null)
        ) PersonalProfile() else state.personal
        val memory = if (conversation.temporary || !state.memoryEnabled) null else UserMemory.systemBlock(state.memoryItems)
        val project = if (conversation.temporary) null else Projects.systemBlock(Projects.projectOf(conversation, state.projects))
        return OrbitInstructions.compose(personal, memory, conversation.systemPrompt, project)
    }

    /** Personal details, saved memory, project files and PC capabilities stay out of web-enabled turns. */
    private fun withInstructions(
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

    private fun askPcHintEnabled(state: ChatUiState): Boolean =
        AskPcProposals.hintEnabled(state.companion.isPaired, state.companion.health?.workEnabled)

    fun updateDraft(text: String) {
        if (_uiState.value.isDeletingLocalData) return
        _uiState.update { it.copy(draftText = text) }
    }

    /** Dictated words join the message box of the chat they were spoken in, open or not. */
    internal fun appendDictation(targetId: String?, heard: String) {
        _uiState.update { state ->
            when {
                targetId == null || state.isDeletingLocalData -> state
                targetId == state.activeConversationId ->
                    state.copy(draftText = VoiceInputPolicy.mergeIntoDraft(state.draftText, heard))
                state.conversations.none { it.id == targetId } -> state
                else -> state.withOpenEditChanged(targetId) { it.copy(text = VoiceInputPolicy.mergeIntoDraft(it.text, heard)) } ?: run {
                    val before = state.parkedDrafts[targetId] ?: ParkedChatDraft("", emptyList())
                    state.copy(parkedDrafts = state.parkedDrafts +
                        (targetId to before.copy(text = VoiceInputPolicy.mergeIntoDraft(before.text, heard))))
                }
            }
        }
    }

    internal fun stageFollowUp(choice: FollowUp): Boolean {
        val state = _uiState.value
        val draft = choice.draftFor(state) ?: return false
        return _uiState.compareAndSet(state, state.copy(draftText = draft))
    }

    /** Accept the share before the first screen can rotate, but apply it only after restoring history. */
    internal fun receiveShare(shared: SharedContent, read: suspend (Int) -> AttachmentImportResult) {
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
        }
    }

    /**
     * Receive the selection once, outside the Activity's lifetime. Keep only file references in
     * the draft; if the process dies, a fresh screen restores completed copies without reusing
     * an expired picker grant or sending a partial selection. Never retain an Activity in [read].
     */
    internal fun importPhotos(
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

    private fun publishPhotoImports() {
        val pending = photoImports.filterKeys { it.isActive }.values.toSet()
        _uiState.update { it.copy(importingPhotoChats = pending) }
    }

    private fun cancelPhotoImports(id: String?) {
        // Cancel queued jobs before releasing the lock. A slow provider can finish closing
        // in the background; Clear must release the composer immediately.
        photoImports.filterValues { it == id }.keys.toList().asReversed().forEach { it.cancel() }
        publishPhotoImports()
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

    /** Imported text is merged into the originating draft, never whichever chat happens to be open. */
    fun appendImportedText(targetId: String?, text: String, intoDraft: Boolean = false): Boolean {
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

    fun clearStagedAttachments() {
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

    fun reportAttachmentImportFailure(reason: String) {
        if (reason.isBlank()) return
        _uiState.update { state ->
            state.copy(preflightWarnings = (state.preflightWarnings + reason).distinct())
        }
    }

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

    fun selectConversation(conversationId: String) {
        if (_uiState.value.conversations.none { it.id == conversationId }) return
        discardTemporaryChat(keepId = conversationId)
        _uiState.update {
            it.withDraftSwappedTo(conversationId)
                .copy(activeConversationId = conversationId, preflightWarnings = emptyList())
        }
        restoreChatConnection()
    }

    /** Switching chats restores only a trusted, device-local target, and resolves its own credentials. */
    private fun restoreChatConnection() {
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
    fun keepCurrentConnection() {
        val state = _uiState.value
        if (!state.isSending && (state.unavailableConnection != null || state.needsConnectionChoice)) rememberChatConnection(state.relayConfig)
    }

    /** Save a selection on the current chat only. Temporary chats remain in memory. */
    private fun rememberChatConnection(config: RelayConfig) {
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

    /** Drops the edit in the message box. Leaving the chat or the app keeps it instead. */
    fun cancelEditing() {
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
    fun showVersion(messageId: String, target: Int) {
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
    fun openSearchResult(conversationId: String, query: String) {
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
    internal fun setTemporaryProfile(chatId: String, include: Boolean) {
        _uiState.update { state ->
            if (state.activeConversationId != chatId || !state.isTemporaryChat || state.isLoading ||
                state.isSending || state.isDeletingLocalData || include == (state.temporaryProfileGrant != null) ||
                (include && (state.personal.isEmpty || state.relayConfig.webSearchEnabled))
            ) state else state.copy(temporaryProfileGrant = if (include) UUID.randomUUID().toString() else null)
        }
    }

    /** A temporary chat starts without a profile and is discarded on leaving. It never uses saved memory. */
    fun startTemporaryChat() {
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

    /** The saved chat that was open when the temporary one started, so turning it off goes back there. */
    private var chatBeforeTemporary: String? = null

    /** Ends the temporary chat (discarding it) and returns to the chat that was open before, or a new one. */
    fun leaveTemporaryChat() {
        if (!_uiState.value.isTemporaryChat) return
        val back = chatBeforeTemporary?.takeIf { id -> _uiState.value.savedConversations.any { it.id == id } }
        chatBeforeTemporary = null
        if (back != null) selectConversation(back) else createNewConversation()
    }

    /**
     * Drops the temporary chat unless it is [keepId]: stops its reply if one is on the way and deletes files only it
     * used. There is nothing to unsave, since it was never written.
     */
    private fun discardTemporaryChat(keepId: String? = null) {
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

    fun createNewConversation() = startConversation(projectId = null)

    /** A new chat inside a project, so the project's instructions and files apply from its first message. */
    fun newChatInProject(projectId: String) {
        if (_uiState.value.projects.none { it.id == projectId }) return
        startConversation(projectId)
    }

    private fun startConversation(projectId: String?): Job {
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
    private suspend fun openNewChat(chat: Conversation) {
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
    fun branchFrom(messageId: String) {
        // A branch would be a saved copy of a chat that promised not to be saved.
        if (_uiState.value.isSending || _uiState.value.isTemporaryChat) return
        dismissPhotoJob()
        val requestedId = _uiState.value.activeConversationId
        launchHistoryChange {
            val current = _uiState.value
            if (current.isDeletingLocalData || current.isSending || current.isTemporaryChat ||
                current.activeConversationId != requestedId) return@launchHistoryChange
            val source = current.activeConversation ?: return@launchHistoryChange
            val branch = com.hydrogen.ai.model.ConversationBranch.branchAt(
                source, messageId, UUID.randomUUID().toString(), clock()
            ) { UUID.randomUUID().toString() } ?: return@launchHistoryChange
            openNewChat(branch)
        }
    }

    private var restoringBackup = false
    internal val backupExport: ChatBackupExport =
        ChatBackupExport({ _uiState.value }, { restoringBackup || historyImport.active }, clock)

    internal val historyImport = ChatHistoryImport(viewModelScope, ::historyForImport, clock, ::saveImportedChats)

    private fun historyForImport(): List<Conversation>? {
        val state = _uiState.value
        return if (savingHistory != 0 || restoringBackup || backupExport.active || state.isLoading ||
            state.isDeletingLocalData || state.isSending) null else state.conversations
    }

    /** The saved chats for an online backup, or null while they are changing. */
    internal fun chatsForBackup(): List<Conversation>? = if (historyImport.active) null else historyForImport()

    private suspend fun saveImportedChats(batch: ChatHistoryImport.Batch): Boolean = historySaveLock.withLock {
        if (historyForImport() !== batch.before) return@withLock false
        if (!persistConversations(batch.merged) || _uiState.value.isDeletingLocalData) return@withLock false
        // A new send can already be visible while its write waits behind the import.
        _uiState.update { live ->
            val updated = if (live.conversations === batch.before) batch.merged
                else ChatBackupCodec.merge(live.conversations, batch.additions).conversations
            live.copy(conversations = updated)
        }
        batch.additions.forEach { discardedDraftIds.remove(it.id) }
        true
    }

    /** The chats as sync with a paired PC sees them. It waits while a chat is being answered or edited. */
    internal val syncChats = object : com.hydrogen.ai.desktop.SyncChats {
        override fun all(): List<Conversation>? = _uiState.value
            .takeUnless { it.isLoading || it.isDeletingLocalData || conversationStore.lastLoadProblem() != null }?.conversations

        override fun busy(chat: String): Boolean {
            val state = _uiState.value
            return activeSendTarget?.first == chat || restoringBackup || historyImport.active ||
                (state.editingMessageId != null && state.activeConversationId == chat)
        }

        override suspend fun save(seen: Conversation?, next: Conversation): Boolean = historySaveLock.withLock {
            fun current() = all() != null && !busy(next.id) && _uiState.value.conversations.firstOrNull { it.id == next.id } === seen
            if (!current() || !persistConversations(upsertConversation(_uiState.value.conversations, next))) return@withLock false
            if (!current()) {
                // A new message was sent during the write. Its own save puts the live chat back.
                persistConversations(_uiState.value.conversations)
                return@withLock false
            }
            discardedDraftIds.remove(next.id)
            _uiState.update { it.copy(conversations = upsertConversation(it.conversations, next)) }
            true
        }
    }

    /** Every saved chat as one readable Markdown file (newest first); empty when there is nothing to export. */
    fun exportAllMarkdown(): String =
        com.hydrogen.ai.model.ConversationMarkdownExporter.exportAll(_uiState.value.savedConversations)

    /** The picker has returned a document. Read, validate and merge against a fixed history off the UI thread. */
    internal fun importBackup(
        open: () -> InputStream?,
        review: suspend (RestorePreview) -> RestoreChoice? = ::askBeforeRestore,
        onResult: (String) -> Unit
    ): Job = viewModelScope.launch {
        val before = _uiState.value
        if (restoringBackup || backupExport.active || historyImport.active ||
            before.isLoading || before.isDeletingLocalData || before.isSending) {
            onResult("Wait for your chats to finish updating, then restore again.")
            return@launch
        }
        restoringBackup = true
        try {
            restoreBackup(before.conversations, open, review)?.let(onResult)
        } finally {
            restoringBackup = false
        }
    }

    private val _restoreReview = MutableStateFlow<RestoreReview?>(null)
    internal val restoreReview: StateFlow<RestoreReview?> = _restoreReview.asStateFlow()

    private suspend fun askBeforeRestore(preview: RestorePreview): RestoreChoice? {
        val question = RestoreReview(preview)
        _restoreReview.value = question
        return try {
            question.answer.await()
        } finally {
            _restoreReview.value = null
        }
    }

    /** Null when the person looked at the preview and chose not to restore. */
    private suspend fun restoreBackup(
        existing: List<Conversation>,
        open: () -> InputStream?,
        review: suspend (RestorePreview) -> RestoreChoice?
    ): String? {
        val readError = "Couldn’t read the backup. Choose a different file."
        val changed = "Your chats changed. Check your history before restoring again."
        fun stillCurrent(): Boolean {
            val current = _uiState.value
            return !current.isDeletingLocalData && !current.isSending && current.conversations === existing
        }
        val (merged, fuller, preview) = try {
            val decoded = withContext(Dispatchers.IO) {
                when (val document = open()?.use(ChatBackupCodec::readText)) {
                    is ChatBackupCodec.ReadResult.Success -> ChatBackupCodec.decode(document.text)
                    is ChatBackupCodec.ReadResult.Failure -> ChatBackupCodec.DecodeResult.Failure(document.reason)
                    null -> ChatBackupCodec.DecodeResult.Failure(readError)
                }
            }
            when (decoded) {
                is ChatBackupCodec.DecodeResult.Failure -> return decoded.reason
                is ChatBackupCodec.DecodeResult.Success -> withContext(Dispatchers.Default) {
                    val merged = ChatBackupCodec.merge(existing, decoded.conversations)
                    val fuller = BackupCopies.find(merged.conversations, decoded.conversations,
                        existing.mapTo(HashSet()) { it.id })
                    Triple(merged, fuller, RestorePreview.of(existing, decoded, merged, fuller))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return readError
        } catch (_: OutOfMemoryError) {
            return "Not enough memory to restore. Close other apps and try again."
        }
        if (!stillCurrent()) return changed
        // With nothing to add, the preview says why. Restore is offered only when there is something to restore.
        val choice = review(preview) ?: return null
        val copies = choice.copySuffix?.let { suffix -> fuller.map { BackupCopies.copyOf(it, suffix, clock()) } }.orEmpty()
        if (merged.added == 0 && copies.isEmpty()) return null
        val restored = if (copies.isEmpty()) merged else ChatBackupCodec.merge(merged.conversations, copies)
        historySaveLock.withLock {
            if (!stillCurrent()) return changed
            if (!persistConversations(restored.conversations)) {
                return "Couldn’t save the restored chats. Check your storage and try again."
            }
            if (!stillCurrent()) return changed
            // A chat deleted earlier in this session can come back; its new draft must be saved again.
            val here = existing.mapTo(HashSet()) { it.id }
            restored.conversations.forEach { if (it.id !in here) discardedDraftIds.remove(it.id) }
            _uiState.update { it.copy(conversations = restored.conversations) }
        }
        val copied = when (copies.size) {
            0 -> ""
            1 -> "Added 1 copy from the backup."
            else -> "Added ${copies.size} copies from the backup."
        }
        if (merged.added == 0) return copied
        val count = if (merged.added == 1) "1 chat" else "${merged.added} chats"
        return "Restored $count." + (if (merged.skipped > 0) " ${merged.skipped} already on this phone." else "") +
            (if (copied.isEmpty()) "" else " $copied")
    }

    /** Renames a conversation locally; blank titles are ignored and list order is unchanged. */
    fun renameConversation(conversationId: String, newTitle: String) {
        val title = ConversationListTools.normalizeTitle(newTitle) ?: return
        launchHistoryChange {
            val current = _uiState.value
            if (current.conversations.none { it.id == conversationId }) return@launchHistoryChange
            val updated = current.conversations.map {
                if (it.id == conversationId) it.copy(title = title) else it
            }
            persistConversations(updated)
            _uiState.update { state ->
                state.copy(
                    conversations = state.conversations.map {
                        if (it.id == conversationId) it.copy(title = title) else it
                    }
                )
            }
        }
    }

    /** Sets or clears (blank) a chat's instructions; they apply to the next send or retry. */
    fun setSystemPrompt(conversationId: String, text: String) {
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
    fun togglePinned(conversationId: String) {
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

    // ---- Archive ----

    /**
     * Archives a chat (out of the list, still on this device, still found by search) or brings it back. Archiving
     * unpins it. Archiving the open chat moves you to a new one, like closing it. A temporary chat has nothing to keep.
     */
    fun setArchived(conversationId: String, archived: Boolean) {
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

    // ---- Projects (device-local; their instructions and files go only into the project's chats) ----

    /** Creates a project and returns its id, or null when the name is blank or there are already too many. */
    fun createProject(name: String, instructions: String = ""): String? {
        if (_uiState.value.panelProblems[SavedPanel.PROJECTS]?.read == true) return null
        val cleanName = Projects.normalizeName(name) ?: return null
        if (_uiState.value.projects.size >= Projects.MAX_PROJECTS) return null
        val now = clock()
        val project = Project(
            id = UUID.randomUUID().toString(),
            name = cleanName,
            instructions = Projects.cleanInstructions(instructions),
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
        _uiState.update { it.copy(projects = listOf(project) + it.projects) }
        savePanel(SavedPanel.PROJECTS)
        return project.id
    }

    /** Renames a project and sets its instructions. A blank name keeps the old one. */
    fun updateProject(projectId: String, name: String, instructions: String) {
        val now = clock()
        _uiState.update { state ->
            state.copy(projects = state.projects.map { p ->
                if (p.id != projectId) p else p.copy(
                    name = Projects.normalizeName(name) ?: p.name,
                    instructions = Projects.cleanInstructions(instructions),
                    updatedAtEpochMs = now
                )
            })
        }
        savePanel(SavedPanel.PROJECTS)
    }

    /** Adds a file's text to a project. False when the project is full ([Projects.MAX_FILES]) or the text is blank. */
    fun addProjectFile(projectId: String, name: String, text: String, truncated: Boolean): Boolean {
        val now = clock()
        val file = ProjectFile(id = UUID.randomUUID().toString(), name = name, text = text, addedAtEpochMs = now, truncated = truncated)
        var added = false
        _uiState.update { state ->
            // update() may run this more than once; only the last run counts.
            added = false
            state.copy(projects = state.projects.map { p ->
                if (p.id != projectId) p else Projects.withFile(p, file, now)?.also { added = true } ?: p
            })
        }
        if (added) savePanel(SavedPanel.PROJECTS)
        return added
    }

    fun moveProjectFile(projectId: String, fileId: String, move: ProjectFileMove) {
        val now = clock()
        var moved = false
        _uiState.update { state ->
            moved = false
            if (state.isLoading || state.isDeletingLocalData || state.panelProblems[SavedPanel.PROJECTS] != null) {
                return@update state
            }
            val index = state.projects.indexOfFirst { it.id == projectId }
            if (index < 0) return@update state
            val project = state.projects[index]
            val updated = Projects.moveFile(project, fileId, move, now)
            if (updated === project) return@update state
            moved = true
            state.copy(projects = state.projects.toMutableList().apply { set(index, updated) })
        }
        if (moved) savePanel(SavedPanel.PROJECTS)
    }

    fun removeProjectFile(projectId: String, fileId: String) {
        val now = clock()
        _uiState.update { state ->
            state.copy(projects = state.projects.map { p ->
                if (p.id != projectId || p.files.none { it.id == fileId }) p
                else p.copy(files = p.files.filterNot { it.id == fileId }, updatedAtEpochMs = now)
            })
        }
        savePanel(SavedPanel.PROJECTS)
    }

    /** Deletes a project. Its chats are kept and go back to the main list, without the project's instructions. */
    fun deleteProject(projectId: String) {
        if (_uiState.value.projects.none { it.id == projectId }) return
        val release: (Conversation) -> Conversation = { if (it.projectId == projectId) it.copy(projectId = null) else it }
        _uiState.update { state -> state.copy(projects = state.projects.filterNot { it.id == projectId }) }
        savePanel(SavedPanel.PROJECTS)
        launchHistoryChange {
            persistConversations(_uiState.value.conversations.map(release))
            _uiState.update { state -> state.copy(conversations = state.conversations.map(release)) }
        }
    }

    /** Moves a chat into a project, or out of one with null. Temporary chats stay out of projects. */
    fun moveToProject(conversationId: String, projectId: String?) {
        val state = _uiState.value
        val target = state.conversations.firstOrNull { it.id == conversationId } ?: return
        if (target.temporary || target.projectId == projectId) return
        if (projectId != null && state.projects.none { it.id == projectId }) return
        val move: (Conversation) -> Conversation = { if (it.id == conversationId) it.copy(projectId = projectId) else it }
        launchHistoryChange {
            val live = _uiState.value
            if (live.conversations.none { it.id == conversationId && !it.temporary } ||
                (projectId != null && live.projects.none { it.id == projectId })) return@launchHistoryChange
            if (!persistConversations(_uiState.value.conversations.map(move))) return@launchHistoryChange
            val name = projectId?.let { id -> _uiState.value.projects.firstOrNull { it.id == id }?.name }
            _uiState.update { s ->
                s.copy(
                    conversations = s.conversations.map(move),
                    notice = if (name != null) "Moved to $name." else "Removed from the project."
                )
            }
        }
    }

    /** Serialize snapshot creation through publication, not just the disk writes. */
    private fun launchHistoryChange(change: suspend () -> Unit) = viewModelScope.launch {
        historySaveLock.withLock {
            if (!_uiState.value.isDeletingLocalData) change()
        }
    }

    fun deleteConversation(conversationId: String) {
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

    fun setWebSearch(enabled: Boolean) {
        val state = _uiState.value
        if (state.isSending || state.isDeletingLocalData || (enabled && WebSearch.supportedBy(state.relayConfig) == null)) return
        val updated = state.relayConfig.copy(webSearchEnabled = enabled)
        configStore.saveConfig(updated)
        _uiState.update { it.copy(relayConfig = updated) }
        // Search isn't a choice of service, so a chat still waiting for that choice keeps waiting.
        if (!state.needsConnectionChoice) rememberChatConnection(updated)
    }

    fun setReasoningMode(mode: com.hydrogen.ai.model.ReasoningMode) {
        if (_uiState.value.isSending) return
        val config = _uiState.value.relayConfig
        if (mode !in reasoningOptions(config.route, config.effectiveBaseUrl, config.modelId, config.openRouterReasoningModels)) return
        val updated = config.copy(reasoningMode = mode)
        configStore.saveConfig(updated)
        _uiState.update { it.copy(relayConfig = updated) }
        if (!_uiState.value.needsConnectionChoice) rememberChatConnection(updated)
    }

    fun saveRelaySettings(
        route: ProviderRoute,
        baseUrl: String,
        modelId: String,
        token: String?,
        maxContextTokens: Int,
        maxImages: Int,
        streamingEnabled: Boolean,
        rememberTokenInKeystore: Boolean,
        webSearchEnabled: Boolean,
        /** Null keeps the saved backup keys; a list replaces them. */
        backupTokens: List<String>? = null,
        reasoningMode: com.hydrogen.ai.model.ReasoningMode = _uiState.value.relayConfig.reasoningMode,
        discoveredReasoningModels: Set<String>? = null,
        /** Only the OpenAI-compatible route uses it; other routes always store Chat Completions. */
        openAiProtocol: com.hydrogen.ai.model.OpenAiProtocol = _uiState.value.relayConfig.openAiProtocol
    ) {
        val defaultModel = when (route) {
            ProviderRoute.GEMINI_HYDROGEN_RELAY -> HydrogenDefaults.PRIMARY_MODEL_ID
            ProviderRoute.GOOGLE_AI_STUDIO_DIRECT -> HydrogenDefaults.GOOGLE_AI_STUDIO_DEFAULT_MODEL
            ProviderRoute.ANTHROPIC_MESSAGES -> "claude-opus-5-5"
            ProviderRoute.LOCAL_OFFLINE -> HydrogenDefaults.PRIMARY_MODEL_ID
        }
        val previous = _uiState.value.relayConfig
        // Keys are looked up by service/origin; switching retains each provider's own key.
        val draft = previous.copy(
            route = route,
            baseUrl = when (route) {
                ProviderRoute.GEMINI_HYDROGEN_RELAY -> ProviderPresets.normalizeBaseUrl(baseUrl)
                ProviderRoute.GOOGLE_AI_STUDIO_DIRECT -> HydrogenDefaults.GOOGLE_AI_STUDIO_BASE_URL
                ProviderRoute.ANTHROPIC_MESSAGES -> baseUrl.trim().trimEnd('/').ifEmpty { HydrogenDefaults.ANTHROPIC_BASE_URL }
                ProviderRoute.LOCAL_OFFLINE -> ""
            },
            modelId = modelId.trim().ifBlank { defaultModel },
            maxContextTokensBudget = maxContextTokens.coerceAtLeast(HydrogenDefaults.MIN_CONTEXT_BUDGET_TOKENS),
            maxImagesPerRequest = maxImages.coerceIn(0, com.hydrogen.ai.model.ImageLimits.MAX_SETTING),
            streamingEnabled = streamingEnabled,
            rememberTokenInKeystore = rememberTokenInKeystore,
            webSearchEnabled = webSearchEnabled,
            reasoningMode = reasoningMode,
            openAiProtocol = if (route == ProviderRoute.GEMINI_HYDROGEN_RELAY) {
                openAiProtocol
            } else {
                com.hydrogen.ai.model.OpenAiProtocol.CHAT_COMPLETIONS
            }
        )
        val scoped = draft.copy(
            webSearchEnabled = WebSearch.enabled(draft),
            openRouterReasoningModels = if (draft.route == previous.route && draft.effectiveBaseUrl == previous.effectiveBaseUrl)
                draft.openRouterReasoningModels else emptySet()
        )
        val cleaned = normalizeReasoning(
            if (discoveredReasoningModels != null && com.hydrogen.ai.model.ReasoningPolicy.isOpenRouter(scoped.effectiveBaseUrl))
                scoped.copy(openRouterReasoningModels = discoveredReasoningModels)
            else scoped
        )
        val sameConnection = cleaned.route == previous.route && cleaned.effectiveBaseUrl == previous.effectiveBaseUrl && token == null
        if (!sameConnection) modelListGeneration++
        val compositeStore = credentialStore as? CompositeRelayCredentialStore
        compositeStore?.persistEnabled = rememberTokenInKeystore
        if (!rememberTokenInKeystore) {
            credentialStore.clearPersistedTokens()
        }
        configStore.saveConfig(cleaned)
        // A paste may hold several keys: the first becomes the main key and the rest are added as backup keys.
        val pastedKeys = token?.let { ProviderPresets.splitPastedKeys(it) }.orEmpty()
        if (token != null) credentialStore.setToken(cleaned, pastedKeys.firstOrNull() ?: token.trim())
        val selectedToken = credentialStore.getToken(cleaned)
        val hasToken = !selectedToken.isNullOrBlank()
        val extraKeys = pastedKeys.drop(1)
        val newBackups = when {
            backupTokens != null -> backupTokens + extraKeys
            extraKeys.isNotEmpty() -> credentialStore.getBackupTokens(cleaned) + extraKeys
            else -> null
        }
        if (newBackups != null) {
            credentialStore.setBackupTokens(cleaned, cleanBackupTokens(newBackups, selectedToken))
        }
        _uiState.update {
            it.copy(
                relayConfig = cleaned,
                photoJobPrompt = null,
                modelList = if (!sameConnection)
                    ModelListUiState() else it.modelList,
                hasToken = hasToken,
                maskedTokenLabel = maskSecretToken(selectedToken),
                backupKeyLabels = backupLabels(cleaned),
                backupKeysEnabled = credentialStore.backupKeysEnabled(cleaned),
                capabilities = cleaned.capabilities(),
                // Text and streaming checks are only known for the API format that answered them.
                readiness = if (sameConnection && cleaned.modelId == previous.modelId && hasToken == it.hasToken &&
                    cleaned.openAiProtocol == previous.openAiProtocol) it.readiness
                    else buildBaselineReadiness(cleaned, hasToken, computeWorkMode(it.companion)),
                notice = if (extraKeys.isEmpty()) it.notice
                else "Saved the first key as your main key and kept the others as backup keys " +
                    "(${backupLabels(cleaned).size} now). Turn on Use backup keys to try them when the main key stops working."
            )
        }
        rememberChatConnection(cleaned)
    }

    /**
     * Adds backup keys for the active service. A paste may hold several keys, one per line. It needs a saved main
     * key, and repeats are ignored.
     */
    fun addBackupKey(key: String) {
        val config = _uiState.value.relayConfig
        val main = credentialStore.getToken(config)
        val pasted = ProviderPresets.splitPastedKeys(key)
        if (main.isNullOrBlank() || pasted.isEmpty()) return
        credentialStore.setBackupTokens(config, cleanBackupTokens(credentialStore.getBackupTokens(config) + pasted, main))
        _uiState.update { it.copy(backupKeyLabels = backupLabels(config), backupKeysEnabled = credentialStore.backupKeysEnabled(config)) }
    }

    /** Turns backup keys on or off for the active service. Off by default, so a new key is never tried unasked. */
    fun setBackupKeysEnabled(enabled: Boolean) {
        val config = _uiState.value.relayConfig
        credentialStore.setBackupKeysEnabled(config, enabled)
        _uiState.update { it.copy(backupKeysEnabled = credentialStore.backupKeysEnabled(config)) }
    }

    fun removeBackupKey(index: Int) {
        val config = _uiState.value.relayConfig
        val current = credentialStore.getBackupTokens(config)
        if (index !in current.indices) return
        credentialStore.setBackupTokens(config, current.filterIndexed { i, _ -> i != index })
        _uiState.update { it.copy(backupKeyLabels = backupLabels(config), backupKeysEnabled = credentialStore.backupKeysEnabled(config)) }
    }

    /** Remove only the active service's key, leaving other providers and their credentials untouched. */
    fun deleteActiveProviderCredential() {
        val config = _uiState.value.relayConfig
        credentialStore.setToken(config, null)
        credentialStore.setBackupTokens(config, emptyList())
        credentialStore.setBackupKeysEnabled(config, false)
        _uiState.update {
            it.copy(
                hasToken = false,
                maskedTokenLabel = maskSecretToken(null),
                backupKeyLabels = emptyList(),
                backupKeysEnabled = false,
                readiness = buildBaselineReadiness(config, false, computeWorkMode(it.companion))
            )
        }
    }

    /**
     * Removes the key and backup keys saved for one service the owner deleted from the model menu. Keys for every
     * other service stay. The active service is never touched here; the menu switches away from it first.
     */
    fun deleteProviderCredential(route: ProviderRoute, url: String) {
        val target = providerDraft(route, url)
        val binding = CredentialBinding.forConfig(target) ?: return
        if (binding == CredentialBinding.forConfig(_uiState.value.relayConfig)) return
        credentialStore.setToken(target, null)
        credentialStore.setBackupTokens(target, emptyList())
        credentialStore.setBackupKeysEnabled(target, false)
    }

    /** Discovery never changes the active chat connection or saves the pasted key. */
    private fun providerDraft(route: ProviderRoute, url: String, model: String = ""): RelayConfig =
        _uiState.value.relayConfig.copy(route = route, baseUrl = url, modelId = model)

    fun savedDraftKeyLabel(route: ProviderRoute, url: String): String? =
        credentialStore.getToken(providerDraft(route, url))?.takeIf { it.isNotBlank() }?.let(::maskSecretToken)

    suspend fun browseDraftModels(route: ProviderRoute, url: String, model: String, pasted: String?): ModelListUiState {
        val config = providerDraft(route, url, model)
        val token = pasted?.let { ProviderPresets.splitPastedKeys(it).firstOrNull() }
            ?: credentialStore.getToken(config)
        return loadCatalog(url) { backend.listModels(config, token) }
    }

    private var modelListGeneration = 0L

    fun loadModelList() {
        val state = _uiState.value
        if (state.modelList.isLoading) return
        val config = state.relayConfig
        val generation = ++modelListGeneration
        val token = credentialStore.getToken(config)
        _uiState.update { it.copy(modelList = ModelListUiState(isLoading = true, baseUrl = config.baseUrl)) }
        viewModelScope.launch {
            val listed = loadCatalog(config.baseUrl) { backend.listModels(config, token) }
            if (generation != modelListGeneration) return@launch
            val current = _uiState.value.relayConfig
            if (current.route != config.route || current.effectiveBaseUrl != config.effectiveBaseUrl ||
                credentialStore.getToken(config) != token) {
                _uiState.update { it.copy(modelList = ModelListUiState()) }
                return@launch
            }
            val catalog = listed.reasoningModelIds
            val updated = if (catalog != null && com.hydrogen.ai.model.ReasoningPolicy.isOpenRouter(current.effectiveBaseUrl))
                normalizeReasoning(current.copy(openRouterReasoningModels = catalog)) else current
            if (updated != current) configStore.saveConfig(updated)
            _uiState.update { it.copy(modelList = listed, relayConfig = updated) }
        }
    }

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

    private fun invalidateCompanionConnection() {
        companionSessionEpoch++
        companionConnectionJob?.cancel()
        companionConnectionJob = null
    }

    /** Dismissing the sheet stops an unfinished connection, without revoking an established session. */
    fun cancelCompanionConnection() {
        val current = _uiState.value.companion
        if (!current.isCheckingHealth && !current.isPairing) return
        invalidateCompanionConnection()
        _uiState.update { it.copy(companion = it.companion.copy(isCheckingHealth = false, isPairing = false)) }
    }

    fun checkCompanionHealth(baseUrl: String, deviceName: String) {
        val current = _uiState.value.companion
        if (_uiState.value.isDeletingLocalData || current.isCheckingHealth || current.isPairing || current.isRevoking) return
        val epoch = ++companionSessionEpoch
        val normalizedConfig = normalizeCompanionConfig(baseUrl, deviceName)
        companionSessionStore.saveConfig(normalizedConfig)
        beginCompanionConnection(normalizedConfig, pairing = false)
        companionConnectionJob = viewModelScope.launch {
            val result = companionClient.checkHealth(normalizedConfig.baseUrl)
            if (!companionOperationCurrent(epoch)) return@launch
            when (result) {
                is CompanionResult.Success -> {
                    val h = result.value
                    _uiState.update {
                        val staleLocalSession = it.companion.session != null &&
                            h.status.equals("unpaired", ignoreCase = true)
                        val updatedCompanion = it.companion.copy(
                            isCheckingHealth = false,
                            health = h,
                            statusMessage = if (staleLocalSession) {
                                null
                            } else {
                                // The status card describes the PC in plain words; this only confirms the tap.
                                "Connection checked."
                            },
                            errorMessage = if (staleLocalSession) {
                                "This phone is unpaired on your PC. Choose Pair again to use a new code."
                            } else {
                                null
                            }
                        )
                        it.copy(
                            companion = updatedCompanion,
                            readiness = it.readiness.copy(workMode = computeWorkMode(updatedCompanion))
                        )
                    }
                }
                is CompanionResult.Failure -> {
                    _uiState.update {
                        val updatedCompanion = it.companion.copy(
                            isCheckingHealth = false,
                            errorMessage = result.userMessage
                        )
                        it.copy(
                            companion = updatedCompanion,
                            readiness = it.readiness.copy(workMode = computeWorkMode(updatedCompanion))
                        )
                    }
                }
            }
        }
    }

    private fun beginCompanionConnection(config: CompanionConfig, pairing: Boolean) {
        // Drop old capabilities, not a refusal on the saved link. A failed or cancelled
        // replacement is not evidence that the previous PC has turned file access back on.
        _uiState.update {
            val prior = it.companion
            val connecting = prior.copy(
                config = config,
                health = prior.health?.takeIf {
                    prior.isPaired && !prior.allowFileRequests && (pairing || config.baseUrl == prior.session?.baseUrl)
                },
                isCheckingHealth = !pairing,
                isPairing = pairing,
                statusMessage = null,
                errorMessage = null
            )
            it.copy(
                companion = connecting,
                readiness = it.readiness.copy(workMode = computeWorkMode(connecting))
            )
        }
    }

    fun pairWithCompanion(
        baseUrl: String,
        deviceName: String,
        pairingId: String,
        pairingCode: String
    ) {
        val current = _uiState.value.companion
        if (_uiState.value.isDeletingLocalData || current.isCheckingHealth || current.isPairing ||
            current.isRevoking || current.isWorkBusy) return
        val epoch = ++companionSessionEpoch
        val parsedChallenge = CompanionPairingInputParser.normalize(pairingId, pairingCode)
        val normalizedConfig = normalizeCompanionConfig(baseUrl, deviceName)
        // During replacement the saved address belongs to the old link until the new proof is verified
        // and saved. A failed or cancelled attempt must not redirect its next health check.
        if (!current.isPaired) companionSessionStore.saveConfig(normalizedConfig)
        beginCompanionConnection(if (current.isPaired) current.config else normalizedConfig, pairing = true)
        companionConnectionJob = viewModelScope.launch {
            val result = companionClient.pairDevice(
                baseUrl = normalizedConfig.baseUrl,
                deviceName = normalizedConfig.deviceName,
                pairingId = parsedChallenge.pairingId,
                pairingCode = parsedChallenge.pairingCode
            )
            if (!companionOperationCurrent(epoch)) {
                (result as? CompanionResult.Success)?.value?.sessionKeyBytes?.fill(0)
                return@launch
            }
            when (result) {
                is CompanionResult.Success -> {
                    val session = result.value
                    val accepted = try {
                        companionSessionStore.replaceSession(session) {
                            if (!companionOperationCurrent(epoch)) return@replaceSession false
                            publishFilePairing(current, session)
                            true
                        }
                    } catch (cancelled: CancellationException) {
                        session.sessionKeyBytes.fill(0)
                        throw cancelled
                    } catch (_: Exception) {
                        if (companionOperationCurrent(epoch)) {
                            _uiState.update { it.copy(companion = it.companion.copy(
                                isPairing = false,
                                errorMessage = "Couldn't save the PC pairing. Try pairing again."
                            )) }
                        }
                        false
                    }
                    if (!accepted) {
                        session.sessionKeyBytes.fill(0)
                        return@launch
                    }
                    val refreshedHealth = (companionClient.checkHealth(normalizedConfig.baseUrl) as? CompanionResult.Success)?.value
                    if (!companionOperationCurrent(epoch)) return@launch
                    _uiState.update {
                        val refreshed = it.companion.copy(isCheckingHealth = false, health = refreshedHealth)
                        it.copy(companion = refreshed, readiness = it.readiness.copy(workMode = computeWorkMode(refreshed)))
                    }
                }
                is CompanionResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            companion = it.companion.copy(
                                isPairing = false,
                                errorMessage = result.userMessage
                            )
                        )
                    }
                }
            }
        }
    }

    private fun publishFilePairing(current: CompanionUiState, session: CompanionSession) {
        // An approval, file result or chat button from the previous PC cannot follow the new link.
        // Closing during the optional health check keeps the newly committed session.
        cancelCompanionPollingJobs()
        current.session?.sessionKeyBytes?.takeUnless { it === session.sessionKeyBytes }?.fill(0)
        _uiState.update {
            val updatedCompanion = CompanionUiState(
                config = normalizeCompanionConfig(session.baseUrl, session.deviceName),
                isCheckingHealth = true,
                session = session,
                statusMessage = "PC files paired."
            )
            it.copy(
                companion = updatedCompanion,
                readiness = it.readiness.copy(workMode = computeWorkMode(updatedCompanion))
            )
        }
    }

    fun revokeCompanionPairing() {
        val current = _uiState.value.companion
        val session = current.session ?: return
        if (_uiState.value.isDeletingLocalData || current.isCheckingHealth || current.isPairing || current.isRevoking) return
        val epoch = ++companionSessionEpoch
        cancelCompanionPollingJobs()
        _uiState.update {
            it.copy(
                companion = it.companion.copy(
                    isRevoking = true,
                    isPollingApproval = false,
                    isRunningWorkTask = false,
                    statusMessage = null,
                    errorMessage = null
                )
            )
        }
        viewModelScope.launch {
            val result = companionClient.revokePairing(session)
            if (!companionOperationCurrent(epoch)) return@launch
            when (result) {
                is CompanionResult.Success -> {
                    companionSessionStore.clearSession()
                    val refreshedHealth = (companionClient.checkHealth(session.baseUrl) as? CompanionResult.Success)?.value
                    if (!companionOperationCurrent(epoch)) return@launch
                    _uiState.update {
                        val updatedCompanion = it.companion.copy(
                            isRevoking = false,
                            session = null,
                            health = refreshedHealth ?: it.companion.health,
                            activeApproval = null,
                            activeApprovalTargetPath = "",
                            pendingWorkOffsetBytes = null,
                            activeTask = null,
                            statusMessage = "PC files removed from this phone.",
                            errorMessage = null
                        )
                        it.copy(
                            companion = updatedCompanion,
                            readiness = it.readiness.copy(workMode = computeWorkMode(updatedCompanion))
                        )
                    }
                }
                is CompanionResult.Failure -> {
                    if (result.httpStatus == 401) {
                        companionSessionStore.clearSession()
                        _uiState.update {
                            val updatedCompanion = it.companion.copy(
                                isRevoking = false,
                                session = null,
                                activeApproval = null,
                                activeApprovalTargetPath = "",
                                pendingWorkOffsetBytes = null,
                                activeTask = null,
                                statusMessage = "Already unpaired on your PC; cleared on this phone.",
                                errorMessage = null
                            )
                            it.copy(
                                companion = updatedCompanion,
                                readiness = it.readiness.copy(workMode = computeWorkMode(updatedCompanion))
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                companion = it.companion.copy(
                                    isRevoking = false,
                                    errorMessage = result.userMessage
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    fun clearLocalCompanionSession() {
        invalidateCompanionConnection()
        cancelCompanionPollingJobs()
        companionSessionStore.clearSession()
        clearLocalCompanionState()
    }

    private fun clearLocalCompanionState(resetConfig: Boolean = false) {
        _uiState.update {
            val updatedCompanion = it.companion.copy(
                config = if (resetConfig) CompanionConfig() else it.companion.config,
                filePairingRejected = false,
                session = null,
                health = null,
                isCheckingHealth = false,
                isPairing = false,
                isRevoking = false,
                isPollingApproval = false,
                isRunningWorkTask = false,
                isCancellingWorkTask = false,
                activeApproval = null,
                activeApprovalTargetPath = "",
                pendingWorkOffsetBytes = null,
                activeTask = null,
                statusMessage = "PC files cleared on this phone.",
                errorMessage = null
            )
            it.copy(
                companion = updatedCompanion,
                readiness = it.readiness.copy(workMode = computeWorkMode(updatedCompanion))
            )
        }
    }

    fun stageCompanionWorkTarget(
        actionType: WorkActionType,
        targetPath: String,
        offsetBytes: Int? = null
    ) {
        val cleanPath = targetPath.trim()
        val safeOffset = offsetBytes?.takeIf { it > 0 && actionType == WorkActionType.READ_FILE_PREVIEW }
        // A live (PENDING/APPROVED) approval is what the Windows owner sees/grants for the exact action+path it
        // was requested with. Staging a different action or path (e.g. editing the path, then Reset Offset)
        // must detach it; otherwise the card shows it as approved for the new path and Run would pair the old
        // approvalId with a target the owner never saw. Changing only the byte offset keeps the approval.
        val before = _uiState.value.companion
        val detachedApproval = before.activeApproval?.takeIf { approval ->
            (approval.status == "PENDING" || approval.status == "APPROVED") &&
                (actionType != before.activeApprovalAction || cleanPath != before.activeApprovalTargetPath)
        }
        if (detachedApproval != null) {
            // Cancel any wait/check-once for it so a late response cannot re-attach it to the new target.
            approvalPollJob?.cancel()
            approvalPollJob = null
        }
        _uiState.update { state ->
            val current = state.companion
            val hint = if (safeOffset != null) {
                "Staged next chunk for $cleanPath from byte $safeOffset. Request PC approval to read it."
            } else {
                "Staged ${actionType.displayName} for '$cleanPath'. Request PC approval when ready."
            }
            val detachNote = detachedApproval?.let {
                " Approval ${it.approvalId} (${it.status}) was for a different target and no longer applies."
            }.orEmpty()
            state.copy(
                companion = current.copy(
                    isPollingApproval = if (detachedApproval != null) false else current.isPollingApproval,
                    activeApproval = if (detachedApproval != null) null else current.activeApproval,
                    activeApprovalAction = actionType,
                    activeApprovalTargetPath = cleanPath,
                    pendingWorkOffsetBytes = safeOffset,
                    statusMessage = hint + detachNote,
                    errorMessage = null
                )
            )
        }
    }

    fun clearCompanionWorkState() {
        cancelCompanionPollingJobs()
        _uiState.update { state ->
            state.copy(
                companion = state.companion.copy(
                    isPollingApproval = false,
                    isRunningWorkTask = false,
                    isCancellingWorkTask = false,
                    activeApproval = null,
                    pendingWorkOffsetBytes = null,
                    activeTask = null,
                    statusMessage = "Cleared active PC Work approval/result.",
                    errorMessage = null
                )
            )
        }
    }

    fun insertCompanionResultIntoDraft(): Boolean {
        val task = _uiState.value.companion.activeTask ?: return false
        val formatted = CompanionPathHelper.formatWorkResultForDraft(task) ?: run {
            _uiState.update { state ->
                state.copy(
                    companion = state.companion.copy(
                        errorMessage = "Only completed directory listings or UTF-8 text previews can be inserted into chat."
                    )
                )
            }
            return false
        }
        _uiState.update { state ->
            val nextDraft = if (state.draftText.isBlank()) {
                formatted
            } else {
                state.draftText.trimEnd() + "\n\n" + formatted
            }
            state.copy(
                draftText = nextDraft,
                companion = state.companion.copy(
                    statusMessage = "Inserted PC Work result into chat draft.",
                    errorMessage = null
                )
            )
        }
        return true
    }

    fun requestCompanionApproval(
        actionType: WorkActionType,
        targetPath: String,
        summary: String,
        autoWait: Boolean = false
    ) {
        val current = _uiState.value.companion
        val session = current.session ?: return
        if (!current.allowFileRequests || current.isCheckingHealth) return
        if (current.isPairing || current.isRevoking || current.isRequestingApproval || current.isRunningWorkTask) return
        val cleanPath = targetPath.trim()
        if (cleanPath.isEmpty()) {
            _uiState.update {
                it.copy(companion = it.companion.copy(errorMessage = "Target path on Windows PC is required."))
            }
            return
        }
        cancelCompanionPollingJobs()
        val keepOffset = current.pendingWorkOffsetBytes?.takeIf {
            actionType == WorkActionType.READ_FILE_PREVIEW && cleanPath == current.activeApprovalTargetPath
        }
        val idempotencyKey = "apr_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        _uiState.update {
            it.copy(
                companion = it.companion.copy(
                    isRequestingApproval = true,
                    isPollingApproval = false,
                    pendingWorkOffsetBytes = keepOffset,
                    statusMessage = null,
                    errorMessage = null
                )
            )
        }
        viewModelScope.launch {
            val result = companionClient.requestApproval(
                session = session,
                actionType = actionType,
                targetPath = cleanPath,
                summary = summary,
                idempotencyKey = idempotencyKey
            )
            // Revoke Pairing stays enabled while this request is in flight. If the pairing was revoked, cleared or
            // replaced meanwhile, drop the late reply: binding it would resurrect a PENDING approval for an unpaired
            // device, auto-wait would poll for it and leave isPollingApproval stuck true, and a late 401 for the old
            // session must not wipe a newer pairing.
            val companionNow = _uiState.value.companion
            if (companionNow.isRevoking || companionNow.session?.keyId != session.keyId) {
                _uiState.update { it.copy(companion = it.companion.copy(isRequestingApproval = false)) }
                return@launch
            }
            when (result) {
                is CompanionResult.Success -> {
                    val approval = result.value
                    _uiState.update {
                        it.copy(
                            companion = it.companion.copy(
                                isRequestingApproval = false,
                                activeApproval = approval,
                                activeApprovalTargetPath = cleanPath,
                                activeApprovalAction = actionType,
                                activeTask = null,
                                statusMessage = "Approval ${approval.approvalId} requested. Approve it on your PC.",
                                errorMessage = null
                            )
                        )
                    }
                    if (autoWait && approval.status == "PENDING") {
                        launchApprovalPollingLoop(session, approval.approvalId)
                    }
                }
                is CompanionResult.Failure -> {
                    applyAuthenticatedCompanionFailure(
                        failure = result,
                        transform = { it.copy(isRequestingApproval = false) }
                    )
                }
            }
        }
    }

    /** One idempotency key per card, so a retry after a failure can't create a second request on the PC. */
    private val askPcKeys = mutableMapOf<String, String>()

    /**
     * The user tapped Send on the "Ask your PC" card under assistant message [messageId]. Re-parses that reply,
     * sends it with origin "assistant-proposed" and waits for the Windows owner's decision.
     * Nothing here approves or runs anything: the owner decides on the PC, and the user taps Run afterwards.
     *
     * [newRequest] is "Send again" after the PC let the first request expire; it needs a new idempotency key,
     * because the old one would only return the same expired request.
     */
    fun sendAskPcProposal(messageId: String, newRequest: Boolean = false) {
        val state = _uiState.value
        val current = state.companion
        val session = current.session ?: return
        if (!current.allowFileRequests || current.isCheckingHealth) return
        if (current.isPairing || current.isRevoking || current.isRequestingApproval || current.isRunningWorkTask) return
        val previous = current.askPcSends[messageId]
        if (previous?.sending == true) return
        if (previous?.approvalId != null) {
            val expired = current.activeApproval?.let {
                it.approvalId == previous.approvalId && it.status == "EXPIRED"
            } == true
            if (!newRequest || !expired) return
            askPcKeys.remove(messageId)
        }
        val message = state.activeConversation?.messages
            ?.firstOrNull { it.id == messageId && it.role == MessageRole.ASSISTANT } ?: return
        if (!message.allowsPcProposal) return
        val proposal = AskPcProposals.parse(message.content) ?: return
        cancelCompanionPollingJobs()
        val idempotencyKey = askPcKeys.getOrPut(messageId) {
            "pcp_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        }
        _uiState.update {
            it.copy(
                companion = it.companion.copy(
                    isRequestingApproval = true,
                    isPollingApproval = false,
                    statusMessage = null,
                    errorMessage = null,
                    askPcSends = it.companion.askPcSends + (messageId to AskPcSend(sending = true))
                )
            )
        }
        viewModelScope.launch {
            val result = companionClient.proposeApproval(
                session = session,
                actionType = proposal.actionType,
                targetPath = proposal.targetPath,
                summary = proposal.summary,
                idempotencyKey = idempotencyKey,
                reason = proposal.reason
            )
            // Same late-reply rule as requestCompanionApproval: never bind a reply to a revoked or replaced pairing.
            val companionNow = _uiState.value.companion
            if (companionNow.isRevoking || companionNow.session?.keyId != session.keyId) {
                _uiState.update {
                    it.copy(
                        companion = it.companion.copy(
                            isRequestingApproval = false,
                            askPcSends = it.companion.askPcSends - messageId
                        )
                    )
                }
                return@launch
            }
            when (result) {
                is CompanionResult.Success -> {
                    val approval = result.value
                    _uiState.update {
                        it.copy(
                            companion = it.companion.copy(
                                isRequestingApproval = false,
                                activeApproval = approval,
                                activeApprovalTargetPath = proposal.targetPath,
                                activeApprovalAction = proposal.actionType,
                                pendingWorkOffsetBytes = null,
                                activeTask = null,
                                statusMessage = "Sent to your PC. Approve or deny it there.",
                                errorMessage = null,
                                askPcSends = it.companion.askPcSends + (messageId to AskPcSend(approvalId = approval.approvalId))
                            )
                        )
                    }
                    if (approval.status == "PENDING") {
                        launchApprovalPollingLoop(session, approval.approvalId)
                    }
                }
                is CompanionResult.Failure -> {
                    val calm = AskPcProposals.failureMessage(result)
                    applyAuthenticatedCompanionFailure(
                        failure = if (result.httpStatus == 401) result else result.copy(userMessage = calm),
                        transform = {
                            it.copy(
                                isRequestingApproval = false,
                                askPcSends = it.askPcSends + (messageId to AskPcSend(errorMessage = calm))
                            )
                        }
                    )
                }
            }
        }
    }

    fun refreshCompanionApprovalStatus() {
        val current = _uiState.value.companion
        val session = current.session ?: return
        val approval = current.activeApproval ?: return
        if (current.isPairing || current.isRevoking) return
        approvalPollJob?.cancel()
        approvalPollJob = null
        _uiState.update {
            it.copy(companion = it.companion.copy(isPollingApproval = true, errorMessage = null))
        }
        // Track the one-shot check as the approval poll job so Stop Waiting, a new approval request,
        // Clear Work State, task start and revoke all cancel it. Untracked, a late response could
        // resurrect a cleared approval or re-bind a stale APPROVED approval to a newly staged target.
        val job = viewModelScope.launch {
            when (val result = companionClient.getApprovalStatus(session, approval.approvalId)) {
                is CompanionResult.Success -> applyApprovalUpdate(result.value, stillWaiting = false)
                is CompanionResult.Failure -> {
                    applyAuthenticatedCompanionFailure(
                        failure = result,
                        transform = { it.copy(isPollingApproval = false) }
                    )
                }
            }
        }
        approvalPollJob = job
        job.invokeOnCompletion { if (approvalPollJob === job) approvalPollJob = null }
    }

    fun startWaitingForCompanionApproval() {
        val current = _uiState.value.companion
        val session = current.session ?: return
        val approval = current.activeApproval ?: return
        if (current.isPairing || current.isRevoking || current.isRequestingApproval || approval.status != "PENDING") return
        launchApprovalPollingLoop(session, approval.approvalId)
    }

    fun stopWaitingForCompanionApproval() {
        val approval = _uiState.value.companion.activeApproval
        approvalPollJob?.cancel()
        approvalPollJob = null
        _uiState.update {
            it.copy(
                companion = it.companion.copy(
                    isPollingApproval = false,
                    statusMessage = approval?.let { apr ->
                        "Stopped waiting for approval ${apr.approvalId}. Tap Check Once or Wait to check again."
                    },
                    errorMessage = null
                )
            )
        }
    }

    private fun launchApprovalPollingLoop(
        session: com.hydrogen.ai.companion.CompanionSession,
        approvalId: String
    ) {
        approvalPollJob?.cancel()
        _uiState.update {
            it.copy(
                companion = it.companion.copy(
                    isPollingApproval = true,
                    statusMessage = "Waiting for explicit Windows owner approval ($approvalId)...",
                    errorMessage = null
                )
            )
        }
        val job = viewModelScope.launch {
            var transientErrors = 0
            val maxAttempts = companionPollConfig.maxApprovalPollAttempts.coerceAtLeast(1)
            for (attempt in 1..maxAttempts) {
                delay(companionPollConfig.approvalPollIntervalMs)
                if (_uiState.value.companion.session?.keyId != session.keyId) return@launch
                when (val result = companionClient.getApprovalStatus(session, approvalId)) {
                    is CompanionResult.Success -> {
                        transientErrors = 0
                        val updated = result.value
                        val terminal = updated.status != "PENDING"
                        applyApprovalUpdate(updated, stillWaiting = !terminal && attempt < maxAttempts)
                        if (terminal) return@launch
                    }
                    is CompanionResult.Failure -> {
                        if (result.httpStatus == 401 || result.httpStatus == 403 || result.httpStatus == 404) {
                            applyAuthenticatedCompanionFailure(result) { it.copy(isPollingApproval = false) }
                            return@launch
                        }
                        transientErrors += 1
                        if (transientErrors >= 3) {
                            applyAuthenticatedCompanionFailure(result) { it.copy(isPollingApproval = false) }
                            return@launch
                        }
                    }
                }
            }
            _uiState.update {
                it.copy(
                    companion = it.companion.copy(
                        isPollingApproval = false,
                        statusMessage = "Approval $approvalId is still PENDING. Tap Wait or Check Once to continue checking."
                    )
                )
            }
        }
        approvalPollJob = job
        job.invokeOnCompletion { if (approvalPollJob === job) approvalPollJob = null }
    }

    private fun applyApprovalUpdate(
        updated: com.hydrogen.ai.companion.CompanionApproval,
        stillWaiting: Boolean
    ) {
        val statusMsg = when (updated.status) {
            "APPROVED" -> "Approval ${updated.approvalId} APPROVED on Windows PC. Ready to run."
            "PENDING" -> if (stillWaiting) "Waiting for explicit approval on your PC (${updated.approvalId})…" else "Approval ${updated.approvalId}: PENDING."
            "DENIED", "EXPIRED", "REVOKED" -> null
            else -> "Approval ${updated.approvalId}: ${updated.status}."
        }
        val errorMsg = if (updated.status in setOf("DENIED", "EXPIRED", "REVOKED")) {
            "Approval ${updated.approvalId} was ${updated.status} on your PC. Request it again if you still need it."
        } else {
            null
        }
        _uiState.update {
            it.copy(
                companion = it.companion.copy(
                    isPollingApproval = stillWaiting,
                    activeApproval = updated,
                    statusMessage = statusMsg,
                    errorMessage = errorMsg
                )
            )
        }
    }

    fun startCompanionWorkTask(
        maxBytes: Int? = null,
        offsetBytes: Int? = null,
        maxEntries: Int? = null
    ) {
        val current = _uiState.value.companion
        val session = current.session ?: return
        val approval = current.activeApproval ?: return
        if (current.isPairing || current.isRevoking || current.isRunningWorkTask) return
        if (approval.status != "APPROVED") {
            _uiState.update {
                it.copy(
                    companion = it.companion.copy(
                        errorMessage = "Explicit Windows owner approval is required (current state: ${approval.status})."
                    )
                )
            }
            return
        }
        val targetPath = current.activeApprovalTargetPath.trim()
        if (targetPath.isEmpty()) {
            _uiState.update {
                it.copy(companion = it.companion.copy(errorMessage = "Target path is missing for approved request."))
            }
            return
        }
        cancelCompanionPollingJobs()
        val actionType = current.activeApprovalAction
        val effectiveOffsetBytes = offsetBytes ?: current.pendingWorkOffsetBytes?.takeIf {
            actionType == WorkActionType.READ_FILE_PREVIEW
        }
        val idempotencyKey = "tsk_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        _uiState.update {
            it.copy(
                companion = it.companion.copy(
                    isPollingApproval = false,
                    isRunningWorkTask = true,
                    statusMessage = "Starting approved ${actionType.displayName} task...",
                    errorMessage = null
                )
            )
        }
        val job = viewModelScope.launch {
            when (
                val started = companionClient.startWorkTask(
                    session = session,
                    approvalId = approval.approvalId,
                    actionType = actionType,
                    targetPath = targetPath,
                    idempotencyKey = idempotencyKey,
                    maxBytes = maxBytes,
                    offsetBytes = effectiveOffsetBytes,
                    maxEntries = maxEntries
                )
            ) {
                is CompanionResult.Success -> {
                    val task = started.value.task
                    val isActiveInitial = task.status == "QUEUED" || task.status == "RUNNING"
                    _uiState.update {
                        it.copy(
                            companion = it.companion.copy(
                                isRunningWorkTask = isActiveInitial,
                                activeApproval = approval.copy(status = "CONSUMED"),
                                pendingWorkOffsetBytes = null,
                                activeTask = task,
                                statusMessage = "Work task ${task.taskId}: ${task.status} (${task.progressPercent}%).",
                                errorMessage = task.error
                            )
                        )
                    }
                    if (isActiveInitial) {
                        pollWorkTaskUntilTerminal(session, task.taskId)
                    }
                }
                is CompanionResult.Failure -> {
                    applyAuthenticatedCompanionFailure(
                        failure = started,
                        transform = { comp ->
                            val updatedApproval = when {
                                started.httpStatus == 403 && started.code == "approval_expired" ->
                                    comp.activeApproval?.copy(status = "EXPIRED")
                                started.httpStatus == 403 && started.code == "approval_not_granted" -> {
                                    val upper = started.userMessage.uppercase()
                                    val inferredStatus = when {
                                        "DENIED" in upper -> "DENIED"
                                        "EXPIRED" in upper -> "EXPIRED"
                                        "CONSUMED" in upper -> "CONSUMED"
                                        else -> "REVOKED"
                                    }
                                    comp.activeApproval?.copy(status = inferredStatus)
                                }
                                else -> comp.activeApproval
                            }
                            comp.copy(
                                isRunningWorkTask = false,
                                activeApproval = updatedApproval
                            )
                        }
                    )
                }
            }
        }
        workTaskPollJob = job
        job.invokeOnCompletion {
            if (workTaskPollJob === job) {
                workTaskPollJob = null
            }
        }
    }

    private suspend fun pollWorkTaskUntilTerminal(
        session: com.hydrogen.ai.companion.CompanionSession,
        taskId: String
    ) {
        var transientErrors = 0
        val maxAttempts = companionPollConfig.maxWorkTaskPollAttempts.coerceAtLeast(1)
        for (attempt in 1..maxAttempts) {
            delay(companionPollConfig.workTaskPollIntervalMs)
            if (_uiState.value.companion.session?.keyId != session.keyId) return
            when (val polled = companionClient.getWorkTaskStatus(session, taskId)) {
                is CompanionResult.Success -> {
                    transientErrors = 0
                    val updated = polled.value.task
                    val stillActive = updated.status == "QUEUED" || updated.status == "RUNNING"
                    _uiState.update {
                        it.copy(
                            companion = it.companion.copy(
                                isRunningWorkTask = stillActive && attempt < maxAttempts,
                                activeTask = updated,
                                statusMessage = "Work task ${updated.taskId}: ${updated.status} (${updated.progressPercent}%).",
                                errorMessage = updated.error
                            )
                        )
                    }
                    if (!stillActive) return
                }
                is CompanionResult.Failure -> {
                    if (polled.httpStatus == 401 || polled.httpStatus == 403 || polled.httpStatus == 404) {
                        applyAuthenticatedCompanionFailure(
                            failure = polled,
                            transform = { it.copy(isRunningWorkTask = false) }
                        )
                        return
                    }
                    transientErrors += 1
                    if (transientErrors >= 3) {
                        applyAuthenticatedCompanionFailure(
                            failure = polled,
                            transform = { it.copy(isRunningWorkTask = false) }
                        )
                        return
                    }
                }
            }
        }
        _uiState.update {
            it.copy(
                companion = it.companion.copy(
                    isRunningWorkTask = false,
                    statusMessage = "Work task $taskId is still active; tap Refresh Task or Cancel Task."
                )
            )
        }
    }

    fun refreshCompanionWorkTaskStatus() {
        val current = _uiState.value.companion
        val session = current.session ?: return
        val task = current.activeTask ?: return
        if (current.isPairing || current.isRevoking) return
        workTaskPollJob?.cancel()
        workTaskPollJob = null
        _uiState.update {
            it.copy(companion = it.companion.copy(isRunningWorkTask = true, errorMessage = null))
        }
        // Track the one-shot refresh as the work task poll job so revoke, Clear Work State, Cancel Task and
        // local session clear all cancel it. Untracked, a late response could resurrect a revoked/cleared
        // PC file preview or overwrite a CANCELLED task with a stale pre-cancel snapshot.
        val job = viewModelScope.launch {
            when (val result = companionClient.getWorkTaskStatus(session, task.taskId)) {
                is CompanionResult.Success -> {
                    val updated = result.value.task
                    _uiState.update {
                        it.copy(
                            companion = it.companion.copy(
                                isRunningWorkTask = false,
                                activeTask = updated,
                                statusMessage = "Work task ${updated.taskId}: ${updated.status} (${updated.progressPercent}%).",
                                errorMessage = updated.error
                            )
                        )
                    }
                }
                is CompanionResult.Failure -> {
                    applyAuthenticatedCompanionFailure(
                        failure = result,
                        transform = { it.copy(isRunningWorkTask = false) }
                    )
                }
            }
        }
        workTaskPollJob = job
        job.invokeOnCompletion { if (workTaskPollJob === job) workTaskPollJob = null }
    }

    fun cancelCompanionWorkTask() {
        val current = _uiState.value.companion
        val session = current.session ?: return
        val task = current.activeTask ?: return
        if (current.isPairing || current.isRevoking || current.isCancellingWorkTask) return
        workTaskPollJob?.cancel()
        workTaskPollJob = null
        _uiState.update {
            it.copy(
                companion = it.companion.copy(
                    isRunningWorkTask = false,
                    isCancellingWorkTask = true,
                    errorMessage = null
                )
            )
        }
        viewModelScope.launch {
            when (val result = companionClient.cancelWorkTask(session, task.taskId)) {
                is CompanionResult.Success -> {
                    val cancelled = result.value.task
                    _uiState.update {
                        it.copy(
                            companion = it.companion.copy(
                                isCancellingWorkTask = false,
                                activeTask = cancelled,
                                statusMessage = "Work task ${cancelled.taskId}: ${cancelled.status}.",
                                errorMessage = cancelled.error
                            )
                        )
                    }
                }
                is CompanionResult.Failure -> {
                    applyAuthenticatedCompanionFailure(
                        failure = result,
                        transform = { it.copy(isCancellingWorkTask = false) }
                    )
                }
            }
        }
    }

    private fun applyAuthenticatedCompanionFailure(
        failure: CompanionResult.Failure,
        transform: (CompanionUiState) -> CompanionUiState
    ) {
        if (failure.httpStatus == 401) {
            cancelCompanionPollingJobs()
            companionSessionStore.clearSession()
            _uiState.update { state ->
                val cleared = transform(state.companion).copy(
                    filePairingRejected = state.companion.isPaired,
                    session = null,
                    health = null,
                    isPollingApproval = false,
                    isRunningWorkTask = false,
                    isCancellingWorkTask = false,
                    activeApproval = null,
                    activeApprovalTargetPath = "",
                    pendingWorkOffsetBytes = null,
                    activeTask = null,
                    statusMessage = null,
                    errorMessage = "Your PC stopped accepting file requests from this phone (${failure.code}). Use a new code from that PC to reconnect."
                )
                state.copy(
                    companion = cleared,
                    readiness = state.readiness.copy(workMode = computeWorkMode(cleared))
                )
            }
        } else if (failure.httpStatus == 404 && failure.code == "approval_not_found") {
            _uiState.update { state ->
                state.copy(
                    companion = transform(state.companion).copy(
                        activeApproval = null,
                        statusMessage = null,
                        errorMessage = failure.userMessage
                    )
                )
            }
        } else {
            _uiState.update { state ->
                state.copy(
                    companion = transform(state.companion).copy(errorMessage = failure.userMessage)
                )
            }
        }
    }

    private fun computeWorkMode(companion: CompanionUiState): VerificationState = when {
        !companion.isPaired -> VerificationState.UNAVAILABLE
        companion.health == null -> VerificationState.UNKNOWN
        companion.health.workEnabled -> VerificationState.PASS
        else -> VerificationState.FAIL
    }

    private fun normalizeCompanionConfig(baseUrl: String, deviceName: String): CompanionConfig =
        CompanionConfig(
            // "192.168.1.23" (Wi-Fi mode) becomes "http://192.168.1.23:18812"; see docs/WIFI_MODE_SPEC.md.
            baseUrl = CompanionUrlSafety.normalize(baseUrl).ifBlank { CompanionDefaults.defaultUrl() },
            deviceName = deviceName.trim().ifBlank { CompanionDefaults.DEFAULT_DEVICE_NAME }.take(64)
        )

    private fun reviewFor(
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
    private fun canDispatch(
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

    /** The person approved the send that [ChatUiState.photoJobPrompt] asked about. */
    fun confirmPhotoJob(prompt: PhotoJobPrompt? = _uiState.value.photoJobPrompt) {
        if (prompt == null) return
        val state = _uiState.getAndUpdate { if (it.photoJobPrompt === prompt) it.copy(photoJobPrompt = null) else it }
        if (state.photoJobPrompt !== prompt || !prompt.matches(state)) return
        when (val action = prompt.action) {
            ChatSend.Draft -> sendMessage(prompt)
            is ChatSend.Retry -> retryMessage(action.messageId, prompt)
            is ChatSend.Compare -> compareWith(action.modelId, prompt)
        }
    }

    /** Not now: the draft and its photos stay as they were. */
    fun dismissPhotoJob(prompt: PhotoJobPrompt? = _uiState.value.photoJobPrompt) {
        if (prompt == null) return
        _uiState.update { if (it.photoJobPrompt === prompt) it.copy(photoJobPrompt = null) else it }
    }

    /** Sets or clears this chat's spending cap; null or zero means no cap. */
    fun setSpendCap(conversationId: String, nanoUsd: Long?) {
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

    fun sendMessage() = sendMessage(null)

    private fun sendMessage(approved: PhotoJobPrompt?) {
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
                    _uiState.update { it.copy(notice = "${currentServiceName(answeredBy) ?: "Another service"} " +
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

    private fun backupLabels(config: RelayConfig): List<String> =
        runCatching { credentialStore.getBackupTokens(config) }.getOrDefault(emptyList()).map(::maskSecretToken)

    /**
     * Sends with the service's main key. If that key hits a limit, runs out of credits or is turned down before any
     * part of the reply arrives, the very same request (same messages, same context) goes out again with the next
     * backup key saved for this service. Keys are only ever tried on the service they were saved for. The key that
     * worked becomes the main key, and the ones that failed move to the end of the list.
     */
    private suspend fun sendWithKeyRelay(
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
    private fun recordRequest(target: Pair<String, String>, receipt: SpendReceipt) {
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

    private suspend fun sendWithKeyRotation(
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
                    // "The service is busy. Trying again" is Orbit's own line, not part of a reply.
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
                        notice = "Your main key for ${currentServiceName(config) ?: "this service"} hit a limit or " +
                            "stopped working, so Orbit used backup key $index. It is now your main key."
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
                            " Orbit also tried your ${keys.size - 1} backup ${if (keys.size == 2) "key" else "keys"}."
                    )
                )
            }
            return result
        }
    }

    // ---- Pictures ----

    /** Opens the picture sheet: from the attach menu with the draft, or from a picture's Try again with its request. */
    fun openPictures(messageId: String? = null) {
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

    fun closePictures() = _uiState.update { it.copy(pictureSheet = null) }

    /** What this picture would cost right now, or null when it can't be made. Only a quote that was shown can be sent. */
    fun quotePicture(prompt: String, job: PictureJob, state: ChatUiState = _uiState.value): PictureQuote? {
        val words = prompt.trim().takeIf { it.isNotEmpty() && it.length <= PictureModel.MAX_PROMPT } ?: return null
        val model = PictureModel.offered(state.relayConfig).firstOrNull { it.id == job.model } ?: return null
        val cost = model.estimateNanoUsd(words, job) ?: return null
        val chat = state.activeConversation
        val spent = com.hydrogen.ai.model.PhotoJobCost.spentNanoUsd(chat?.messages.orEmpty())
        return PictureQuote(words, job, cost, model.service.title, chat?.id, spent, chat?.costCapNanoUsd)
    }

    /** The person saw [quote] and tapped the button under its price. */
    fun makePicture(quote: PictureQuote) {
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
            _uiState.update { it.copy(pictureSheet = null, notice = "Add your API key for this service first. Nothing was sent.") }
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
                                userMessage = "The picture was made, but Orbit couldn’t save it on this phone. Free up some space first."))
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
    private fun addReceipt(target: Pair<String, String>, receipt: SpendReceipt) = _uiState.update { state ->
        state.copy(conversations = state.conversations.map { chat ->
            if (chat.id != target.first) chat else chat.copy(messages = chat.messages.map {
                if (it.id == target.second) it.copy(spend = it.spend + receipt) else it
            })
        })
    }

    private suspend fun settlePicture(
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

    /** Retries the selected reply in place, or keeps the previous version when regenerating it. */
    fun retryMessage(messageId: String) = retryMessage(messageId, null)

    private fun retryMessage(messageId: String, approved: PhotoJobPrompt?) {
        val state = _uiState.value
        if (state.isLoading || state.isSending || state.isDeletingLocalData) return
        val active = state.activeConversation ?: return
        val targetIndex = active.messages.indexOfFirst { it.id == messageId }
        if (targetIndex < 0) return
        val failedMessage = active.messages[targetIndex]
        // A picture has its own price, so asking again goes through the same question as the first time.
        if (failedMessage.picture != null) return openPictures(messageId)
        val mode = RegeneratePolicy.modeFor(active.messages, messageId) ?: return
        val now = clock()
        val regenerating = mode == RegeneratePolicy.Mode.REGENERATE
        // What a stopped attempt did with tools stays readable as an earlier version, and is asked about from now on.
        val usedTools = failedMessage.usedTools()
        val preservePartial = !regenerating && failedMessage.role == MessageRole.ASSISTANT && (usedTools ||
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
        val turnConfig = if (comparison) targetConfig else WebSearch.forTurn(targetConfig, requestHistory)
        val profile = state.requestProfileFor(turnConfig)
        if (comparison && previous != null && (previous.route != profile.route ||
            previous.endpointFingerprint != profile.endpointFingerprint || previous.openAiProtocol != profile.openAiProtocol)) {
            _uiState.update { it.copy(notice = "Switch back to the service used for this comparison, then try again.") }
            return
        }
        val question = requestHistory.lastOrNull { it.role == MessageRole.USER }
        val photos = question?.attachments.orEmpty()
        val recovery = failedMessage.photoCoverage != null
        if (recovery && photos.isEmpty()) return
        if (!canDispatch(state, ChatSend.Retry(messageId), turnConfig, photos.size, approved, recovery, question)) return
        val preflight = PreflightValidator.assess(withInstructions(requestHistory, active, turnConfig), turnConfig)
        val changedTarget = failedMessage.requestProfile?.let { !it.sameRequestTarget(profile) } ?: false
        val retryingAssistant = failedMessage.copy(
            // A stopped job may still be closing its socket. Give each attempt a distinct local target
            // so late output and cleanup cannot reach its retry. Only the wire id is reused for a retry.
            id = UUID.randomUUID().toString(),
            correlationId = if (regenerating || changedTarget) UUID.randomUUID().toString() else failedMessage.correlationId,
            modelId = targetConfig.modelId,
            requestProfile = profile,
            // A new version has its own requests. Retrying in place keeps what the failed attempt cost.
            spend = if (regenerating || preservePartial) emptyList() else failedMessage.spend,
            photoCoverage = null,
            createdAtEpochMs = if (regenerating) now else failedMessage.createdAtEpochMs,
            status = MessageStatus.DISPATCHED,
            content = "",
            turnMetadata = null,
            error = null,
            thinkingMs = null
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
                    tools = if (comparison) null else ToolTurn(
                        askAll = MessageVersions.everyMessage(listOf(failedMessage)).any { it.usedTools() },
                        pastCap = approved?.review?.reachesCap == true
                    )
                )
                applyDispatchResult(
                    conversationId = stagedConversation.id,
                    assistantMessageId = retryingAssistant.id,
                    dispatchConfig = targetConfig,
                    result = result,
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
    fun compareWith(modelId: String) = compareWith(modelId, null)

    private fun compareWith(modelId: String, approved: PhotoJobPrompt?) {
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

    private suspend fun applyStreamDelta(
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
            if (persistLiveHistory()) {
                streamCheckpoints[assistantMessageId] = StreamCheckpoint(now, contentLength)
            }
        }
    }

    private suspend fun markMessageCancelled(
        conversationId: String,
        assistantMessageId: String
    ) {
        val now = clock()
        thinkingStartedAt.remove(assistantMessageId)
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

    private suspend fun applyDispatchResult(
        conversationId: String,
        assistantMessageId: String,
        dispatchConfig: RelayConfig,
        result: ChatDispatchResult,
        hadAttachments: Boolean
    ) {
        val now = clock()
        val thoughtSince = thinkingStartedAt.remove(assistantMessageId)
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

    private fun updateReadinessForError(
        current: ProviderReadiness,
        config: RelayConfig,
        hasToken: Boolean,
        error: ProviderError,
        now: Long
    ): ProviderReadiness {
        val configured = config.isConfigured && credentialReady(config, hasToken)
        return when (error.category) {
            com.hydrogen.ai.model.ProviderErrorCategory.UNCONFIGURED -> current.copy(
                configured = false,
                relayReachable = VerificationState.UNKNOWN,
                authenticated = VerificationState.UNKNOWN,
                lastVerifiedAtEpochMs = now,
                // The chat error says "tap Set up"; this text is also shown inside Set up, so use the
                // neutral setup status rather than repeating that instruction there.
                statusDetail = buildBaselineReadiness(config, hasToken).statusDetail
            )
            com.hydrogen.ai.model.ProviderErrorCategory.NETWORK_TIMEOUT -> current.copy(
                configured = configured,
                relayReachable = VerificationState.FAIL,
                lastVerifiedAtEpochMs = now,
                statusDetail = error.userMessage
            )
            com.hydrogen.ai.model.ProviderErrorCategory.UNAUTHORIZED_RELAY_401,
            com.hydrogen.ai.model.ProviderErrorCategory.UNAUTHORIZED_UPSTREAM_401,
            com.hydrogen.ai.model.ProviderErrorCategory.FORBIDDEN_403 -> current.copy(
                configured = configured,
                relayReachable = VerificationState.PASS,
                authenticated = VerificationState.FAIL,
                lastVerifiedAtEpochMs = now,
                statusDetail = error.userMessage
            )
            com.hydrogen.ai.model.ProviderErrorCategory.QUOTA_DAILY_429,
            com.hydrogen.ai.model.ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429 -> current.copy(
                configured = configured,
                relayReachable = VerificationState.PASS,
                authenticated = VerificationState.PASS,
                lastVerifiedAtEpochMs = now,
                statusDetail = error.userMessage
            )
            com.hydrogen.ai.model.ProviderErrorCategory.SERVER_5XX -> current.copy(
                configured = configured,
                relayReachable = VerificationState.PASS,
                lastVerifiedAtEpochMs = now,
                statusDetail = error.userMessage
            )
            else -> current.copy(
                configured = configured,
                lastVerifiedAtEpochMs = now,
                statusDetail = error.userMessage
            )
        }
    }

    // "New Chat" is the pre-Nov-19 placeholder still stored in older saved chats.
    private val PLACEHOLDER_TITLES = setOf(ConversationTitler.DEFAULT_TITLE, "New Chat")

    /**
     * Auto-titles a chat from its first meaningful prompt (Markdown, code fences, URLs and attachment
     * labels are skipped). A placeholder title keeps waiting for a later prompt; user renames are kept.
     */
    private fun deriveTitle(conversation: Conversation, firstPrompt: String): String {
        if (conversation.title !in PLACEHOLDER_TITLES || firstPrompt.isBlank()) return conversation.title
        return ConversationTitler.titleFor(firstPrompt)
    }

    private fun upsertConversation(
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

    private fun newBlankConversation(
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

    /**
     * Relay route pointed at the user's own model server (e.g. LM Studio), where a token is optional: on this PC
     * (loopback/emulator) or on the home Wi-Fi, where a token is never sent at all.
     */
    private fun isLocalRelay(config: RelayConfig): Boolean =
        config.route == ProviderRoute.GEMINI_HYDROGEN_RELAY &&
            (HttpGeminiHydrogenRelayBackend.isLoopbackOrEmulatorHost(config.effectiveBaseUrl) ||
                HttpGeminiHydrogenRelayBackend.isWifiModelHost(config.effectiveBaseUrl))

    /** True when a token is set, or the route is a local relay that does not need one. Never true for remote hosts without a token. */
    private fun credentialReady(config: RelayConfig, hasToken: Boolean): Boolean =
        hasToken || isLocalRelay(config)

    private fun buildBaselineReadiness(
        config: RelayConfig,
        hasToken: Boolean,
        workMode: VerificationState = VerificationState.UNAVAILABLE
    ): ProviderReadiness {
        val configured = config.isConfigured && credentialReady(config, hasToken)
        val detail = when (config.route) {
            ProviderRoute.LOCAL_OFFLINE ->
                "The on-device model isn't installed yet. Pick another way to run your AI."
            ProviderRoute.ANTHROPIC_MESSAGES -> when {
                !hasToken -> "Add your Anthropic-compatible API key to start chatting."
                else -> "Set to ${config.modelId}. The Anthropic-format connection hasn't been tested yet."
            }
            ProviderRoute.GOOGLE_AI_STUDIO_DIRECT -> when {
                !hasToken -> "Add your Google AI Studio API key to start chatting."
                else -> "Set to ${config.modelId} with Google AI Studio. The connection hasn't been tested yet."
            }
            ProviderRoute.GEMINI_HYDROGEN_RELAY -> when {
                config.baseUrl.isBlank() -> "Orbit isn't connected to a model yet. Pick a service to start chatting."
                !hasToken && isLocalRelay(config) ->
                    "Set to ${config.modelId} on your own computer. The connection hasn't been tested yet."
                !hasToken -> "Server address saved. Add its access token to start chatting."
                else -> "Set to ${config.modelId}. The connection hasn't been tested yet."
            }
        }
        return ProviderReadiness(
            configured = configured,
            workMode = workMode,
            statusDetail = detail
        )
    }

    private fun applyOmittedAttachmentMarks(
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

    private fun isAttachmentUriReferenced(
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

private fun ChatMessage.usedTools() = turnMetadata?.toolCalls.orEmpty().any { it.executed }
