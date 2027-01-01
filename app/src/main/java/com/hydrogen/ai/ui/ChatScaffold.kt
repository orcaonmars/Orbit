package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitSnackbarHost
import com.hydrogen.ai.ui.components.OrbitTextField
import android.content.res.Resources
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.hydrogen.ai.R
import com.hydrogen.ai.companion.AskPcProposals
import com.hydrogen.ai.model.ChatKeyboardAction
import com.hydrogen.ai.model.ChatKeyboardShortcuts
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.CompareModelsPolicy
import com.hydrogen.ai.model.ContextUsage
import com.hydrogen.ai.model.ContinuePolicy
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationBranch
import com.hydrogen.ai.model.ConversationMarkdownExporter
import com.hydrogen.ai.model.DeleteMessagePolicy
import com.hydrogen.ai.model.EditResendPolicy
import com.hydrogen.ai.model.ImageLimits
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ModelDisplayName
import com.hydrogen.ai.model.PdfMarkdown
import com.hydrogen.ai.model.Persona
import com.hydrogen.ai.model.PhotoReadingPlan
import com.hydrogen.ai.model.PromptLibrary
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.ProviderPresets
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RecentChats
import com.hydrogen.ai.model.RegeneratePolicy
import com.hydrogen.ai.model.ScreenshotPreset
import com.hydrogen.ai.model.ShareAnswer
import com.hydrogen.ai.model.SystemPromptPolicy
import com.hydrogen.ai.model.VerificationState
import com.hydrogen.ai.model.VoiceConversation
import com.hydrogen.ai.model.WebSearch
import com.hydrogen.ai.model.allowsPcProposal
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitDialogAction
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import com.hydrogen.ai.ui.voice.DictationNotice
import com.hydrogen.ai.ui.voice.InAppSpeech
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

@Composable
private fun ChatInstructionsDialog(
    initialText: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    val uiResources = LocalResources.current
    var text by remember(initialText) { mutableStateOf(initialText) }
    OrbitDialog(
        title = uiResources.getString(R.string.ui_chat_instructions),
        onDismiss = onDismiss,
        confirm = OrbitDialogAction(uiResources.getString(R.string.reply_code_save)) { onSave(text) },
        dismiss = OrbitDialogAction(uiResources.getString(R.string.saved_prompts_cancel)) { onDismiss() },
        extra = if (initialText.isBlank()) null else OrbitDialogAction(uiResources.getString(R.string.ui_clear)) { onSave("") }
    ) {
        Text(
            text = uiResources.getString(R.string.ui_sent_as_a_system_prompt_with_every_message_in),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OrbitTextField(
            value = text,
            label = null,
            onValueChange = { text = it.take(SystemPromptPolicy.MAX_LENGTH) },
            placeholder = uiResources.getString(R.string.ui_e_g_you_are_a_concise_coding_assistant_answer),
            minLines = 3,
            maxLines = 8,
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = uiResources.getString(R.string.ui_chat_instructions)
            },
            singleLine = false
        )
        Text(
            text = "${text.length} / ${SystemPromptPolicy.MAX_LENGTH}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatScaffold(
    state: ChatUiState,
    contextUsage: com.hydrogen.ai.model.ContextUsage,
    /** Null when the chat list is already on screen beside the chat (two-pane), so there is no menu button. */
    onOpenDrawer: (() -> Unit)?,
    drawerOpenerFocus: FocusRequester,
    chatDocuments: ChatDocuments,
    requestedFind: String?,
    onFindHandled: () -> Unit,
    onNewChat: () -> Unit,
    /** True starts a temporary chat; false ends it and goes back to the chat that was open before. */
    onTemporaryChat: (Boolean) -> Unit = {},
    onTemporaryProfile: (String, Boolean) -> Unit,
    onKeepConnection: () -> Unit = {},
    /** Null unless this is a good moment to ask about checking for new versions. */
    onUpdateAnswer: ((Boolean) -> Unit)? = null,
    onOpenSettingsHome: () -> Unit,
    /** Opens the project sheet for a project id (from the pill above a project chat). */
    onOpenProject: (String) -> Unit = {},
    onOpenChat: ((String) -> Unit)? = null,
    onTryPhotos: () -> Unit,
    onOpenDesktop: () -> Unit,
    onOpenPrivacy: (() -> Unit)? = null,
    onHidePairing: (() -> Unit)? = null,
    onOpenSettings: () -> Unit,
    onSwitchModel: () -> Unit,
    onSetupProvider: (ProviderPreset) -> Unit,
    onDraftChange: (String) -> Unit,
    onPaste: (typed: String, text: String) -> Unit,
    onUnfoldPaste: (String) -> Unit,
    onQueue: (now: Boolean) -> Unit,
    queueActions: QueueActions,
    onFollowUp: ((FollowUp) -> Boolean)?,
    screenshotShelf: ScreenshotShelf?,
    onScreenshotPreset: (ChatUiState, ScreenshotPreset) -> Unit,
    onPickImages: () -> Unit,
    onTakePhoto: (() -> Unit)?,
    onPickFile: () -> Unit,
    voiceAvailable: Boolean,
    onVoiceInput: () -> Unit,
    /** The recognizer while a dictation is running, else null. */
    dictation: InAppSpeech?,
    /** Why the last dictation stopped early, or a change while it runs; null when there is nothing to say. */
    dictationNotice: DictationNotice? = null,
    speaker: MessageSpeaker,
    voiceChatPhase: VoiceConversation.Phase?,
    /** Voice chat as a bar in place of the message box. Null while it covers the screen or is off. */
    voiceDock: (@Composable () -> Unit)? = null,
    onStartVoiceChat: (() -> Unit)?,
    composerFocus: FocusRequester,
    onRemoveAttachment: (String) -> Unit,
    onClearAttachments: () -> Unit,
    onSend: () -> Unit,
    onCancelSend: () -> Unit,
    onRetryMessage: (String) -> Unit,
    onContinueMessage: (String) -> Unit,
    onShowVersion: (messageId: String, target: Int) -> Unit = { _, _ -> },
    onCompare: (String) -> Unit = {},
    onBranch: (String) -> Unit = {},
    onSwitchBranch: (String) -> Unit = {},
    onDeleteMessage: (String) -> Unit = {},
    onLoadModels: () -> Unit = {},
    onSetSystemPrompt: (conversationId: String, text: String) -> Unit = { _, _ -> },
    onSetSpendCap: (conversationId: String, nanoUsd: Long?) -> Unit = { _, _ -> },
    onEditMessage: (String) -> Unit = {},
    onCancelEdit: () -> Unit = {},
    onReasoningMode: (com.hydrogen.ai.model.ReasoningMode) -> Unit = {},
    onWebSearch: (Boolean) -> Unit = {},
    onPictures: () -> Unit = {},
    onAskPcAction: (messageId: String, action: AskPcCardAction) -> Unit = { _, _ -> }
) {
    val uiResources = LocalResources.current
    var findOpen by rememberSaveable(state.activeConversationId) { mutableStateOf(false) }
    var picks by remember { mutableIntStateOf(0) }
    val photoReading = if (!state.isSending) null else state.photoReading?.takeIf { reading ->
        val messages = state.activeConversation?.messages.orEmpty()
        remember(messages, reading.replyId) {
            messages.asReversed().any {
                it.id == reading.replyId && it.role == MessageRole.ASSISTANT &&
                    (it.status == MessageStatus.DISPATCHED || it.status == MessageStatus.STREAMING)
            }
        }
    }
    var branchesOpen by remember(state.activeConversationId) { mutableStateOf(false) }
    if (branchesOpen && !state.isDeletingLocalData && !state.isTemporaryChat) {
        state.activeConversationId?.let { active ->
            ConversationBranchNavigator(state.conversations, active, onSelect = { id ->
                branchesOpen = false
                onSwitchBranch(id)
            }, onDismiss = { branchesOpen = false })
        }
    }
    var spendOpen by remember(state.activeConversationId) { mutableStateOf(false) }
    if (spendOpen && !state.isDeletingLocalData) {
        state.activeConversation?.let { chat -> ChatSpendDialog(chat, onSetCap = { onSetSpendCap(chat.id, it) }) { spendOpen = false } }
    }
    var editingInstructionsFor by remember { mutableStateOf<Conversation?>(null) }
    editingInstructionsFor?.let { conversation ->
        ChatInstructionsDialog(
            initialText = conversation.systemPrompt,
            onDismiss = { editingInstructionsFor = null },
            onSave = { text ->
                onSetSystemPrompt(conversation.id, text)
                editingInstructionsFor = null
            }
        )
    }
    Scaffold(
        modifier = Modifier.semantics {
            if (voiceChatPhase != null && voiceDock == null) hideFromAccessibility()
        }.onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) {
                false
            } else {
                val action = ChatKeyboardShortcuts.resolve(
                    key = when (event.key) {
                        Key.F -> 'f'
                        Key.O -> 'o'
                        Key.K -> 'k'
                        else -> null
                    },
                    ctrl = event.isCtrlPressed,
                    meta = event.isMetaPressed,
                    shift = event.isShiftPressed,
                    escape = event.key == Key.Escape,
                    hasMessages = !state.activeConversation?.messages.isNullOrEmpty(),
                    findOpen = findOpen,
                    canOpenDrawer = onOpenDrawer != null
                )
                when (action) {
                    ChatKeyboardAction.FIND_IN_CHAT -> { findOpen = true; true }
                    ChatKeyboardAction.NEW_CHAT -> { onNewChat(); true }
                    ChatKeyboardAction.OPEN_CONVERSATIONS -> { onOpenDrawer?.invoke(); true }
                    ChatKeyboardAction.CLOSE_FIND -> { findOpen = false; true }
                    null -> false
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                title = {
                    // Allow long names to scroll without shrinking the user's text or hiding the chevron.
                    if (!state.isLoading) Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(OrbitTheme.shapes.s)
                            .clickable(enabled = !state.isSending, role = Role.Button,
                                onClickLabel = uiResources.getString(R.string.ui_switch_model), onClick = onSwitchModel)
                            .heightIn(min = OrbitTheme.space.touch)
                            .padding(horizontal = OrbitTheme.space.s, vertical = OrbitTheme.space.xs)
                    ) {
                        TopBarModel(
                            // Before a provider works, the default id is an internal placeholder, so the pill asks instead.
                            name = if (state.readiness.configured && state.relayConfig.route == com.hydrogen.ai.model.ProviderRoute.LOCAL_OFFLINE)
                                offlinePickerName(state.relayConfig.modelId)
                            else if (state.readiness.configured) ModelDisplayName.friendly(state.relayConfig.modelId)
                            else uiResources.getString(R.string.top_bar_choose_model),
                            readiness = state.readiness,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(Modifier.width(OrbitTheme.space.xxs))
                        Icon(
                            OrbitIcons.ChevronDown,
                            contentDescription = null,
                            tint = OrbitTheme.colors.muted,
                            modifier = Modifier.size(OrbitTheme.icon.m)
                        )
                    }
                },
                navigationIcon = {
                    if (onOpenDrawer != null) {
                        IconButton(onClick = onOpenDrawer, modifier = Modifier.focusRequester(drawerOpenerFocus)) {
                            Icon(OrbitIcons.Menu, contentDescription = uiResources.getString(R.string.ui_open_conversations))
                        }
                    }
                },
                actions = {
                    // On an empty chat "New chat" would do nothing, so that spot offers a temporary chat instead.
                    // Once a chat has messages it is "New chat" again (which also ends a temporary chat).
                    if (state.activeConversation?.messages.isNullOrEmpty()) {
                        TemporaryChatToggle(on = state.isTemporaryChat, onChange = onTemporaryChat)
                    } else {
                        IconButton(onClick = onNewChat) {
                            Icon(OrbitIcons.NewChat, contentDescription = uiResources.getString(R.string.shortcut_new_chat_short))
                        }
                    }
                    var menuOpen by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(OrbitIcons.MoreHorizontal, contentDescription = uiResources.getString(R.string.ui_more_options))
                        }
                        val conversation = state.activeConversation
                        val shareable = if (menuOpen) conversation?.takeIf(ConversationMarkdownExporter::hasContent) else null
                        OrbitMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            // Empty chats have the switch in the top bar; this is the way in (and out) mid-chat.
                            if (!conversation?.messages.isNullOrEmpty()) {
                                OrbitMenuItem(
                                    text = {
                                        Text(
                                            if (state.isTemporaryChat) uiResources.getString(R.string.ui_end_temporary_chat)
                                            else uiResources.getString(R.string.ui_temporary_chat)
                                        )
                                    },
                                    leadingIcon = { TemporaryChatGlyph(on = state.isTemporaryChat, size = 20.dp) },
                                    onClick = {
                                        menuOpen = false
                                        onTemporaryChat(!state.isTemporaryChat)
                                    }
                                )
                            }
                            if (conversation != null) {
                                OrbitMenuItem(
                                    text = {
                                        Text(
                                            if (conversation.systemPrompt.isNotBlank()) uiResources.getString(R.string.ui_chat_instructions_on)
                                            else uiResources.getString(R.string.ui_chat_instructions)
                                        )
                                    },
                                    leadingIcon = { Icon(OrbitIcons.Edit, contentDescription = null) },
                                    onClick = {
                                        menuOpen = false
                                        editingInstructionsFor = conversation
                                    }
                                )
                            }
                            if (conversation != null && !state.isTemporaryChat && !conversation.temporary && !state.isDeletingLocalData) {
                                OrbitMenuItem(
                                    text = { Text(uiResources.getString(R.string.branch_tree_title)) },
                                    leadingIcon = { Icon(OrbitIcons.Branch, contentDescription = null) },
                                    onClick = { menuOpen = false; branchesOpen = true }
                                )
                            }
                            if (!conversation?.messages.isNullOrEmpty()) {
                                OrbitMenuItem(
                                    text = { Text(uiResources.getString(R.string.ui_chat_info), Modifier.fillMaxWidth()) },
                                    leadingIcon = { Icon(OrbitIcons.Info, contentDescription = null) },
                                    onClick = { menuOpen = false; spendOpen = true }
                                )
                            }
                            if (shareable != null) {
                                OrbitMenuItem(
                                    text = { Text(uiResources.getString(R.string.ui_find_in_conversation)) },
                                    leadingIcon = { Icon(OrbitIcons.Search, contentDescription = null) },
                                    onClick = { menuOpen = false; findOpen = true }
                                )
                                ChatDocumentMenuItems(shareable, chatDocuments) { menuOpen = false }
                            }
                            OrbitMenuItem(
                                text = { Text(uiResources.getString(R.string.studio_settings)) },
                                leadingIcon = { Icon(OrbitIcons.Tune, contentDescription = null) },
                                onClick = { menuOpen = false; onOpenSettingsHome() }
                            )
                        }
                    }
                }
            )
        },
        snackbarHost = { OrbitSnackbarHost() },
        bottomBar = {
            // The microphone may be on, so this stays in reach even during a search.
            if (voiceDock != null) voiceDock()
            // Search normally has the room to itself. Keep the live photo controls reachable during a read.
            else if (!findOpen || photoReading != null) Column {
            if (voiceChatPhase == null) ReplyPlaybackBar(speaker)
            ComposerBar(
                providerReady = state.readiness.configured,
                modelName = ModelDisplayName.friendly(state.relayConfig.modelId),
                onStartVoiceChat = onStartVoiceChat,
                dictation = dictation,
                dictationNotice = dictationNotice,
                contextUsage = contextUsage,
                maxImagesPerRequest = com.hydrogen.ai.model.ImageLimits.batchCap(state.relayConfig),
                draftText = state.draftText,
                stagedAttachments = state.stagedAttachments,
                importingPhotos = state.importingPhotos,
                isSending = state.isSending,
                photoReading = photoReading,
                chatOpen = state.activeConversation?.messages?.isNotEmpty() == true,
                picks = picks,
                onDraftChange = onDraftChange,
                pastes = state.pastes,
                onPaste = onPaste,
                onUnfoldPaste = onUnfoldPaste,
                queued = remember(state.queued, state.activeConversationId) { state.queued.filter { it.chatId == state.activeConversationId } },
                queueActions = queueActions,
                onQueue = onQueue,
                onPickImages = onPickImages,
                screenshotShelf = screenshotShelf,
                onScreenshotPreset = if (dictation != null || voiceChatPhase != null) null else {
                    { onScreenshotPreset(state, it) }
                },
                onTakePhoto = onTakePhoto,
                onPickFile = onPickFile,
                voiceAvailable = voiceAvailable,
                onVoiceInput = onVoiceInput,
                composerFocus = composerFocus,
                onRemoveAttachment = onRemoveAttachment,
                onClearAttachments = onClearAttachments,
                onSend = onSend,
                onCancelSend = onCancelSend,
                isEditing = state.editingMessageId != null,
                onCancelEdit = onCancelEdit,
                reasoningMode = state.relayConfig.reasoningMode,
                reasoningChoices = reasoningOptions(state.relayConfig.route, state.relayConfig.effectiveBaseUrl, state.relayConfig.modelId, state.relayConfig.openRouterReasoningModels),
                cleanApisBudget = com.hydrogen.ai.model.ReasoningPolicy.isCleanApis(state.relayConfig.effectiveBaseUrl),
                onReasoningMode = onReasoningMode,
                searchProvider = WebSearch.supportedBy(state.relayConfig),
                webSearch = state.relayConfig.webSearchEnabled,
                onWebSearch = onWebSearch,
                onPictures = onPictures.takeIf { state.editingMessageId == null &&
                    com.hydrogen.ai.model.PictureModel.offered(state.relayConfig).isNotEmpty() }
            )
            }
        }
    ) { innerPadding ->
        ChatBodyContent(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            state = state,
            onOpenSettings = onOpenSettings,
            onSetupProvider = onSetupProvider,
            onTryPhotos = onTryPhotos,
            onOpenDesktop = onOpenDesktop,
            onOpenPrivacy = onOpenPrivacy,
            onHidePairing = onHidePairing,
            onRetryMessage = onRetryMessage,
            onContinueMessage = onContinueMessage,
            onShowVersion = onShowVersion,
            onCompare = onCompare,
            onTemporaryProfile = onTemporaryProfile,
            onBranch = onBranch,
            onDeleteMessage = onDeleteMessage,
            // Hidden during voice chat: that loop sends what you say, not taps.
            onLoadModels = onLoadModels,
            onDraftChange = onDraftChange,
            onFollowUp = if (onFollowUp == null || findOpen || requestedFind != null) null else { choice ->
                if (!findOpen && onFollowUp(choice)) {
                    picks++
                    // A pane change can detach the field. The draft still belongs to this chat.
                    runCatching { composerFocus.requestFocus() }
                }
            },
            onEditMessage = onEditMessage,
            onSetSystemPrompt = onSetSystemPrompt,
            onAskPcAction = onAskPcAction,
            onOpenProject = onOpenProject,
            speaker = speaker,
            readingPhotoReplyId = photoReading?.replyId,
            replyWait = state.replyWait?.takeIf { state.isSending },
            findOpen = findOpen || requestedFind != null,
            requestedFind = requestedFind,
            onFindHandled = { findOpen = true; onFindHandled() },
            onCloseFind = { findOpen = false },
            onOpenChat = onOpenChat,
            onPickImages = onPickImages,
            onKeepConnection = onKeepConnection,
            onUpdateAnswer = onUpdateAnswer
        )
    }
}

private fun flippedLately(at: LongArray) = android.os.SystemClock.uptimeMillis() - at[0] < 1_000

@Composable
internal fun ChatBodyContent(
    modifier: Modifier,
    speaker: MessageSpeaker,
    state: ChatUiState,
    onOpenSettings: () -> Unit,
    onSetupProvider: (ProviderPreset) -> Unit,
    onTryPhotos: () -> Unit = {},
    onOpenDesktop: () -> Unit,
    onOpenPrivacy: (() -> Unit)? = null,
    onHidePairing: (() -> Unit)? = null,
    onRetryMessage: (String) -> Unit,
    onContinueMessage: (String) -> Unit,
    onShowVersion: (messageId: String, target: Int) -> Unit,
    onCompare: (String) -> Unit,
    onBranch: (String) -> Unit,
    onLoadModels: () -> Unit,
    onDraftChange: (String) -> Unit,
    onEditMessage: (String) -> Unit,
    onSetSystemPrompt: (conversationId: String, text: String) -> Unit,
    onAskPcAction: (messageId: String, action: AskPcCardAction) -> Unit,
    onOpenProject: (String) -> Unit = {},
    onDeleteMessage: (String) -> Unit = {},
    readingPhotoReplyId: String? = null,
    replyWait: ReplyWait? = null,
    findOpen: Boolean = false,
    requestedFind: String? = null,
    onFindHandled: () -> Unit = {},
    onCloseFind: () -> Unit = {},
    onTemporaryProfile: (String, Boolean) -> Unit = { _, _ -> },
    onFollowUp: ((FollowUp) -> Unit)? = null,
    onOpenChat: ((String) -> Unit)? = null,
    onPickImages: (() -> Unit)? = null,
    onKeepConnection: () -> Unit = {},
    onUpdateAnswer: ((Boolean) -> Unit)? = null
) {
    val uiResources = LocalResources.current
    val readinessContext = LocalContext.current
    val readinessCopy = remember(readinessContext, uiResources.configuration) { ProviderCopy(readinessContext, uiResources) }
    val sharedWords = remember(uiResources, uiResources.configuration) { shareWords(uiResources) }
    val chat = state.activeConversation
    val messages = chat?.messages.orEmpty()
    // Written while composing, not in an effect: a chat that crashes here never gets as far as an effect.
    val crashGuard = LocalChatCrashGuard.current
    crashGuard?.onScreen = chat?.takeIf { messages.isNotEmpty() && !it.temporary && !state.isTemporaryChat }?.id
    val plain = messages.isNotEmpty() && chat != null && crashGuard != null && chat.id in crashGuard.plainChats
    val incoming = rememberIncomingTurn(state.activeConversationId, messages, state.isSending)
    val motion = OrbitTheme.motion
    // What the screen, copy, share and read-aloud use: replies without their hidden ```orbit-pc block.
    val shownMessages = remember(messages) {
        // Only format rows that are requested. New deltas never need to parse the entire history.
        object : AbstractList<ChatMessage>() {
            private val formatted = mutableMapOf<Int, ChatMessage>()
            override val size = messages.size
            override fun get(index: Int) = formatted.getOrPut(index) { displayMessage(messages[index]) }
        }
    }
    var findQuery by rememberSaveable(state.activeConversationId) { mutableStateOf("") }
    var findPosition by rememberSaveable(state.activeConversationId) { mutableIntStateOf(0) }
    val searchTerm = requestedFind ?: findQuery
    val findMatches = remember(shownMessages, searchTerm, findOpen) {
        if (findOpen) com.hydrogen.ai.model.ChatFind.matches(shownMessages, searchTerm) else emptyList()
    }
    LaunchedEffect(requestedFind) {
        if (requestedFind != null) {
            findQuery = requestedFind
            findPosition = com.hydrogen.ai.model.ChatFind.drawerPosition(shownMessages, findMatches, requestedFind)
            onFindHandled()
        }
    }
    val selectedMatch = findMatches.getOrNull(findPosition.coerceIn(0, (findMatches.size - 1).coerceAtLeast(0)))
    // Failure steps name the current connection's service and key page (same lookups the settings sheet uses).
    val errorService = remember(state.relayConfig.route, state.relayConfig.effectiveBaseUrl) {
        com.hydrogen.ai.model.ProviderPresets.serviceNameFor(state.relayConfig.route, state.relayConfig.effectiveBaseUrl)
    }
    val errorKeyPage = remember(state.relayConfig) {
        errorService?.let { keyPageFor(com.hydrogen.ai.model.ProviderPresets.detect(state.relayConfig)) }
    }
    val errorOwnServer = remember(state.relayConfig.effectiveBaseUrl, errorService) {
        errorService == null && (state.relayConfig.route == ProviderRoute.PC_MODEL ||
            com.hydrogen.ai.model.LocalServerPresets.isPrivateServer(state.relayConfig.effectiveBaseUrl))
    }
    var showCompare by remember { mutableStateOf(false) }
    val canCompare = !state.isSending && CompareModelsPolicy.canCompare(messages)
    if (showCompare && canCompare) {
        val baseUrl = state.relayConfig.baseUrl
        CompareModelsDialog(
            // A list from another server's URL would offer models this one does not have.
            modelList = state.modelList.takeIf { it.isLoading || it.baseUrl == baseUrl } ?: ModelListUiState(),
            answered = CompareModelsPolicy.answeredModels(messages),
            onLoadModels = onLoadModels,
            onDismiss = { showCompare = false },
            onAsk = { model ->
                showCompare = false
                onCompare(model)
            }
        )
    }
    // Stop reading aloud when the user switches to another chat.
    LaunchedEffect(state.activeConversationId) { speaker.stop() }
    Column(modifier = modifier) {
        ChatNotices { room ->
            if (findOpen) {
                BackHandler { onCloseFind() }
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = OrbitTheme.space.m, vertical = OrbitTheme.space.xs)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OrbitTextField(
                                value = findQuery,
                                onValueChange = {
                                    findQuery = com.hydrogen.ai.model.ChatFind.boundQuery(it)
                                    findPosition = 0
                                },
                                singleLine = true, label = uiResources.getString(R.string.ui_find_in_chat), modifier = Modifier.weight(1f).focusRequester(focus)
                            )
                            IconButton(onClick = onCloseFind) { Icon(OrbitIcons.Close, contentDescription = uiResources.getString(R.string.ui_close_search)) }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(when {
                                findQuery.isBlank() -> uiResources.getString(R.string.ui_search_this_conversation)
                                findMatches.isEmpty() -> uiResources.getString(R.string.ui_no_matching_messages)
                                else -> uiResources.getString(R.string.ui_message_of, findPosition.coerceIn(0, findMatches.lastIndex) + 1, findMatches.size)
                            }, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f)
                                .semantics { liveRegion = LiveRegionMode.Polite })
                            IconButton(onClick = { findPosition = com.hydrogen.ai.model.ChatFind.step(findPosition, -1, findMatches.size) },
                                enabled = findMatches.isNotEmpty()) { Icon(OrbitIcons.ChevronUp, contentDescription = uiResources.getString(R.string.ui_previous_match)) }
                            IconButton(onClick = { findPosition = com.hydrogen.ai.model.ChatFind.step(findPosition, 1, findMatches.size) },
                                enabled = findMatches.isNotEmpty()) { Icon(OrbitIcons.ChevronDown, contentDescription = uiResources.getString(R.string.ui_next_match)) }
                        }
                        selectedMatch?.let { index ->
                            val preview = com.hydrogen.ai.model.ChatFind.preview(shownMessages[index], findQuery)
                            if (preview.isNotBlank()) {
                                Text(preview, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = OrbitTheme.space.xs))
                            }
                        }
                    }
                }
            }
            AnimatedVisibility(
                visible = state.isTemporaryChat,
                enter = fadeIn(motion.enter()) + expandVertically(motion.enter()),
                exit = fadeOut(motion.tap()) + shrinkVertically(motion.enter())
            ) {
                TemporaryChatBanner(state, onTemporaryProfile)
            }
            // An empty project chat names its project in the start screen's heading instead.
            val project = state.activeProject
            if (project != null && messages.isNotEmpty()) {
                ProjectChatBanner(name = project.name, onClick = { onOpenProject(project.id) })
            }
            // One notice at a time, the most important first: where the next message goes, then what the next message
            // leaves out, then the standing hints.
            val updateNotice = onUpdateAnswer?.let { updateNotice(it) }
            val notices = buildList {
                val current = state.relayConfig
                val place = connectionPlace(current.route, current.effectiveBaseUrl, uiResources)
                val keep = ChatNoticeAction(uiResources.getString(R.string.chat_connection_keep, current.modelId), onKeepConnection)
                val unavailable = state.unavailableConnection
                if (unavailable != null && state.readiness.configured) {
                    add(ChatNotice(NoticeKind.WARNING, uiResources.getString(R.string.chat_connection_unavailable,
                        unavailable.modelId.take(80), connectionPlace(unavailable.route, unavailable.baseUrl, uiResources),
                        current.modelId, place), keep))
                }
                if (state.needsConnectionChoice) {
                    add(ChatNotice(NoticeKind.WARNING,
                        uiResources.getString(R.string.chat_connection_missing, current.modelId, place), keep))
                }
                if (state.preflightWarnings.isNotEmpty()) {
                    add(ChatNotice(NoticeKind.WARNING, state.preflightWarnings.joinToString("\n") { readinessCopy.message(it) }))
                }
                // On an empty chat the start screen already offers "Connect a model"; only nag mid-conversation,
                // and not when the newest message's own error card already says the same thing with a Set up button.
                val lastSaysNotConnected = messages.lastOrNull()?.let {
                    it.status == MessageStatus.FAILED && it.error?.category == ProviderErrorCategory.UNCONFIGURED
                } == true
                if (!state.readiness.configured && messages.isNotEmpty() && !lastSaysNotConnected) {
                    add(ChatNotice(if (state.readiness.failed) NoticeKind.ERROR else NoticeKind.WARNING,
                        readinessCopy.message(state.readiness.statusDetail),
                        ChatNoticeAction(uiResources.getString(R.string.ui_set_up), onOpenSettings)))
                }
                if (plain) {
                    add(ChatNotice(NoticeKind.INFO, uiResources.getString(R.string.plain_chat_notice),
                        ChatNoticeAction(uiResources.getString(R.string.plain_chat_show_normally)) {
                            crashGuard.showNormally(chat.id)
                        }))
                }
                // Never on top of something that needs attention first.
                if (isEmpty()) updateNotice?.let(::add)
            }
            NoticeStack(notices, room)
        }

        Box(Modifier.fillMaxSize()) {
        if (messages.isNotEmpty() && plain) {
            key(chat.id) { PlainChat(messages, selectedMatch.takeIf { findOpen }) }
        } else if (messages.isNotEmpty()) {
            val chatId = state.activeConversationId
            val listState = key(chatId) { rememberLazyListState(initialFirstVisibleItemIndex = messages.size) }
            var followingLatest by rememberSaveable(chatId) { mutableStateOf(true) }
            val latestUserId = messages.lastOrNull { it.role == MessageRole.USER }?.id
            var observedUserId by remember(chatId) { mutableStateOf(latestUserId) }
            val lastIndex = messages.lastIndex
            val anchorHeight = with(LocalDensity.current) { 1.dp.roundToPx() }
            // A version flip is reading in place, even if the restored branch contains a new user id.
            val flippedAt = remember(chatId) { longArrayOf(0L) }
            val nearEnd = with(LocalDensity.current) { ChatScrollPolicy.NEAR_END_DP.dp.roundToPx() }
            val writing by rememberUpdatedState(messages.last().status.let {
                it == MessageStatus.DISPATCHED || it == MessageStatus.STREAMING
            })
            val newestIndex by rememberUpdatedState(lastIndex)
            val userScroll = remember(listState, nearEnd, anchorHeight) {
                fun toEnd(): Int {
                    val info = listState.layoutInfo
                    val reply = info.visibleItemsInfo.lastOrNull { it.index == newestIndex } ?: return Int.MAX_VALUE
                    return ChatScrollPolicy.remaining(reply.offset + reply.size,
                        info.mainAxisItemSpacing + anchorHeight + info.afterContentPadding, info.viewportEndOffset)
                }
                object : NestedScrollConnection {
                    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                        if (source == NestedScrollSource.UserInput && available.y > 0f && listState.canScrollBackward) {
                            followingLatest = ChatScrollPolicy.afterUserScroll(followingLatest, true, false)
                        }
                        return Offset.Zero
                    }

                    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                        // While a reply is being written its end keeps moving, so close to it counts.
                        if (consumed.y < 0f && (!listState.canScrollForward || writing && toEnd() <= nearEnd)) {
                            followingLatest = ChatScrollPolicy.afterUserScroll(followingLatest, false, true)
                        }
                        return Offset.Zero
                    }
                }
            }
            LaunchedEffect(findOpen, selectedMatch) {
                if (findOpen) {
                    followingLatest = false
                    if (selectedMatch != null) listState.scrollToItem(selectedMatch)
                }
            }
            LaunchedEffect(chatId, latestUserId, lastIndex, followingLatest, findOpen, motion) {
                val sent = latestUserId != null && latestUserId != observedUserId
                observedUserId = latestUserId
                val flipped = flippedLately(flippedAt)
                if (findOpen || !ChatScrollPolicy.shouldFollow(followingLatest, sent, flipped)) return@LaunchedEffect
                if (sent) {
                    followingLatest = true
                    listState.scrollToItem(lastIndex + 1)
                }
                // Watch geometry, never the token count or the offset changed by our own scroll.
                snapshotFlow {
                    val info = listState.layoutInfo
                    info.visibleItemsInfo.lastOrNull { it.index == lastIndex }?.size to info.viewportEndOffset
                }.collectLatest { (height, _) ->
                    if (!followingLatest || !listState.canScrollForward) return@collectLatest
                    if (height == null) {
                        // Following, but the newest message is off screen: a rotation or a bigger font kept the old
                        // first row in a shorter window. Go back to the end rather than strand the reader with no jump.
                        listState.scrollToItem(lastIndex + 1)
                        return@collectLatest
                    }
                    val info = listState.layoutInfo
                    val reply = info.visibleItemsInfo.lastOrNull { it.index == lastIndex } ?: return@collectLatest
                    val remaining = ChatScrollPolicy.remaining(
                        reply.offset + reply.size, info.mainAxisItemSpacing + anchorHeight + info.afterContentPadding,
                        info.viewportEndOffset
                    )
                    if (remaining == 0) return@collectLatest
                    if (motion.reduced) listState.scrollToItem(lastIndex + 1)
                    else listState.animateScrollBy(remaining.toFloat(), tween(motion.followMs, easing = motion.standardEasing))
                }
            }
            val showJump by remember(listState) {
                derivedStateOf { listState.canScrollForward && !followingLatest }
            }
            val jumpScope = rememberCoroutineScope()
            Box(modifier = Modifier.fillMaxSize()) {
            // Above the list: screen readers skip a node that something else covers.
            ReplyAnnouncer(chatId, messages.last(), Modifier.align(Alignment.TopCenter).zIndex(1f)) { error ->
                readinessCopy.message(error, state.isTemporaryChat || chat?.temporary == true)
            }
            // A 1 dp line under the top bar fades in once the conversation scrolls beneath it.
            val scrolledUnder by remember(listState) { derivedStateOf { listState.canScrollBackward } }
            val topLineAlpha by animateFloatAsState(
                targetValue = if (scrolledUnder) 1f else 0f,
                animationSpec = motion.enter(),
                label = "top-line"
            )
            HorizontalDivider(
                modifier = Modifier.align(Alignment.TopCenter).zIndex(1f).graphicsLayer { alpha = topLineAlpha },
                color = OrbitTheme.colors.line,
                thickness = 1.dp
            )
            val lastBusy = remember(messages) {
                lazy(LazyThreadSafetyMode.NONE) { messages.indexOfLast { it.hasSideEffectsInProgress } }
            }
            val firstUnsettled = remember(messages) {
                lazy(LazyThreadSafetyMode.NONE) { messages.indexOfFirst(ConversationBranch::unsettled) }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().nestedScroll(userScroll).orbitArrival(chatId),
                contentPadding = PaddingValues(horizontal = OrbitTheme.space.l, vertical = OrbitTheme.space.m),
                verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.l)
            ) {
                itemsIndexed(shownMessages, key = { _, it -> it.id }, contentType = { _, it -> it.role }) { index, message ->
                    val isLast = index == messages.lastIndex
                    // Parsed from the stored reply (the shown copy has the block removed), once it has finished.
                    val stored = messages[index]
                    val photos = answerPhotos(chatId, shownMessages, index, includeUnfinishedPreset = true)
                    val preset = photos?.preset
                    val askPc = if (preset == null && stored.allowsPcProposal) {
                        remember(stored.content) { AskPcProposals.parse(stored.content) }
                    } else {
                        null
                    }
                    // Landscape and tablets: keep lines at a readable length, centred, instead of
                    // stretching replies edge to edge. Phones in portrait are narrower than the cap.
                    Box(
                        // Another version of a turn fades in over the one it replaces. Nothing else fades in here.
                        modifier = Modifier.fillMaxWidth().animateItem(
                            fadeInSpec = if (motion.reduced || !flippedLately(flippedAt)) null else motion.enter(),
                            placementSpec = null,
                            fadeOutSpec = if (motion.reduced) null else motion.enter()
                        ).turnArrival(incoming, index),
                        contentAlignment = Alignment.TopCenter
                    ) {
                    MessageItem(
                        message = message,
                        isSending = state.isSending,
                        temporaryChat = state.isTemporaryChat || chat?.temporary == true,
                        onRetry = { onRetryMessage(message.id) },
                        onContinue = if (isLast && message.status == MessageStatus.CANCELLED && ContinuePolicy.canContinue(
                                messages, message.id, ImageLimits.batchCap(state.relayConfig))
                        ) ({ onContinueMessage(message.id) }) else null,
                        askedAtEpochMs = state.replyAsked?.takeIf { it.replyId == message.id }?.atEpochMs,
                        // One row, under the newest reply, and only while the message box is empty.
                        followUps = if (onFollowUp == null || !isLast || state.draftText.isNotEmpty() ||
                            chat == null || chat.temporary ||
                            message.role != MessageRole.ASSISTANT || message.status != MessageStatus.COMPLETED
                        ) null else {
                            { FollowUpChips(chat, index, state.canDraftFollowUp, onFollowUp) }
                        },
                        // Flipping waits while a reply is on its way or a message is being edited.
                        versionsEnabled = !state.isSending && state.editingMessageId == null,
                        onShowVersion = { target ->
                            flippedAt[0] = android.os.SystemClock.uptimeMillis()
                            followingLatest = false
                            onShowVersion(message.id, target)
                        },
                        newest = isLast,
                        canRegenerate = isLast &&
                            RegeneratePolicy.modeFor(messages, message.id) == RegeneratePolicy.Mode.REGENERATE,
                        modelLabel = if (CompareModelsPolicy.showsModelLabel(messages, index)) {
                            ModelDisplayName.friendlyAmong(message.modelId, messages.map { it.modelId })
                        } else {
                            null
                        },
                        onCompare = if (isLast && canCompare) ({ showCompare = true }) else null,
                        // A branch takes this exact visible, settled message. A temporary chat must never become saved.
                        onBranch = if (
                            !state.isTemporaryChat && chat?.temporary != true && !state.isSending &&
                            !state.isDeletingLocalData && state.editingMessageId == null && ConversationBranch.canFork(stored) &&
                            (firstUnsettled.value == -1 || firstUnsettled.value > index)
                        ) {
                            { onBranch(message.id) }
                        } else {
                            null
                        },
                        shareText = if (message.role == MessageRole.ASSISTANT) ShareAnswer.text(shownMessages, index, sharedWords) else null,
                        offerPdf = preset == null && PdfMarkdown.offersPdf(shownMessages, index),
                        // The edit policy scans the transcript, so only an open sheet asks it. The actions a screen
                        // reader lists are read for every row on screen.
                        canEdit = { opened ->
                            !state.importingPhotos && !state.isSending && message.role == MessageRole.USER &&
                                lastBusy.value < index &&
                                (!opened || EditResendPolicy.canEdit(messages, message.id, state.isSending))
                        },
                        isBeingEdited = message.id == state.editingMessageId,
                        onEdit = { onEditMessage(message.id) },
                        removedWith = {
                            if (state.isSending || state.editingMessageId != null) emptyList()
                            else DeleteMessagePolicy.removedAt(messages, index)
                        },
                        onDelete = {
                            if (speaker.speakingId == message.id) speaker.stop()
                            onDeleteMessage(message.id)
                        },
                        isSpeaking = speaker.speakingId == message.id,
                        onToggleSpeak = { speaker.toggle(message.id, PdfMarkdown.plainText(message.content)) },
                        onOpenSettings = onOpenSettings,
                        serviceName = errorService,
                        keyPage = errorKeyPage,
                        ownServer = errorOwnServer,
                        readingPhotos = readingPhotoReplyId == message.id,
                        waitLabel = replyWait?.takeIf { it.replyId == message.id }?.label?.let { readinessCopy.message(it) },
                        replyPhotos = photos,
                        screenshotResult = preset != null,
                        extra = if (preset != null) {
                            {
                                ScreenshotReply(
                                    preset, message, photos, filtered = message.content != stored.content,
                                    canSave = !state.isTemporaryChat && !state.isDeletingLocalData
                                )
                            }
                        } else askPc?.let { proposal ->
                            {
                                AskPcSuggestionCard(
                                    proposal = proposal,
                                    model = AskPcCard.model(state.companion, message.id),
                                    onAction = { action -> onAskPcAction(message.id, action) }
                                )
                            }
                        },
                        modifier = Modifier.widthIn(max = MESSAGE_COLUMN_MAX_WIDTH).then(
                            if (findOpen && index == selectedMatch)
                                Modifier.border(1.dp, OrbitTheme.colors.accent, OrbitTheme.shapes.m).padding(OrbitTheme.space.xs)
                            else Modifier
                        )
                    )
                    }
                }
                // Suggestions belong to their reply. Keep the end anchor at the same list index.
                item(key = "conversation-end") { Spacer(Modifier.height(1.dp)) }
            }
            // Qualified: the enclosing Column would otherwise pick ColumnScope.AnimatedVisibility.
            androidx.compose.animation.AnimatedVisibility(
                visible = showJump && !findOpen,
                enter = fadeIn(motion.enter()),
                exit = fadeOut(motion.tap()),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = OrbitTheme.space.m)
            ) {
                SmallFloatingActionButton(
                    onClick = {
                        jumpScope.launch {
                            followingLatest = true
                            listState.scrollToItem(messages.size)
                        }
                    },
                    // A round button in the page colour with a thin outline, so it never reads as part of a
                    // message bubble it floats over (user bubbles use surfaceVariant).
                    shape = CircleShape,
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                ) {
                    Icon(OrbitIcons.ChevronDown, contentDescription = stringResource(R.string.chat_jump_to_latest))
                }
            }
            }
        }
        // The start screen fades while the first turn lifts in. Another chat replaces it at once.
        key(state.activeConversationId) {
            androidx.compose.animation.AnimatedVisibility(
                visible = messages.isEmpty(), enter = EnterTransition.None, exit = fadeOut(motion.tap())
            ) {
                Box(Modifier.leaving(transition.targetState == EnterExitState.PostExit)) {
                    EmptyChatPlaceholder(
                        configured = state.readiness.configured,
                        onOpenSettings = onOpenSettings,
                        onSetupProvider = onSetupProvider,
                        onTryPhotos = onTryPhotos,
                        onOpenDesktop = onOpenDesktop,
                        onOpenPrivacy = onOpenPrivacy,
                        onUsePrompt = { onDraftChange(PromptLibrary.insertIntoDraft(state.draftText, it)) },
                        systemPrompt = state.activeConversation?.systemPrompt.orEmpty(),
                        temporary = state.isTemporaryChat,
                        project = state.activeProject,
                        modelId = state.relayConfig.modelId,
                        onHidePairing = onHidePairing,
                        onPickPersona = state.activeConversationId?.let { id ->
                            { persona: Persona? -> onSetSystemPrompt(id, persona?.instructions.orEmpty()) }
                        },
                        recentChats = remember(state.conversations, state.activeConversationId) {
                            RecentChats.pick(state.conversations, state.activeConversationId)
                        },
                        onOpenChat = onOpenChat,
                        onPickImages = onPickImages,
                        photosPerRequest = PhotoReadingPlan.perRequest(
                            com.hydrogen.ai.model.ImageLimits.batchCap(state.relayConfig)
                        )
                    )
                }
            }
        }
        }
    }
}

/** Apply privacy filtering before preparing any incremental Markdown for display. */
private fun displayMessage(message: ChatMessage): ChatMessage {
    if (message.role != MessageRole.ASSISTANT) return message
    val visible = AskPcProposals.displayText(message.content)
    val shown = if (message.status == MessageStatus.STREAMING || message.status == MessageStatus.DISPATCHED) {
        com.hydrogen.ai.model.StreamingMarkdown.preview(visible)
    } else visible
    return if (shown == message.content) message else message.copy(content = shown)
}

/** The service's name, or only the host of a server that isn't a known service. A saved address can hold more. */
private fun connectionPlace(route: ProviderRoute, baseUrl: String, resources: Resources): String =
    com.hydrogen.ai.model.PcServer.ofUrl(baseUrl)?.title ?: ProviderPresets.serviceNameFor(route, baseUrl) ?: com.hydrogen.ai.model.PrivacySummary.hostOf(baseUrl)
        ?: resources.getString(R.string.ui_the_service)

/** System font scale above which side-by-side layouts switch to stacked ones. */
internal const val LARGE_FONT_SCALE = 1.3f

/** Messages never stretch wider than this (landscape, tablets, foldables): ~80 characters per line. */
internal val MESSAGE_COLUMN_MAX_WIDTH = OrbitTheme.width.chat

/** A check of the address or the key came back wrong, as opposed to nothing being set up yet. */
internal val ProviderReadiness.failed: Boolean
    get() = relayReachable == VerificationState.FAIL || authenticated == VerificationState.FAIL

/**
 * ORBIT_DESIGN "Header": the model name in 15 at weight 600. When nothing is connected, a warning mark and the words say
 * so under the name, or instead of it where large text leaves no room for two lines.
 */
@Composable
internal fun TopBarModel(name: String, readiness: ProviderReadiness, modifier: Modifier = Modifier) {
    val offline = !readiness.configured || readiness.failed
    val roomForBoth = LocalDensity.current.fontScale <= 1.5f
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (!offline || roomForBoth) Text(
            text = name,
            color = OrbitTheme.colors.text,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.horizontalScroll(rememberScrollState())
        )
        if (offline) {
            val words = LocalResources.current.getString(R.string.top_bar_not_connected)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs),
                modifier = Modifier.clearAndSetSemantics {
                    contentDescription = if (roomForBoth) words else "$words, $name"
                }
            ) {
                Icon(OrbitIcons.Warning, contentDescription = null, modifier = Modifier.size(OrbitTheme.icon.s),
                    tint = if (readiness.failed) OrbitTheme.colors.negative else OrbitTheme.colors.warning)
                Text(words, style = if (roomForBoth) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                    color = OrbitTheme.colors.muted, maxLines = 1)
            }
        }
    }
}
