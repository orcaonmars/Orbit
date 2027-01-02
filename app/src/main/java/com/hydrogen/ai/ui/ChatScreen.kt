package com.hydrogen.ai.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import com.hydrogen.ai.ui.components.OrbitNotices
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydrogen.ai.R
import com.hydrogen.ai.data.DocumentImporter
import com.hydrogen.ai.data.LocalAttachmentStorage
import com.hydrogen.ai.data.PromptLibraryStore
import com.hydrogen.ai.data.StartScreenStore
import com.hydrogen.ai.desktop.DeskModelDraft
import com.hydrogen.ai.desktop.DeskFix
import com.hydrogen.ai.desktop.DesktopEntry
import com.hydrogen.ai.model.AdaptiveLayout
import com.hydrogen.ai.model.AppearancePrefs
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ContextUsage
import com.hydrogen.ai.model.PastedText
import com.hydrogen.ai.model.PhotoReadingPlan
import com.hydrogen.ai.model.PromptLibrary
import com.hydrogen.ai.model.PromptPackCodec
import com.hydrogen.ai.model.PromptTemplate
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.QuickAction
import com.hydrogen.ai.model.SavedConnection
import com.hydrogen.ai.model.SavedPrompt
import com.hydrogen.ai.model.ScreenshotPreset
import com.hydrogen.ai.model.SharedContent
import com.hydrogen.ai.model.VoiceInputPolicy
import com.hydrogen.ai.model.WebSearch
import com.hydrogen.ai.ui.theme.longPress
import com.hydrogen.ai.ui.theme.LocalAppearanceController
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import com.hydrogen.ai.ui.theme.lightTick
import com.hydrogen.ai.ui.voice.DictationNotice
import com.hydrogen.ai.ui.voice.DictationNoticeRow
import com.hydrogen.ai.ui.voice.DictationToolbar
import com.hydrogen.ai.ui.voice.InAppSpeech
import com.hydrogen.ai.ui.voice.MicrophoneOffDialog
import com.hydrogen.ai.ui.voice.VoiceChatOverlay
import com.hydrogen.ai.ui.voice.VoiceDock
import com.hydrogen.ai.ui.voice.rememberChatVoice
import com.hydrogen.ai.ui.voice.speechNotice
import com.hydrogen.ai.ui.visual.LocalVisualMessage
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class ChatBackAction {
    CLOSE_DRAWER,
    CANCEL_EDIT,
    BACKGROUND_APP
}

internal fun resolveChatBackAction(drawerOpen: Boolean, isEditing: Boolean): ChatBackAction = when {
    drawerOpen -> ChatBackAction.CLOSE_DRAWER
    isEditing -> ChatBackAction.CANCEL_EDIT
    else -> ChatBackAction.BACKGROUND_APP
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    sharedContent: SharedContent? = null,
    onSharedContentConsumed: () -> Unit = {},
    quickAction: QuickAction? = null,
    onQuickActionConsumed: () -> Unit = {},
    onContentReady: () -> Unit = {},
    desktopAlertToken: String? = null,
    onDesktopAlertClosed: () -> Unit = {},
    fixPicture: String? = null,
    onFixPictureTaken: () -> Unit = {}
) {
    val uiResources = LocalResources.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val updates = com.hydrogen.ai.update.LocalUpdateCheck.current
    val crashReports = com.hydrogen.ai.data.LocalCrashReports.current
    // Someone who opened Pagoda to do one thing is asked about new versions another time.
    val openedForATask = rememberSaveable { sharedContent != null || quickAction != null || desktopAlertToken != null || fixPicture != null }
    val app = LocalContext.current.applicationContext
    state.photoJobPrompt?.let { prompt ->
        PhotoJobDialog(prompt.review, onSend = { viewModel.confirmPhotoJob(prompt) },
            onDismiss = { viewModel.dismissPhotoJob(prompt) })
    }
    val attachmentStorage = remember(app) { LocalAttachmentStorage(File(app.filesDir, "hydrogen_attachments")) }
    // Hand off once, even while saved chats are loading. The Activity need not outlive the copies.
    LaunchedEffect(sharedContent) {
        val shared = sharedContent ?: return@LaunchedEffect
        val importFiles: suspend (String, List<String>) -> Unit = { target, uris ->
            // A mixed share has no single type: its photos go with the photos, without the limit on documents.
            val (photos, files) = withContext(Dispatchers.IO) {
                uris.map { it.toUri() }.partition { uri ->
                    runCatching { app.contentResolver.getType(uri) }.getOrNull()?.startsWith("image/", ignoreCase = true) == true
                }
            }
            if (photos.isNotEmpty()) viewModel.importPhotos(target, photos.size, intoDraft = true) { attachmentStorage.importContentUri(app, photos[it]) }
            if (files.isNotEmpty()) {
                importDocuments(app, files, target, viewModel, DocumentImporter(attachmentStorage), attachmentStorage, intoDraft = true)
            }
        }
        viewModel.receiveShare(shared, importFiles) { index ->
            attachmentStorage.importContentUri(app, shared.imageUris[index].toUri(), shared.declaredImageType)
        }
        onSharedContentConsumed()
    }
    if (state.isLoading) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
            OrbitIndicator(
                spinning = true,
                size = 44.dp,
                modifier = Modifier.semantics { contentDescription = uiResources.getString(R.string.ui_loading_your_chats) }
            )
        }
        // Quick actions stay unconsumed until the saved history is available.
        return
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onContentReady()
        onDispose { }
    }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { viewModel.saveDraftNow() }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    // Opening the chat list (by tap or swipe) puts the keyboard away so it doesn't cover the list.
    val drawerFocus = androidx.compose.ui.platform.LocalFocusManager.current
    val drawerKeyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(drawerState.targetValue) {
        if (drawerState.targetValue == DrawerValue.Open) {
            drawerFocus.clearFocus()
            drawerKeyboard?.hide()
        }
    }
    // System Back closes the open chat list instead of leaving the app. With the list
    // closed, Back only sends Hydrogen to the background: finishing the activity would
    // clear the ViewModel and cancel a reply that is still streaming.
    val backContext = LocalContext.current
    val backActivity = remember(backContext) {
        generateSequence(backContext) { (it as? android.content.ContextWrapper)?.baseContext }
            .filterIsInstance<Activity>().firstOrNull()
    }
    BackHandler(enabled = backActivity != null || drawerState.isOpen || state.editingMessageId != null) {
        when (resolveChatBackAction(drawerOpen = drawerState.isOpen, isEditing = state.editingMessageId != null)) {
            ChatBackAction.CLOSE_DRAWER -> scope.launch { drawerState.close() }
            ChatBackAction.CANCEL_EDIT -> viewModel.cancelEditing()
            ChatBackAction.BACKGROUND_APP -> if (backActivity?.moveTaskToBack(true) != true) backActivity?.finish()
        }
    }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showDiagnostics by rememberSaveable { mutableStateOf(false) }
    // Kept while a browser is in front: Android may close Pagoda there, and the same setup must be open on return.
    var settingsPreset by rememberSaveable { mutableStateOf<ProviderPreset?>(null) }
    var keyPageOnOpen by remember { mutableStateOf(false) }
    var photosAfterSetup by rememberSaveable { mutableStateOf(false) }
    var browseProvidersOnOpen by remember { mutableStateOf(false) }
    var showCompanionSheet by remember(state.companion.canManagePcFiles) { mutableStateOf(false) }
    var showDesktop by rememberSaveable { mutableStateOf(false) }
    // Read at once: Android lends the picture only to the screen it was shared with.
    LaunchedEffect(fixPicture) {
        val address = fixPicture ?: return@LaunchedEffect
        val picture = withContext(Dispatchers.IO) { DeskFix.read(app, address) }
        if (picture == null) OrbitNotices.show(uiResources.getString(R.string.fleet_fix_unread))
        else {
            DeskFix.waiting = picture
            onDesktopAlertClosed()
            showDesktop = true
        }
        onFixPictureTaken()
    }
    val startScreen = remember(app) { StartScreenStore(app) }
    // Null until read, so the pairing row never shows in one place and then jumps to the other.
    var offersPairing by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(showDesktop) {
        if (!DesktopEntry.enabled || showDesktop || offersPairing == false) return@LaunchedEffect
        offersPairing = withContext(Dispatchers.IO) {
            if (startScreen.offersPairing() && runCatching { DesktopEntry.isPaired(app) }.getOrDefault(false)) startScreen.stopOfferingPairing()
            startScreen.offersPairing()
        }
    }
    var desktopModelDraft by remember(desktopAlertToken) { mutableStateOf<DeskModelDraft?>(null) }
    val context = LocalContext.current
    var showSwitcher by remember { mutableStateOf(false) }
    val pages = rememberChatPages()
    val appearanceController = LocalAppearanceController.current
    val projects = rememberProjectPages()
    val profiles = rememberProfileSwitcher(viewModel)
    val chatSync = rememberChatSync(viewModel)
    val syncView by chatSync.view.collectAsStateWithLifecycle()
    val schedule = rememberSchedule(viewModel, state)
    var requestedFind by remember { mutableStateOf<Pair<String, String>?>(null) }
    // One-off notices from the ViewModel (e.g. "Saved to memory: …"), shown once.
    val appNoticeCopy = remember(context, uiResources.configuration) { ProviderCopy(context, uiResources) }
    LaunchedEffect(state.notice) {
        state.notice?.let {
            OrbitNotices.show(appNoticeCopy.message(it))
            viewModel.clearNotice()
        }
    }
    val savedModels = rememberSavedModels(state)
    val screenshotShelf = rememberScreenshotShelf(viewModel, state, attachmentStorage)
    val documentImporter = remember(attachmentStorage) { DocumentImporter(attachmentStorage) }
    // Selected files and photos stay on this device until the user taps Send.
    val pickers = rememberChatPickers(viewModel, attachmentStorage, documentImporter)
    // "Try it with your own photos" before setup: the photo picker follows only if setup ended with a model.
    LaunchedEffect(showSettings) {
        if (photosAfterSetup && !showSettings) {
            photosAfterSetup = false
            if (viewModel.uiState.value.readiness.configured) pickers.photos()
        }
    }
    val voice = rememberChatVoice(viewModel, state) { reason ->
        OrbitNotices.show(appNoticeCopy.message(reason))
    }
    val composerFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val hostView = LocalView.current
    // Launcher shortcut / Quick Settings tile / assistant gesture: always a fresh chat, then the matching hand-off.
    LaunchedEffect(quickAction, state.isLoading) {
        if (state.isLoading) return@LaunchedEffect
        val action = quickAction ?: return@LaunchedEffect
        // Consuming clears this effect's key, which would cancel it at its first suspension point;
        // the follow-up work therefore runs in the screen's own scope.
        onQuickActionConsumed()
        scope.launch {
            if (drawerState.isOpen) drawerState.snapTo(DrawerValue.Closed)
            viewModel.createNewConversation().join()
            when (action) {
                QuickAction.ASK_PHOTO -> (pickers.camera ?: pickers.photos)()
                QuickAction.VOICE -> if (voice.available) voice.startDictation()
                QuickAction.NEW_CHAT -> Unit
            }
            if (action == QuickAction.NEW_CHAT || (action == QuickAction.VOICE && !voice.available)) {
                // A shortcut can cold-start the app: wait (up to ~10 s) until the composer is attached
                // and the window has focus, then focus it and raise the keyboard.
                for (attempt in 0 until 40) {
                    delay(250)
                    if (hostView.hasWindowFocus() && runCatching { composerFocus.requestFocus() }.isSuccess) {
                        keyboard?.show()
                        break
                    }
                }
            }
        }
    }
    val importHistory = rememberHistoryImporter(viewModel.historyImport)
    viewModel.restoreReview.collectAsStateWithLifecycle().value?.let { RestorePreviewDialog(it) }
    val chatDocuments = rememberChatDocuments(state.conversations)

    // Tablets and open foldables: the chat list stays open beside the chat. Phones keep the slide-in drawer.
    val window = LocalWindowInfo.current.containerDpSize
    val twoPane = AdaptiveLayout.isTwoPane(window.width.value.toInt(), window.height.value.toInt(), LocalDensity.current.fontScale)
    // A drawer left open before the screen grew would stay open (and catch Back) behind the fixed list.
    LaunchedEffect(twoPane) {
        if (twoPane && drawerState.isOpen) drawerState.snapTo(DrawerValue.Closed)
    }
    val chatList: @Composable () -> Unit = {
        ConversationDrawerContent(
            state = state,
            onImportHistory = importHistory,
            permanent = twoPane,
            view = projects.view,
            backEnabled = !twoPane && drawerState.isOpen,
            onViewChange = { projects.view = it },
            onNewChat = {
                viewModel.createNewConversation()
                if (!twoPane) scope.launch { drawerState.close() }
            },
            onNewChatInProject = { projectId ->
                viewModel.newChatInProject(projectId)
                if (!twoPane) scope.launch { drawerState.close() }
            },
            onSelect = { id ->
                viewModel.selectConversation(id)
                if (!twoPane) scope.launch { drawerState.close() }
            },
            onSelectMatch = { id, query ->
                requestedFind = id to query
                viewModel.openSearchResult(id, query)
                if (!twoPane) scope.launch { drawerState.close() }
            },
            onDelete = viewModel::deleteConversation,
            onRename = viewModel::renameConversation,
            onTogglePin = viewModel::togglePinned,
            onArchive = viewModel::setArchived,
            onMoveToProject = viewModel::moveToProject,
            synced = if (syncView.on) syncView.chosen else null,
            onSync = { id, on ->
                scope.launch {
                    try { chatSync.choose(id, on) } catch (_: java.io.IOException) {
                        OrbitNotices.show(uiResources.getString(R.string.chat_sync_save_failed))
                    }
                }
            },
            onEditProject = { projectId -> projects.sheet = projectId },
            onRetryProjects = { viewModel.retryPanel(SavedPanel.PROJECTS) },
            onExportProject = { id -> chatDocuments.export(ChatExport.project(state.conversations, id)) },
            onNewProject = { moveChatId ->
                projects.moveChat = moveChatId
                projects.sheet = ""
            },
            onOpenSettings = {
                if (!twoPane) scope.launch { drawerState.close() }
                pages.openSettings()
            },
            openProfile = profiles.openName(),
            onOpenDesktop = if (offersPairing == false) ({
                if (!twoPane) scope.launch { drawerState.close() }
                showDesktop = true
            }) else null,
            profileMenu = run {
                val closeThen: (() -> Unit) -> () -> Unit = { open ->
                    { if (!twoPane) scope.launch { drawerState.close() }; open() }
                }
                profiles.menu() + listOfNotNull(
                    DrawerMenuAction(uiResources.getString(R.string.studio_settings_personal), OrbitIcons.Person, closeThen { pages.open(ChatPage.PERSONAL) }),
                    DrawerMenuAction(uiResources.getString(R.string.studio_settings_memory), OrbitIcons.Memory, closeThen { pages.open(ChatPage.MEMORY) }),
                    appearanceController?.let {
                        DrawerMenuAction(uiResources.getString(R.string.studio_settings_appearance), OrbitIcons.Contrast, closeThen { pages.open(ChatPage.APPEARANCE) })
                    },
                    DrawerMenuAction(uiResources.getString(R.string.studio_settings_models), OrbitIcons.Key,
                        closeThen { settingsPreset = null; showSettings = true }),
                    // Once it has its own row above this menu, one way in is enough.
                    if (DesktopEntry.enabled && offersPairing != false) DrawerMenuAction(uiResources.getString(R.string.studio_settings_desktop),
                        OrbitIcons.Computer, closeThen { showDesktop = true }) else null,
                    DrawerMenuAction(uiResources.getString(R.string.studio_settings), OrbitIcons.Settings, closeThen { pages.openSettings() })
                )
            }
        )
    }
    val drawerOpenerFocus = remember { FocusRequester() }
    val haptics = LocalHapticFeedback.current
    val openDrawer: () -> Unit = { haptics.lightTick(); scope.launch { drawerState.open() } }
    val followUpsOn by rememberUpdatedState(
        appearanceController?.prefs?.followUpQuestions != false && voice.phase == null && !voice.dictating
    )
    val voiceFullScreen = appearanceController?.prefs?.voiceFullScreen ?: AppearancePrefs.VOICE_FULL_SCREEN
    val chatCovered = pages.any || showSettings || showDesktop || showCompanionSheet
    LaunchedEffect(chatCovered) { if (chatCovered) voice.leave() }
    val chatPane: @Composable () -> Unit = {
        ChatScaffold(
            state = state,
            contextUsage = remember(state) { viewModel.contextUsage() },
            onOpenDrawer = if (twoPane) null else openDrawer,
            drawerOpenerFocus = drawerOpenerFocus,
            chatDocuments = chatDocuments,
            requestedFind = requestedFind?.takeIf { it.first == state.activeConversationId }?.second,
            onFindHandled = { requestedFind = null },
            // Inside a project, a new chat stays in that project.
            onNewChat = {
                val project = state.activeProject
                if (project != null) viewModel.newChatInProject(project.id) else viewModel.createNewConversation()
            },
            onTemporaryProfile = viewModel::setTemporaryProfile,
            onKeepConnection = viewModel::keepCurrentConnection,
            onUpdateAnswer = rememberUpdateQuestion(updates.takeUnless { openedForATask }, state.readiness.configured, state.conversations),
            onTemporaryChat = { on -> if (on) viewModel.startTemporaryChat() else viewModel.leaveTemporaryChat() },
            onOpenSettingsHome = pages::openSettings,
            onOpenPrivacy = { pages.privacyFromAbout = false; pages.open(ChatPage.PRIVACY) },
            onOpenProject = { projects.sheet = it },
            onOpenChat = { id -> viewModel.selectConversation(id) },
            onOpenDesktop = { showDesktop = true },
            onHidePairing = if (offersPairing == true) ({
                offersPairing = false
                startScreen.stopOfferingPairing()
            }) else null,
            onOpenSettings = {
                settingsPreset = null
                showSettings = true
            },
            onSwitchModel = { if (!state.isSending) showSwitcher = true },
            onSetupProvider = { preset ->
                settingsPreset = preset
                keyPageOnOpen = preset == ProviderPreset.GOOGLE_GEMINI
                showSettings = true
            },
            onTryPhotos = {
                if (state.readiness.configured) pickers.photos() else {
                    photosAfterSetup = true
                    settingsPreset = null
                    showSettings = true
                }
            },
            onDraftChange = viewModel::updateDraft,
            onPaste = viewModel::paste,
            onUnfoldPaste = viewModel::unfoldPaste,
            onQueue = { now ->
                val id = viewModel.queueDraft()
                if (now && id != null) viewModel.sendQueuedNow(id)
            },
            queueActions = QueueActions(viewModel::editQueued, viewModel::removeQueued, viewModel::sendQueuedNow),
            onFollowUp = if (!followUpsOn) null else { choice ->
                followUpsOn && !pages.settings && ChatPage.APPEARANCE !in pages && viewModel.stageFollowUp(choice)
            },
            onPickImages = pickers.photos,
            screenshotShelf = screenshotShelf,
            onScreenshotPreset = viewModel::prepareScreenshotDraft,
            onTakePhoto = pickers.camera,
            onPickFile = pickers.files,
            voiceAvailable = voice.available,
            onVoiceInput = voice::startDictation,
            dictation = if (voice.dictating) voice.speech else null,
            dictationNotice = voice.dictationNote?.let { (message, canResume) ->
                DictationNotice(
                    message = speechNotice(uiResources, message),
                    onKeepTalking = if (canResume && !voice.dictating) voice::startDictation else null,
                    onDismiss = { voice.dictationNote = null }
                )
            },
            speaker = voice.speaker,
            voiceChatPhase = voice.phase,
            voiceDock = if (voiceFullScreen || voice.phase == null) null else {
                { VoiceDock(voice, backEnabled = !drawerState.isOpen) }
            },
            onStartVoiceChat = if (voice.canChat) voice::startChat else null,
            composerFocus = composerFocus,
            onRemoveAttachment = viewModel::removeStagedAttachment,
            onClearAttachments = viewModel::clearStagedAttachments,
            onSend = viewModel::sendMessage,
            onCancelSend = viewModel::cancelActiveSend,
            onRetryMessage = viewModel::retryMessage,
            onContinueMessage = viewModel::continueMessage,
            onShowVersion = viewModel::showVersion,
            onCompare = viewModel::compareWith,
            onBranch = viewModel::branchFrom,
            onDeleteMessage = viewModel::deleteMessage,
            onLoadModels = viewModel::loadModelList,
            onSetSystemPrompt = viewModel::setSystemPrompt,
            onSetSpendCap = viewModel::setSpendCap,
            onEditMessage = viewModel::startEditingMessage,
            onCancelEdit = viewModel::cancelEditing,
            onReasoningMode = viewModel::setReasoningMode,
            onWebSearch = viewModel::setWebSearch,
            onPictures = { viewModel.openPictures() },
            onAskPcAction = { messageId, action ->
                // None of these approves anything: approval only ever happens on the PC.
                when (action) {
                    AskPcCardAction.OPEN_COMPANION -> if (state.companion.canManagePcFiles) {
                        showCompanionSheet = true
                    } else {
                        showDesktop = true
                    }
                    AskPcCardAction.SEND -> viewModel.sendAskPcProposal(messageId)
                    AskPcCardAction.SEND_AGAIN -> viewModel.sendAskPcProposal(messageId, newRequest = true)
                    AskPcCardAction.CHECK_APPROVAL -> viewModel.startWaitingForCompanionApproval()
                    AskPcCardAction.RUN -> viewModel.startCompanionWorkTask()
                    AskPcCardAction.CHECK_TASK -> viewModel.refreshCompanionWorkTaskStatus()
                    AskPcCardAction.ADD_RESULT -> viewModel.insertCompanionResultIntoDraft()
                }
            }
        )
    }
    val phoneModels = rememberPhoneModelActions(!state.isSending && !state.isDeletingLocalData, viewModel::choosePhoneModel)
    Box(Modifier.fillMaxSize()) {
        val firstAnswerChat = state.activeConversationId
        CompositionLocalProvider(
            LocalVisualMessage provides viewModel::addToDraft,
            LocalFirstPhoneSave provides { question, answer ->
                viewModel.acceptFirstPhoneAnswer(firstAnswerChat, question, answer)
            },
            LocalFirstRouterSave provides viewModel::saveFirstRouterConnection,
            LocalPhoneModelActions provides phoneModels
        ) {
            ChatPanes(twoPane, drawerState, drawerOpenerFocus, chatList, chatPane)
        }
        if (voiceFullScreen) VoiceChatOverlay(voice)
    }
    MicrophoneOffDialog(voice)
    state.relayReview?.let { prompt -> RelayHandoffDialog(prompt) { viewModel.answerRelayReview(it) } }
    state.pictureSheet?.let { sheet ->
        PictureDialog(sheet, { prompt, job -> viewModel.quotePicture(prompt, job, state) }, viewModel::makePicture, viewModel::closePictures)
    }
    state.toolAsk?.let { ask ->
        // Nobody may be looking at the screen during a voice chat.
        LaunchedEffect(ask) { voice.endChat("A tool needs your approval first, so voice chat ended.") }
        ToolAskDialog(ask) { viewModel.answerToolAsk(ask, it) }
    }
    ChatPagesHost(
        pages, viewModel, state, savedModels, profiles, chatSync, schedule, appNoticeCopy,
        onImportHistory = importHistory,
        onExportMarkdown = { chatDocuments.export(ChatExport.history(state.conversations)) },
        onModels = { settingsPreset = null; showSettings = true },
        onDesktop = { showDesktop = true }
    )
    if (state.whatsNew) {
        WhatsNewSheet(onDismiss = viewModel::dismissWhatsNew)
    } else if (crashReports?.pending != null) {
        CrashReportDialog(crashReports)
    }
    if (ChatPage.PERSONAL in pages) PersonalPage(pages, viewModel, state)
    ProjectSheetHost(projects, viewModel, state, documentImporter)
    if (ChatPage.MEMORY in pages) MemoryPage(pages, viewModel, state)

    /** Opens the service's settings too when its key is missing. */
    fun switchToSaved(target: SavedConnection) {
        viewModel.useSavedModel(target)
        if (target.needsKey && !viewModel.uiState.value.hasToken) {
            settingsPreset = null
            showSettings = true
            OrbitNotices.show(uiResources.getString(R.string.ui_enter_the_api_key_for_this_server))
        }
    }

    if (showSwitcher) {
        SavedModelSwitcher(
            viewModel, state, savedModels,
            onSwitch = ::switchToSaved,
            onOpenSettings = {
                showSwitcher = false
                settingsPreset = null
                browseProvidersOnOpen = true
                showSettings = true
            },
            onDismiss = { showSwitcher = false }
        )
    }
    RenameSavedModelDialog(savedModels)

    if (DesktopEntry.enabled && (showDesktop || desktopAlertToken != null)) {
        key(desktopAlertToken) {
            DesktopEntry.Panel(
                alertToken = desktopAlertToken,
                onOpenPcFiles = if (state.companion.canManagePcFiles && desktopAlertToken == null) {
                    { showCompanionSheet = true }
                } else null,
                onModelDraft = if (desktopAlertToken == null) { { desktopModelDraft = it } } else null,
                chatSync = chatSync,
                chatTitle = { id -> state.conversations.firstOrNull { it.id == id }?.title },
                onClose = { desktopModelDraft = null; showDesktop = false; onDesktopAlertClosed() }
            )
        }
    }
    val settingsPhoneModels = phoneModels.copy(select = phoneModels.select?.let { choose ->
        { id -> choose(id); desktopModelDraft = null; showSettings = false; browseProvidersOnOpen = false; keyPageOnOpen = false }
    })
    if (showSettings || desktopModelDraft != null) CompositionLocalProvider(LocalPhoneModelActions provides settingsPhoneModels) {
    WithInstalledPhoneSettings(!state.isSending && !state.isDeletingLocalData) {
        RelaySettingsSheet(
            phoneReplyBusy = state.isSending || state.isDeletingLocalData,
            relayConfig = state.relayConfig,
            hasToken = state.hasToken,
            maskedTokenLabel = state.maskedTokenLabel,
            capabilities = state.capabilities,
            readiness = state.readiness,
            isCheckingHealth = state.isCheckingHealth,
            onDismiss = { desktopModelDraft = null; showSettings = false; browseProvidersOnOpen = false; keyPageOnOpen = false },
            onSave = { route, url, model, token, contextTokens, images, streaming, remember, search, effort, catalog, protocol ->
                viewModel.saveRelaySettings(route, url, model, token, contextTokens, images, streaming, remember, search,
                    reasoningMode = effort, discoveredReasoningModels = catalog, openAiProtocol = protocol)
            },
            onCheckHealth = { closing -> viewModel.testConnection(tell = closing) },
            onDeleteCredential = viewModel::deleteActiveProviderCredential,
            // Diagnostics opens over the provider sheet, which stays open underneath, so an unsaved address, model
            // or limit is still there when diagnostics closes.
            onOpenDiagnostics = { showDiagnostics = true },
            onBrowseModels = viewModel::browseDraftModels,
            savedKeyFor = viewModel::savedDraftKeyLabel,
            initialPreset = desktopModelDraft?.preset ?: settingsPreset,
            keyPageOnOpen = keyPageOnOpen,
            initialPcServer = desktopModelDraft,
            startWithCatalog = browseProvidersOnOpen && desktopModelDraft == null,
            // A typed or failed pairing address is not a saved file link.
            pcWifiHost = desktopModelDraft?.host ?: state.companion.session?.baseUrl
                ?.takeUnless { state.companion.health?.status.equals("unpaired", ignoreCase = true) }
                ?.let { com.hydrogen.ai.companion.CompanionUrlSafety.lanIpv4Host(it) },
            backupKeyLabels = state.backupKeyLabels,
            backupKeysEnabled = state.backupKeysEnabled,
            onBackupKeysEnabled = viewModel::setBackupKeysEnabled,
            onAddBackupKey = viewModel::addBackupKey,
            onRemoveBackupKey = viewModel::removeBackupKey,
            savedConnections = savedModels.list,
            onSwitchSaved = { target ->
                desktopModelDraft = null
                showSettings = false
                browseProvidersOnOpen = false
                keyPageOnOpen = false
                settingsPreset = null
                switchToSaved(target)
            }
        )
    }
    }

    if (showDiagnostics) {
        SavedPanelHost(
            SavedPanel.DIAGNOSTICS, state.panelProblems[SavedPanel.DIAGNOSTICS], viewModel::retryPanel,
            onClose = { showDiagnostics = false }
        ) {
            DiagnosticsSheet(
                entries = state.errorLog,
                onClear = viewModel::clearErrorLog,
                onDismiss = { showDiagnostics = false }
            )
        }
    }

    if (showCompanionSheet && state.companion.canManagePcFiles) {
        PcFilesPage(
            viewModel, state,
            onInserted = {
                showCompanionSheet = false
                showDesktop = false
                pages.settings = false
            },
            onDismiss = { showCompanionSheet = false }
        )
    }
}

/** The pin of a pinned chat, in the chat list's rows and their menus. */
@Composable
internal fun PinIcon(contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) =
    Icon(OrbitIcons.Pin, contentDescription, modifier, tint)

/**
 * Pagoda's composer (docs/ORBIT_DESIGN.md, "Composer"): one raised card with the message on top and a toolbar
 * underneath. Toolbar: + (photos, camera, files, saved prompts), thinking and web search on the left; voice chat
 * while nothing is waiting to be sent, the mic for dictation, and the sun button on the right. While dictating, the words appear in the card as they are heard and the toolbar becomes the
 * recording bar.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ComposerBar(
    maxImagesPerRequest: Int,
    draftText: String,
    stagedAttachments: List<AttachmentManifestItem>,
    isSending: Boolean,
    onDraftChange: (String) -> Unit,
    /** Long pastes known to this session. Those at the end of the draft show as cards. */
    pastes: List<String> = emptyList(),
    onPaste: (typed: String, text: String) -> Unit = { typed, text -> onDraftChange(PastedText.join(typed, listOf(text))) },
    onUnfoldPaste: (String) -> Unit = {},
    onPickImages: () -> Unit,
    onTakePhoto: (() -> Unit)?,
    onPickFile: () -> Unit,
    voiceAvailable: Boolean,
    onVoiceInput: () -> Unit,
    composerFocus: FocusRequester,
    onRemoveAttachment: (String) -> Unit,
    onClearAttachments: () -> Unit,
    onSend: () -> Unit,
    onCancelSend: () -> Unit,
    importingPhotos: Boolean = false,
    isEditing: Boolean = false,
    onCancelEdit: () -> Unit = {},
    contextUsage: ContextUsage? = null,
    onStartVoiceChat: (() -> Unit)? = null,
    dictation: InAppSpeech? = null,
    dictationNotice: DictationNotice? = null,
    reasoningMode: com.hydrogen.ai.model.ReasoningMode = com.hydrogen.ai.model.ReasoningMode.AUTO,
    reasoningChoices: List<com.hydrogen.ai.model.ReasoningMode> = emptyList(),
    cleanApisBudget: Boolean = false,
    onReasoningMode: (com.hydrogen.ai.model.ReasoningMode) -> Unit = {},
    onWebSearch: (Boolean) -> Unit = {},
    /** Null where the service has no image model Pagoda knows. */
    onPictures: (() -> Unit)? = null,
    searchProvider: WebSearch? = null,
    webSearch: Boolean = false,
    /** False until a provider works: the field is read-only and says where to start. */
    providerReady: Boolean = true,
    /** The model that gets the message, named in the empty field. */
    modelName: String = "",
    screenshotShelf: ScreenshotShelf? = null,
    photoReading: PhotoReadingStatus? = null,
    onScreenshotPreset: ((ScreenshotPreset) -> Unit)? = null,
    /** True once there are messages to read above: on a tight window, notes around the composer give way to them. */
    chatOpen: Boolean = false,
    /** Goes up by one with each suggestion picked, whose words then fade in. */
    picks: Int = 0,
    /** What waits for the reply on its way, and where a message written meanwhile goes. True means send it now. */
    queued: List<QueuedMessage> = emptyList(),
    queueActions: QueueActions? = null,
    onQueue: ((now: Boolean) -> Unit)? = null
) {
    val uiResources = LocalResources.current
    val folded = remember(draftText, pastes) { PastedText.fold(draftText, pastes) }
    val typed = folded.typed
    val changeTyped = { text: String -> onDraftChange(PastedText.join(text, folded.pastes)) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val orbit = OrbitTheme.colors
    val space = OrbitTheme.space
    val keyboardController = LocalSoftwareKeyboardController.current
    val motion = OrbitTheme.motion
    var composerFocused by remember { mutableStateOf(false) }
    val promptStore = remember(context) {
        PromptLibraryStore(File(context.filesDir, "hydrogen_prompts.json"))
    }
    var showPrompts by remember { mutableStateOf(false) }
    var fillingTemplate by remember { mutableStateOf<SavedPrompt?>(null) }
    var importingPack by remember { mutableStateOf(false) }
    var showAttachMenu by remember { mutableStateOf(false) }
    var showReasoningMenu by remember { mutableStateOf(false) }
    var prompts by remember(promptStore) { mutableStateOf(emptyList<SavedPrompt>()) }
    var promptsReady by remember(promptStore) { mutableStateOf(false) }
    var promptsBusy by remember(promptStore) { mutableStateOf(true) }
    var promptLoadAttempt by remember(promptStore) { mutableIntStateOf(0) }
    var promptError by remember(promptStore) { mutableStateOf<String?>(null) }
    val loadError = stringResource(R.string.saved_prompts_load_failed)
    val saveError = stringResource(R.string.saved_prompts_save_failed)
    val conflictError = stringResource(R.string.saved_prompts_conflict)
    LaunchedEffect(promptStore, promptLoadAttempt) {
        promptsBusy = true
        promptError = null
        val result = withContext(Dispatchers.IO) { runCatching { promptStore.loadForEditing() } }
        result.onSuccess { prompts = it; promptsReady = true }
            .onFailure { promptsReady = false; promptError = loadError }
        promptsBusy = false
    }
    val updatePrompts: (List<SavedPrompt>) -> Unit = { updated ->
        if (promptsReady && !promptsBusy && updated != prompts) {
            val expected = prompts
            promptsBusy = true
            promptError = null
            scope.launch {
                try {
                    val result = withContext(Dispatchers.IO) { runCatching { promptStore.saveIfUnchanged(expected, updated) } }
                    result.onSuccess { saved ->
                        if (saved) prompts = updated else { promptsReady = false; promptError = conflictError }
                    }.onFailure { promptError = saveError }
                } finally { promptsBusy = false }
            }
        }
    }
    ComposerViewport(photoReading?.replyId) { short, largeFont, compactControls, tight ->
        ContextMeterRow(usage = contextUsage, compact = tight && chatOpen)
        screenshotShelf?.strip?.invoke()
        if (stagedAttachments.isNotEmpty() || importingPhotos) {
            // The preview and the remove action have separate targets in the photo tray.
            val overLimit = stagedAttachments.size > maxImagesPerRequest
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val uniqueIds = remember(stagedAttachments) {
                    stagedAttachments.groupingBy { it.id }.eachCount().filterValues { it == 1 }.keys
                }
                val remove = if (!isSending && !importingPhotos) DraftPhotoRemoval(uniqueIds, onRemoveAttachment) else null
                val adding = @Composable { room: Modifier ->
                    Text(
                        text = if (stagedAttachments.isEmpty()) uiResources.getString(R.string.ui_adding_photos_137e59)
                        else uiResources.getString(R.string.ui_adding_photos, stagedAttachments.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = room.padding(horizontal = OrbitTheme.space.xs)
                    )
                }
                // A short window has room for the words only.
                if (importingPhotos && tight) adding(Modifier.weight(1f))
                else Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(space.xs)) {
                    StagedPhotos(stagedAttachments, importingPhotos, remove)
                    if (importingPhotos) adding(Modifier)
                }
                if (stagedAttachments.size > 1 || importingPhotos) {
                    TextButton(
                        onClick = onClearAttachments,
                        enabled = !isSending,
                        shape = OrbitButtonShape,
                        contentPadding = PaddingValues(horizontal = OrbitTheme.space.s, vertical = 0.dp),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text(uiResources.getString(R.string.ui_clear_all), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (!importingPhotos && !isSending && providerReady && maxImagesPerRequest > 0) {
                onScreenshotPreset?.let { ScreenshotActions(draftText, it) }
            }
            if (overLimit && !importingPhotos) {
                val plan = com.hydrogen.ai.model.ImageSheetPlanner.plan(stagedAttachments, maxImagesPerRequest)
                val readsInParts = com.hydrogen.ai.model.PhotoReadingPlan.needsReading(
                    stagedAttachments.size, maxImagesPerRequest
                )
                val trayCopy = remember(context, uiResources.configuration) { ProviderCopy(context, uiResources) }
                Text(
                    text = trayCopy.message(if (readsInParts) {
                        com.hydrogen.ai.model.PhotoReadingPlan.trayText(
                            stagedAttachments.size, maxImagesPerRequest,
                            com.hydrogen.ai.model.PhotoReadingPlan.rounds(stagedAttachments.size, maxImagesPerRequest).size
                        )
                    } else {
                        stagedOverLimitText(stagedAttachments.size, maxImagesPerRequest, plan.singles.size,
                            plan.sheets.size, plan.dropped.size)
                    }),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (plan.dropped.isNotEmpty() && !readsInParts) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = OrbitTheme.space.xs)
                )
            }
        }
        if (showPrompts) {
            PromptLibraryDialog(
                prompts = prompts,
                canSaveDraft = draftText.isNotBlank(),
                ready = promptsReady,
                busy = promptsBusy,
                error = promptError,
                onReload = { promptLoadAttempt++ },
                onInsert = { prompt ->
                    if (PromptTemplate.variables(prompt.text).isEmpty()) {
                        changeTyped(PromptLibrary.insertIntoDraft(typed, prompt.text))
                    } else {
                        fillingTemplate = prompt
                    }
                    showPrompts = false
                },
                onSaveDraft = {
                    updatePrompts(
                        PromptLibrary.add(prompts, draftText, id = "p-${System.currentTimeMillis()}")
                    )
                },
                onDelete = { prompt -> updatePrompts(PromptLibrary.remove(prompts, prompt.id)) },
                onAddExamples = { updatePrompts(PromptTemplate.withExamples(prompts, "ex-${System.currentTimeMillis()}")) },
                onShare = { sharePromptPack(context, prompts) },
                onImport = { importingPack = true },
                onDismiss = { showPrompts = false }
            )
        }
        if (importingPack) {
            ImportPromptPackDialog(
                onDismiss = { importingPack = false },
                onImport = { shared ->
                    val (merged, _) = PromptPackCodec.mergeInto(prompts, shared, "imp-${System.currentTimeMillis()}")
                    updatePrompts(merged)
                    importingPack = false
                }
            )
        }
        fillingTemplate?.let { template ->
            PromptTemplateDialog(
                prompt = template,
                onDismiss = { fillingTemplate = null },
                onUse = { filled ->
                    changeTyped(PromptLibrary.insertIntoDraft(typed, filled))
                    fillingTemplate = null
                }
            )
        }
        if (isEditing) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(OrbitTheme.shapes.m)
                    .background(orbit.surface2)
                    .border(1.dp, orbit.accent.copy(alpha = 0.4f), OrbitTheme.shapes.m)
                    .padding(start = space.m),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    OrbitIcons.Edit,
                    contentDescription = null,
                    tint = orbit.accent,
                    modifier = Modifier.size(OrbitTheme.icon.s)
                )
                Spacer(Modifier.width(space.s))
                Text(
                    text = uiResources.getString(R.string.ui_editing_message_you_can_switch_back_to_this_version),
                    style = MaterialTheme.typography.labelMedium,
                    color = orbit.text,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = onCancelEdit,
                    shape = OrbitButtonShape,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text(uiResources.getString(R.string.saved_prompts_cancel), color = orbit.accent)
                }
            }
        }
        queueActions?.let { QueueStrip(queued, it) }
        val cardShape = OrbitTheme.shapes.xl
        val borderColor by animateColorAsState(
            targetValue = if (dictation != null || composerFocused) orbit.accent.copy(alpha = 0.65f) else orbit.line,
            animationSpec = motion.tap(),
            label = "composer-border"
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(orbit.raised)
                .border(1.dp, borderColor, cardShape)
                .padding(top = space.m, bottom = space.m)
        ) {
            val fieldStyle = MaterialTheme.typography.bodyLarge.copy(color = orbit.text)
            val focus = LocalFocusManager.current
            val fieldModifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = OrbitTheme.space.l, vertical = OrbitTheme.space.xs)
            val words = remember { Animatable(1f) }
            val seenPicks = remember { intArrayOf(picks) }
            // Hidden before the first frame with the new words, not after it.
            val unseen = picks != seenPicks[0]
            LaunchedEffect(picks) {
                if (!unseen) return@LaunchedEffect
                seenPicks[0] = picks
                words.snapTo(0f)
                words.animateTo(1f, motion.enter())
            }
            if (dictation != null) {
                // Read-only while listening: what you already typed, the words heard so far, and the guess for the
                // word being said now in a softer color. Done keeps it all; X throws the new words away.
                val heard = buildAnnotatedString {
                    val committed = dictation.committed.trim()
                    val partial = dictation.partial.trim()
                    val before = typed.trimEnd()
                    if (before.isNotEmpty()) append(before)
                    if (committed.isNotEmpty()) {
                        if (length > 0) append(' ')
                        append(committed)
                    }
                    if (partial.isNotEmpty()) {
                        if (length > 0) append(' ')
                        withStyle(SpanStyle(color = orbit.muted)) { append(partial) }
                    }
                }
                val scroll = rememberScrollState()
                LaunchedEffect(scroll) { snapshotFlow { scroll.maxValue }.collect { scroll.scrollTo(it) } }
                Box(
                    fieldModifier
                        .heightIn(min = 24.dp, max = 168.dp)
                        .verticalScroll(scroll)
                ) {
                    if (heard.isEmpty()) {
                        Text(uiResources.getString(R.string.ui_listening), style = fieldStyle.copy(color = orbit.faint))
                    } else {
                        Text(heard, style = fieldStyle)
                    }
                }
            } else {
                BasicTextField(
                    value = typed,
                    onValueChange = { text ->
                        val paste = PastedText.pasted(typed, text)
                        if (paste == null) changeTyped(text) else onPaste(paste.typed, paste.text)
                    },
                    enabled = providerReady,
                    textStyle = fieldStyle,
                    cursorBrush = SolidColor(orbit.accent),
                    maxLines = when {
                        short && largeFont -> 1
                        short -> 2
                        largeFont -> 3
                        else -> 6
                    },
                    modifier = fieldModifier
                        .graphicsLayer { alpha = if (seenPicks[0] == picks) words.value else 0f }
                        .semantics { contentDescription = uiResources.getString(R.string.ui_message) }
                        // A multiline field otherwise writes a tab into the draft before focus can move.
                        .onPreviewKeyEvent { event ->
                            if (event.key != Key.Tab || event.isAltPressed || event.isCtrlPressed || event.isMetaPressed) {
                                false
                            } else {
                                if (event.type == KeyEventType.KeyDown) {
                                    focus.moveFocus(if (event.isShiftPressed) FocusDirection.Previous else FocusDirection.Next)
                                }
                                true
                            }
                        }
                        .focusRequester(composerFocus)
                        .onFocusChanged { composerFocused = it.isFocused },
                    decorationBox = { inner ->
                        Box {
                            if (typed.isEmpty()) {
                                Text(
                                    text = when {
                                        !providerReady -> uiResources.getString(R.string.ui_pick_a_service_to_start)
                                        modelName.isBlank() -> uiResources.getString(R.string.ui_message_orbit)
                                        else -> uiResources.getString(R.string.ui_message_model, modelName)
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = fieldStyle.copy(color = orbit.faint)
                                )
                            }
                            inner()
                        }
                    }
                )
            }
            folded.pastes.forEachIndexed { index, text ->
                PastedCard(
                    text,
                    onOpen = { onUnfoldPaste(text) },
                    onRemove = { onDraftChange(PastedText.join(typed, folded.pastes.filterIndexed { at, _ -> at != index })) }
                )
            }
            val modelControls: @Composable RowScope.() -> Unit = {
                // The model lives in the header pill only; one place to read it, one place to change it.
                if (reasoningChoices.size > 1 && !isSending) {
                    val effectiveMode = reasoningMode.takeIf { it in reasoningChoices } ?: com.hydrogen.ai.model.ReasoningMode.AUTO
                    val effortName = reasoningLabel(uiResources, effectiveMode)
                    Box {
                        TextButton(onClick = { showReasoningMenu = true },
                            shape = OrbitButtonShape,
                            contentPadding = PaddingValues(horizontal = OrbitTheme.space.s, vertical = 0.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .semantics { contentDescription = uiResources.getString(if (cleanApisBudget) R.string.locale_reply_length_limit else R.string.locale_reasoning_effort, effortName) }
                        ) {
                            if (!cleanApisBudget && compactControls) {
                                EffortOrbit(effectiveMode, Modifier.size(32.dp, 14.dp))
                                Spacer(Modifier.width(OrbitTheme.space.xs))
                            }
                            Text(if (cleanApisBudget) uiResources.getString(R.string.ui_length, effortName) else uiResources.getString(R.string.ui_think, effortName), color = orbit.text, style = MaterialTheme.typography.labelMedium)
                            Icon(OrbitIcons.ChevronDown, contentDescription = null, tint = orbit.muted,
                                modifier = Modifier.size(OrbitTheme.icon.s))
                        }
                        OrbitMenu(expanded = showReasoningMenu, onDismissRequest = { showReasoningMenu = false }) {
                            Text(if (cleanApisBudget) uiResources.getString(R.string.ui_reply_length) else uiResources.getString(R.string.ui_reasoning_effort),
                                style = MaterialTheme.typography.titleSmall, color = orbit.text,
                                modifier = Modifier.padding(horizontal = OrbitTheme.space.l, vertical = OrbitTheme.space.s))
                            if (cleanApisBudget) Text(uiResources.getString(R.string.ui_this_service_sets_a_length_limit_not_a_thinking),
                                style = MaterialTheme.typography.bodySmall, color = orbit.muted,
                                modifier = Modifier.padding(horizontal = OrbitTheme.space.l, vertical = OrbitTheme.space.xs))
                            com.hydrogen.ai.model.ReasoningMode.entries.forEach { mode ->
                                val supported = mode in reasoningChoices
                                OrbitMenuItem(
                                    enabled = supported,
                                    trailingIcon = if (mode == effectiveMode) { { Icon(OrbitIcons.Check, contentDescription = uiResources.getString(R.string.ui_selected)) } } else null,
                                    text = {
                                        Column(verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xxs)) {
                                            Text(reasoningLabel(uiResources, mode))
                                            Text(if (supported) localizedReasoningDetail(uiResources, mode, cleanApisBudget) else uiResources.getString(R.string.ui_not_supported_by_this_model),
                                                style = MaterialTheme.typography.bodySmall, color = orbit.muted)
                                        }
                                    },
                                    onClick = { showReasoningMenu = false; onReasoningMode(mode) }
                                )
                            }
                        }
                    }
                }
            }
            if (!compactControls && dictation == null && !isSending && reasoningChoices.size > 1) {
                Row(Modifier.fillMaxWidth().padding(horizontal = space.s), verticalAlignment = Alignment.CenterVertically) {
                    modelControls()
                }
            }
            Spacer(Modifier.height(OrbitTheme.space.xs))
            if (dictationNotice != null && photoReading == null) {
                DictationNoticeRow(dictationNotice, Modifier.padding(horizontal = OrbitTheme.space.xs))
                Spacer(Modifier.height(OrbitTheme.space.xs))
            }
            if (dictation != null && photoReading == null) {
                DictationToolbar(
                    speech = dictation,
                    onCancel = dictation::cancel,
                    onDone = dictation::finish,
                    modifier = Modifier.padding(horizontal = OrbitTheme.space.xs)
                )
            } else Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = OrbitTheme.space.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (photoReading == null) Box {
                    RoundToolButton(OrbitIcons.Add, uiResources.getString(R.string.ui_add_photos_and_files), enabled = !isSending,
                        onClickLabel = uiResources.getString(R.string.ui_open_the_attach_menu)) { showAttachMenu = true }
                    if (showAttachMenu) {
                        AttachSheet(
                            onDismiss = { showAttachMenu = false },
                            onCamera = onTakePhoto?.let { take -> { showAttachMenu = false; take() } },
                            onPhotos = { showAttachMenu = false; onPickImages() },
                            onScreenshots = screenshotShelf?.let { shelf -> { showAttachMenu = false; shelf.choose() } },
                            onFiles = { showAttachMenu = false; onPickFile() },
                            onPictures = onPictures?.let { open -> { showAttachMenu = false; keyboardController?.hide(); open() } },
                            onSavedPrompts = { showAttachMenu = false; showPrompts = true }
                        )
                    }
                }
                if (photoReading != null) {
                    // Unlike the reply row, this stays visible when notices or the keyboard take space.
                    PhotoReadingIndicator(photoReading, Modifier.weight(1f))
                    Spacer(Modifier.width(space.s))
                } else {
                    if (compactControls && !isSending && reasoningChoices.size > 1) modelControls()
                    if (searchProvider != null && !isSending) {
                        WebSearchButton(
                            provider = searchProvider,
                            enabled = webSearch,
                            paused = contextUsage?.webSearchPaused == true,
                            iconOnly = largeFont || !compactControls || reasoningChoices.size > 1,
                            onChange = onWebSearch
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    onStartVoiceChat?.let { start ->
                        androidx.compose.animation.AnimatedVisibility(
                            visible = !importingPhotos && !isEditing && VoiceInputPolicy.canStartVoiceChat(
                                voiceAvailable, isSending, draftText, stagedAttachments.isNotEmpty()
                            ),
                            enter = fadeIn(motion.enter()),
                            exit = fadeOut(motion.tap())
                        ) {
                            RoundToolButton(OrbitIcons.VoiceChat, uiResources.getString(R.string.ui_start_voice_chat)) {
                                keyboardController?.hide()
                                start()
                            }
                        }
                    }
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = voiceAvailable && !isSending,
                    enter = fadeIn(motion.enter()) + androidx.compose.animation.expandHorizontally(motion.enter()),
                    exit = fadeOut(motion.tap()) + androidx.compose.animation.shrinkHorizontally(motion.enter())
                ) {
                    IconButton(
                        modifier = Modifier.minimumInteractiveComponentSize(),
                        onClick = {
                        keyboardController?.hide()
                        onVoiceInput()
                    }) {
                        Icon(OrbitIcons.Mic, contentDescription = uiResources.getString(R.string.ui_dictate), tint = orbit.muted)
                    }
                }
                if (onQueue != null && isSending && !isEditing && photoReading == null && draftText.isNotBlank()) {
                    RoundToolButton(OrbitIcons.ArrowUpward, uiResources.getString(R.string.queue_add),
                        onLongClickLabel = uiResources.getString(R.string.queue_send_now_label),
                        onLongClick = { haptics.longPress(); onQueue(true) }
                    ) { haptics.lightTick(); onQueue(false) }
                }
                // One live button, whether it sends or stops. Stop never waits for an outgoing
                // Send button to disappear and keyboard focus stays on the same target.
                SunButton(
                    icon = OrbitIcons.ArrowUpward,
                    contentDescription = when {
                        isSending -> uiResources.getString(R.string.ui_stop_response)
                        isEditing -> uiResources.getString(R.string.ui_send_edited_message)
                        else -> uiResources.getString(R.string.ui_send_message)
                    },
                    // While a reply is being written, Stop is the first thing a screen reader reaches here.
                    modifier = if (isSending) Modifier.semantics { traversalIndex = -1f } else Modifier,
                    stopping = isSending,
                    enabled = isSending ||
                        (!importingPhotos && (draftText.isNotBlank() || stagedAttachments.isNotEmpty())),
                    size = 44.dp,
                    onClick = {
                        haptics.lightTick()
                        if (isSending) onCancelSend() else onSend()
                    }
                )
            }
        }
    }
}

@Composable
private fun ComposerViewport(
    readingReplyId: String?,
    content: @Composable (short: Boolean, largeFont: Boolean, compact: Boolean, tight: Boolean) -> Unit
) {
    val space = OrbitTheme.space
    BoxWithConstraints(
        Modifier.fillMaxWidth().background(OrbitTheme.colors.bg).navigationBarsPadding().imePadding(),
        contentAlignment = Alignment.BottomCenter
    ) {
        // Keep the action row reachable with a keyboard and a full attachment tray. Reverse scrolling
        // starts at the controls; earlier context remains reachable even on a short window.
        val short = maxHeight < 380.dp
        val fontScale = LocalDensity.current.fontScale
        val largeFont = fontScale > LARGE_FONT_SCALE
        // The same limit measured in lines of text: 568 dp at 200% holds as little as 284 dp at the usual size.
        val tight = maxHeight / fontScale.coerceAtLeast(1f) < 380.dp
        val compactControls = maxWidth >= 460.dp && !largeFont
        val scroll = rememberScrollState()
        LaunchedEffect(readingReplyId) {
            if (readingReplyId != null) scroll.scrollTo(0)
        }
        Column(
            modifier = Modifier
                .widthIn(max = MESSAGE_COLUMN_MAX_WIDTH + space.xxl)
                .fillMaxWidth()
                // At large type the live action row can be taller than the usual composer budget.
                .heightIn(max = if (readingReplyId == null) maxHeight * 0.62f else maxHeight)
                .semantics { isTraversalGroup = true }
                .verticalScroll(scroll, reverseScrolling = true)
                .padding(start = space.m, end = space.m, top = space.xs, bottom = space.s),
            verticalArrangement = Arrangement.spacedBy(space.s)
        ) { content(short, largeFont, compactControls, tight) }
    }
}

/** A long paste inside the message box: its first words and its length. A tap turns it back into ordinary words. */
@Composable
private fun PastedCard(text: String, onOpen: () -> Unit, onRemove: () -> Unit) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = space.m, vertical = space.xs).clip(OrbitTheme.shapes.m).background(colors.surface2),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = uiResources.getString(R.string.paste_open), onClick = onOpen)
                .heightIn(min = space.touch).padding(horizontal = space.m, vertical = space.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(space.s)
        ) {
            Icon(OrbitIcons.File, contentDescription = null, tint = colors.muted, modifier = Modifier.size(OrbitTheme.icon.m))
            Column {
                Text(remember(text) { text.trim().take(120).replace('\n', ' ') }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = OrbitTheme.type.bodyMedium, color = colors.text)
                val lines = remember(text) { PastedText.lines(text) }
                Text(uiResources.getQuantityString(R.plurals.paste_size, lines, lines), style = OrbitTheme.type.bodySmall, color = colors.muted)
            }
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(space.touch)) {
            Icon(OrbitIcons.Close, uiResources.getString(R.string.paste_remove), Modifier.size(space.xl), tint = colors.muted)
        }
    }
}

/** A quiet round button in the toolbar: 36 dp to see, 48 dp to touch. */
@Composable
private fun RoundToolButton(
    icon: ImageVector, label: String, enabled: Boolean = true, onClickLabel: String? = null,
    onLongClickLabel: String? = null, onLongClick: (() -> Unit)? = null, onClick: () -> Unit
) {
    val colors = OrbitTheme.colors
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(36.dp)
            .clip(CircleShape)
            .background(colors.surface2)
            .border(1.dp, colors.line, CircleShape)
            .combinedClickable(enabled = enabled, role = Role.Button, onClickLabel = onClickLabel,
                onLongClickLabel = onLongClickLabel, onLongClick = onLongClick, onClick = onClick)
            .semantics {
                contentDescription = label
                if (enabled && onLongClickLabel != null && onLongClick != null) {
                    customActions = listOf(CustomAccessibilityAction(onLongClickLabel) { onLongClick(); true })
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = if (enabled) colors.text else colors.faint, modifier = Modifier.size(OrbitTheme.icon.m))
    }
}

private const val TRAY_PHOTOS = 4

/** The first photos, then one tile that opens the rest and never scrolls away. A photo still being added turns in a tile. */
@Composable
private fun StagedPhotos(photos: List<AttachmentManifestItem>, adding: Boolean, removal: DraftPhotoRemoval?) {
    val uiResources = LocalResources.current
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    val tile = Modifier.size(space.row).clip(OrbitTheme.shapes.thumb).background(colors.surface2)
    Row(horizontalArrangement = Arrangement.spacedBy(space.s)) {
        Row(Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(space.s)) {
            for (index in 0 until minOf(photos.size, TRAY_PHOTOS)) key(index, photos[index].id) { StagedPhoto(photos, index, removal) }
        }
        if (adding) Box(tile, contentAlignment = Alignment.Center) { OrbitIndicator(spinning = true, size = OrbitTheme.icon.m) }
        val more = photos.size - TRAY_PHOTOS
        if (more > 0) PhotoTarget(photos, TRAY_PHOTOS, Modifier.clip(OrbitTheme.shapes.thumb), removal) {
            Box(tile.clearAndSetSemantics { contentDescription = uiResources.getString(R.string.staged_photos_more, more) },
                contentAlignment = Alignment.Center) {
                Text("+$more", style = OrbitTheme.type.labelMedium, color = colors.text, maxLines = 1)
            }
        }
    }
}

@Composable
private fun StagedPhoto(photos: List<AttachmentManifestItem>, index: Int, removal: DraftPhotoRemoval?) {
    val uiResources = LocalResources.current
    val item = photos[index]
    val number = index + 1
    val remove = removal?.action(item)
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    val label = if (photos.size == 1) item.displayName
        else uiResources.getString(R.string.staged_photo_label, number, photos.size, item.displayName)
    Row(verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clip(OrbitTheme.shapes.thumb).background(colors.surface2)) {
        PhotoTarget(photos, index, Modifier.minimumInteractiveComponentSize().clip(OrbitTheme.shapes.thumb), removal) {
            Box {
                AttachmentThumbnail(item.localUri, label, 192, Modifier.size(space.row))
                if (photos.size > 1) {
                    Text("$number", Modifier.align(Alignment.BottomStart)
                        .background(colors.surface, OrbitTheme.shapes.xs)
                        .padding(horizontal = space.xs).clearAndSetSemantics {},
                        style = OrbitTheme.type.bodySmall, color = colors.text)
                }
            }
        }
        IconButton(modifier = Modifier.size(space.touch), onClick = { remove?.invoke() }, enabled = remove != null) {
            Icon(OrbitIcons.Close, uiResources.getString(R.string.ui_remove_46a5cb, label), Modifier.size(space.xl))
        }
    }
}

/** What happens to staged photos beyond the service's per-message limit. */
internal fun stagedOverLimitText(total: Int, cap: Int, singles: Int, sheets: Int, dropped: Int): String {
    if (cap <= 0) return "This model can't take photos."
    val grids = if (sheets == 1) "1 numbered grid" else "$sheets numbered grids"
    val lead = "$total photos. Each request fits up to $cap, so photos ${singles + 1} to " +
        "${total - dropped} will go in $grids."
    return if (dropped > 0) "$lead $dropped more won't fit. Remove some, or send them in another message." else lead
}
