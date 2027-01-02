package com.hydrogen.ai.ui

import com.hydrogen.ai.companion.CompanionApproval
import com.hydrogen.ai.companion.CompanionConfig
import com.hydrogen.ai.companion.CompanionHealthSnapshot
import com.hydrogen.ai.companion.CompanionSession
import com.hydrogen.ai.companion.WorkActionType
import com.hydrogen.ai.companion.WorkTask
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MemoryItem
import com.hydrogen.ai.model.PersonalProfile
import com.hydrogen.ai.model.PrivacyFacts
import com.hydrogen.ai.model.ProviderCapabilities
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.model.RelayConfig

data class CompanionUiState(
    val config: CompanionConfig = CompanionConfig(),
    val session: CompanionSession? = null,
    val health: CompanionHealthSnapshot? = null,
    val isCheckingHealth: Boolean = false,
    val isPairing: Boolean = false,
    val isRevoking: Boolean = false,
    val activeApproval: CompanionApproval? = null,
    val activeApprovalTargetPath: String = "",
    val activeApprovalAction: WorkActionType = WorkActionType.LIST_DIRECTORY,
    val pendingWorkOffsetBytes: Int? = null,
    val activeTask: WorkTask? = null,
    val isRequestingApproval: Boolean = false,
    val isPollingApproval: Boolean = false,
    val isRunningWorkTask: Boolean = false,
    val isCancellingWorkTask: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    /** "Ask your PC" cards by assistant message id, after the user tapped Send (in memory only). */
    val askPcSends: Map<String, AskPcSend> = emptyMap(),
    /** A rejected file link can be repaired during this app session. It grants no file access. */
    val filePairingRejected: Boolean = false
) {
    val canManagePcFiles: Boolean
        get() = isPaired || filePairingRejected

    val allowFileRequests: Boolean
        get() = isPaired && (health == null || (health.status.equals("paired", ignoreCase = true) && health.workEnabled))

    val isPaired: Boolean
        get() = session != null

    val isWorkBusy: Boolean
        get() = isRequestingApproval || isPollingApproval || isRunningWorkTask || isCancellingWorkTask
}

/** What happened after the user tapped Send on one "Ask your PC" card. */
data class AskPcSend(
    val sending: Boolean = false,
    val approvalId: String? = null,
    val errorMessage: String? = null
)

/** Model ids last listed by the server at [baseUrl]; the settings sheet only offers them for that same URL. */
data class ModelListUiState(
    val isLoading: Boolean = false,
    val baseUrl: String = "",
    val modelIds: List<String> = emptyList(),
    val message: String? = null,
    val reasoningModelIds: Set<String>? = null,
    val failed: Boolean = false
)

data class ParkedChatDraft(val text: String, val attachments: List<AttachmentManifestItem>)

/**
 * A message with more photos than one request can carry readably is read in parts before the answer. While that
 * happens, the reply [replyId] shows [label] ("Reading photos 21 to 40 of 60") and how far along it is, 0 to 1.
 */
data class PhotoReadingStatus(val replyId: String, val first: Int, val last: Int, val total: Int, val fraction: Float)

/** A reply that is waiting before it tries again, with the line to show in place of Thinking. */
data class ReplyWait(val replyId: String, val label: String)

data class ReplyAsked(val replyId: String, val atEpochMs: Long)

data class ChatUiState(
    val isLoading: Boolean = true,
    val isSending: Boolean = false,
    val isCheckingHealth: Boolean = false,
    val conversations: List<Conversation> = emptyList(),
    val activeConversationId: String? = null,
    val draftText: String = "",
    /** Long pastes of this session, which the message box shows as cards. Never saved: the draft has every word. */
    val pastes: List<String> = emptyList(),
    val parkedDrafts: Map<String, ParkedChatDraft> = emptyMap(),
    /** Messages of every chat that wait for a reply to finish, in the order they will go. */
    val queued: List<QueuedMessage> = emptyList(),
    val stagedAttachments: List<AttachmentManifestItem> = emptyList(),
    val preflightWarnings: List<String> = emptyList(),
    val relayConfig: RelayConfig = RelayConfig(),
    val hasToken: Boolean = false,
    val maskedTokenLabel: String = "Not set",
    /** Masked labels of the active service's backup keys, in the order they are tried. */
    val backupKeyLabels: List<String> = emptyList(),
    /** Whether the active service may try its backup keys. Off unless the person turned it on. */
    val backupKeysEnabled: Boolean = false,
    val capabilities: ProviderCapabilities = RelayConfig().capabilities(),
    val readiness: ProviderReadiness = ProviderReadiness(),
    val companion: CompanionUiState = CompanionUiState(),
    val modelList: ModelListUiState = ModelListUiState(),
    /** A sent message of yours being edited in the composer; sending makes a new version of it (the old one is kept). */
    val editingMessageId: String? = null,
    val draftBeforeEdit: ParkedChatDraft? = null,
    /** Unsent edits by chat, without the one in the message box. Read them with [editsOf]. */
    val unsentEdits: Map<String, ChatEdits> = emptyMap(),
    /** Notes the user asked Pagoda to remember; stored only on this device and added to the system message. */
    val memoryItems: List<MemoryItem> = emptyList(),
    val memoryEnabled: Boolean = true,
    /** A short one-off notice (for example "Saved to memory"), shown once and then cleared. */
    val notice: String? = null,
    /** Show the one-time "What's new" sheet: this phone last ran an older Pagoda (see WhatsNew.shouldShow). */
    val whatsNew: Boolean = false,
    /** Settings → Personal: your name, what Pagoda should know about you and how it should reply. */
    val personal: PersonalProfile = PersonalProfile(),
    /** Projects: chats that share instructions and files. Device-local. */
    val projects: List<com.hydrogen.ai.model.Project> = emptyList(),
    /** Settings → Error log: recent failures, newest first. Device-local, with no chat text or keys. */
    val errorLog: List<com.hydrogen.ai.model.ErrorLogEntry> = emptyList(),
    /** Missing entries have loaded normally; only unresolved reads and writes are tracked. */
    val panelProblems: Map<SavedPanel, PanelProblem> = emptyMap(),
    val isDeletingLocalData: Boolean = false,
    /** Set while a reply's photos are being read in parts; null otherwise. Never saved. */
    val photoReading: PhotoReadingStatus? = null,
    /** Set while Pagoda asks before a costly photo send or one that reaches the chat's cap; null otherwise. Never saved. */
    val photoJobPrompt: PhotoJobPrompt? = null,
    /** Set while a reply waits out a busy service before one more try; null otherwise. Never saved. */
    val replyWait: ReplyWait? = null,
    /** When the newest reply was asked for, so a long wait can say how long it has been. Never saved. */
    val replyAsked: ReplyAsked? = null,
    /** Picker work lives only for this screen's ViewModel, never in a saved state bundle. */
    val importingPhotoChats: Set<String> = emptySet(),
    /** A fresh opaque, in-memory opt-in for the current temporary chat. Never contains profile text. */
    internal val temporaryProfileGrant: String? = null,
    /** A provider handoff waiting for the person to read what would be sent. */
    val relayReview: RelayReviewPrompt? = null,
    /** A tool a model wants to use, waiting for a yes or no. */
    val toolAsk: com.hydrogen.ai.mcp.ToolAsk? = null,
    val pictureSheet: PictureSheet? = null,
    val relayOrder: com.hydrogen.ai.data.RelayOrder = com.hydrogen.ai.data.RelayOrder()
) {
    val importingPhotos: Boolean
        get() = activeConversationId in importingPhotoChats


    /** The open chat's project, if it has one that still exists. */
    val activeProject: com.hydrogen.ai.model.Project?
        get() = com.hydrogen.ai.model.Projects.projectOf(activeConversation, projects)

    /**
     * The open chat's saved service and model when they can't be restored, for example an address Pagoda no longer
     * accepts. The next message would go to [relayConfig] instead, so the chat says so. Choosing a model clears it.
     */
    val unavailableConnection: com.hydrogen.ai.model.ChatConnectionPreference?
        get() = activeConversation?.preferredConnection?.takeIf { it.applyTo(relayConfig) == null }

    /**
     * True when the open chat has messages but no saved service, as after restoring a backup. [relayConfig] is then
     * only what was used last, perhaps in another chat, so nothing is sent until the person picks a model or keeps
     * this one. A connection that can't be saved is never asked about, because the answer couldn't be kept.
     */
    val needsConnectionChoice: Boolean
        get() = readiness.configured && activeConversation?.let { it.messages.isNotEmpty() && it.preferredConnection == null } == true &&
            com.hydrogen.ai.model.ChatConnectionPreference.capture(relayConfig) != null

    val activeConversation: Conversation?
        get() = conversations.firstOrNull { it.id == activeConversationId }

    /** The chat list, search and counts: everything except a temporary chat. */
    val savedConversations: List<Conversation>
        get() = conversations.filterNot { it.temporary }

    val isTemporaryChat: Boolean
        get() = activeConversation?.temporary == true

    // A comparison or a photo can pause search. Don't start sending a profile just because a turn can't search.
    internal val activeTemporaryGrant: String?
        get() = temporaryProfileGrant?.takeIf { isTemporaryChat && !personal.isEmpty && !relayConfig.webSearchEnabled }

    internal fun privacyFacts(promptCount: Int, desktopPaired: Boolean, toolServers: Int = 0, chatSync: Boolean = false,
        onlineBackup: Boolean = false, scheduled: Boolean = false) = PrivacyFacts(
        scheduledPrompts = scheduled,
        onDeviceModelChosen = relayConfig.route == ProviderRoute.LOCAL_OFFLINE && relayConfig.isConfigured,
        onlineBackup = onlineBackup,
        chatSync = chatSync,
        route = relayConfig.route,
        endpointUrl = relayConfig.effectiveBaseUrl,
        companionPaired = companion.isPaired,
        chatCount = savedConversations.count { it.messages.isNotEmpty() },
        memoryCount = memoryItems.size,
        memoryEnabled = memoryEnabled,
        savedPromptCount = promptCount,
        hasPersonalProfile = !personal.isEmpty,
        desktopPaired = desktopPaired,
        toolServers = toolServers
    )
}


/** What a handoff to another service would send, shown before anything leaves for it. */
data class RelayReviewPrompt(
    val chatId: String,
    val from: String,
    val to: String,
    val toModel: String,
    val reason: String,
    val carry: String,
    val previousTurns: Int,
    val estimatedTokens: Long,
    val summarized: Boolean,
    val photoCount: Int,
    val continuing: Boolean,
    val messages: List<Pair<com.hydrogen.ai.model.MessageRole, String>>,
    val spendReview: SendReview? = null
)

internal sealed interface ChatSend {
    data object Draft : ChatSend
    /** [continuing] asks only for the rest of a stopped reply. */
    data class Retry(val messageId: String, val continuing: Boolean = false) : ChatSend
    data class Compare(val modelId: String) : ChatSend
}

/** What the selected model would cost and how many photo requests it needs. */
data class SendReview(
    val photos: Int,
    val requests: Int,
    val nanoUsd: Long?,
    val spentNanoUsd: Long,
    val capNanoUsd: Long?,
    val reachesCap: Boolean,
    val recoveringPhotos: Boolean,
    /** Where it would go: the service's name, or the address of a server that is not a known service. */
    val destination: String = "",
    val modelId: String = "",
    /** Sent over plain http to a server on the local network. */
    val unencrypted: Boolean = false,
    /** Earlier requests in this chat with no known cost, so [spentNanoUsd] leaves them out. */
    val unpricedRequests: Int = 0,
    /** Photos and files of the question that a restore couldn't bring back, so it would go without them. */
    val missingFiles: Int = 0
)

/** A one-use review bound to the chat, request and connection that produced the estimate. Never saved. */
class PhotoJobPrompt internal constructor(
    state: ChatUiState,
    internal val action: ChatSend,
    val review: SendReview
) {
    private val chat = state.activeConversation
    private val connection = state.relayConfig
    private val grant = state.activeTemporaryGrant
    private val draft = state.draftText
    private val attachments = state.stagedAttachments
    private val editing = state.editingMessageId

    internal fun matches(state: ChatUiState): Boolean =
        chat == state.activeConversation && connection == state.relayConfig && grant == state.activeTemporaryGrant &&
            (action != ChatSend.Draft || (draft == state.draftText && attachments == state.stagedAttachments &&
                editing == state.editingMessageId))
}
