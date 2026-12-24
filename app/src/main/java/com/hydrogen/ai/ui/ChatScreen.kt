package com.hydrogen.ai.ui

import android.content.res.Resources
import androidx.compose.ui.platform.LocalResources

import com.hydrogen.ai.ui.components.OrbitListRow
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import com.hydrogen.ai.ui.components.OrbitEmptyState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.platform.LocalWindowInfo
import com.hydrogen.ai.ui.theme.OrbitIcons
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.hydrogen.ai.ui.theme.LocalAppearanceController
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ChatKeyboardAction
import com.hydrogen.ai.model.ChatKeyboardShortcuts
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import com.hydrogen.ai.model.QuickAction
import com.hydrogen.ai.model.Persona
import com.hydrogen.ai.model.Personas
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import com.hydrogen.ai.R
import com.hydrogen.ai.model.ProviderPresets
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.ui.components.OrbitSearchField
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.Manifest
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.zIndex
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.animateScrollBy
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.sp
import com.hydrogen.ai.model.Dictation
import com.hydrogen.ai.model.StartIdea
import com.hydrogen.ai.model.StartIdeas
import com.hydrogen.ai.model.Personal
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.LocalOrbitShapeTokens
import com.hydrogen.ai.ui.theme.LocalOrbitSpacing
import com.hydrogen.ai.ui.theme.OrbitTheme
import com.hydrogen.ai.ui.theme.lightTick
import com.hydrogen.ai.ui.voice.DictationNotice
import com.hydrogen.ai.ui.voice.DictationNoticeRow
import com.hydrogen.ai.ui.voice.speechNotice
import com.hydrogen.ai.ui.voice.speechPrivacy
import com.hydrogen.ai.ui.voice.DictationToolbar
import com.hydrogen.ai.ui.voice.InAppSpeech
import com.hydrogen.ai.ui.voice.ManualVoiceTurn
import com.hydrogen.ai.ui.voice.VoiceModeDialog
import com.hydrogen.ai.ui.voice.OrbTap
import com.hydrogen.ai.ui.voice.VoiceChatScreen
import com.hydrogen.ai.ui.voice.acceptsVoiceTurn
import com.hydrogen.ai.ui.voice.orbTap
import com.hydrogen.ai.ui.voice.rememberInAppSpeech
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import com.hydrogen.ai.model.MessageVersions
import androidx.compose.foundation.layout.RowScope
import com.hydrogen.ai.model.PhotoReadingPlan
import com.hydrogen.ai.model.Project
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.hydrogen.ai.model.AdaptiveLayout
import com.hydrogen.ai.model.ContextUsage
import com.hydrogen.ai.model.EditResendPolicy
import java.time.ZoneId
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import com.hydrogen.ai.model.ModelDisplayName
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import com.hydrogen.ai.BuildConfig
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import com.hydrogen.ai.model.VoiceConversation
import com.hydrogen.ai.model.PromptTemplate
import com.hydrogen.ai.model.ShareAnswer
import com.hydrogen.ai.model.PdfMarkdown
import com.hydrogen.ai.model.ScreenshotPreset
import com.hydrogen.ai.model.ReplyPart
import com.hydrogen.ai.companion.AskPcProposals
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.MessageA11y
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydrogen.ai.data.LocalAttachmentStorage
import com.hydrogen.ai.data.DeletionAttempts
import com.hydrogen.ai.data.LocalDataCleanup
import androidx.lifecycle.repeatOnLifecycle
import com.hydrogen.ai.desktop.ChatSync
import com.hydrogen.ai.desktop.DesktopEntry
import com.hydrogen.ai.desktop.FileChatSyncStore
import kotlinx.coroutines.flow.distinctUntilChanged
import com.hydrogen.ai.desktop.DeskModelDraft
import com.hydrogen.ai.data.DocumentImporter
import com.hydrogen.ai.data.DocumentImportResult
import com.hydrogen.ai.data.PromptLibraryStore
import com.hydrogen.ai.data.SavedConnectionStore
import com.hydrogen.ai.model.SavedConnection
import com.hydrogen.ai.model.SavedConnections
import com.hydrogen.ai.data.CustomPersonaStore
import com.hydrogen.ai.model.CustomPersonaLibrary
import com.hydrogen.ai.model.PersonaShareCodec
import com.hydrogen.ai.model.SharedPersona
import androidx.compose.foundation.lazy.itemsIndexed
import com.hydrogen.ai.model.CompareModelsPolicy
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationListTools
import com.hydrogen.ai.model.WebSearch
import com.hydrogen.ai.model.allowsPcProposal
import com.hydrogen.ai.model.ConversationMarkdownExporter
import com.hydrogen.ai.model.SystemPromptPolicy
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.RecentChats
import com.hydrogen.ai.model.RegeneratePolicy
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.PromptLibrary
import com.hydrogen.ai.model.PromptPackCodec
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.model.SavedPrompt
import com.hydrogen.ai.model.VoiceInputPolicy
import com.hydrogen.ai.model.SharedContent
import com.hydrogen.ai.model.VerificationState
import java.io.File
import kotlinx.coroutines.Dispatchers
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
    onDesktopAlertClosed: () -> Unit = {}
) {
    val uiResources = LocalResources.current
    val crashGuard = LocalChatCrashGuard.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val updates = com.hydrogen.ai.update.LocalUpdateCheck.current
    val crashReports = com.hydrogen.ai.data.LocalCrashReports.current
    // Someone who opened Orbit to do one thing is asked about new versions another time.
    val openedForATask = rememberSaveable { sharedContent != null || quickAction != null || desktopAlertToken != null }
    val app = LocalContext.current.applicationContext
    state.photoJobPrompt?.let { prompt ->
        PhotoJobDialog(prompt.review, onSend = { viewModel.confirmPhotoJob(prompt) },
            onDismiss = { viewModel.dismissPhotoJob(prompt) })
    }
    val attachmentStorage = remember(app) { LocalAttachmentStorage(File(app.filesDir, "hydrogen_attachments")) }
    // Hand off once, even while saved chats are loading. The Activity need not outlive the copies.
    LaunchedEffect(sharedContent) {
        val shared = sharedContent ?: return@LaunchedEffect
        viewModel.receiveShare(shared) { index ->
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
    // Kept while a browser is in front: Android may close Orbit there, and the same setup must be open on return.
    var settingsPreset by rememberSaveable { mutableStateOf<ProviderPreset?>(null) }
    var keyPageOnOpen by remember { mutableStateOf(false) }
    var photosAfterSetup by rememberSaveable { mutableStateOf(false) }
    var browseProvidersOnOpen by remember { mutableStateOf(false) }
    var showCompanionSheet by remember(state.companion.canManagePcFiles) { mutableStateOf(false) }
    var showDesktop by rememberSaveable { mutableStateOf(false) }
    var showBackups by rememberSaveable { mutableStateOf(false) }
    var desktopModelDraft by remember(desktopAlertToken) { mutableStateOf<DeskModelDraft?>(null) }
    val context = LocalContext.current
    var showSwitcher by remember { mutableStateOf(false) }
    var renameConnection by remember { mutableStateOf<SavedConnection?>(null) }
    var renameConnectionLabel by remember { mutableStateOf("") }
    var showMemory by rememberSaveable { mutableStateOf(false) }
    var showPersonal by rememberSaveable { mutableStateOf(false) }
    var showPrivacy by rememberSaveable { mutableStateOf(false) }
    var settingsSession by rememberSaveable { mutableStateOf(false) }
    var settingsQuery by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var showAppearance by rememberSaveable { mutableStateOf(false) }
    var showAbout by rememberSaveable { mutableStateOf(false) }
    var showLicenses by rememberSaveable { mutableStateOf(false) }
    var showWhatsNewAgain by rememberSaveable { mutableStateOf(false) }
    var privacyFromAbout by rememberSaveable { mutableStateOf(false) }
    val appearanceController = LocalAppearanceController.current
    val openSettingsHome: () -> Unit = {
        settingsQuery = TextFieldValue()
        settingsSession = true
    }
    val closePrivacy: () -> Unit = {
        showPrivacy = false
        if (privacyFromAbout) showAbout = true
        privacyFromAbout = false
    }
    // The chat list's view (all chats, archived, or a project) and the project sheet: "" is a new project, else its id.
    var drawerView by rememberSaveable { mutableStateOf(DrawerView.MAIN) }
    val profiles = rememberProfileSwitcher(viewModel)
    val chatSync = remember(viewModel, app) {
        ChatSync(viewModel.syncChats, FileChatSyncStore(File(app.filesDir, FileChatSyncStore.NAME)))
    }
    val syncView by chatSync.view.collectAsStateWithLifecycle()
    val syncLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(chatSync, syncLifecycle) {
        syncLifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch {
                viewModel.uiState.distinctUntilChanged { old, new ->
                    old.conversations === new.conversations && old.isSending == new.isSending && old.editingMessageId == new.editingMessageId
                }.collectLatest {
                    delay(1_000)
                    chatSync.changed()
                }
            }
            DesktopEntry.syncChats(app, chatSync)
        }
    }
    val toolServers = viewModel.toolServers
    var showTools by rememberSaveable { mutableStateOf(false) }
    val onlineBackup = (LocalContext.current.applicationContext as? com.hydrogen.ai.OrbitApp)?.onlineBackup
    var showOnlineBackup by rememberSaveable { mutableStateOf(false) }
    var showUsage by rememberSaveable { mutableStateOf(false) }
    val schedule = (LocalContext.current.applicationContext as? com.hydrogen.ai.OrbitApp)?.scheduledPrompts
    var showSchedule by rememberSaveable { mutableStateOf(false) }
    val scheduleState = schedule?.state?.collectAsStateWithLifecycle()?.value
    LaunchedEffect(schedule) { schedule?.load() }
    // Answers that came while Orbit was closed become chats once the chats are open and nothing else is changing them.
    LaunchedEffect(schedule, scheduleState?.waiting, state.isLoading, state.isSending) {
        while (schedule != null && schedule.state.value.waiting > 0 && !state.isLoading) {
            schedule.deliver(viewModel.syncChats)
            delay(5_000)
        }
    }
    var requestedFind by remember { mutableStateOf<Pair<String, String>?>(null) }
    var projectSheet by remember { mutableStateOf<String?>(null) }
    // A chat waiting to go into the project being created from "Move to project".
    var pendingMoveChat by remember { mutableStateOf<String?>(null) }
    // One-off notices from the ViewModel (e.g. "Saved to memory: …"), shown once.
    val appNoticeCopy = remember(context, uiResources.configuration) { ProviderCopy(context, uiResources) }
    LaunchedEffect(state.notice) {
        state.notice?.let {
            Toast.makeText(context, appNoticeCopy.message(it), Toast.LENGTH_SHORT).show()
            viewModel.clearNotice()
        }
    }
    val connectionStore = remember(context) {
        SavedConnectionStore(File(context.filesDir, "hydrogen_connections.json"))
    }
    var savedConnections by remember { mutableStateOf<List<SavedConnection>>(emptyList()) }
    var loadingConnections by remember { mutableStateOf(true) }
    var connectionIssue by remember { mutableStateOf<String?>(null) }
    var connectionAttempt by remember { mutableIntStateOf(0) }
    // Every working server + model is remembered (never its key) so the switcher can jump back to it.
    LaunchedEffect(state.relayConfig, state.hasToken, state.isDeletingLocalData, connectionAttempt) {
        if (state.isDeletingLocalData) return@LaunchedEffect
        loadingConnections = true
        connectionIssue = null
        val current = SavedConnections.from(state.relayConfig, state.hasToken, System.currentTimeMillis())
        val loaded = withContext(Dispatchers.IO) {
            if (current == null) connectionStore.readForDisplay()
            else runCatching { connectionStore.update(requireReadable = true) { SavedConnections.remember(it, current) } }.getOrNull()
        }
        if (loaded != null) savedConnections = loaded else {
            connectionIssue = if (current == null) uiResources.getString(R.string.locale_couldn_t_open_saved_models_try_loading_them)
                else "Couldn’t remember this model. Check your phone’s storage."
            if (current != null) savedConnections = SavedConnections.remember(savedConnections, current)
        }
        loadingConnections = false
    }
    fun updateConnections(
        transform: (List<SavedConnection>) -> List<SavedConnection>,
        onSaved: () -> Unit = {}
    ) {
        scope.launch {
            val updated = withContext(Dispatchers.IO) {
                runCatching { connectionStore.update(requireReadable = true, transform = transform) }.getOrNull()
            }
            if (updated == null) {
                connectionIssue = uiResources.getString(R.string.locale_couldn_t_update_saved_models_check_your_storage)
            } else {
                connectionIssue = null
                savedConnections = updated
                onSaved()
            }
        }
    }
    val screenshotShelf = rememberScreenshotShelf(viewModel, state, attachmentStorage)
    var pendingImageChat by rememberSaveable { mutableStateOf<String?>(null) }
    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        val targetId = pendingImageChat
        pendingImageChat = null
        if (uris.isNotEmpty() && targetId != null) {
            viewModel.importPhotos(targetId, uris.size) { index ->
                attachmentStorage.importContentUri(app, uris[index])
            }
        }
    }
    val pickImages: () -> Unit = {
        pendingImageChat = viewModel.uiState.value.activeConversationId
        if (pendingImageChat != null) imagePicker.launch("image/*")
    }
    // "Try it with your own photos" before setup: the photo picker follows only if setup ended with a model.
    LaunchedEffect(showSettings) {
        if (photosAfterSetup && !showSettings) {
            photosAfterSetup = false
            if (viewModel.uiState.value.readiness.configured) pickImages()
        }
    }
    // Voice runs inside Orbit with the phone's own recognizer (on-device when the phone can do it). No system
    // popup. Orbit gets text back from the recognizer and never stores audio.
    val speech = rememberInAppSpeech()
    val voiceAvailable = speech.available
    // One speaker for the whole screen: message "Read aloud" buttons and hands-free voice chat share it.
    val speaker = rememberMessageSpeaker()
    var showMicNeeded by remember { mutableStateOf(false) }
    var afterMicGranted by remember { mutableStateOf<(() -> Unit)?>(null) }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val next = afterMicGranted
        afterMicGranted = null
        if (next != null && speech.inForeground) {
            if (granted) next() else showMicNeeded = true
        }
    }
    val withMic: (() -> Unit) -> Unit = { action ->
        val target = viewModel.uiState.value.activeConversationId
        val stillHere = {
            if (speech.inForeground && target == viewModel.uiState.value.activeConversationId) action()
        }
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            stillHere()
        } else if (afterMicGranted == null) {
            afterMicGranted = stillHere
            try {
                micPermission.launch(Manifest.permission.RECORD_AUDIO)
            } catch (_: RuntimeException) {
                afterMicGranted = null
                showMicNeeded = true
            }
        }
    }
    // Dictation: words appear in the message box as you talk; the check keeps them unsent. If it stops early, the
    // words heard so far are still kept, and a note above the composer offers to keep talking.
    var dictationNote by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val startDictation: () -> Unit = {
        if (voiceAvailable) withMic {
            val target = viewModel.uiState.value.activeConversationId
            speaker.stop()
            dictationNote = null
            val sameChat = { viewModel.uiState.value.activeConversationId == target }
            speech.start(
                InAppSpeech.Mode.DICTATION,
                onResult = { heard ->
                    // Words stay with the chat they were spoken in, even if another one is open by now.
                    if (heard != null) viewModel.appendDictation(target, heard)
                    else if (sameChat()) dictationNote = Dictation.NO_SPEECH_MESSAGE to true
                },
                onFailure = { message -> if (sameChat()) dictationNote = message to true },
                onInterrupted = { message -> if (sameChat()) dictationNote = message to true },
                onNotice = { message -> if (sameChat()) dictationNote = message to false }
            )
        }
    }
    androidx.compose.runtime.LaunchedEffect(state.activeConversationId) { dictationNote = null }
    // Only hands-free sessions restart the microphone after playback.
    val manualTurn = remember(speech) { ManualVoiceTurn(context, speech) }
    androidx.compose.runtime.DisposableEffect(manualTurn) { onDispose { manualTurn.cancel() } }
    var chooseVoiceMode by remember { mutableStateOf(false) }
    var manualVoice by remember { mutableStateOf(false) }
    var voiceChat by remember { mutableStateOf(false) }
    var voiceTarget by remember { mutableStateOf<String?>(null) }
    var voiceAwaitFrom by remember { mutableStateOf<Int?>(null) }
    var voiceMuted by remember { mutableStateOf(false) }
    var voiceCaption by remember { mutableStateOf<String?>(null) }
    var voiceQuietTurns by remember { mutableIntStateOf(0) }
    val endVoiceChat: (String?) -> Unit = { reason ->
        if (voiceChat) {
            voiceChat = false
            voiceTarget = null
            voiceAwaitFrom = null
            voiceMuted = false
            voiceCaption = null
            voiceQuietTurns = 0
            manualTurn.cancel()
            if (speech.mode == InAppSpeech.Mode.TURN) speech.cancel()
            speaker.stop()
            reason?.let { Toast.makeText(context, appNoticeCopy.message(it), Toast.LENGTH_SHORT).show() }
        }
    }
    // "Camera": the phone's camera app saves into one temporary cache file that we hand it through
    // FileProvider; the photo is then copied into Hydrogen's attachment folder like a picked image
    // and the temporary file is deleted. Hydrogen never opens the camera itself (no CAMERA permission).
    val cameraAvailable = remember(context) {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
    }
    var pendingCameraPath by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCameraChat by rememberSaveable { mutableStateOf<String?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { saved ->
        val path = pendingCameraPath ?: return@rememberLauncherForActivityResult
        val targetId = pendingCameraChat
        pendingCameraPath = null
        pendingCameraChat = null
        val photo = File(path)
        if (saved && photo.length() > 0L && targetId != null) {
            val name = "photo_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg"
            val copy = viewModel.importPhotos(targetId, 1) {
                attachmentStorage.importFromStream(
                    displayName = name,
                    mimeType = "image/jpeg",
                    reportedSizeBytes = photo.length(),
                    openInput = { photo.inputStream() }
                )
            }
            copy.invokeOnCompletion { runCatching { photo.delete() } }
        } else {
            scope.launch(Dispatchers.IO) { photo.delete() }
        }
    }
    val takePhoto: () -> Unit = {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        // Leftovers from a capture the system abandoned (process death mid-camera) are removed here.
        // A recent capture can still be queued behind a large selection.
        val cutoff = System.currentTimeMillis() - 60 * 60 * 1000L
        dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
        val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        pendingCameraChat = viewModel.uiState.value.activeConversationId
        pendingCameraPath = file.absolutePath
        try {
            cameraLauncher.launch(uri)
        } catch (_: ActivityNotFoundException) {
            pendingCameraPath = null
            pendingCameraChat = null
            file.delete()
            Toast.makeText(context, uiResources.getString(R.string.ui_no_camera_app_found), Toast.LENGTH_SHORT).show()
        }
    }
    fun receiveTurn(heard: String) {
        if (!voiceChat || voiceMuted || !speech.inForeground || voiceAwaitFrom != null) return
        if (!viewModel.uiState.value.acceptsVoiceTurn(voiceTarget)) {
            endVoiceChat("The chat changed. Check your draft before sending.")
            return
        }
        if (VoiceConversation.isStopPhrase(heard)) {
            endVoiceChat(null)
            return
        }
        voiceQuietTurns = 0
        voiceCaption = heard
        val before = viewModel.uiState.value.activeConversation?.messages?.size ?: 0
        viewModel.updateDraft(heard)
        viewModel.sendMessage()
        val after = viewModel.uiState.value.activeConversation?.messages?.size ?: 0
        if (after > before) voiceAwaitFrom = before
        else if (viewModel.uiState.value.photoJobPrompt != null) endVoiceChat("This send needs your OK first, so voice chat ended.")
        else if (viewModel.uiState.value.needsConnectionChoice) endVoiceChat("Choose a model for this chat first. Nothing was sent.")
        else endVoiceChat("Couldn't send that, so voice chat ended.")
    }

    fun startManualTurn(held: Boolean): ((Boolean) -> Unit)? {
        if (!voiceChat || !manualVoice || voiceMuted || voiceAwaitFrom != null || speaker.speakingId != null ||
            manualTurn.active || !speech.inForeground
        ) return null
        if (!viewModel.uiState.value.acceptsVoiceTurn(voiceTarget)) {
            endVoiceChat("The chat changed. Check your draft before sending.")
            return null
        }
        voiceCaption = null
        return manualTurn.begin(held, ::receiveTurn) { error ->
            voiceCaption = error
            if (error == Dictation.MIC_PERMISSION_MESSAGE) showMicNeeded = true
        }
    }

    fun listenTurn() {
        if (!voiceChat || manualVoice || voiceMuted || !speech.inForeground) return
        if (!viewModel.uiState.value.acceptsVoiceTurn(voiceTarget)) {
            endVoiceChat("The chat changed. Check your draft before sending.")
            return
        }
        speech.start(
            InAppSpeech.Mode.TURN,
            onResult = { heard ->
                if (heard != null) receiveTurn(heard)
                else if (voiceChat && !voiceMuted && !manualVoice && speech.inForeground) {
                    // Two quiet turns in a row leave the mic off.
                    voiceQuietTurns++
                    if (voiceQuietTurns < 2) listenTurn() else voiceCaption = speechNotice(uiResources, Dictation.NO_SPEECH_MESSAGE)
                }
            },
            onFailure = { message -> if (voiceChat) voiceCaption = speechNotice(uiResources, message) }
        )
    }
    val startVoiceChat: () -> Unit = {
        if (voiceAvailable && !voiceChat && afterMicGranted == null) {
            speaker.stop()
            speech.cancel()
            chooseVoiceMode = true
        }
    }
    if (chooseVoiceMode) {
        VoiceModeDialog(
            note = speechPrivacy(uiResources, speech.usesOnDevice),
            onDismiss = { chooseVoiceMode = false },
            onSelect = { manual ->
                if (chooseVoiceMode) {
                    chooseVoiceMode = false
                    withMic {
                        voiceTarget = viewModel.uiState.value.activeConversationId
                        manualVoice = manual
                        voiceChat = true
                        if (!manual) listenTurn()
                    }
                }
            }
        )
    }
    // Only hands-free turns may request a new microphone session here.
    SideEffect {
        speaker.onFinished = { _, finished ->
            if (voiceChat && !manualVoice && voiceAwaitFrom == null) {
                if (finished) listenTurn() else endVoiceChat("Couldn't read the reply aloud, so voice chat ended.")
            }
        }
    }
    // The caption keeps Orbit's last spoken sentence after it stops talking.
    LaunchedEffect(speaker.caption) {
        val spoken = speaker.caption ?: return@LaunchedEffect
        if (voiceChat) voiceCaption = spoken
    }
    val voiceChatMessages = state.activeConversation?.messages.orEmpty()
    LaunchedEffect(voiceAwaitFrom, voiceChatMessages, state.isSending) {
        val from = voiceAwaitFrom ?: return@LaunchedEffect
        if (!speech.inForeground || voiceTarget != state.activeConversationId) return@LaunchedEffect
        when (val next = VoiceConversation.afterSend(voiceChatMessages, state.isSending, from)) {
            VoiceConversation.Next.Wait -> Unit
            is VoiceConversation.Next.Speak -> {
                voiceAwaitFrom = null
                val reply = PdfMarkdown.plainText(AskPcProposals.displayText(next.message.content))
                if (!speaker.speak(next.message.id, reply) && !manualVoice) listenTurn()
            }
            is VoiceConversation.Next.End -> endVoiceChat(next.reason)
        }
    }
    // End immediately on stop: a backgrounded screen may not recompose until it is visible again.
    fun clearVoiceSession() {
        chooseVoiceMode = false
        afterMicGranted = null
        endVoiceChat(null)
        // Runs before the recognizer's own stop observer, so cancelling here would throw dictated words away.
        speech.stopKeepingWords()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        if (voiceChat && manualVoice) clearVoiceSession()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        speech.stopForBackground()
        clearVoiceSession()
    }
    LaunchedEffect(state.activeConversationId) { clearVoiceSession() }
    val voiceChatPhase = when {
        !voiceChat -> null
        speaker.speakingId != null -> VoiceConversation.Phase.SPEAKING
        voiceAwaitFrom != null -> VoiceConversation.Phase.THINKING
        else -> VoiceConversation.Phase.LISTENING
    }
    val voiceListening = voiceChat && speech.active && speech.mode == InAppSpeech.Mode.TURN
    val dictating = speech.active && speech.mode == InAppSpeech.Mode.DICTATION
    val toggleVoiceMute: () -> Unit = {
        if (voiceMuted) {
            voiceMuted = false
            voiceQuietTurns = 0
            if (!manualVoice && voiceChatPhase == VoiceConversation.Phase.LISTENING) withMic { listenTurn() }
        } else {
            voiceMuted = true
            manualTurn.cancel()
            if (voiceListening) speech.cancel()
        }
    }
    val onVoiceOrbTap: () -> Unit = tap@{
        if (!voiceChat) return@tap
        if (manualVoice) {
            when {
                speaker.speakingId != null -> speaker.stop()
                manualTurn.active -> manualTurn.finishTap()
                else -> startManualTurn(held = false)
            }
        } else when (val tap = orbTap(speaker.speakingId != null, voiceAwaitFrom != null, voiceListening, voiceMuted)) {
            OrbTap.STOP_READING -> speaker.stop()
            OrbTap.WAIT -> Unit
            OrbTap.FINISH -> speech.finish()
            OrbTap.INTERRUPT_AND_TALK, OrbTap.TALK -> {
                if (tap == OrbTap.INTERRUPT_AND_TALK) speaker.stop()
                voiceMuted = false
                voiceQuietTurns = 0
                withMic { listenTurn() }
            }
        }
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
                QuickAction.ASK_PHOTO -> if (cameraAvailable) takePhoto() else pickImages()
                QuickAction.VOICE -> if (voiceAvailable) startDictation()
                QuickAction.NEW_CHAT -> Unit
            }
            if (action == QuickAction.NEW_CHAT || (action == QuickAction.VOICE && !voiceAvailable)) {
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
    val documentImporter = remember(attachmentStorage) { DocumentImporter(attachmentStorage) }
    // Selected documents stay on this device until the user taps Send.
    var pendingFileChat by rememberSaveable { mutableStateOf<String?>(null) }
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        val targetId = pendingFileChat
        pendingFileChat = null
        if (uris.isNotEmpty() && targetId != null) {
            scope.launch {
                val chosen = uris.take(6)
                val notices = mutableListOf<String>()
                if (uris.size > chosen.size) {
                    notices += uiResources.getString(R.string.locale_only_the_first_6_documents_were_imported_select)
                }
                var importedCount = 0
                for (uri in chosen) {
                    // Page images no longer have to fit the service's per-message limit: past it, Orbit reads a
                    // message's pictures in parts before answering. Each PDF still renders at most its page limit.
                    val remainingImages = com.hydrogen.ai.model.FileAttachPolicy.MAX_PDF_PAGES
                    when (val result = documentImporter.import(context, uri, remainingImages.coerceAtLeast(1))) {
                        is DocumentImportResult.Text -> {
                            if (viewModel.appendImportedText(targetId, result.draftText)) importedCount++
                            else notices += uiResources.getString(R.string.locale_the_original_chat_no_longer_exists_document_not)
                            if (result.truncated) notices += uiResources.getString(R.string.locale_only_the_beginning_was_added, result.displayName)
                        }
                        is DocumentImportResult.Images -> {
                            if (remainingImages <= 0) {
                                result.items.forEach { attachmentStorage.deleteIfOwned(it.localUri) }
                                notices += uiResources.getString(R.string.locale_pdf_image_limit_reached_no_pages_attached)
                            } else {
                                val accepted = result.items.take(remainingImages).count { viewModel.addStagedAttachment(it, targetId) }
                                result.items.drop(remainingImages).forEach { attachmentStorage.deleteIfOwned(it.localUri) }
                                if (accepted > 0) importedCount++ else notices += uiResources.getString(R.string.locale_the_original_chat_no_longer_exists_pages_not)
                                if (result.totalPages > result.items.size || result.items.size > remainingImages) {
                                    notices += uiResources.getString(R.string.locale_some_pdf_pages_were_omitted_check_the_attachment)
                                }
                            }
                        }
                        is DocumentImportResult.Failure -> {
                            viewModel.reportAttachmentImportFailure(result.reason)
                            notices += uiResources.getString(R.string.locale_a_selected_document_could_not_be_imported)
                        }
                    }
                }
                if (importedCount > 0) {
                    notices.add(0, uiResources.getString(R.string.locale_document_s_added_to_the_draft_review_before, importedCount))
                }
                if (notices.isNotEmpty()) {
                    Toast.makeText(context, notices.take(3).joinToString("\n"), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val backupExporter = rememberBackupExporter(viewModel.backupExport)
    val importHistory = rememberHistoryImporter(viewModel.historyImport)
    viewModel.restoreReview.collectAsStateWithLifecycle().value?.let { RestorePreviewDialog(it) }
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val pasteChatCode = { viewModel.historyImport.pasted(clipboard.getText()?.text) }

    val chatDocuments = rememberChatDocuments(state.conversations)

    val backupImporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val app = context.applicationContext
            if (!isExternalDocument(uri, app.packageName)) {
                Toast.makeText(app, uiResources.getString(R.string.ui_choose_an_orbit_backup_from_your_files), Toast.LENGTH_LONG).show()
            } else {
                viewModel.importBackup({ app.contentResolver.openInputStream(uri) }) { message ->
                    Toast.makeText(app, appNoticeCopy.restoreResult(message), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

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
            view = drawerView,
            backEnabled = !twoPane && drawerState.isOpen,
            onViewChange = { drawerView = it },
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
                        Toast.makeText(context, uiResources.getString(R.string.chat_sync_save_failed), Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onEditProject = { projectId -> projectSheet = projectId },
            onRetryProjects = { viewModel.retryPanel(SavedPanel.PROJECTS) },
            onExportProject = { id -> chatDocuments.export(ChatExport.project(state.conversations, id)) },
            onNewProject = { moveChatId ->
                pendingMoveChat = moveChatId
                projectSheet = ""
            },
            onOpenSettings = {
                if (!twoPane) scope.launch { drawerState.close() }
                openSettingsHome()
            },
            openProfile = profiles.openName(),
            profileMenu = run {
                val closeThen: (() -> Unit) -> () -> Unit = { open ->
                    { if (!twoPane) scope.launch { drawerState.close() }; open() }
                }
                profiles.menu() + listOfNotNull(
                    DrawerMenuAction(uiResources.getString(R.string.studio_settings_personal), OrbitIcons.Person, closeThen { showPersonal = true }),
                    DrawerMenuAction(uiResources.getString(R.string.studio_settings_memory), OrbitIcons.Memory, closeThen { showMemory = true }),
                    appearanceController?.let {
                        DrawerMenuAction(uiResources.getString(R.string.studio_settings_appearance), OrbitIcons.Contrast, closeThen { showAppearance = true })
                    },
                    DrawerMenuAction(uiResources.getString(R.string.studio_settings_models), OrbitIcons.Key,
                        closeThen { settingsPreset = null; showSettings = true }),
                    if (DesktopEntry.enabled) DrawerMenuAction(uiResources.getString(R.string.studio_settings_desktop), OrbitIcons.Computer,
                        closeThen { showDesktop = true }) else null,
                    DrawerMenuAction(uiResources.getString(R.string.studio_settings), OrbitIcons.Settings, closeThen { openSettingsHome() })
                )
            }
        )
    }
    val drawerOpenerFocus = remember { FocusRequester() }
    val openDrawer: () -> Unit = { scope.launch { drawerState.open() } }
    val followUpsOn by rememberUpdatedState(
        appearanceController?.prefs?.followUpQuestions != false && !voiceChat && !dictating
    )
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
            onTemporaryChat = { on -> if (on) viewModel.startTemporaryChat() else viewModel.leaveTemporaryChat() },
            onOpenSettingsHome = openSettingsHome,
            onOpenProject = { projectSheet = it },
            onOpenChat = { id -> viewModel.selectConversation(id) },
            onOpenDesktop = { showDesktop = true },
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
                if (state.readiness.configured) pickImages() else {
                    photosAfterSetup = true
                    settingsPreset = null
                    showSettings = true
                }
            },
            onDraftChange = viewModel::updateDraft,
            onFollowUp = if (!followUpsOn) null else { choice ->
                followUpsOn && !settingsSession && !showAppearance && viewModel.stageFollowUp(choice)
            },
            onPickImages = pickImages,
            screenshotShelf = screenshotShelf,
            onScreenshotPreset = viewModel::prepareScreenshotDraft,
            onTakePhoto = if (cameraAvailable) takePhoto else null,
            onPickFile = {
                pendingFileChat = viewModel.uiState.value.activeConversationId
                if (pendingFileChat != null) filePicker.launch(arrayOf("*/*"))
            },
            voiceAvailable = voiceAvailable,
            onVoiceInput = startDictation,
            dictation = if (dictating) speech else null,
            dictationNotice = dictationNote?.let { (message, canResume) ->
                DictationNotice(
                    message = speechNotice(uiResources, message),
                    onKeepTalking = if (canResume && !dictating) startDictation else null,
                    onDismiss = { dictationNote = null }
                )
            },
            speaker = speaker,
            voiceChatPhase = voiceChatPhase,
            onStartVoiceChat = if (voiceAvailable) startVoiceChat else null,
            composerFocus = composerFocus,
            onRemoveAttachment = viewModel::removeStagedAttachment,
            onClearAttachments = viewModel::clearStagedAttachments,
            onSend = viewModel::sendMessage,
            onCancelSend = viewModel::cancelActiveSend,
            onRetryMessage = viewModel::retryMessage,
            onShowVersion = viewModel::showVersion,
            onCompare = viewModel::compareWith,
            onBranch = viewModel::branchFrom,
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
    Box(Modifier.fillMaxSize()) {
        if (twoPane) {
            PermanentNavigationDrawer(drawerContent = chatList) { chatPane() }
        } else {
            // The closed drawer stays composed off screen. Keep Tab and Shift+Tab out of it until it opens.
            val modalOnTop = drawerState.isOpen || drawerState.targetValue == DrawerValue.Open
            val drawerEntry = remember { FocusRequester() }
            val inputMode = androidx.compose.ui.platform.LocalInputModeManager.current
            var hadOpenDrawer by remember { mutableStateOf(false) }
            var drawerHasFocus by remember { mutableStateOf(false) }
            LaunchedEffect(drawerState.isOpen) {
                val keyboard = inputMode.inputMode == androidx.compose.ui.input.InputMode.Keyboard
                if (drawerState.isOpen) {
                    hadOpenDrawer = true
                    if (keyboard) drawerEntry.requestFocus()
                } else {
                    // A dismissal by Back leaves focus on the offscreen drawer. Don't steal it from
                    // a dialog opened by a drawer action, or focus the menu on a fresh launch.
                    if (hadOpenDrawer && keyboard && drawerHasFocus) drawerOpenerFocus.requestFocus()
                    hadOpenDrawer = false
                }
            }
            ModalNavigationDrawer(drawerState = drawerState, drawerContent = {
                Box(Modifier.focusRequester(drawerEntry).onFocusChanged { drawerHasFocus = it.hasFocus }.focusProperties {
                    onEnter = { if (drawerState.isClosed && drawerState.targetValue == DrawerValue.Closed) cancelFocusChange() }
                }.focusGroup()) { chatList() }
            }) {
                Box(Modifier.focusProperties {
                    onEnter = { if (modalOnTop) cancelFocusChange() }
                }.focusGroup().semantics { if (modalOnTop) hideFromAccessibility() }) { chatPane() }
            }
        }
        AnimatedVisibility(
            visible = voiceChatPhase != null,
            enter = fadeIn(OrbitTheme.motion.enter()),
            exit = fadeOut(OrbitTheme.motion.tap())
        ) {
            VoiceChatScreen(
                phase = voiceChatPhase ?: VoiceConversation.Phase.LISTENING,
                listening = voiceListening,
                level = speech.level,
                muted = voiceMuted,
                manual = manualTurn.takeIf { manualVoice },
                onHold = { startManualTurn(held = true) },
                caption = if (voiceListening) Dictation.transcript(speech.committed, speech.partial) ?: voiceCaption
                    else manualTurn.preview ?: voiceCaption,
                note = speechPrivacy(uiResources, speech.usesOnDevice),
                onOrbTap = onVoiceOrbTap,
                onToggleMute = toggleVoiceMute,
                onEnd = { endVoiceChat(null) }
            )
        }
    }
    if (showMicNeeded) {
        AlertDialog(
            onDismissRequest = { showMicNeeded = false },
            title = { Text(uiResources.getString(R.string.ui_microphone_is_off)) },
            text = {
                Text(
                    uiResources.getString(R.string.dictation_permission_and_privacy, speechNotice(uiResources, Dictation.MIC_PERMISSION_MESSAGE),
                        speechPrivacy(uiResources, speech.usesOnDevice))
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showMicNeeded = false
                    try {
                        context.startActivity(
                            Intent(
                                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null)
                            )
                        )
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(context, uiResources.getString(R.string.ui_couldn_t_open_settings), Toast.LENGTH_SHORT).show()
                    }
                }) { Text(uiResources.getString(R.string.ui_open_settings)) }
            },
            dismissButton = { TextButton(onClick = { showMicNeeded = false }) { Text(uiResources.getString(R.string.ui_not_now)) } }
        )
    }
    state.relayReview?.let { prompt -> RelayHandoffDialog(prompt) { viewModel.answerRelayReview(it) } }
    state.pictureSheet?.let { sheet ->
        PictureDialog(sheet, { prompt, job -> viewModel.quotePicture(prompt, job, state) }, viewModel::makePicture, viewModel::closePictures)
    }
    state.toolAsk?.let { ask ->
        // Nobody may be looking at the screen during a voice chat.
        LaunchedEffect(ask) { endVoiceChat("A tool needs your OK first, so voice chat ended.") }
        ToolAskDialog(ask) { viewModel.answerToolAsk(ask, it) }
    }
    // Settings stays drawn under its child sheets (they are composed after it, so they stack on top), so a sheet
    // opened from Settings sits over Settings rather than over the chat, and closing it lands back there.
    if (settingsSession && !state.whatsNew) {
        StudioSettingsScreen(
            query = settingsQuery, onQueryChange = { settingsQuery = it },
            onProfiles = { profiles.managing = true },
            onTools = toolServers?.let { { showTools = true } },
            onPersonal = { showPersonal = true },
            onMemory = { showMemory = true },
            onModels = { settingsPreset = null; showSettings = true },
            onBackups = { showBackups = true },
            onAppearance = if (appearanceController != null) ({ showAppearance = true }) else null,
            onPrivacy = { privacyFromAbout = false; showPrivacy = true },
            onDesktop = { showDesktop = true },
            onAbout = { showAbout = true },
            onBackup = backupExporter,
            onOnlineBackup = onlineBackup?.let { { showOnlineBackup = true } },
            onUsage = { showUsage = true },
            onSchedule = schedule?.let { { showSchedule = true } },
            onImportHistory = importHistory,
            onPasteChatCode = pasteChatCode,
            onRestore = {
                try {
                    backupImporter.launch(arrayOf("application/json", "text/plain"))
                } catch (_: RuntimeException) {
                    Toast.makeText(context, uiResources.getString(R.string.ui_couldn_t_open_the_file_picker_try_again), Toast.LENGTH_LONG).show()
                }
            },
            onExportMarkdown = { chatDocuments.export(ChatExport.history(state.conversations)) },
            onDismiss = { settingsSession = false; settingsQuery = TextFieldValue() }
        )
    }
    ProfileDialogs(profiles)
    if (showTools && toolServers != null) ToolServersDialog(toolServers) { showTools = false }
    if (showUsage) UsageDialog(state.conversations) { showUsage = false }
    if (showSchedule && schedule != null) ScheduledPromptsDialog(schedule, ChatConnectionPreference.capture(state.relayConfig)) { showSchedule = false }
    // The privacy page names the folder's use, also when Online backup was not opened since Orbit started.
    val backupFolder = onlineBackup?.state?.collectAsStateWithLifecycle()?.value?.address
    LaunchedEffect(showPrivacy) { if (showPrivacy) onlineBackup?.load() }
    if (showOnlineBackup && onlineBackup != null) OnlineBackupDialog(onlineBackup, viewModel::chatsForBackup, onOpened = { bytes ->
        // The restore preview is drawn under Settings' own pages, so this one makes room for it.
        showOnlineBackup = false
        viewModel.importBackup({ bytes.inputStream() }) { message ->
            Toast.makeText(context.applicationContext, appNoticeCopy.restoreResult(message), Toast.LENGTH_LONG).show()
        }
    }) { showOnlineBackup = false }
    if (showAppearance && appearanceController != null) {
        AppearanceSheet(controller = appearanceController, onDismiss = { showAppearance = false })
    }
    if (showBackups) {
        RelayOrderDialog(order = state.relayOrder, connections = savedConnections,
            save = viewModel::setRelayOrder, close = { showBackups = false })
    }
    if (showAbout) {
        AboutSheet(
            onDismiss = { showAbout = false },
            onWhatsNew = { showAbout = false; showWhatsNewAgain = true },
            onPrivacy = { showAbout = false; privacyFromAbout = true; showPrivacy = true },
            onLicenses = { showAbout = false; showLicenses = true }
        )
    }
    if (showLicenses) {
        val returnToAbout: () -> Unit = { showLicenses = false; showAbout = true }
        LicensesSheet(onDismiss = returnToAbout, onBack = returnToAbout)
    }
    if (showWhatsNewAgain) {
        WhatsNewSheet(onDismiss = { showWhatsNewAgain = false; showAbout = true })
    }
    if (showPrivacy) {
        var privacyAttempt by remember { mutableIntStateOf(0) }
        val details by produceState<Result<Pair<Int, Boolean>>?>(null, privacyAttempt) {
            value = null
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val count = PromptLibraryStore(File(context.filesDir, "hydrogen_prompts.json"))
                        .loadForEditing().count { it !in PromptLibrary.starterPrompts }
                    count to DesktopEntry.isPaired(context)
                }
            }
        }
        val unavailable = state.panelProblems.filterValues { it.read }
        PrivacySheet(
            facts = details?.getOrNull()?.takeIf { unavailable.isEmpty() }
                ?.let { (count, paired) -> state.privacyFacts(count, paired, toolServers?.state?.value?.servers?.size ?: 0, syncView.on,
                    backupFolder != null, scheduleState?.prompts.orEmpty().any { it.on }) },
            loadFailed = details?.isFailure == true || unavailable.values.any { !it.busy },
            onRetry = {
                unavailable.keys.forEach(viewModel::retryPanel)
                privacyAttempt++
            },
            onDeleteAll = {
                showPrivacy = false
                settingsSession = false
                settingsQuery = TextFieldValue()
                privacyFromAbout = false
                // Files go only after the chats were really cleared; a failed save keeps them with the chats.
                viewModel.deleteAllLocalData(onDeleteScreenData = {
                    try {
                        // Its file goes with the others below, also when this write fails.
                        try { chatSync.clear() } catch (_: java.io.IOException) { }
                        onlineBackup?.clear()
                        try { schedule?.clear() } catch (_: java.io.IOException) { }
                        withContext(Dispatchers.IO) {
                            val attempts = DeletionAttempts()
                            attempts.run { DesktopEntry.forget(context) }
                            attempts.run {
                                LocalDataCleanup.deleteScreenFiles(context.filesDir, context.cacheDir, connectionStore::deleteAll)
                            }
                            attempts.run { crashGuard?.clear() }
                            attempts.run { crashReports?.clear() }
                            attempts.finish()
                        }
                    } finally {
                        savedConnections = emptyList()
                    }
                })
            },
            otherProfiles = profiles.list.size > 1,
            onDismiss = closePrivacy
        )
    }
    if (state.isDeletingLocalData) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(uiResources.getString(R.string.ui_deleting_local_data)) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(OrbitTheme.space.l))
                    Text(uiResources.getString(R.string.ui_clearing_orbit_s_private_storage_keep_the_app_open))
                }
            },
            confirmButton = {},
            properties = androidx.compose.ui.window.DialogProperties(
                dismissOnBackPress = false, dismissOnClickOutside = false
            )
        )
    }
    if (state.whatsNew) {
        WhatsNewSheet(onDismiss = viewModel::dismissWhatsNew)
    } else if (crashReports?.pending != null) {
        CrashReportDialog(crashReports)
    } else if (updates != null && !openedForATask) {
        val updateState by updates.state.collectAsStateWithLifecycle()
        val answer = rememberUpdateAnswer(updates)
        if (updateState.allowed == null) UpdateQuestion(answer)
    }
    if (showPersonal) {
        SavedPanelHost(
            SavedPanel.PERSONAL, state.panelProblems[SavedPanel.PERSONAL], viewModel::retryPanel,
            onClose = { showPersonal = false }
        ) {
            PersonalSheet(
                profile = state.personal,
                onSave = { profile ->
                    viewModel.savePersonal(profile)
                    showPersonal = false
                },
                onDismiss = { showPersonal = false }
            )
        }
    }
    projectSheet?.let { sheetId ->
        SavedPanelHost(
            SavedPanel.PROJECTS, state.panelProblems[SavedPanel.PROJECTS], viewModel::retryPanel,
            onClose = { projectSheet = null; pendingMoveChat = null }
        ) {
            val project = state.projects.firstOrNull { it.id == sheetId }
            if (sheetId.isNotEmpty() && project == null) {
                // Its project was deleted (or a restore replaced it): nothing left to edit.
                LaunchedEffect(sheetId) { projectSheet = null }
            } else {
                ProjectSheet(
                    project = project,
                    chatCount = project?.let { p -> ConversationListTools.inProject(state.conversations, p.id).size } ?: 0,
                    importer = documentImporter,
                    onCreate = { name, instructions ->
                        viewModel.createProject(name, instructions)?.let { id ->
                            pendingMoveChat?.let { chatId -> viewModel.moveToProject(chatId, id) }
                            pendingMoveChat = null
                            // Stay open on the new project so files can be added, and show it in the chat list.
                            projectSheet = id
                            drawerView = DrawerView.project(id)
                        }
                    },
                    onSave = viewModel::updateProject,
                    onAddFile = viewModel::addProjectFile,
                    onMoveFile = viewModel::moveProjectFile,
                    onRemoveFile = viewModel::removeProjectFile,
                    onDelete = { id ->
                        viewModel.deleteProject(id)
                        projectSheet = null
                        if (DrawerView.projectId(drawerView) == id) drawerView = DrawerView.MAIN
                    },
                    onDismiss = {
                        projectSheet = null
                        pendingMoveChat = null
                    }
                )
            }
        }
    }
    if (showMemory) {
        SavedPanelHost(
            SavedPanel.MEMORY, state.panelProblems[SavedPanel.MEMORY], viewModel::retryPanel,
            onClose = { showMemory = false }
        ) {
            MemorySheet(
                items = state.memoryItems,
                enabled = state.memoryEnabled,
                onSetEnabled = viewModel::setMemoryEnabled,
                onAdd = viewModel::addMemory,
                onUpdate = viewModel::updateMemory,
                onRemove = viewModel::removeMemory,
                onSetPinned = viewModel::setMemoryPinned,
                onClearAll = viewModel::clearMemory,
                onDismiss = { showMemory = false }
            )
        }
    }

    /** Points the chat at a saved model; the key bound to that exact service is loaded by the view model. */
    fun switchToSaved(target: SavedConnection) {
        val cfg = viewModel.uiState.value.relayConfig
        // token = null: the ViewModel loads the key bound to this exact service/endpoint.
        viewModel.saveRelaySettings(
            target.route,
            target.baseUrl,
            target.modelId,
            null,
            cfg.maxContextTokensBudget,
            cfg.maxImagesPerRequest,
            cfg.streamingEnabled,
            cfg.rememberTokenInKeystore,
            target.webSearchEnabled,
            reasoningMode = target.reasoningMode,
            openAiProtocol = target.openAiProtocol
        )
        if (target.needsKey && !viewModel.uiState.value.hasToken) {
            settingsPreset = null
            showSettings = true
            Toast.makeText(context, uiResources.getString(R.string.ui_enter_the_api_key_for_this_server), Toast.LENGTH_LONG).show()
        }
    }

    if (showSwitcher) {
        ConnectionSwitcherSheet(
            current = state.relayConfig,
            connections = savedConnections,
            loading = loadingConnections,
            problem = connectionIssue,
            onRetry = { connectionAttempt++ },
            onSwitch = { target -> switchToSaved(target) },
            onKeepCurrent = viewModel::keepCurrentConnection,
            onRemove = { target, replacement ->
                // Switch away first, so the list never loses the model that is in use.
                if (replacement != null) switchToSaved(replacement)
                updateConnections({ SavedConnections.remove(it, target) })
            },
            onRemoveProvider = { models, replacement ->
                val server = models.firstOrNull() ?: return@ConnectionSwitcherSheet
                if (replacement != null) switchToSaved(replacement)
                // The view model refuses to clear the key of the service in use, so this only runs after the switch.
                viewModel.deleteProviderCredential(server.route, server.baseUrl)
                updateConnections({ SavedConnections.removeServer(it, server) }) {
                    Toast.makeText(context, uiResources.getString(R.string.ui_provider_deleted), Toast.LENGTH_SHORT).show()
                }
            },
            onPin = { target ->
                updateConnections({ SavedConnections.setPinned(it, target, !target.pinned) })
            },
            onHide = { target ->
                updateConnections({ SavedConnections.setHidden(it, target, !target.hidden) })
            },
            onRename = { target ->
                renameConnection = target
                renameConnectionLabel = target.label
            },
            onOpenSettings = {
                showSwitcher = false
                settingsPreset = null
                browseProvidersOnOpen = true
                showSettings = true
            },
            onDismiss = { showSwitcher = false }
        )
    }

    renameConnection?.let { target ->
        AlertDialog(
            onDismissRequest = { renameConnection = null },
            title = { Text(uiResources.getString(R.string.ui_name_this_connection)) },
            text = {
                OutlinedTextField(
                    value = renameConnectionLabel,
                    onValueChange = { renameConnectionLabel = it.take(SavedConnections.MAX_LABEL) },
                    label = { Text(uiResources.getString(R.string.ui_nickname_optional)) },
                    placeholder = { Text(ModelDisplayName.of(target.modelId)) },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val label = renameConnectionLabel
                    updateConnections({ SavedConnections.rename(it, target, label) })
                    renameConnection = null
                }) { Text(uiResources.getString(R.string.ui_save_name)) }
            },
            dismissButton = {
                TextButton(onClick = { renameConnection = null }) { Text(uiResources.getString(R.string.saved_prompts_cancel)) }
            }
        )
    }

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
    if (showSettings || desktopModelDraft != null) {
        RelaySettingsSheet(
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
            onCheckHealth = viewModel::checkRelayHealth,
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
            savedConnections = savedConnections,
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
        DisposableEffect(viewModel) { onDispose { viewModel.cancelCompanionConnection() } }
        CompanionPairingSheet(
            companionState = state.companion,
            onDismiss = { showCompanionSheet = false },
            onCheckHealth = viewModel::checkCompanionHealth,
            onPair = viewModel::pairWithCompanion,
            onRevoke = viewModel::revokeCompanionPairing,
            onClearLocalSession = viewModel::clearLocalCompanionSession,
            onRequestApproval = { action, targetPath, summary ->
                viewModel.requestCompanionApproval(action, targetPath, summary, autoWait = true)
            },
            onRefreshApproval = viewModel::refreshCompanionApprovalStatus,
            onWaitForApproval = viewModel::startWaitingForCompanionApproval,
            onStopWaitingForApproval = viewModel::stopWaitingForCompanionApproval,
            onStartWorkTask = { viewModel.startCompanionWorkTask() },
            onRefreshWorkTask = viewModel::refreshCompanionWorkTaskStatus,
            onCancelWorkTask = viewModel::cancelCompanionWorkTask,
            onStageWorkTarget = viewModel::stageCompanionWorkTarget,
            onClearWorkState = viewModel::clearCompanionWorkState,
            onInsertResultIntoDraft = {
                if (viewModel.insertCompanionResultIntoDraft()) {
                    showCompanionSheet = false
                    showDesktop = false
                    settingsSession = false
                }
            }
        )
    }
}

/** Which list the chat drawer shows: all chats, archived chats or one project. A string, so it survives rotation. */
internal object DrawerView {
    const val MAIN = "main"
    const val ARCHIVED = "archived"
    private const val PROJECT_PREFIX = "project:"

    fun project(projectId: String): String = PROJECT_PREFIX + projectId

    fun projectId(view: String): String? =
        if (view.startsWith(PROJECT_PREFIX)) view.removePrefix(PROJECT_PREFIX).ifEmpty { null } else null
}

/** How many projects the main list shows before "Show all". */
private const val DRAWER_PROJECTS_SHOWN = 5

/** Pinned chats first, then Today / Yesterday / ... sections. */
private fun groupForDrawer(chats: List<Conversation>): List<Pair<String, List<Conversation>>> =
    ConversationListTools.drawerSections(chats, System.currentTimeMillis(), ZoneId.systemDefault())

/** Translate display labels without changing timeline groups, the underlying project name, or search matches. */
private fun drawerGroupTitle(resources: Resources, title: String): String = when (title) {
    "Pinned" -> resources.getString(R.string.ui_pinned)
    "Today" -> resources.getString(R.string.ui_today)
    "Yesterday" -> resources.getString(R.string.ui_yesterday)
    "Previous 7 days" -> resources.getString(R.string.ui_previous_7_days)
    "Previous 30 days" -> resources.getString(R.string.ui_previous_30_days)
    "Older" -> resources.getString(R.string.ui_older)
    else -> {
        val locale = resources.configuration.locales[0]
        if (locale?.language == "zh")
            java.time.Month.values().firstOrNull { it.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH) == title }
                ?.getDisplayName(java.time.format.TextStyle.FULL, locale) ?: title
        else title
    }
}

private fun searchContextLabel(conversation: Conversation, projectNames: Map<String, String>, resources: Resources): String? {
    val project = conversation.projectId?.let { projectNames[it] }
    return when {
        project != null && conversation.archived -> resources.getString(R.string.ui_archived, project)
        project != null -> project
        conversation.archived -> resources.getString(R.string.ui_archived_bdb8650)
        else -> null
    }
}

/** What was asked of the model beyond the defaults, in the phone's language; null when nothing was. */
internal fun requestNote(resources: Resources, profile: com.hydrogen.ai.model.ReplyRequestProfile?): String? = when {
    profile == null -> null
    profile.completionBudget != null -> resources.getString(R.string.reply_note_limit, profile.completionBudget)
    profile.reasoningMode != com.hydrogen.ai.model.ReasoningMode.AUTO ->
        resources.getString(R.string.reply_note_effort, reasoningLabel(resources, profile.reasoningMode).lowercase(resources.configuration.locales[0]))
    else -> null
}

internal fun personaDisplayName(resources: Resources, id: String, name: String): String = when (id) {
    "tutor" -> resources.getString(R.string.ui_tutor)
    "coder" -> resources.getString(R.string.ui_coder)
    "writer" -> resources.getString(R.string.ui_writer)
    "translator" -> resources.getString(R.string.ui_translator)
    "coach" -> resources.getString(R.string.ui_coach)
    "brainstorm" -> resources.getString(R.string.ui_brainstorm)
    else -> name
}

private fun fileCountLabel(count: Int, resources: Resources): String = when (count) {
    0 -> resources.getString(R.string.ui_no_files)
    1 -> resources.getString(R.string.ui_1_file)
    else -> resources.getString(R.string.ui_1_d_files, count)
}

@Composable
internal fun ConversationDrawerContent(
    state: ChatUiState,
    permanent: Boolean = false,
    view: String,
    backEnabled: Boolean,
    onViewChange: (String) -> Unit,
    onNewChat: () -> Unit,
    onNewChatInProject: (String) -> Unit,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onTogglePin: (String) -> Unit,
    onArchive: (String, Boolean) -> Unit,
    onMoveToProject: (String, String?) -> Unit,
    onEditProject: (String) -> Unit,
    onNewProject: (moveChatId: String?) -> Unit,
    onRetryProjects: () -> Unit,
    onOpenSettings: () -> Unit,
    onSelectMatch: (String, String) -> Unit = { id, _ -> onSelect(id) },
    onExportProject: (String) -> Unit = {},
    /** Offered from the empty list, so someone moving from ChatGPT finds it without digging into Settings. */
    onImportHistory: (() -> Unit)? = null,
    profileMenu: List<DrawerMenuAction> = emptyList(),
    openProfile: String? = null,
    /** The chats kept the same on a paired PC, or null while sync is off. */
    synced: Set<String>? = null,
    onSync: (String, Boolean) -> Unit = { _, _ -> }
) {
    val uiResources = LocalResources.current
    // Saveable: rotating, unfolding or a light/dark switch recreates the screen and would otherwise clear the search.
    var query by rememberSaveable { mutableStateOf("") }
    var showAllProjects by rememberSaveable { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<Conversation?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<Conversation?>(null) }
    var moveTarget by remember { mutableStateOf<Conversation?>(null) }

    val projects = state.projects
    val projectIds = remember(projects) { projects.mapTo(HashSet()) { it.id } }
    val projectNames = remember(projects) { projects.associate { it.id to it.name } }
    val openProject = DrawerView.projectId(view)?.let { id -> projects.firstOrNull { it.id == id } }
    val openProjectId = openProject?.id
    val inArchive = view == DrawerView.ARCHIVED
    val inMain = !inArchive && openProject == null
    // A deleted project (or one gone since the view was saved) falls back to all chats.
    LaunchedEffect(view, openProjectId) {
        if (view != DrawerView.MAIN && !inArchive && openProjectId == null) onViewChange(DrawerView.MAIN)
    }
    // Back inside the archive or a project returns to all chats before it closes the drawer.
    BackHandler(enabled = backEnabled && !inMain) { onViewChange(DrawerView.MAIN) }

    val searching = inMain && query.isNotBlank()
    var searchAttempt by remember { mutableIntStateOf(0) }
    val search = if (searching && (permanent || backEnabled)) {
        rememberLibrarySearch(query.trim(), state.conversations, projects, searchAttempt)
    } else null
    val results = search?.results
    val chats = remember(state.conversations, projectIds, inArchive, openProjectId, searching, results) {
        when {
            inArchive -> ConversationListTools.archived(state.conversations)
            openProjectId != null -> ConversationListTools.inProject(state.conversations, openProjectId)
            searching -> results?.currentChats(state.conversations).orEmpty()
            // No temporary chats, no empty new chat until its first message, no archived or project chats.
            else -> ConversationListTools.forDrawer(state.conversations, projectIds)
        }
    }
    val archivedCount = remember(state.conversations) { ConversationListTools.archived(state.conversations).size }
    val projectChatCounts = remember(state.conversations) {
        ConversationListTools.searchable(state.conversations)
            .mapNotNull { c -> c.projectId?.takeIf { !c.archived } }
            .groupingBy { it }
            .eachCount()
    }
    val previews = results?.previews.orEmpty()
    // Search shows one flat "Results" list and the archive one flat list; otherwise pinned chats, then by date.
    val sections: List<Pair<String, List<Conversation>>> = remember(chats, searching, inArchive) {
        when {
            searching -> if (chats.isEmpty()) emptyList() else listOf("Chats (" + chats.size + ")" to chats)
            inArchive -> if (chats.isEmpty()) emptyList() else listOf("" to chats)
            else -> groupForDrawer(chats)
        }
    }
    val mainList = inMain && !searching
    val shownProjects = when {
        searching -> results?.projects.orEmpty()
        showAllProjects || projects.size <= DRAWER_PROJECTS_SHOWN -> projects
        else -> projects.take(DRAWER_PROJECTS_SHOWN - 1)
    }
    val showProjects = mainList || searching && shownProjects.isNotEmpty()
    val hiddenProjects = if (mainList) projects.size - shownProjects.size else 0
    // Index of the first chat section, so a newly pinned chat can be scrolled into view below the projects.
    val firstChatIndex = when {
        showProjects -> 2 + shownProjects.size + (if (hiddenProjects > 0) 1 else 0)
        openProject != null || inArchive -> 1 // The scrollable project or archive introduction.
        else -> 0
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(uiResources.getString(R.string.ui_rename_conversation)) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it.take(ConversationListTools.MAX_TITLE_LENGTH) },
                    singleLine = true,
                    label = { Text(uiResources.getString(R.string.ui_title)) }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRename(target.id, renameText)
                        renameTarget = null
                    },
                    enabled = ConversationListTools.normalizeTitle(renameText) != null
                ) { Text(uiResources.getString(R.string.reply_code_save)) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text(uiResources.getString(R.string.saved_prompts_cancel)) }
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(uiResources.getString(R.string.ui_delete_conversation)) },
            text = {
                Text(uiResources.getString(R.string.ui_and_its_messages_will_be_removed_from_this_device, target.title, target.messages.size),
                    modifier = Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(target.id)
                    deleteTarget = null
                }) { Text(uiResources.getString(R.string.saved_prompts_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text(uiResources.getString(R.string.saved_prompts_cancel)) }
            }
        )
    }

    moveTarget?.let { target ->
        // Never offer a blank folder list or save a move to a project that failed to persist.
        val problem = state.panelProblems[SavedPanel.PROJECTS]
        if (problem != null) {
            SavedPanelHost(
                SavedPanel.PROJECTS, problem, onRetry = { onRetryProjects() },
                onClose = { moveTarget = null }
            ) {}
            return@let
        }
        val current = target.projectId?.takeIf { it in projectIds }
        AlertDialog(
            onDismissRequest = { moveTarget = null },
            title = { Text(uiResources.getString(R.string.ui_move_to_project)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (current != null) {
                        DrawerNavRow(
                            icon = OrbitIcons.FolderOff,
                            label = uiResources.getString(R.string.ui_no_project),
                            onClick = {
                                onMoveToProject(target.id, null)
                                moveTarget = null
                            }
                        )
                    }
                    projects.forEach { project ->
                        DrawerNavRow(
                            icon = OrbitIcons.Folder,
                            label = project.name,
                            selected = project.id == current,
                            onClick = {
                                if (project.id != current) onMoveToProject(target.id, project.id)
                                moveTarget = null
                            }
                        )
                    }
                    DrawerNavRow(
                        icon = OrbitIcons.FolderAdd,
                        label = uiResources.getString(R.string.ui_new_project),
                        onClick = {
                            moveTarget = null
                            onNewProject(target.id)
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { moveTarget = null }) { Text(uiResources.getString(R.string.saved_prompts_cancel)) }
            }
        )
    }

    val drawerMotion = OrbitTheme.motion
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // Each list starts at its top.
    LaunchedEffect(view, query) { listState.scrollToItem(0) }

    ChatListSheet(permanent = permanent) {
        when {
            openProject != null -> {
                DrawerSubHeader(title = openProject.name, onBack = { onViewChange(DrawerView.MAIN) }) {
                    IconButton(onClick = { onEditProject(openProject.id) }) {
                        Icon(OrbitIcons.Edit, contentDescription = uiResources.getString(R.string.ui_edit_project))
                    }
                }
            }
            inArchive -> {
                DrawerSubHeader(title = uiResources.getString(R.string.ui_archived_chats), onBack = { onViewChange(DrawerView.MAIN) })
            }
            else -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = OrbitTheme.space.xl, end = OrbitTheme.space.s, top = OrbitTheme.space.m, bottom = OrbitTheme.space.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OrbitMark(size = OrbitTheme.space.xxl)
                    Spacer(Modifier.width(OrbitTheme.space.s))
                    Text(
                        text = uiResources.getString(R.string.app_name),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onNewChat) {
                        Icon(OrbitIcons.NewChat, contentDescription = uiResources.getString(R.string.shortcut_new_chat_short))
                    }
                }
                // The pencil in the header is the one New chat control here, as in other chat apps; a second
                // full-width "New chat" button under it only pushed the chat list down.
                Surface(
                    shape = OrbitTheme.shapes.m,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    // The same filled, outlined field as OrbitSearchField.
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = OrbitTheme.space.m, vertical = OrbitTheme.space.xs)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = OrbitTheme.space.m, end = OrbitTheme.space.xs)
                    ) {
                        Icon(
                            OrbitIcons.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Box(
                            contentAlignment = Alignment.CenterStart,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = OrbitTheme.space.s, vertical = OrbitTheme.space.m)
                        ) {
                            if (query.isEmpty()) {
                                Text(
                                    uiResources.getString(R.string.ui_search_chats_and_projects),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = { query = com.hydrogen.ai.model.ChatFind.boundQuery(it) },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                                modifier = Modifier.fillMaxWidth().semantics { contentDescription = uiResources.getString(R.string.ui_search_chats) }
                            )
                        }
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }, modifier = Modifier.size(OrbitTheme.space.touch)) {
                                Icon(OrbitIcons.Close, contentDescription = uiResources.getString(R.string.ui_clear_search), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(horizontal = OrbitTheme.space.m, vertical = OrbitTheme.space.xs),
            verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xxs)
        ) {
            // Scroll instructions and archive hints with the list. A large system font must
            // never leave a zero-height viewport for the user's chats.
            if (openProject != null) {
                item(key = "project-introduction", contentType = "introduction") {
                    DrawerActionButton(
                        icon = OrbitIcons.Add,
                        label = uiResources.getString(R.string.ui_new_chat_in_this_project),
                        onClick = { onNewChatInProject(openProject.id) }
                    )
                    if (chats.isNotEmpty()) {
                        DrawerNavRow(
                            icon = OrbitIcons.File,
                            label = uiResources.getString(R.string.ui_export_project_chats),
                            trailing = chats.size.toString(),
                            onClick = { onExportProject(openProject.id) }
                        )
                    }
                    ProjectSummaryCard(project = openProject, onClick = { onEditProject(openProject.id) })
                }
            } else if (inArchive) {
                item(key = "archive-introduction", contentType = "introduction") {
                    Text(
                        text = uiResources.getString(R.string.ui_archived_chats_stay_on_this_phone_sending_a_message),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = OrbitTheme.space.xxl, vertical = OrbitTheme.space.xs)
                    )
                }
            }
            if (showProjects) {
                item(key = "section-projects", contentType = "header") {
                    DrawerSectionTitle(uiResources.getString(R.string.ui_projects), Modifier.animateItem(fadeInSpec = null, placementSpec = drawerMotion.enter(), fadeOutSpec = null))
                }
                items(shownProjects, key = { "project-${it.id}" }, contentType = { "nav" }) { project ->
                    val count = projectChatCounts[project.id] ?: 0
                    DrawerNavRow(
                        icon = OrbitIcons.Folder,
                        label = project.name,
                        trailing = if (count > 0) count.toString() else null,
                        onClick = { onViewChange(DrawerView.project(project.id)) },
                        modifier = Modifier.animateItem(fadeInSpec = null, placementSpec = drawerMotion.enter(), fadeOutSpec = null)
                    )
                }
                if (hiddenProjects > 0) {
                    item(key = "projects-more", contentType = "nav") {
                        DrawerNavRow(
                            icon = OrbitIcons.ChevronDown,
                            label = uiResources.getString(R.string.ui_show_all_projects, projects.size),
                            onClick = { showAllProjects = true },
                            modifier = Modifier.animateItem(fadeInSpec = null, placementSpec = drawerMotion.enter(), fadeOutSpec = null)
                        )
                    }
                }
                if (mainList) item(key = "project-new", contentType = "nav") {
                    val problem = state.panelProblems[SavedPanel.PROJECTS]
                    if (problem != null) {
                        val panel = SavedPanel.PROJECTS
                        OrbitEmptyState(
                            title = panel.status(problem),
                            description = if (problem.read) uiResources.getString(R.string.ui_your_chats_are_still_available)
                                else uiResources.getString(R.string.ui_check_your_phone_s_storage),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            actionLabel = if (problem.busy) null else uiResources.getString(R.string.reply_try_again),
                            onAction = onRetryProjects
                        )
                    } else DrawerNavRow(
                        icon = OrbitIcons.FolderAdd,
                        label = uiResources.getString(R.string.ui_new_project),
                        onClick = { onNewProject(null) },
                        modifier = Modifier.animateItem(fadeInSpec = null, placementSpec = drawerMotion.enter(), fadeOutSpec = null)
                    )
                }
            }
            if (searching && (results == null || chats.isEmpty() && shownProjects.isEmpty())) {
                item(key = "search-status", contentType = "empty") {
                    val status = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    when {
                        search?.failed == true -> OrbitEmptyState(
                            uiResources.getString(R.string.ui_couldn_t_search_your_chats), uiResources.getString(R.string.ui_try_again_or_change_your_search), status,
                            actionLabel = uiResources.getString(R.string.reply_try_again), onAction = { searchAttempt++ }
                        )
                        results == null -> Text(
                            uiResources.getString(R.string.ui_searching_chats), modifier = status.padding(OrbitTheme.space.m),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        else -> OrbitEmptyState(
                            uiResources.getString(R.string.ui_no_matches), uiResources.getString(R.string.ui_try_a_chat_title_project_message_or_attachment_name), status,
                            actionLabel = uiResources.getString(R.string.ui_show_all_chats), onAction = { query = "" }
                        )
                    }
                }
            } else if (chats.isEmpty() && mainList) {
                item(key = "empty", contentType = "empty") {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth().padding(vertical = OrbitTheme.space.xl)
                    ) {
                        OrbitMark(size = OrbitTheme.space.huge)
                        Spacer(Modifier.height(OrbitTheme.space.m))
                        val filed = archivedCount > 0 || projectChatCounts.isNotEmpty()
                        OrbitEmptyState(
                            if (filed) uiResources.getString(R.string.ui_your_chats_are_filed) else uiResources.getString(R.string.ui_no_chats_yet),
                            if (filed) uiResources.getString(R.string.ui_search_above_to_find_a_saved_chat) else uiResources.getString(R.string.ui_your_saved_conversations_will_appear_here),
                            actionLabel = uiResources.getString(R.string.shortcut_new_chat_short), onAction = onNewChat
                        )
                        if (!filed && onImportHistory != null) {
                            TextButton(onClick = onImportHistory) { Text(uiResources.getString(R.string.ui_import_chats_from_chatgpt_or_orbit_desktop)) }
                        }
                    }
                }
            } else if (chats.isEmpty() && !searching) {
                item(key = "empty", contentType = "empty") {
                    Text(
                        text = when {
                            inArchive -> uiResources.getString(R.string.ui_no_archived_chats_archive_a_chat_from_its_options)
                            openProject != null -> uiResources.getString(R.string.ui_chats_you_start_here_use_this_project_s_instructions)
                            else -> uiResources.getString(R.string.ui_your_chats_will_show_up_here)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = OrbitTheme.space.m, vertical = OrbitTheme.space.m)
                    )
                }
            }
            sections.forEach { (title, sectionChats) ->
                if (title.isNotEmpty()) {
                    item(key = "section-$title", contentType = "header") {
                        DrawerSectionTitle(drawerGroupTitle(uiResources, title), Modifier.animateItem(fadeInSpec = null, placementSpec = drawerMotion.enter(), fadeOutSpec = null))
                    }
                }
                items(sectionChats, key = { it.id }, contentType = { "chat" }) { conversation ->
                    DrawerConversationRow(
                        conversation = conversation,
                        selected = conversation.id == state.activeConversationId,
                        preview = previews[conversation.id],
                        contextLabel = when {
                            searching -> searchContextLabel(conversation, projectNames, uiResources)
                            inArchive -> conversation.projectId?.let { projectNames[it] }
                            else -> null
                        },
                        onSelect = {
                            if ((previews[conversation.id]?.matchingMessages ?: 0) > 0) {
                                onSelectMatch(conversation.id, query.trim())
                            } else onSelect(conversation.id)
                        },
                        onRename = {
                            renameText = conversation.title
                            renameTarget = conversation
                        },
                        onTogglePin = {
                            val pinning = !conversation.pinned
                            onTogglePin(conversation.id)
                            // A newly pinned chat jumps to the top section; follow it so the change is visible.
                            if (pinning && !searching) scope.launch { listState.scrollToItem(firstChatIndex) }
                        },
                        onArchive = { onArchive(conversation.id, !conversation.archived) },
                        onMove = { moveTarget = conversation },
                        synced = synced?.takeUnless { conversation.temporary }?.contains(conversation.id),
                        onSync = { onSync(conversation.id, it) },
                        onDelete = { deleteTarget = conversation },
                        modifier = Modifier.animateItem(fadeInSpec = null, placementSpec = drawerMotion.enter(), fadeOutSpec = null)
                    )
                }
            }
            if (mainList && archivedCount > 0) {
                item(key = "archived-link", contentType = "nav") {
                    DrawerNavRow(
                        icon = OrbitIcons.Archive,
                        label = uiResources.getString(R.string.ui_archived_chats),
                        trailing = archivedCount.toString(),
                        onClick = { onViewChange(DrawerView.ARCHIVED) },
                        modifier = Modifier
                            .animateItem(fadeInSpec = null, placementSpec = drawerMotion.enter(), fadeOutSpec = null)
                            .padding(top = OrbitTheme.space.s)
                    )
                }
            }
        }
        if (inMain) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            DrawerSettingsFooter(state.personal.name, onOpenSettings, profileMenu, openProfile)
        }
    }
}

/** One entry in the sidebar's profile menu. */
internal data class DrawerMenuAction(val label: String, val icon: ImageVector, val onClick: () -> Unit, val selected: Boolean = false)

/** Up to two initials from the name in Settings, Personal. Blank when no name is set. */
internal fun profileInitials(name: String): String =
    name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2)
        .joinToString("") { it.first().uppercaseChar().toString() }

/**
 * The footer is a local profile, not a simulated signed-in account. Tapping it opens a short menu of the places people
 * look for from here (personalization, memory, appearance, models) with Settings last; with no menu it opens Settings.
 */
@Composable
private fun DrawerSettingsFooter(name: String, onClick: () -> Unit, menu: List<DrawerMenuAction> = emptyList(), openProfile: String? = null) {
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    val title = name.trim().ifBlank { stringResource(com.hydrogen.ai.R.string.studio_profile_and_settings) }
    val initials = profileInitials(name)
    var menuOpen by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().padding(horizontal = space.s, vertical = space.s)) {
        Surface(
            onClick = { if (menu.isEmpty()) onClick() else menuOpen = true },
            color = colors.bg,
            shape = OrbitTheme.shapes.l,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = space.m, vertical = space.m),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(space.m)
            ) {
                Box(
                    modifier = Modifier.size(36.dp).clip(CircleShape).background(colors.surface2),
                    contentAlignment = Alignment.Center
                ) {
                    if (initials.isNotEmpty() && LocalDensity.current.fontScale <= LARGE_FONT_SCALE) {
                        Text(initials, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                            color = colors.text)
                    } else {
                        Icon(OrbitIcons.Person, contentDescription = null, tint = colors.muted, modifier = Modifier.size(18.dp))
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(title, maxLines = 1, modifier = Modifier.horizontalScroll(rememberScrollState()),
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = colors.text)
                    Text(
                        openProfile ?: stringResource(
                            if (name.isNotBlank()) com.hydrogen.ai.R.string.studio_settings
                            else com.hydrogen.ai.R.string.studio_settings_local_profile
                        ),
                        color = colors.muted,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Icon(
                    if (menu.isEmpty()) OrbitIcons.ChevronRight else OrbitIcons.MoreHorizontal,
                    contentDescription = null, tint = colors.muted, modifier = Modifier.size(18.dp)
                )
            }
        }
        OrbitMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            menu.forEach { action ->
                OrbitMenuItem(
                    text = { Text(action.label) },
                    leadingIcon = { Icon(action.icon, contentDescription = null) },
                    modifier = if (action.selected) Modifier.semantics { selected = true } else Modifier,
                    onClick = { menuOpen = false; action.onClick() }
                )
            }
        }
    }
}

/** Back arrow and title for the archive and project lists, with optional actions on the right. */
@Composable
private fun DrawerSubHeader(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    val uiResources = LocalResources.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = OrbitTheme.space.xs, end = OrbitTheme.space.xs, top = OrbitTheme.space.s, bottom = OrbitTheme.space.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(OrbitIcons.ArrowBack, contentDescription = uiResources.getString(R.string.ui_back_to_all_chats))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState())
                .semantics { heading() }
        )
        actions()
    }
}

/** The outlined "New chat" style button at the top of a list. */
@Composable
private fun DrawerActionButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = OrbitTheme.shapes.m,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OrbitTheme.space.m, vertical = OrbitTheme.space.xs)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = OrbitTheme.space.m, vertical = OrbitTheme.space.m)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(OrbitTheme.space.s))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

/** A project's instructions (first lines) and file count; tapping opens the project to edit. */
@Composable
private fun ProjectSummaryCard(project: Project, onClick: () -> Unit) {
    val uiResources = LocalResources.current
    Surface(
        onClick = onClick,
        shape = OrbitTheme.shapes.m,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OrbitTheme.space.m, vertical = OrbitTheme.space.xs)
    ) {
        Column(modifier = Modifier.padding(horizontal = OrbitTheme.space.m, vertical = OrbitTheme.space.m)) {
            Text(
                text = uiResources.getString(R.string.ui_instructions),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = project.instructions.ifBlank { "None yet. Tap to say how Orbit should help in this project." },
                style = MaterialTheme.typography.bodyMedium,
                color = if (project.instructions.isBlank()) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier
                    .padding(top = OrbitTheme.space.xxs)
                    .heightIn(max = with(LocalDensity.current) { OrbitTheme.type.bodyMedium.lineHeight.toDp() * 3 })
                    .verticalScroll(rememberScrollState())
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = OrbitTheme.space.s)) {
                Icon(
                    OrbitIcons.File,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(OrbitTheme.space.xs))
                Text(
                    text = fileCountLabel(project.files.size, uiResources),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun DrawerSectionTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .padding(start = OrbitTheme.space.m, top = OrbitTheme.space.m, bottom = OrbitTheme.space.xs)
            .semantics { heading() }
    )
}

/** A plain row with an icon: a project, "New project", "Archived chats", or a choice in the move dialog. */
@Composable
private fun DrawerNavRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    selected: Boolean = false
) {
    val uiResources = LocalResources.current
    Surface(
        onClick = onClick,
        shape = OrbitTheme.shapes.s,
        color = Color.Transparent,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = OrbitTheme.space.m, vertical = OrbitTheme.space.m)
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(OrbitTheme.space.m))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f)
            )
            if (trailing != null) {
                Text(
                    text = trailing,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = OrbitTheme.space.s)
                )
            }
            if (selected) {
                Icon(
                    OrbitIcons.Check,
                    contentDescription = uiResources.getString(R.string.ui_current_project),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(start = OrbitTheme.space.s)
                        .size(18.dp)
                )
            }
        }
    }
}

/**
 * The sheet behind the chat list: a rounded slide-in sheet on phones, or (when [permanent], on tablets and open
 * foldables) a flat panel that stays beside the chat with a thin divider.
 */
@Composable
private fun ChatListSheet(permanent: Boolean, content: @Composable ColumnScope.() -> Unit) {
    if (permanent) {
        Row(modifier = Modifier.fillMaxHeight()) {
            PermanentDrawerSheet(
                modifier = Modifier.width(AdaptiveLayout.CHAT_LIST_PANE_WIDTH_DP.dp),
                drawerContainerColor = MaterialTheme.colorScheme.surface,
                content = content
            )
            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    } else {
        ModalDrawerSheet(
            drawerContainerColor = MaterialTheme.colorScheme.surface,
            drawerShape = OrbitTheme.shapes.drawer,
            content = content
        )
    }
}

/** [text] with each of [ranges] drawn in [style]; ranges that fall outside the text are ignored. */
private fun highlightRanges(text: String, ranges: List<IntRange>, style: SpanStyle): AnnotatedString =
    buildAnnotatedString {
        append(text)
        ranges.forEach { r ->
            if (r.first >= 0 && r.first <= r.last && r.last < text.length) addStyle(style, r.first, r.last + 1)
        }
    }

/**
 * One chat in the drawer: a single-line title, quiet selected fill and its actions behind a menu. While searching,
 * [preview] adds highlighted matches and a snippet from the newest matching message, and [contextLabel] says where
 * the chat lives (a project, or the archive). An archived chat's menu offers Unarchive, Rename and Delete.
 * Long-press opens the menu too, and TalkBack offers Pin and Archive (or Unarchive) as row actions.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrawerConversationRow(
    conversation: Conversation,
    selected: Boolean,
    modifier: Modifier = Modifier,
    preview: ConversationListTools.SearchPreview? = null,
    contextLabel: String? = null,
    onSelect: () -> Unit,
    onRename: () -> Unit,
    onTogglePin: () -> Unit,
    onArchive: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    synced: Boolean? = null,
    onSync: (Boolean) -> Unit = {}
) {
    val uiResources = LocalResources.current
    var menuOpen by remember { mutableStateOf(false) }
    // TalkBack reaches the common list actions straight from the row, without opening the menu.
    val pinLabel = if (conversation.pinned) uiResources.getString(R.string.ui_unpin) else uiResources.getString(R.string.ui_pin)
    val archiveLabel = if (conversation.archived) uiResources.getString(R.string.ui_unarchive) else uiResources.getString(R.string.ui_archive)
    val accessibilityActions = buildList {
        if (!conversation.archived) add(CustomAccessibilityAction(pinLabel) { onTogglePin(); true })
        add(CustomAccessibilityAction(uiResources.getString(R.string.ui_move_to_project)) { onMove(); true })
        add(CustomAccessibilityAction(archiveLabel) { onArchive(); true })
    }
    Surface(
        shape = OrbitTheme.shapes.m,
        color = if (selected) OrbitTheme.colors.surface2 else Color.Transparent,
        modifier = modifier
            .fillMaxWidth()
            .clip(OrbitTheme.shapes.m)
            // Long-press opens the same menu as the options button, as in other chat apps.
            .combinedClickable(
                onClickLabel = uiResources.getString(R.string.ui_open_chat),
                onLongClickLabel = uiResources.getString(R.string.ui_chat_options),
                onLongClick = { menuOpen = true },
                onClick = onSelect
            )
            .semantics {
                this.selected = selected
                customActions = accessibilityActions
            }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = OrbitTheme.space.m)
        ) {
            // The quiet fill alone marks the open chat, so its title lines up with every other row.
            val highlight = SpanStyle(
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                background = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = OrbitTheme.space.s)
            ) {
                Text(
                    text = highlightRanges(conversation.title, preview?.titleHighlights.orEmpty(), highlight),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
                )
                contextLabel?.let { label ->
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = OrbitTheme.space.xxs)
                    )
                }
                preview?.snippet?.let { snippet ->
                    Text(
                        text = highlightRanges(snippet, preview.snippetHighlights, highlight),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = OrbitTheme.space.xxs)
                    )
                }
                if (preview != null && preview.matchingMessages > 1) {
                    Text(
                        text = uiResources.getString(R.string.ui_matching_messages, preview.matchingMessages),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = OrbitTheme.space.xxs)
                    )
                }
            }
            if (conversation.pinned) {
                Icon(
                    OrbitIcons.Pin,
                    contentDescription = uiResources.getString(R.string.ui_pinned),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(start = OrbitTheme.space.xs)
                        .size(14.dp)
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(OrbitTheme.space.touch)) {
                    Icon(
                        OrbitIcons.MoreHorizontal,
                        // Named for its chat, so a list of them doesn't read as the same button over and over.
                        contentDescription = uiResources.getString(R.string.ui_options_for, conversation.title),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                OrbitMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    val timeResources = LocalResources.current
                    val times = remember(menuOpen, conversation.createdAtEpochMs, conversation.updatedAtEpochMs, timeResources) {
                        com.hydrogen.ai.model.ChatTimes.lines(conversation, System.currentTimeMillis(), words = chatTimeWords(timeResources))
                    }
                    if (times.isNotEmpty()) {
                        Column(Modifier.padding(horizontal = OrbitTheme.space.m, vertical = OrbitTheme.space.xs)) {
                            times.forEach {
                                Text(it, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (!conversation.archived) {
                        OrbitMenuItem(
                            text = { Text(pinLabel) },
                            leadingIcon = {
                                Icon(
                                    OrbitIcons.Pin,
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                menuOpen = false
                                onTogglePin()
                            }
                        )
                    }
                    OrbitMenuItem(
                        text = { Text(uiResources.getString(R.string.ui_rename)) },
                        leadingIcon = { Icon(OrbitIcons.Edit, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onRename()
                        }
                    )
                    OrbitMenuItem(
                        text = { Text(uiResources.getString(R.string.ui_move_to_project)) },
                        leadingIcon = { Icon(OrbitIcons.Folder, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onMove()
                        }
                    )
                    if (synced != null) OrbitMenuItem(
                        text = { Text(uiResources.getString(if (synced) R.string.chat_sync_stop else R.string.chat_sync_start)) },
                        leadingIcon = { Icon(OrbitIcons.Computer, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onSync(!synced)
                        }
                    )
                    OrbitMenuItem(
                        text = { Text(archiveLabel) },
                        leadingIcon = {
                            Icon(
                                if (conversation.archived) OrbitIcons.Unarchive else OrbitIcons.Archive,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            menuOpen = false
                            onArchive()
                        }
                    )
                    OrbitMenuItem(
                        text = { Text(uiResources.getString(R.string.saved_prompts_delete), color = MaterialTheme.colorScheme.error) },
                        leadingIcon = {
                            Icon(OrbitIcons.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        },
                        onClick = {
                            menuOpen = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatInstructionsDialog(
    initialText: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    val uiResources = LocalResources.current
    var text by remember(initialText) { mutableStateOf(initialText) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(uiResources.getString(R.string.ui_chat_instructions)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
                Text(
                    text = uiResources.getString(R.string.ui_sent_as_a_system_prompt_with_every_message_in),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(SystemPromptPolicy.MAX_LENGTH) },
                    placeholder = { Text(uiResources.getString(R.string.ui_e_g_you_are_a_concise_coding_assistant_answer)) },
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth().semantics {
                        contentDescription = uiResources.getString(R.string.ui_chat_instructions)
                    }
                )
                Text(
                    text = "${text.length} / ${SystemPromptPolicy.MAX_LENGTH}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text(uiResources.getString(R.string.reply_code_save)) } },
        dismissButton = {
            Row {
                if (initialText.isNotBlank()) {
                    TextButton(onClick = { onSave("") }) { Text(uiResources.getString(R.string.ui_clear)) }
                }
                TextButton(onClick = onDismiss) { Text(uiResources.getString(R.string.saved_prompts_cancel)) }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatScaffold(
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
    onOpenSettingsHome: () -> Unit,
    /** Opens the project sheet for a project id (from the pill above a project chat). */
    onOpenProject: (String) -> Unit = {},
    onOpenChat: ((String) -> Unit)? = null,
    onTryPhotos: () -> Unit,
    onOpenDesktop: () -> Unit,
    onOpenSettings: () -> Unit,
    onSwitchModel: () -> Unit,
    onSetupProvider: (ProviderPreset) -> Unit,
    onDraftChange: (String) -> Unit,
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
    onStartVoiceChat: (() -> Unit)?,
    composerFocus: FocusRequester,
    onRemoveAttachment: (String) -> Unit,
    onClearAttachments: () -> Unit,
    onSend: () -> Unit,
    onCancelSend: () -> Unit,
    onRetryMessage: (String) -> Unit,
    onShowVersion: (messageId: String, target: Int) -> Unit = { _, _ -> },
    onCompare: (String) -> Unit = {},
    onBranch: (String) -> Unit = {},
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
    val photoReading = if (!state.isSending) null else state.photoReading?.takeIf { reading ->
        val messages = state.activeConversation?.messages.orEmpty()
        remember(messages, reading.replyId) {
            messages.asReversed().any {
                it.id == reading.replyId && it.role == MessageRole.ASSISTANT &&
                    (it.status == MessageStatus.DISPATCHED || it.status == MessageStatus.STREAMING)
            }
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
            if (voiceChatPhase != null) hideFromAccessibility()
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
                        if (!state.readiness.configured ||
                            state.readiness.relayReachable == VerificationState.FAIL ||
                            state.readiness.authenticated == VerificationState.FAIL
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(readinessColor(state.readiness))
                            )
                            Spacer(Modifier.width(OrbitTheme.space.xs))
                        }
                        Text(
                            // ORBIT_DESIGN "Header": the model name in 15 at weight 600, then a muted chevron.
                            // Before a provider works, the default id is an internal placeholder, so the pill asks instead.
                            text = if (state.readiness.configured) ModelDisplayName.friendly(state.relayConfig.modelId)
                            else LocalResources.current.getString(R.string.top_bar_choose_model),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            modifier = Modifier.weight(1f, fill = false)
                                .horizontalScroll(rememberScrollState())
                        )
                        Spacer(Modifier.width(OrbitTheme.space.xxs))
                        Icon(
                            OrbitIcons.ChevronDown,
                            contentDescription = null,
                            tint = OrbitTheme.colors.muted,
                            modifier = Modifier.size(18.dp)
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
        bottomBar = {
            // Search normally has the room to itself. Keep the live photo controls reachable during a read.
            if (!findOpen || photoReading != null) Column {
            if (voiceChatPhase == null) ReplyPlaybackBar(speaker)
            ComposerBar(
                providerReady = state.readiness.configured,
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
                onDraftChange = onDraftChange,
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
            onRetryMessage = onRetryMessage,
            onShowVersion = onShowVersion,
            onCompare = onCompare,
            onTemporaryProfile = onTemporaryProfile,
            onBranch = onBranch,
            // Hidden during voice chat: that loop sends what you say, not taps.
            onLoadModels = onLoadModels,
            onDraftChange = onDraftChange,
            onFollowUp = if (onFollowUp == null || findOpen || requestedFind != null) null else { choice ->
                if (!findOpen && onFollowUp(choice)) {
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
            onKeepConnection = onKeepConnection
        )
    }
}

@Composable
internal fun ChatBodyContent(
    modifier: Modifier,
    speaker: MessageSpeaker,
    state: ChatUiState,
    onOpenSettings: () -> Unit,
    onSetupProvider: (ProviderPreset) -> Unit,
    onTryPhotos: () -> Unit = {},
    onOpenDesktop: () -> Unit,
    onRetryMessage: (String) -> Unit,
    onShowVersion: (messageId: String, target: Int) -> Unit,
    onCompare: (String) -> Unit,
    onBranch: (String) -> Unit,
    onLoadModels: () -> Unit,
    onDraftChange: (String) -> Unit,
    onEditMessage: (String) -> Unit,
    onSetSystemPrompt: (conversationId: String, text: String) -> Unit,
    onAskPcAction: (messageId: String, action: AskPcCardAction) -> Unit,
    onOpenProject: (String) -> Unit = {},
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
    onKeepConnection: () -> Unit = {}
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
        errorService == null && com.hydrogen.ai.model.LocalServerPresets.isPrivateServer(state.relayConfig.effectiveBaseUrl)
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
                            OutlinedTextField(
                                value = findQuery,
                                onValueChange = {
                                    findQuery = com.hydrogen.ai.model.ChatFind.boundQuery(it)
                                    findPosition = 0
                                },
                                singleLine = true, label = { Text(uiResources.getString(R.string.ui_find_in_chat)) },
                                shape = OrbitTheme.shapes.l, modifier = Modifier.weight(1f).focusRequester(focus)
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
            // First of all, where the next message goes. On a small screen only the first notice may be in view.
            val unavailable = state.unavailableConnection
            if (unavailable != null && state.readiness.configured) {
                val current = state.relayConfig
                NoticeCard(
                    text = uiResources.getString(R.string.chat_connection_unavailable,
                        unavailable.modelId.take(80), connectionPlace(unavailable.route, unavailable.baseUrl, uiResources),
                        current.modelId, connectionPlace(current.route, current.effectiveBaseUrl, uiResources)),
                    actionLabel = uiResources.getString(R.string.chat_connection_keep, current.modelId),
                    onAction = onKeepConnection
                )
            }
            if (state.needsConnectionChoice) {
                val current = state.relayConfig
                NoticeCard(
                    text = uiResources.getString(R.string.chat_connection_missing, current.modelId,
                        connectionPlace(current.route, current.effectiveBaseUrl, uiResources)),
                    actionLabel = uiResources.getString(R.string.chat_connection_keep, current.modelId),
                    onAction = onKeepConnection
                )
            }
            // Before the standing hints below, for the same reason.
            if (state.preflightWarnings.isNotEmpty()) {
                NoticeCard(text = state.preflightWarnings.joinToString("\n") { readinessCopy.message(it) }, room = room)
            }
            // On an empty chat the start screen already offers "Connect a model"; only nag mid-conversation,
            // and not when the newest message's own error card already says the same thing with a Set up button.
            val lastSaysNotConnected = messages.lastOrNull()?.let {
                it.status == MessageStatus.FAILED && it.error?.category == ProviderErrorCategory.UNCONFIGURED
            } == true
            if (!state.readiness.configured && messages.isNotEmpty() && !lastSaysNotConnected) {
                NoticeCard(
                    text = readinessCopy.message(state.readiness.statusDetail),
                    actionLabel = uiResources.getString(R.string.ui_set_up),
                    onAction = onOpenSettings
                )
            }
            if (plain) {
                NoticeCard(
                    text = uiResources.getString(R.string.plain_chat_notice),
                    actionLabel = uiResources.getString(R.string.plain_chat_show_normally),
                    onAction = { chat?.id?.let { crashGuard?.showNormally(it) } }
                )
            }
        }

        if (messages.isEmpty()) {
            EmptyChatPlaceholder(
                configured = state.readiness.configured,
                onOpenSettings = onOpenSettings,
                onSetupProvider = onSetupProvider,
                onTryPhotos = onTryPhotos,
                onOpenDesktop = onOpenDesktop,
                onUsePrompt = { onDraftChange(PromptLibrary.insertIntoDraft(state.draftText, it)) },
                systemPrompt = state.activeConversation?.systemPrompt.orEmpty(),
                temporary = state.isTemporaryChat,
                project = state.activeProject,
                firstName = Personal.greetingName(state.personal),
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
        } else if (plain) {
            key(chat?.id) { PlainChat(messages, selectedMatch.takeIf { findOpen }) }
        } else {
            val chatId = state.activeConversationId
            val listState = key(chatId) { rememberLazyListState(initialFirstVisibleItemIndex = messages.size) }
            var followingLatest by rememberSaveable(chatId) { mutableStateOf(true) }
            val latestUserId = messages.lastOrNull { it.role == MessageRole.USER }?.id
            var observedUserId by remember(chatId) { mutableStateOf(latestUserId) }
            val lastIndex = messages.lastIndex
            val anchorHeight = with(LocalDensity.current) { 1.dp.roundToPx() }
            // A version flip is reading in place, even if the restored branch contains a new user id.
            val flippedAt = remember(chatId) { longArrayOf(0L) }
            val userScroll = remember(listState) {
                object : NestedScrollConnection {
                    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                        if (source == NestedScrollSource.UserInput && available.y > 0f && listState.canScrollBackward) {
                            followingLatest = ChatScrollPolicy.afterUserScroll(followingLatest, true, false)
                        }
                        return Offset.Zero
                    }

                    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                        if (consumed.y < 0f && !listState.canScrollForward) {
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
                val flipped = android.os.SystemClock.uptimeMillis() - flippedAt[0] < 1_000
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
                        modifier = Modifier.fillMaxWidth().turnArrival(incoming, index),
                        contentAlignment = Alignment.TopCenter
                    ) {
                    MessageItem(
                        message = message,
                        isSending = state.isSending,
                        temporaryChat = state.isTemporaryChat || chat?.temporary == true,
                        onRetry = { onRetryMessage(message.id) },
                        followUps = if (onFollowUp == null || chat == null || chat.temporary ||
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
                        canRegenerate = isLast &&
                            RegeneratePolicy.modeFor(messages, message.id) == RegeneratePolicy.Mode.REGENERATE,
                        modelLabel = if (CompareModelsPolicy.showsModelLabel(messages, index)) {
                            ModelDisplayName.of(message.modelId)
                        } else {
                            null
                        },
                        onCompare = if (isLast && canCompare) ({ showCompare = true }) else null,
                        // Not on compared answers: a branch's context never includes them. Not in a temporary
                        // chat either: a branch would be a saved copy of it.
                        onBranch = if (
                            !state.isTemporaryChat &&
                            message.role == MessageRole.ASSISTANT &&
                            message.status == MessageStatus.COMPLETED &&
                            !message.comparison
                        ) {
                            { onBranch(message.id) }
                        } else {
                            null
                        },
                        shareText = if (message.role == MessageRole.ASSISTANT) ShareAnswer.text(shownMessages, index, sharedWords) else null,
                        offerPdf = preset == null && PdfMarkdown.offersPdf(shownMessages, index),
                        // The edit policy scans the transcript. Only an open menu needs that check.
                        canEdit = {
                            !state.importingPhotos && EditResendPolicy.canEdit(messages, message.id, state.isSending)
                        },
                        isBeingEdited = message.id == state.editingMessageId,
                        onEdit = { onEditMessage(message.id) },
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

/** The height a closed notice may use, and the text of the notice the reader opened. */
private class NoticeRoom(val height: Dp, private val opened: MutableState<String?>) {
    var open by opened
}

/** Leave at least half of the available height to the conversation, even with a keyboard. An opened notice may use it all. */
@Composable
private fun ChatNotices(content: @Composable (NoticeRoom) -> Unit) {
    val opened = remember { mutableStateOf<String?>(null) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val height = maxHeight / 2
        val room = remember(height) { NoticeRoom(height, opened) }
        Column(Modifier.fillMaxWidth().heightIn(max = if (opened.value == null) height else maxHeight).verticalScroll(rememberScrollState())) {
            content(room)
        }
    }
}

/**
 * Small rounded notice used for setup hints and preflight warnings instead of full-width coloured slabs. A text too
 * long for [room] ends in whole lines and opens on tap. Screen readers always get all of it. A notice with an action is
 * never shortened: the reader must be able to see what they agree to before the button.
 */
@Composable
private fun NoticeCard(text: String, actionLabel: String? = null, room: NoticeRoom? = null, onAction: () -> Unit = {}) {
    require(actionLabel == null || room == null) { "A notice with an action must show all of its text" }
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    val style = MaterialTheme.typography.bodySmall
    val open = room != null && room.open == text
    val lines = if (room == null || open) Int.MAX_VALUE else with(LocalDensity.current) {
        ((room.height - (space.xs + space.s) * 2) / style.lineHeight.toDp()).toInt().coerceAtLeast(1)
    }
    var cut by remember(text, lines) { mutableStateOf(false) }
    if (room != null) DisposableEffect(room, text) { onDispose { if (room.open == text) room.open = null } }
    Surface(
        shape = OrbitTheme.shapes.m,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OrbitTheme.space.m, vertical = OrbitTheme.space.xs)
    ) {
        Column(
            Modifier
                .then(
                    if (!cut && !open) Modifier else Modifier
                        .clickable(role = Role.Button) { room?.open = if (open) null else text }
                        .semantics { stateDescription = uiResources.getString(if (open) R.string.ui_expanded else R.string.ui_collapsed) }
                )
                .padding(horizontal = space.m, vertical = space.s)
        ) {
            Text(
                text = text,
                maxLines = lines,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { cut = it.hasVisualOverflow },
                style = style,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
            if (actionLabel != null) {
                TextButton(onClick = onAction) { Text(actionLabel) }
            }
        }
    }
}

/** The service's name, or only the host of a server that isn't a known service. A saved address can hold more. */
private fun connectionPlace(route: ProviderRoute, baseUrl: String, resources: Resources): String =
    ProviderPresets.serviceNameFor(route, baseUrl) ?: com.hydrogen.ai.model.PrivacySummary.hostOf(baseUrl)
        ?: resources.getString(R.string.ui_the_service)

/** System font scale above which side-by-side layouts switch to stacked ones. */
private const val LARGE_FONT_SCALE = 1.3f

/** Messages never stretch wider than this (landscape, tablets, foldables): ~80 characters per line. */
private val MESSAGE_COLUMN_MAX_WIDTH = 720.dp

/** Your own bubble stays a bubble on wide screens instead of becoming a full-width banner. */
private val USER_BUBBLE_MAX_WIDTH = 560.dp

private data class OnboardingChoice(
    val title: String,
    val detail: String,
    val icon: ImageVector,
    val onClick: () -> Unit
)

/**
 * The + in the composer: three large tiles (Camera, Photos, Files), then recent screenshots, voice chat and a quiet
 * row for saved prompts. [voiceChatReady] is false while something is waiting to be sent. Camera is
 * left out on devices without a camera app to take photos with.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AttachSheet(
    onDismiss: () -> Unit,
    onCamera: (() -> Unit)?,
    onPhotos: () -> Unit,
    onFiles: () -> Unit,
    onScreenshots: (() -> Unit)?,
    onVoiceChat: (() -> Unit)?,
    voiceChatReady: Boolean,
    onPictures: (() -> Unit)?,
    onSavedPrompts: () -> Unit
) {
    val uiResources = LocalResources.current
    val orbit = OrbitTheme.colors
    val shapes = LocalOrbitShapeTokens.current
    ModalBottomSheet(
        modifier = Modifier.orbitLift(),
        onDismissRequest = onDismiss,
        // Open in full, so the rows below the tiles are never hidden under the edge.
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = shapes.sheet,
        containerColor = orbit.raised
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = OrbitTheme.space.xl)
                .padding(bottom = OrbitTheme.space.xxl),
            verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)
        ) {
            Text(uiResources.getString(R.string.ui_add_to_your_message), Modifier.semantics { heading() }, style = OrbitTheme.type.titleLarge, color = orbit.text)
            AttachChoices(onCamera, onPhotos, onFiles)
            if (onScreenshots != null) {
                OrbitListRow(uiResources.getString(R.string.ui_recent_screenshots), onScreenshots, leadingIcon = OrbitIcons.Phone,
                    subtitle = uiResources.getString(R.string.ui_choose_screenshots_in_albums_only_your_recent_picks_appear))
            }
            if (onVoiceChat != null) {
                OrbitListRow(uiResources.getString(R.string.ui_voice_chat), onVoiceChat, leadingIcon = OrbitIcons.Waveform, enabled = voiceChatReady,
                    subtitle = uiResources.getString(if (voiceChatReady) R.string.ui_voice_chat_hint else R.string.ui_voice_chat_after_message))
            }
            if (onPictures != null) {
                OrbitListRow(uiResources.getString(R.string.picture_title), onPictures, leadingIcon = OrbitIcons.Image,
                    subtitle = uiResources.getString(R.string.picture_hint))
            }
            TextButton(onClick = onSavedPrompts, modifier = Modifier.fillMaxWidth()) {
                Icon(OrbitIcons.Bookmark, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(OrbitTheme.space.xs))
                Text(uiResources.getString(R.string.ui_saved_prompts), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
internal fun AttachChoices(onCamera: (() -> Unit)?, onPhotos: () -> Unit, onFiles: () -> Unit) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (onCamera == null) 2 else 3
        val minTile = 84.dp * LocalDensity.current.fontScale
        if (maxWidth < minTile * columns + space.m * (columns - 1)) {
            Column(verticalArrangement = Arrangement.spacedBy(space.xs)) {
                onCamera?.let { OrbitListRow(uiResources.getString(R.string.ui_camera), it, leadingIcon = OrbitIcons.Camera) }
                OrbitListRow(uiResources.getString(R.string.ui_photos_5e3147a), onPhotos, leadingIcon = OrbitIcons.Image)
                OrbitListRow(uiResources.getString(R.string.ui_files), onFiles, leadingIcon = OrbitIcons.File)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(space.m)) {
                onCamera?.let { AttachTile(OrbitIcons.Camera, uiResources.getString(R.string.ui_camera), it, Modifier.weight(1f)) }
                AttachTile(OrbitIcons.Image, uiResources.getString(R.string.ui_photos_5e3147a), onPhotos, Modifier.weight(1f))
                AttachTile(OrbitIcons.File, uiResources.getString(R.string.ui_files), onFiles, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun AttachTile(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val orbit = OrbitTheme.colors
    val shapes = LocalOrbitShapeTokens.current
    Column(
        modifier = modifier
            .heightIn(min = 96.dp)
            .clip(shapes.l)
            .background(orbit.surface2)
            .border(1.dp, orbit.line, shapes.l)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(OrbitTheme.space.m),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, tint = orbit.accent, modifier = Modifier.size(28.dp))
        Spacer(Modifier.height(OrbitTheme.space.s))
        Text(label, style = MaterialTheme.typography.labelLarge, color = orbit.text)
    }
}

/**
 * The first-run choices as compact rows in one grouped card: a tinted 36 dp icon circle, the title, one line of
 * hint and a chevron. The desktop option is hidden during a temporary chat.
 */
@Composable
private fun OnboardingChoiceRows(
    choices: List<OnboardingChoice>,
    modifier: Modifier = Modifier
) {
    val orbit = OrbitTheme.colors
    val shapes = LocalOrbitShapeTokens.current
    Column(
        modifier = modifier
            .clip(shapes.l)
            .background(orbit.surface)
            .border(BorderStroke(1.dp, orbit.line), shapes.l)
            .semantics {
                isTraversalGroup = true
                collectionInfo = CollectionInfo(rowCount = choices.size, columnCount = 1)
            }
    ) {
        choices.forEachIndexed { index, choice ->
            if (index > 0) HorizontalDivider(color = orbit.line, thickness = 1.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = OrbitTheme.space.row)
                    .clickable(role = Role.Button, onClick = choice.onClick)
                    .semantics { collectionItemInfo = CollectionItemInfo(index, 1, 0, 1) }
                    .padding(horizontal = OrbitTheme.space.l, vertical = OrbitTheme.space.s),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(orbit.accent.copy(alpha = if (orbit.dark) 0.16f else 0.10f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(choice.icon, contentDescription = null, tint = orbit.accent, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(OrbitTheme.space.m))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = choice.title,
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.titleSmall,
                        color = orbit.text
                    )
                    Text(
                        text = choice.detail,
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodySmall,
                        color = orbit.muted
                    )
                }
                Icon(
                    OrbitIcons.ChevronRight,
                    contentDescription = null,
                    tint = orbit.faint,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

internal data class EmptyChatLayoutSpec(
    val heroSizeDp: Int,
    val topSpacerDp: Int,
    val verticalPaddingDp: Int,
    val showPromptCards: Boolean
)

internal object EmptyChatLayoutPolicy {
    fun resolve(
        maxHeightDp: Float,
        fontScale: Float,
        configured: Boolean,
        temporary: Boolean,
        hasProject: Boolean,
        showAssistants: Boolean
    ): EmptyChatLayoutSpec {
        val compactHeight = maxHeightDp < 520f
        val largeFont = fontScale >= 1.5f
        val heroSizeDp = when {
            !configured && (maxHeightDp < 580f || largeFont) -> 40
            !configured -> 56
            // Once a model is set up the screen is for starting work, so the mark only sits above the greeting.
            compactHeight || largeFont -> 28
            else -> 36
        }
        val topSpacerDp = when {
            compactHeight || largeFont -> 4
            maxHeightDp >= 720f -> 36
            else -> 16
        }
        val verticalPaddingDp = if (compactHeight || largeFont) 12 else 24
        return EmptyChatLayoutSpec(
            heroSizeDp = heroSizeDp,
            topSpacerDp = topSpacerDp,
            verticalPaddingDp = verticalPaddingDp,
            showPromptCards = configured && !temporary && !hasProject && !showAssistants
        )
    }

}

/** A flat row on the start screen: a quiet icon, a title, and a detail below or a short note at the end. */
@Composable
private fun EmptyRow(
    icon: ImageVector?,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    trailing: String? = null
) {
    val orbit = OrbitTheme.colors
    val spacing = LocalOrbitSpacing.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = spacing.touch)
            .clip(LocalOrbitShapeTokens.current.m)
            .clickable(onClick = onClick, role = Role.Button)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = spacing.s, vertical = spacing.s),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = orbit.muted, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(spacing.m))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = orbit.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = orbit.muted)
        }
        if (trailing != null) {
            Spacer(Modifier.width(spacing.s))
            Text(trailing, style = MaterialTheme.typography.bodySmall, color = orbit.faint, maxLines = 1)
        }
    }
}

/** The start screen's photo row: a dashed outline for a whole stack of screenshots. */
@Composable
private fun PhotoDropRow(onPickImages: () -> Unit) {
    val uiResources = LocalResources.current
    val orbit = OrbitTheme.colors
    val spacing = LocalOrbitSpacing.current
    val corner = 16.dp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = spacing.touch)
            .clip(LocalOrbitShapeTokens.current.l)
            .drawBehind {
                drawRoundRect(
                    color = orbit.line,
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner.toPx()),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = 1.dp.toPx(),
                        pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
                    )
                )
            }
            .clickable(onClick = onPickImages, role = Role.Button)
            .semantics(mergeDescendants = true) {}
            .padding(spacing.l),
        verticalAlignment = Alignment.Top
    ) {
        Icon(OrbitIcons.Image, contentDescription = null, tint = orbit.muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(spacing.m))
        Column(Modifier.weight(1f)) {
            Text(uiResources.getString(R.string.ui_add_a_stack_of_screenshots), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = orbit.text)
            Spacer(Modifier.height(spacing.xxs))
            Text(
                uiResources.getString(R.string.ui_ask_about_all_of_them_in_one_message),
                style = MaterialTheme.typography.bodySmall,
                color = orbit.muted
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EmptyChatPlaceholder(
    configured: Boolean,
    onOpenSettings: () -> Unit,
    onSetupProvider: (ProviderPreset) -> Unit,
    onOpenDesktop: () -> Unit,
    onUsePrompt: (String) -> Unit,
    /** From the example: your own photos, after setup if no model is ready. */
    onTryPhotos: () -> Unit = onOpenSettings,
    systemPrompt: String = "",
    /** A temporary chat keeps its privacy label and never greets by name. */
    temporary: Boolean = false,
    /** A new chat in a project keeps its project label above the greeting. */
    project: Project? = null,
    /** From Settings → Personal, only in a configured, ordinary chat. */
    firstName: String? = null,
    onPickPersona: ((Persona?) -> Unit)? = null,
    localHour: Int = rememberLocalHour(),
    /** Saved chats to pick up again; the empty chat lists the newest three. */
    recentChats: List<Conversation> = emptyList(),
    onOpenChat: ((String) -> Unit)? = null,
    onPickImages: (() -> Unit)? = null,
    /** How many photos the chosen service gets in one request before Orbit reads them in parts; 0 hides the line. */
    photosPerRequest: Int = 0
) {
    val uiResources = LocalResources.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val personaStore = remember(context) {
        CustomPersonaStore(File(context.filesDir, "hydrogen_personas.json"))
    }
    var customPersonas by remember { mutableStateOf(emptyList<Persona>()) }
    var showImport by remember { mutableStateOf(false) }
    var showEditor by remember { mutableStateOf(false) }
    var editingPersona by remember { mutableStateOf<Persona?>(null) }
    var loadingAssistants by remember { mutableStateOf(true) }
    var assistantLoadFailed by remember { mutableStateOf(false) }
    var assistantAttempt by remember { mutableIntStateOf(0) }
    var savingAssistant by remember { mutableStateOf(false) }
    var assistantSaveError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(personaStore, assistantAttempt) {
        loadingAssistants = true
        val loaded = withContext(Dispatchers.IO) { personaStore.load() }
        assistantLoadFailed = loaded == null
        if (loaded != null) customPersonas = loaded
        loadingAssistants = false
    }
    fun updateCustomPersonas(updated: List<Persona>, onSaved: () -> Unit) {
        if (loadingAssistants || assistantLoadFailed || savingAssistant) return
        savingAssistant = true
        assistantSaveError = null
        scope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    runCatching { personaStore.save(updated) }.isSuccess
                }
                if (saved) {
                    customPersonas = updated
                    onSaved()
                } else {
                    assistantSaveError = uiResources.getString(R.string.locale_couldn_t_save_your_assistants_check_your_storage)
                }
            } finally {
                savingAssistant = false
            }
        }
    }
    val persona = Personas.matching(systemPrompt, customPersonas)
    var showAssistants by rememberSaveable { mutableStateOf(false) }
    val customInstructions = Personas.hasCustomInstructions(systemPrompt, customPersonas)
    if (showImport && onPickPersona != null) {
        ImportPersonaDialog(
            onDismiss = { showImport = false; assistantSaveError = null },
            saving = savingAssistant, saveError = assistantSaveError,
            onImport = { shared ->
                val updated = CustomPersonaLibrary.add(
                    customPersonas, shared, CustomPersonaLibrary.ID_PREFIX + java.util.UUID.randomUUID()
                )
                val select = {
                    showImport = false
                    val imported = Personas.matching(shared.instructions, updated)
                    if (imported != null) {
                        onPickPersona(imported)
                        Toast.makeText(context, uiResources.getString(R.string.ui_imported, imported.name), Toast.LENGTH_SHORT).show()
                    }
                }
                if (updated === customPersonas) select() else updateCustomPersonas(updated, select)
            }
        )
    }
    if (showEditor && onPickPersona != null) {
        val editing = editingPersona
        PersonaEditorDialog(
            editing = editing,
            onDismiss = { showEditor = false; assistantSaveError = null },
            saving = savingAssistant, saveError = assistantSaveError,
            onImportInstead = if (editing == null) ({
                showEditor = false; assistantSaveError = null; showImport = true
            }) else null,
            onSave = { shared ->
                val id = editing?.id ?: (CustomPersonaLibrary.ID_PREFIX + java.util.UUID.randomUUID())
                val result = if (editing == null) CustomPersonaLibrary.create(customPersonas, shared, id)
                else CustomPersonaLibrary.update(customPersonas, id, shared)
                result.fold(
                    onSuccess = { updated ->
                        updateCustomPersonas(updated) {
                            showEditor = false
                            updated.firstOrNull { it.id == id }?.let(onPickPersona)
                            Toast.makeText(
                                context, if (editing == null) uiResources.getString(R.string.ui_created, shared.name) else uiResources.getString(R.string.ui_saved, shared.name),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        null
                    },
                    onFailure = { it.message ?: uiResources.getString(R.string.ui_couldn_t_save_this_assistant) }
                )
            }
        )
    }
    val orbit = OrbitTheme.colors
    val spacing = LocalOrbitSpacing.current
    val motion = LocalOrbitMotionTokens.current
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val layout = EmptyChatLayoutPolicy.resolve(
            maxHeightDp = maxHeight.value,
            fontScale = LocalDensity.current.fontScale,
            configured = configured,
            temporary = temporary,
            hasProject = project != null,
            showAssistants = showAssistants
        )
        val shortScreen = maxHeight.value < 520f
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.xl, vertical = layout.verticalPaddingDp.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (layout.topSpacerDp > 0) Spacer(Modifier.height(layout.topSpacerDp.dp))
            val contextTitle = when {
                !configured -> uiResources.getString(R.string.ui_welcome_to_orbit)
                temporary -> uiResources.getString(R.string.ui_temporary_chat)
                else -> project?.name
            }
            EmptyChatGreeting(
                hour = localHour,
                name = firstName.takeIf { contextTitle == null },
                contextTitle = contextTitle,
                heroSize = layout.heroSizeDp.dp
            )
            Crossfade(
                targetState = if (configured) persona else null,
                animationSpec = motion.enter(),
                label = "start-subline"
            ) { shown ->
                val subline = when {
                    !configured -> if (temporary) uiResources.getString(R.string.ui_choose_a_model_for_this_temporary_chat) else uiResources.getString(R.string.ui_choose_a_model_or_pair_your_pc)
                    temporary -> uiResources.getString(R.string.ui_orbit_won_t_save_this_chat_or_use_memory)
                    shown != null -> when (shown.id) {
                        "tutor" -> uiResources.getString(R.string.ui_what_do_you_want_to_learn)
                        "coder" -> uiResources.getString(R.string.ui_what_are_we_building)
                        "writer" -> uiResources.getString(R.string.ui_what_are_we_writing)
                        "translator" -> uiResources.getString(R.string.ui_what_should_i_translate)
                        "coach" -> uiResources.getString(R.string.ui_what_s_the_goal)
                        "brainstorm" -> uiResources.getString(R.string.ui_what_should_we_brainstorm)
                        else -> shown.greeting
                    }
                    customInstructions -> uiResources.getString(R.string.ui_your_own_chat_instructions_are_on)
                    project != null -> ProjectStartLine.from(project).text(uiResources)
                    // An ordinary chat goes straight from the greeting to what you can do.
                    else -> ""
                }
                if (subline.isNotEmpty()) Text(
                    text = subline,
                    style = MaterialTheme.typography.bodyLarge,
                    color = orbit.muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = spacing.s).widthIn(max = 380.dp).fillMaxWidth()
                )
            }
            Spacer(Modifier.height(if (shortScreen) spacing.l else spacing.xxl))
            if (layout.showPromptCards) {
                // A whole stack of screenshots first, then the chats you were in, then what one request can carry.
                // Nothing here sends anything.
                Column(modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
                    if (onPickImages != null) PhotoDropRow(onPickImages)
                    if (recentChats.isNotEmpty() && onOpenChat != null) {
                        Spacer(Modifier.height(spacing.xl))
                        Text(
                            text = uiResources.getString(R.string.ui_pick_up_where_you_left_off),
                            style = MaterialTheme.typography.labelMedium,
                            color = orbit.faint,
                            modifier = Modifier.padding(start = spacing.s, bottom = spacing.xs).semantics { heading() }
                        )
                        val clock = LocalNow.current
                        val now = remember(clock) { clock() }
                        recentChats.forEach { chat ->
                            EmptyRow(
                                icon = null,
                                title = chat.title.ifBlank { uiResources.getString(R.string.ui_untitled_chat) },
                                trailing = RecentChats.whenLabel(chat.updatedAtEpochMs, now) { age, value ->
                                    when (age) {
                                        RecentChats.Age.JUST_NOW -> uiResources.getString(R.string.ui_just_now)
                                        RecentChats.Age.MINUTES -> uiResources.getString(R.string.ui_1_d_min_ago, value)
                                        RecentChats.Age.HOURS -> uiResources.getString(R.string.ui_1_d_h_ago, value)
                                        RecentChats.Age.YESTERDAY -> uiResources.getString(R.string.ui_yesterday)
                                    }
                                },
                                onClick = { onOpenChat(chat.id) }
                            )
                        }
                    }
                    if (onPickImages != null && photosPerRequest > 0) Text(
                        text = uiResources.getString(R.string.ui_photos_per_request_limit, photosPerRequest),
                        style = MaterialTheme.typography.bodySmall,
                        color = orbit.muted,
                        modifier = Modifier.padding(start = spacing.s, end = spacing.s, top = spacing.l)
                    )
                }
            }
            if (configured) {
                if (onPickPersona != null) {
                    when {
                        loadingAssistants -> if (showAssistants) NoticeCard(uiResources.getString(R.string.ui_loading_assistants))
                        assistantLoadFailed -> NoticeCard(
                            uiResources.getString(R.string.ui_couldn_t_open_your_saved_assistants_nothing_was_changed), uiResources.getString(R.string.reply_try_again)
                        ) { assistantAttempt++ }
                        !showEditor && !showImport && savingAssistant -> NoticeCard(uiResources.getString(R.string.ui_saving_assistants))
                        !showEditor && !showImport -> assistantSaveError?.let { NoticeCard(it) }
                    }
                }
                // A persona never overwrites instructions the user wrote; those are edited in Chat instructions.
                if (onPickPersona != null && !customInstructions) {
                    Spacer(Modifier.height(spacing.l))
                    TextButton(
                        onClick = { showAssistants = !showAssistants },
                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = orbit.muted)
                    ) {
                        Text(
                            persona?.let { uiResources.getString(R.string.ui_assistant_dd4e519, personaDisplayName(uiResources, it.id, it.name)) } ?: uiResources.getString(R.string.ui_choose_an_assistant),
                            style = MaterialTheme.typography.labelLarge
                        )
                        Icon(
                            if (showAssistants) OrbitIcons.ChevronUp else OrbitIcons.ChevronDown,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    if (showAssistants && !loadingAssistants && !savingAssistant) PersonaPicker(
                        active = persona,
                        onPick = onPickPersona,
                        modifier = Modifier.bleedHorizontally(spacing.xl),
                        contentPadding = PaddingValues(horizontal = spacing.xl),
                        custom = customPersonas,
                        onCreate = if (assistantLoadFailed) null else ({
                            assistantSaveError = null; editingPersona = null; showEditor = true
                        })
                    )
                    if (showAssistants && !savingAssistant && persona != null) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.xs, Alignment.CenterHorizontally)) {
                            TextButton(onClick = { sharePersona(context, persona) }) {
                                Icon(OrbitIcons.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(OrbitTheme.space.xs))
                                Text(uiResources.getString(R.string.ui_share, persona.name), style = MaterialTheme.typography.labelMedium)
                            }
                            if (CustomPersonaLibrary.isCustom(persona.id)) {
                                TextButton(onClick = { assistantSaveError = null; editingPersona = persona; showEditor = true }) {
                                    Text(uiResources.getString(R.string.ui_edit), style = MaterialTheme.typography.labelMedium)
                                }
                                TextButton(onClick = {
                                    updateCustomPersonas(CustomPersonaLibrary.remove(customPersonas, persona.id)) {
                                        onPickPersona(null)
                                    }
                                }) {
                                    Text(uiResources.getString(R.string.ui_remove), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
            if (!configured) {
                OnboardingChoiceRows(
                    choices = buildList {
                        add(OnboardingChoice(uiResources.getString(R.string.setup_gemini), uiResources.getString(R.string.setup_gemini_detail), OrbitIcons.Sparkle) {
                            onSetupProvider(ProviderPreset.GOOGLE_GEMINI)
                        })
                        add(OnboardingChoice(uiResources.getString(R.string.setup_openrouter), uiResources.getString(R.string.setup_openrouter_detail), OrbitIcons.Key) {
                            onSetupProvider(ProviderPreset.OPENROUTER)
                        })
                        if (!temporary) add(OnboardingChoice(uiResources.getString(R.string.setup_pc), uiResources.getString(R.string.setup_pc_detail), OrbitIcons.Computer, onOpenDesktop))
                        add(OnboardingChoice(uiResources.getString(R.string.ui_more_providers), uiResources.getString(R.string.ui_openai_anthropic_local_models_and_more), OrbitIcons.Cloud, onOpenSettings))
                    },
                    modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth()
                )
                if (!temporary) {
                    var showExample by rememberSaveable { mutableStateOf(false) }
                    TextButton(
                        onClick = { showExample = true },
                        modifier = Modifier.heightIn(min = spacing.touch),
                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = orbit.muted)
                    ) {
                        Text(uiResources.getString(R.string.example_see), style = MaterialTheme.typography.labelLarge)
                    }
                    if (showExample) FirstRunExample(onTry = { showExample = false; onTryPhotos() }, onDismiss = { showExample = false })
                }
            } else if (!temporary) {
                val paired by produceState(false) { value = withContext(Dispatchers.IO) { runCatching { DesktopEntry.isPaired(context) }.getOrDefault(false) } }
                Spacer(Modifier.height(spacing.m))
                EmptyRow(
                    icon = OrbitIcons.Computer,
                    title = if (paired) uiResources.getString(R.string.studio_settings_desktop) else uiResources.getString(R.string.ui_pair_orbit_desktop),
                    detail = if (paired) uiResources.getString(R.string.ui_paired_continue_a_chat_or_check_a_task_from) else uiResources.getString(R.string.ui_scan_the_code_in_orbit_desktop_on_your_pc),
                    onClick = onOpenDesktop,
                    modifier = Modifier.widthIn(max = 420.dp)
                )
            }
        }
    }
}


/** Opens the share sheet with a one-line persona code anyone can paste into Hydrogen's Import. */
private fun sharePersona(context: Context, persona: Persona) {
    val resources = context.resources
    val text = personaShareText(resources, persona) ?: return
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, resources.getString(R.string.share_persona_subject, persona.name))
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching { context.startActivity(Intent.createChooser(send, resources.getString(R.string.ui_share, persona.name))) }
}

/** Opens the share sheet with a one-line prompt-pack code (up to 20 saved prompts) anyone can import into Orbit. */
private fun sharePromptPack(context: Context, prompts: List<SavedPrompt>) {
    val shared = PromptPackCodec.fromSaved(prompts).take(PromptPackCodec.MAX_PROMPTS)
    if (shared.isEmpty()) return
    val resources = context.resources
    val text = promptPackShareText(resources, shared)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, resources.getString(R.string.share_prompts_subject))
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching { context.startActivity(Intent.createChooser(send, resources.getString(R.string.share_prompts_title))) }
}

/** Paste a prompt-pack code (or a whole message containing one); shows why a code cannot be read. */
@Composable
private fun ImportPromptPackDialog(onDismiss: () -> Unit, onImport: (List<PromptPackCodec.SharedPrompt>) -> Unit) {
    val uiResources = LocalResources.current
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val copy = remember(context, uiResources.configuration) { ProviderCopy(context, uiResources) }
    val preview = remember(text) { PromptPackCodec.decode(text).getOrNull() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(uiResources.getString(R.string.ui_import_a_prompt_pack)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    uiResources.getString(R.string.locale_paste_an_orbit_prompt_pack_someone_shared_with),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(OrbitTheme.space.m))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; error = null },
                    placeholder = { Text("orbit-prompts:v1:…") },
                    isError = error != null,
                    supportingText = (error?.let { copy.message(it) } ?: preview?.let {
                        uiResources.getQuantityString(R.plurals.locale_prompt_pack_preview, it.size, it.size, it.joinToString { p -> p.title })
                    })
                        ?.let { { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) } },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth().semantics {
                        contentDescription = uiResources.getString(R.string.ui_prompt_pack_code)
                    }
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = text.isNotBlank(),
                onClick = {
                    PromptPackCodec.decode(text)
                        .onSuccess(onImport)
                        .onFailure { error = it.message ?: "This code can't be read." }
                }
            ) { Text(uiResources.getString(R.string.ui_import)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(uiResources.getString(R.string.saved_prompts_cancel)) } }
    )
}

/** Paste a persona code (or a whole message containing one); shows why a code cannot be read. */
@Composable
private fun ImportPersonaDialog(
    onDismiss: () -> Unit,
    saving: Boolean,
    saveError: String?,
    onImport: (SharedPersona) -> Unit
) {
    val uiResources = LocalResources.current
    val context = LocalContext.current
    val copy = remember(context, uiResources.configuration) { ProviderCopy(context, uiResources) }
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        icon = { Icon(OrbitIcons.Person, contentDescription = null) },
        title = { Text(uiResources.getString(R.string.ui_import_a_persona)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    uiResources.getString(R.string.locale_paste_an_orbit_persona_code_someone_shared_with),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(OrbitTheme.space.m))
                OutlinedTextField(
                    value = text,
                    enabled = !saving,
                    onValueChange = { text = it; error = null },
                    placeholder = { Text("orbit-persona:v1:…") },
                    isError = error != null || saveError != null,
                    supportingText = (error ?: saveError)?.let { message ->
                        { Text(copy.message(message), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                    },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth().semantics {
                        contentDescription = uiResources.getString(R.string.ui_persona_code)
                    }
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving && text.isNotBlank(),
                onClick = {
                    PersonaShareCodec.decode(text)
                        .onSuccess(onImport)
                        .onFailure { error = it.message ?: "This code can't be read." }
                }
            ) { Text(if (saving) uiResources.getString(R.string.ui_saving) else uiResources.getString(R.string.ui_import)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text(uiResources.getString(R.string.saved_prompts_cancel)) } }
    )
}

/**
 * Chat-app style message: the user's turn is a brand-gradient bubble on the right, the model's reply is
 * flat full-width text (no bubble, no label) with quiet icon actions underneath.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageItem(
    message: ChatMessage,
    isSending: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    followUps: (@Composable () -> Unit)? = null,
    versionsEnabled: Boolean = false,
    onShowVersion: (Int) -> Unit = {},
    canRegenerate: Boolean = false,
    canEdit: () -> Boolean,
    isBeingEdited: Boolean = false,
    onEdit: () -> Unit = {},
    isSpeaking: Boolean = false,
    onToggleSpeak: () -> Unit = {},
    modelLabel: String? = null,
    onCompare: (() -> Unit)? = null,
    onBranch: (() -> Unit)? = null,
    shareText: String? = null,
    /** The user asked for a PDF and the reply has none: offer to make one from it. */
    offerPdf: Boolean = false,
    onOpenSettings: () -> Unit = {},
    /** The connection's hosted service, key page and own-server flag, so failure steps name the right place. */
    serviceName: String? = null,
    keyPage: String? = null,
    ownServer: Boolean = false,
    /** A temporary chat is never saved, so its failure card must not say the message is (#167). */
    temporaryChat: Boolean = false,
    /** Screenshot tables replace rich content, including proposed actions and document markup. */
    screenshotResult: Boolean = false,
    /** Shown between an assistant reply and its action row. */
    extra: (@Composable () -> Unit)? = null,
    /** While the composer reports this reply's read, do not also announce Thinking. */
    readingPhotos: Boolean = false,
    /** Replaces Thinking while the reply waits out a busy service. */
    waitLabel: String? = null,
    replyPhotos: AnswerPhotos? = null
) {
    val uiResources = LocalResources.current
    val spokenWords = remember(uiResources, uiResources.configuration) { SpokenMessageWords(uiResources) }
    if (message.role == MessageRole.USER) {
        val context = LocalContext.current
        val haptics = LocalHapticFeedback.current
        var menuOpen by remember { mutableStateOf(false) }
        val orbit = OrbitTheme.colors
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(start = OrbitTheme.space.xxxl * 2),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)
        ) {
            MessageAttachments(message)
            if (message.content.isNotBlank()) {
                Box {
                    // Your own words sit in a soft bubble with one sharp corner toward you; tap or long-press for
                    // Copy / Edit (docs/ORBIT_DESIGN.md, "Messages").
                    Box(
                        modifier = Modifier
                            .widthIn(max = USER_BUBBLE_MAX_WIDTH)
                            .alpha(if (isBeingEdited) 0.45f else 1f)
                            .clip(LocalOrbitShapeTokens.current.bubble)
                            .background(orbit.bubble)
                            .combinedClickable(
                                onClickLabel = uiResources.getString(R.string.ui_message_options),
                                onLongClickLabel = uiResources.getString(R.string.ui_message_options),
                                onClick = { menuOpen = true },
                                onLongClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    menuOpen = true
                                }
                            )
                            .semantics {
                                // "You, 2 minutes ago: …" — the whole text, since this node replaces it for TalkBack.
                                contentDescription = MessageA11y.label(
                                    role = message.role,
                                    content = message.content,
                                    createdAtMs = message.createdAtEpochMs,
                                    nowMs = System.currentTimeMillis(),
                                    attachmentCount = message.attachments.size,
                                    maxBodyChars = Int.MAX_VALUE,
                                    words = spokenWords
                                )
                            }
                    ) {
                        Text(
                            text = message.content,
                            style = MaterialTheme.typography.bodyLarge,
                            color = orbit.text,
                            // The bubble's label already holds these words. Left visible, TalkBack says them twice.
                            modifier = Modifier.semantics { hideFromAccessibility() }
                                .padding(horizontal = OrbitTheme.space.m, vertical = OrbitTheme.space.s)
                        )
                    }
                    OrbitMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        OrbitMenuItem(
                            text = { Text(uiResources.getString(R.string.reply_code_copy)) },
                            leadingIcon = { Icon(OrbitIcons.Copy, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                val copied = copyOrbitText(context, "Orbit message", message.content, haptics)
                                if (!copied || android.os.Build.VERSION.SDK_INT < 33) {
                                    Toast.makeText(context, if (copied) R.string.markdown_copied else R.string.markdown_copy_failed, Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                        if (canEdit()) {
                            OrbitMenuItem(
                                text = { Text(uiResources.getString(R.string.ui_edit_and_resend)) },
                                leadingIcon = { Icon(OrbitIcons.Edit, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    onEdit()
                                }
                            )
                        }
                    }
                }
            }
            VersionSwitcher(message, versionsEnabled, onShowVersion)
            if (isBeingEdited) {
                Text(
                    text = uiResources.getString(R.string.ui_editing_below),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
            if (message.status == MessageStatus.FAILED || message.status == MessageStatus.CANCELLED) {
                MessageStatusContent(message, isSending, onRetry, showBody = false, onOpenSettings = onOpenSettings, serviceName = serviceName, keyPage = keyPage, ownServer = ownServer, temporaryChat = temporaryChat)
            }
        }
    } else {
        // A finished reply is one TalkBack stop: "Orbit, 2 minutes ago: …". Buttons inside (copy, speak) stay
        // separate stops. A reply with links, code or tables keeps its text as a stop of its own, so those can be
        // reached, and the label only names it: "Orbit, 2 minutes ago, 1 code block". Either way each word is said
        // once. Failed and streaming messages keep their own readable error / progress text instead.
        val announceAsOne = !screenshotResult && message.photoCoverage == null && message.content.isNotBlank() &&
            (message.status == MessageStatus.COMPLETED || message.status == MessageStatus.CANCELLED)
        val textInLabel = announceAsOne && replyPhotos == null && message.turnMetadata?.webSearch == null &&
            remember(message.content) {
                !PdfMarkdown.hasDocument(message.content) && !MessageA11y.hasStops(message.content)
            }
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = OrbitTheme.space.xs)
                .then(
                    if (announceAsOne) {
                        Modifier.semantics(mergeDescendants = true) {
                            val now = System.currentTimeMillis()
                            val spoken = if (textInLabel) {
                                MessageA11y.label(
                                    role = message.role, content = message.content, createdAtMs = message.createdAtEpochMs,
                                    nowMs = now, attachmentCount = message.attachments.size, maxBodyChars = Int.MAX_VALUE,
                                    words = spokenWords
                                )
                            } else {
                                MessageA11y.header(
                                    role = message.role, content = message.content, createdAtMs = message.createdAtEpochMs,
                                    nowMs = now, attachmentCount = message.attachments.size, words = spokenWords
                                )
                            }
                            // A stopped reply shows "Stopped" below its text, which TalkBack reads with this label.
                            contentDescription = (modelLabel?.let { "$it. " } ?: "") + spoken
                        }
                    } else {
                        Modifier
                    }
                ),
            verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)
        ) {
            val working = message.status == MessageStatus.DISPATCHED || message.status == MessageStatus.STREAMING
            Row(verticalAlignment = Alignment.CenterVertically) {
                ReplyHeader(
                    // Compared answers pass their own label; everything else names the model that wrote it.
                    // The service that answered joins the model on the one header line ("Opus 5.5, Clean APIs").
                    name = modelLabel ?: listOfNotNull(
                        ModelDisplayName.friendly(message.modelId),
                        message.requestProfile?.providerLabel?.takeIf { it.isNotBlank() }
                    ).joinToString(", "),
                    working = working && !readingPhotos,
                    // While words are arriving the spinning mark is the only sign of life, so it speaks for itself.
                    // Before the first word, the "Thinking" line below says it instead.
                    spokenState = if (working && message.content.isNotBlank()) LocalResources.current.getString(R.string.reply_still_writing) else null,
                    modifier = Modifier.weight(1f)
                )
                // A regenerated reply's versions sit at the end of its header line: the action row under the
                // newest reply is already full on a phone.
                VersionSwitcher(message, versionsEnabled, onShowVersion)
            }
            requestNote(LocalResources.current, message.requestProfile)?.let { note ->
                // Lines up with the model name, past the 22 dp mark and its 8 dp gap.
                Text(note, style = MaterialTheme.typography.labelSmall,
                    color = OrbitTheme.colors.faint, modifier = Modifier.padding(start = OrbitTheme.space.xxxl))
            }
            if (message.picture != null) MadePicture(message.attachments) else MessageAttachments(message)
            if (!working && message.photoCoverage != null &&
                (message.status == MessageStatus.COMPLETED || message.content.isNotBlank())) {
                PhotoCoverageNotice(message.photoCoverage, canRegenerate, isSending, onRetry)
            }
            MessageStatusContent(
                message, isSending, onRetry, showBody = !screenshotResult, onOpenSettings = onOpenSettings,
                serviceName = serviceName, keyPage = keyPage, ownServer = ownServer,
                readingPhotos = readingPhotos, waitLabel = waitLabel, replyPhotos = replyPhotos,
                temporaryChat = temporaryChat, bodyInLabel = textInLabel
            )
            if (!screenshotResult && message.status == MessageStatus.COMPLETED && message.requestProfile?.webSearchEnabled == true) {
                WebSearchSources(message.turnMetadata?.webSearch)
            }
            extra?.invoke()
            if (offerPdf) MakePdfOffer(PdfMarkdown.plainText(message.content))
            MessageActions(message, isSending, onRetry, canRegenerate, isSpeaking, onToggleSpeak, onCompare, onBranch, shareText,
                pictureText = if (screenshotResult || shareText == null) null else AnswerPicture.markdown(message, temporaryChat))
            followUps?.invoke()
        }
    }
}

/**
 * Above each reply: the Orbit mark and, in small quiet type, the model that wrote it. The mark turns while the
 * reply is on its way (docs/ORBIT_DESIGN.md, "Messages"). Screen readers skip it unless [spokenState] is set,
 * since a finished reply already announces its model as part of the message.
 */
@Composable
private fun ReplyHeader(name: String, working: Boolean, modifier: Modifier = Modifier, spokenState: String? = null) {
    val orbit = OrbitTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.clearAndSetSemantics {
            if (spokenState != null) contentDescription = spokenState
        }
    ) {
        OrbitIndicator(spinning = working, size = 22.dp)
        if (name.isNotBlank()) {
            Spacer(Modifier.width(OrbitTheme.space.s))
            Text(
                text = name,
                style = MaterialTheme.typography.labelSmall,
                color = orbit.faint,
                // One line: on a narrow phone a long model and service name would otherwise wrap beside the version arrows.
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * "< 2 / 3 >" for a turn you edited or regenerated (docs/ORBIT_DESIGN.md, "Branches"). Nothing at all for the
 * usual single version. Arrows are 24 dp in 48 dp targets, the count 12 sp in the faint ink. The count speaks as
 * "Version 2 of 3"; the arrows stay their own stops so they work inside a reply that TalkBack reads as one.
 */
@Composable
private fun VersionSwitcher(message: ChatMessage, enabled: Boolean, onShowVersion: (Int) -> Unit) {
    val uiResources = LocalResources.current
    val count = MessageVersions.count(message)
    if (count < 2) return
    val position = MessageVersions.position(message)
    val orbit = OrbitTheme.colors
    val haptics = LocalHapticFeedback.current
    @Composable
    fun Arrow(target: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) {
        val active = enabled && target in 0 until count
        IconButton(
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onShowVersion(target)
            },
            enabled = active,
            modifier = Modifier.size(OrbitTheme.space.touch)
        ) {
            Icon(icon, contentDescription = label, tint = if (active) orbit.muted else orbit.faint.copy(alpha = 0.5f), modifier = Modifier.size(24.dp))
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Arrow(position - 1, OrbitIcons.ChevronLeft, uiResources.getString(R.string.ui_previous_version))
        Text(
            text = "${position + 1} / $count",
            style = OrbitTheme.type.labelSmall,
            color = orbit.faint,
            modifier = Modifier.semantics { contentDescription = uiResources.getString(R.string.ui_version_of, position + 1, count) }
        )
        Arrow(position + 1, OrbitIcons.ChevronRight, uiResources.getString(R.string.ui_next_version))
    }
}

/**
 * The thought line (docs/ORBIT_DESIGN.md, "Thought line"): a thinking model's reasoning folded into one quiet line
 * above the answer. The small orbit turns while it thinks. Tapping opens the thoughts beside a thin rule, at most
 * 320 dp tall with their own scroll, so a long chain of thought never pushes the answer off screen.
 */
@Composable
private fun ThoughtLine(messageId: String, thinking: String, live: Boolean, thinkingMs: Long?) {
    val uiResources = LocalResources.current
    val orbit = OrbitTheme.colors
    var open by rememberSaveable(messageId) { mutableStateOf(false) }
    val label = when {
        live -> uiResources.getString(R.string.ui_thinking)
        thinkingMs == null -> uiResources.getString(R.string.ui_show_thinking)
        thinkingMs < 2_000 -> uiResources.getString(R.string.ui_thought_for_a_moment)
        thinkingMs < 99_500 -> uiResources.getString(R.string.ui_thought_for_1_d_seconds, (thinkingMs + 500) / 1_000)
        else -> {
            val minutes = thinkingMs / 60_000 + (thinkingMs % 60_000 + 30_000) / 60_000
            if (minutes == 1L) uiResources.getString(R.string.ui_thought_for_1_minute) else uiResources.getString(R.string.ui_thought_for_1_d_minutes, minutes)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(OrbitTheme.shapes.s)
                .clickable(role = Role.Button, onClickLabel = if (open) uiResources.getString(R.string.ui_hide_thinking) else uiResources.getString(R.string.ui_show_thinking)) {
                    open = !open
                }
                .heightIn(min = OrbitTheme.space.touch)
                .padding(end = OrbitTheme.space.xs)
                .semantics { stateDescription = if (open) uiResources.getString(R.string.ui_shown) else uiResources.getString(R.string.ui_hidden) }
        ) {
            OrbitIndicator(spinning = false, size = 14.dp)
            Spacer(Modifier.width(OrbitTheme.space.s))
            Text(text = label, style = OrbitTheme.type.bodyMedium, color = orbit.muted)
            Icon(
                if (open) OrbitIcons.ChevronUp else OrbitIcons.ChevronDown,
                contentDescription = null,
                tint = orbit.muted,
                modifier = Modifier.padding(start = OrbitTheme.space.xxs).size(OrbitTheme.space.l)
            )
        }
        if (open) {
            val rule = orbit.line
            Box(
                modifier = Modifier
                    .padding(bottom = OrbitTheme.space.xs)
                    .heightIn(max = 320.dp)
                    // The 2 dp rule is drawn, not laid out, so the scrolling text needs no intrinsic measuring.
                    .drawBehind {
                        drawRect(color = rule, size = androidx.compose.ui.geometry.Size(2.dp.toPx(), size.height))
                    }
                    .padding(start = OrbitTheme.space.m)
                    .verticalScroll(rememberScrollState())
            ) {
                SelectionContainer {
                    Text(
                        text = thinking.trim(),
                        style = OrbitTheme.type.bodyMedium,
                        color = orbit.muted
                    )
                }
            }
        }
    }
}

@Composable
internal fun MessageAttachments(message: ChatMessage) {
    val uiResources = LocalResources.current
    val photos = message.attachments
    if (message.missingFiles.isNotEmpty()) MissingFilesCard(message.missingFiles)
    if (photos.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)) {
        if (photos.size <= 3) {
            photos.indices.forEach { MessageAttachmentCard(photos, it) }
        } else {
            // A message is one item in the chat list. Composing all its thumbnails here would keep
            // hundreds of decoded bitmaps alive until the entire message leaves the viewport.
            Text(uiResources.getString(R.string.ui_photos, photos.size), modifier = Modifier.fillMaxWidth(),
                style = OrbitTheme.type.labelLarge, color = OrbitTheme.colors.muted)
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)
            ) {
                itemsIndexed(photos, contentType = { _, _ -> "photo" }) { index, _ ->
                    MessageAttachmentCard(photos, index, Modifier.fillParentMaxWidth(0.9f))
                }
            }
        }
    }
}

/** Where a restored message had photos or files. Names only: there is nothing here to open. */
@Composable
private fun MissingFilesCard(files: List<AttachmentManifestItem>) {
    val uiResources = LocalResources.current
    val unnamed = uiResources.getString(R.string.missing_file_unnamed)
    Surface(
        shape = OrbitTheme.shapes.m,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(Modifier.padding(OrbitTheme.space.s).semantics(mergeDescendants = true) {}) {
            Text(
                text = uiResources.getString(R.string.missing_files_label),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(files.joinToString("\n") { it.displayName.ifBlank { unnamed } }, style = OrbitTheme.type.labelLarge)
        }
    }
}

internal fun attachmentCardDetail(resources: android.content.res.Resources, position: Int, total: Int, size: String, local: Boolean): String =
    when {
        total > 1 -> resources.getString(if (local) R.string.locale_of_kept_on_device else R.string.locale_of, position, total, size)
        local -> resources.getString(R.string.locale_kept_on_device, size)
        else -> size
    }

@Composable
private fun MessageAttachmentCard(
    photos: List<AttachmentManifestItem>,
    index: Int,
    modifier: Modifier = Modifier
) {
    val attachment = photos[index]
    val uiResources = LocalResources.current
    val position = uiResources.getString(R.string.ui_photo_of, index + 1, photos.size)
    Surface(
        modifier = modifier,
        shape = OrbitTheme.shapes.m,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        PhotoTarget(photos, index) {
            Row(
                modifier = Modifier.padding(OrbitTheme.space.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)
            ) {
                AttachmentThumbnail(
                    localUri = attachment.localUri,
                    contentDescription = position,
                    maxDimensionPx = 256,
                    modifier = Modifier.size(OrbitTheme.space.touch)
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xxs),
                    modifier = Modifier.weight(1f, fill = false).padding(end = OrbitTheme.space.s)
                ) {
                    Text(
                        text = attachment.displayName,
                        modifier = Modifier.fillMaxWidth(),
                        style = OrbitTheme.type.labelLarge
                    )
                    Text(
                        text = attachmentCardDetail(uiResources, index + 1, photos.size, formatBytes(attachment.sizeBytes), attachment.omittedFromRemote),
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessageStatusContent(
    message: ChatMessage,
    isSending: Boolean,
    onRetry: () -> Unit,
    showBody: Boolean,
    onOpenSettings: () -> Unit = {},
    serviceName: String? = null,
    keyPage: String? = null,
    ownServer: Boolean = false,
    readingPhotos: Boolean = false,
    waitLabel: String? = null,
    replyPhotos: AnswerPhotos? = null,
    temporaryChat: Boolean = false,
    /** The label around this reply already says its text, so screen readers skip the text itself. */
    bodyInLabel: Boolean = false
) {
    val uiResources = LocalResources.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val haptics = LocalHapticFeedback.current
    // Only a live failure gets error feedback. Streamed words must not double the send tick.
    val wasLive = remember(message.id) { booleanArrayOf(false) }
    if (message.status == MessageStatus.DISPATCHED || message.status == MessageStatus.STREAMING) wasLive[0] = true
    LaunchedEffect(message.id, message.status) {
        if (wasLive[0] && message.status == MessageStatus.FAILED) {
            haptics.performHapticFeedback(HapticFeedbackType.Reject)
        }
    }
    when (message.status) {
        MessageStatus.DISPATCHED, MessageStatus.STREAMING -> {
            val thinking = message.turnMetadata?.thinkingSummary?.takeIf { it.isNotBlank() }
            if (showBody && thinking != null) {
                // A thinking model: its thoughts arrive first, on the thought line, which says "Thinking" until
                // the answer's first word and "Thought for N seconds" after.
                ThoughtLine(
                    messageId = message.id,
                    thinking = thinking,
                    live = message.content.isBlank(),
                    thinkingMs = message.thinkingMs
                )
            }
            if (showBody && message.content.isNotBlank()) {
                MessageBody(message)
            }
            // Before the first word: the orbit turning plus "Thinking". Once words arrive, the mark in the reply
            // header keeps turning instead, so the text isn't followed by a second spinner.
            if (!readingPhotos && message.content.isBlank() && (thinking == null || !showBody)) {
                if (waitLabel != null) TypingIndicator(modifier = Modifier.padding(vertical = OrbitTheme.space.xs), label = waitLabel)
                else TypingIndicator(modifier = Modifier.padding(vertical = OrbitTheme.space.xs))
            }
        }
        MessageStatus.CANCELLED -> {
            val thinking = message.turnMetadata?.thinkingSummary?.takeIf { it.isNotBlank() }
            if (showBody && thinking != null) {
                ThoughtLine(messageId = message.id, thinking = thinking, live = false, thinkingMs = message.thinkingMs)
            }
            if (showBody && message.content.isNotBlank()) {
                MessageBody(message, bodyInLabel = bodyInLabel)
            }
            if (showBody) ToolsUsedNote(message.turnMetadata?.toolCalls.orEmpty())
            val sentToOwnServer = failedRequest(message.requestProfile, FailedRequest(serviceName, keyPage, ownServer)).ownServer
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    // Stopping closes the connection here. It can't prove that a hosted service stopped too.
                    text = uiResources.getString(if (sentToOwnServer) R.string.ui_stopped else R.string.reply_stopped_here),
                    style = MaterialTheme.typography.labelMedium,
                    color = OrbitTheme.colors.faint,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (!message.hasSideEffectsInProgress) {
                    TextButton(onClick = onRetry, enabled = !isSending) { Text(uiResources.getString(R.string.reply_try_again)) }
                }
            }
        }
        MessageStatus.FAILED -> {
            if (showBody && message.content.isNotBlank()) {
                MessageBody(message)
            }
            if (showBody) ToolsUsedNote(message.turnMetadata?.toolCalls.orEmpty())
            val err = message.error
            val onError = MaterialTheme.colorScheme.onErrorContainer
            // One card per failure: an icon, one plain sentence and one filled fix button. HTTP codes, server
            // bodies and steps sit behind "Details".
            val errorContext = LocalContext.current
            val errorCopy = remember(errorContext, uiResources.configuration) { ProviderCopy(errorContext, uiResources) }
            val sentence = err?.userMessage?.takeIf { it.isNotBlank() }?.let { errorCopy.message(it, temporaryChat) }
                ?: if (temporaryChat) uiResources.getString(R.string.ui_something_went_wrong_your_message_stays_in_this_chat) else uiResources.getString(R.string.ui_something_went_wrong_your_message_is_saved)
            val detail = listOfNotNull(
                err?.httpStatus?.let { "HTTP $it" },
                err?.technicalDetail?.takeIf { it.isNotBlank() }
            ).joinToString(", ")
            var showDetail by remember(message.id) { mutableStateOf(false) }
            // The chat may have moved to another service since; the steps are for the one that failed.
            val failed = remember(message.requestProfile, serviceName, keyPage, ownServer) {
                failedRequest(message.requestProfile, FailedRequest(serviceName, keyPage, ownServer))
            }
            val steps = remember(err, failed, uiResources.configuration) {
                err?.let { com.hydrogen.ai.model.ErrorExplainer.steps(it, failed.serviceName, failed.keyPage, failed.ownServer, uiResources) }.orEmpty()
            }
            val needsSetup = err != null && needsProviderSetup(err)
            val keyProblem = err != null && (
                err.category == ProviderErrorCategory.UNAUTHORIZED_RELAY_401 ||
                    err.category == ProviderErrorCategory.UNAUTHORIZED_UPSTREAM_401
                )
            val cardContext = LocalContext.current
            val errorActionColors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = onError)
            Surface(
                shape = OrbitTheme.shapes.m,
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.widthIn(max = 420.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = OrbitTheme.space.m, vertical = OrbitTheme.space.s),
                    verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)
                ) {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(
                            OrbitIcons.Info,
                            contentDescription = null,
                            tint = onError,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(OrbitTheme.space.s))
                        Text(
                            text = sentence,
                            style = MaterialTheme.typography.bodyMedium,
                            color = onError,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs),
                        verticalArrangement = Arrangement.Top
                    ) {
                        val fixLabel = when {
                            keyProblem -> uiResources.getString(R.string.ui_check_your_key)
                            needsSetup -> uiResources.getString(R.string.ui_set_up)
                            !message.hasSideEffectsInProgress -> uiResources.getString(R.string.reply_try_again)
                            else -> null
                        }
                        if (fixLabel != null) {
                            val fixEnabled = needsSetup || !isSending
                            Button(
                                onClick = if (needsSetup) onOpenSettings else onRetry,
                                enabled = fixEnabled,
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                    containerColor = onError,
                                    contentColor = MaterialTheme.colorScheme.errorContainer
                                ),
                                shape = OrbitTheme.shapes.m
                            ) { Text(fixLabel) }
                        }
                        // After the key, credits or model is fixed, the same message still needs a way to go again.
                        if (needsSetup && !message.hasSideEffectsInProgress) {
                            TextButton(onClick = onRetry, enabled = !isSending, colors = errorActionColors) {
                                Text(uiResources.getString(R.string.reply_try_again), color = onError)
                            }
                        }
                        if (detail.isNotEmpty() || steps.isNotEmpty()) {
                            TextButton(
                                onClick = { showDetail = !showDetail },
                                colors = errorActionColors,
                                modifier = Modifier.semantics {
                                    stateDescription = if (showDetail) uiResources.getString(R.string.ui_shown) else uiResources.getString(R.string.ui_hidden)
                                }
                            ) {
                                Text(if (showDetail) uiResources.getString(R.string.ui_hide_details) else uiResources.getString(R.string.ui_details), color = onError)
                            }
                        }
                    }
                    if (showDetail) {
                        steps.forEachIndexed { index, step ->
                            Text(
                                text = "${index + 1}. $step",
                                style = MaterialTheme.typography.bodySmall,
                                color = onError
                            )
                        }
                        val service = failed.serviceName ?: message.requestProfile?.let {
                            uiResources.getString(if (failed.ownServer) R.string.ui_local_server else R.string.error_custom_service)
                        }
                        if (service != null && message.modelId.isNotBlank() && err?.category != ProviderErrorCategory.UNCONFIGURED) {
                            Text(
                                text = uiResources.getString(R.string.error_card_asked, service, message.modelId),
                                style = MaterialTheme.typography.bodySmall,
                                color = onError
                            )
                        }
                        err?.lastStep?.let { step ->
                            Text(
                                text = com.hydrogen.ai.model.ErrorExplainer.lastStepText(step, uiResources),
                                style = MaterialTheme.typography.bodySmall,
                                color = onError
                            )
                        }
                        if (detail.isNotEmpty()) {
                            SelectionContainer {
                                Text(
                                    text = detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = onError.copy(alpha = 0.75f)
                                )
                            }
                        }
                        if (err != null) {
                            TextButton(onClick = {
                                // Keys are already hidden in the detail; the copy holds no chat text.
                                val report = com.hydrogen.ai.model.ErrorExplainer.report(
                                    com.hydrogen.ai.model.ErrorLog.entryFor(
                                        id = message.id, error = err, atEpochMs = message.createdAtEpochMs,
                                        service = failed.serviceName ?: message.requestProfile?.providerLabel,
                                        baseUrl = "", modelId = message.modelId
                                    ),
                                    com.hydrogen.ai.BuildConfig.VERSION_NAME
                                )
                                val copied = copyOrbitText(cardContext, "Orbit error", report, haptics)
                                if (!copied || android.os.Build.VERSION.SDK_INT < 33) {
                                    val label = if (copied) R.string.markdown_copied else R.string.markdown_copy_failed
                                    Toast.makeText(cardContext, label, Toast.LENGTH_SHORT).show()
                                }
                            }, colors = errorActionColors) {
                                Text(uiResources.getString(R.string.ui_copy_details), color = onError.copy(alpha = 0.85f))
                            }
                        }
                    }
                }
            }
        }
        else -> {
            val meta = message.turnMetadata
            val thinking = meta?.thinkingSummary?.takeIf { it.isNotBlank() }
            if (showBody && thinking != null) {
                ThoughtLine(messageId = message.id, thinking = thinking, live = false, thinkingMs = message.thinkingMs)
            }
            if (showBody && message.content.isNotBlank()) {
                MessageBody(message, replyPhotos, bodyInLabel)
            }
            if (showBody && meta != null) ToolsUsedNote(meta.toolCalls)
            val requested = meta?.toolCalls.orEmpty().filterNot { it.answered }
            if (showBody && meta != null && (requested.isNotEmpty() || meta.isTruncated)) {
                val noteContext = LocalContext.current
                val noteCopy = remember(noteContext, uiResources.configuration) { ProviderCopy(noteContext, uiResources) }
                val metaNotes = buildList {
                    if (requested.isNotEmpty()) {
                        add(uiResources.getString(R.string.locale_tools_requested, requested.joinToString(", ") { it.name }))
                    }
                    if (meta.isTruncated) {
                        add(when (meta.finishReason) {
                            "stream_interrupted" -> noteCopy.message("Connection ended early. Partial reply saved.", temporaryChat)
                            "tool_call_incomplete" -> uiResources.getString(R.string.locale_an_incomplete_tool_request_was_discarded)
                            else -> uiResources.getString(R.string.locale_reply_reached_its_output_limit)
                        })
                    }
                }.joinToString(", ")
                Text(text = metaNotes, style = MaterialTheme.typography.labelSmall, color = muted)
            }
        }
    }
}

/** Compact reply actions, with secondary tools kept in a real overflow menu. */
@Composable
private fun MessageActions(
    message: ChatMessage,
    isSending: Boolean,
    onRetry: () -> Unit,
    canRegenerate: Boolean,
    isSpeaking: Boolean,
    onToggleSpeak: () -> Unit,
    onCompare: (() -> Unit)? = null,
    onBranch: (() -> Unit)? = null,
    shareText: String? = null,
    /** The answer as a picture card, when it can be one. */
    pictureText: String? = null
) {
    // A reply that finishes on screen fades its row in; one that was already done shows it at once.
    val finishedHere = remember(message.id) { booleanArrayOf(false) }
    if (message.status == MessageStatus.DISPATCHED || message.status == MessageStatus.STREAMING) {
        // Hold the row's height while the reply streams, so the list does not jump up when it finishes.
        if (message.role == MessageRole.ASSISTANT) Spacer(Modifier.height(OrbitTheme.space.huge))
        finishedHere[0] = true
        return
    }
    val motion = OrbitTheme.motion
    val reveal = remember(message.id) { Animatable(if (finishedHere[0] && !motion.reduced) 0f else 1f) }
    if (finishedHere[0]) LaunchedEffect(message.id, motion) { reveal.animateTo(1f, motion.enter()) }
    val resources = LocalResources.current
    val copyWords = remember(resources, resources.configuration) { shareWords(resources) }
    val copyText = ConversationMarkdownExporter.messageText(message, copyWords)
    val context = LocalContext.current
    // Resolved here, while composing, so the click handler below does not read resources from the context.
    val shareTitle = stringResource(R.string.reply_share_title)
    val shareFailed = stringResource(R.string.reply_share_failed)
    val haptics = LocalHapticFeedback.current
    val tint = OrbitTheme.colors.faint
    // Copy swaps its icon for a check for a moment instead of raising a toast.
    var justCopied by remember(message.id) { mutableStateOf(false) }
    LaunchedEffect(justCopied) {
        if (justCopied) {
            kotlinx.coroutines.delay(1500)
            justCopied = false
        }
    }
    val available = buildList {
        if (copyText.isNotEmpty()) add(ReplyAction.COPY)
        if (message.role == MessageRole.ASSISTANT && message.content.isNotBlank()) add(ReplyAction.READ)
        if (canRegenerate) add(ReplyAction.RETRY)
        if (shareText != null) add(ReplyAction.SHARE)
        if (pictureText != null) add(ReplyAction.PICTURE)
        if (onCompare != null) add(ReplyAction.COMPARE)
        if (onBranch != null) add(ReplyAction.BRANCH)
    }
    if (available.isEmpty()) return
    var picturing by rememberSaveable(message.id) { mutableStateOf(false) }
    if (picturing && pictureText != null) AnswerPictureDialog(pictureText, message.modelId) { picturing = false }

    fun enabled(action: ReplyAction): Boolean =
        !isSending || action !in setOf(ReplyAction.RETRY, ReplyAction.COMPARE, ReplyAction.BRANCH)

    fun perform(action: ReplyAction) {
        when (action) {
            ReplyAction.COPY -> {
                val copied = copyOrbitText(context, "Orbit message", copyText, haptics)
                if (copied) {
                    justCopied = true
                } else {
                    Toast.makeText(context, R.string.markdown_copy_failed, Toast.LENGTH_SHORT).show()
                }
            }
            ReplyAction.READ -> onToggleSpeak()
            ReplyAction.RETRY -> onRetry()
            ReplyAction.SHARE -> {
                val send = Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, shareText.orEmpty())
                runCatching { context.startActivity(Intent.createChooser(send, shareTitle)) }
                    .onFailure { Toast.makeText(context, shareFailed, Toast.LENGTH_SHORT).show() }
            }
            ReplyAction.PICTURE -> picturing = true
            ReplyAction.COMPARE -> onCompare?.invoke()
            ReplyAction.BRANCH -> {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onBranch?.invoke()
            }
        }
    }

    fun label(action: ReplyAction): Int = when (action) {
        ReplyAction.COPY -> R.string.markdown_copy
        ReplyAction.READ -> if (isSpeaking) R.string.reply_stop_reading else R.string.reply_read_aloud
        ReplyAction.RETRY -> R.string.reply_try_again
        ReplyAction.SHARE -> R.string.reply_share
        ReplyAction.PICTURE -> R.string.reply_share_picture
        ReplyAction.COMPARE -> R.string.reply_compare
        ReplyAction.BRANCH -> R.string.reply_branch
    }

    fun icon(action: ReplyAction): ImageVector = when (action) {
        ReplyAction.COPY -> OrbitIcons.Copy
        ReplyAction.READ -> if (isSpeaking) OrbitIcons.Stop else OrbitIcons.Speaker
        ReplyAction.RETRY -> OrbitIcons.Refresh
        ReplyAction.SHARE -> OrbitIcons.Share
        ReplyAction.PICTURE -> OrbitIcons.Image
        ReplyAction.COMPARE -> OrbitIcons.Compare
        ReplyAction.BRANCH -> OrbitIcons.Branch
    }

    var menuOpen by remember(message.id) { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val plan = ReplyActionLayout.plan(available, maxWidth.value)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = if (finishedHere[0]) Modifier.graphicsLayer { alpha = reveal.value } else Modifier) {
            for (action in plan.inline) {
                val speaking = action == ReplyAction.READ && isSpeaking
                val showCheck = action == ReplyAction.COPY && justCopied
                IconButton(
                    onClick = { perform(action) },
                    enabled = enabled(action),
                    modifier = Modifier.size(OrbitTheme.space.touch)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(36.dp).clip(CircleShape)
                            .background(if (speaking) OrbitTheme.colors.accentSoft else Color.Transparent)
                    ) {
                        Icon(
                            if (showCheck) OrbitIcons.Check else icon(action),
                            contentDescription = stringResource(if (showCheck) R.string.markdown_copied else label(action)),
                            tint = if (speaking || showCheck) OrbitTheme.colors.accent else tint,
                            // Live only while it says "Copied", so going back to "Copy" is not read out.
                            modifier = Modifier.size(20.dp)
                                .then(if (showCheck) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier)
                        )
                    }
                }
            }
            if (plan.overflow.isNotEmpty()) {
                Box {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(OrbitTheme.space.touch)) {
                        Icon(
                            OrbitIcons.MoreHorizontal,
                            contentDescription = stringResource(R.string.reply_more_actions),
                            tint = tint,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    OrbitMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        for (action in plan.overflow) {
                            OrbitMenuItem(
                                text = { Text(stringResource(label(action))) },
                                leadingIcon = { Icon(icon(action), contentDescription = null) },
                                enabled = enabled(action),
                                onClick = { menuOpen = false; perform(action) }
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * User text is shown verbatim; model replies are rendered as Markdown with copyable code blocks, and a document the
 * model wrote between `<pdf>` tags becomes a PDF card.
 */
@Composable
private fun MessageBody(message: ChatMessage, replyPhotos: AnswerPhotos? = null, bodyInLabel: Boolean = false) {
    if (message.role == MessageRole.USER) {
        Text(text = message.content, style = MaterialTheme.typography.bodyLarge)
    } else if (!PdfMarkdown.hasDocument(message.content)) {
        val streaming = message.status == MessageStatus.DISPATCHED || message.status == MessageStatus.STREAMING
        val search = message.turnMetadata?.webSearch
        val body = remember(message.content, streaming, search) {
            if (streaming) message.content
            else search?.inlineMarkdown(message.content) ?: message.content
        }
        WithAnswerPhotos(replyPhotos) {
            MarkdownMessage(body, if (bodyInLabel) Modifier.semantics { hideFromAccessibility() } else Modifier)
        }
    } else {
        val streaming = message.status == MessageStatus.DISPATCHED || message.status == MessageStatus.STREAMING
        val parts = remember(message.content) { PdfMarkdown.splitReply(message.content) }
        Column(verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)) {
            parts.forEach { part ->
                when (part) {
                    is ReplyPart.Text -> WithAnswerPhotos(replyPhotos) { MarkdownMessage(content = part.markdown) }
                    is ReplyPart.Document -> DocumentCard(document = part, streaming = streaming)
                }
            }
        }
    }
}

/**
 * Orbit's composer (docs/ORBIT_DESIGN.md, "Composer"): one raised card with the message on top and a toolbar
 * underneath. Toolbar: + (photos, camera, files, voice chat, saved prompts) on the left; the one mic, for
 * dictation, and the sun button on the right. While dictating, the words appear in the card as they are heard and the toolbar becomes the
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
    /** Null where the service has no image model Orbit knows. */
    onPictures: (() -> Unit)? = null,
    searchProvider: WebSearch? = null,
    webSearch: Boolean = false,
    /** False until a provider works: the field is read-only and says where to start. */
    providerReady: Boolean = true,
    screenshotShelf: ScreenshotShelf? = null,
    photoReading: PhotoReadingStatus? = null,
    onScreenshotPreset: ((ScreenshotPreset) -> Unit)? = null,
    /** True once there are messages to read above: on a tight window, notes around the composer give way to them. */
    chatOpen: Boolean = false
) {
    val uiResources = LocalResources.current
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
                if (importingPhotos) {
                    Text(
                        text = if (stagedAttachments.isEmpty()) uiResources.getString(R.string.ui_adding_photos_137e59) else uiResources.getString(R.string.ui_adding_photos, stagedAttachments.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f).padding(horizontal = OrbitTheme.space.xs)
                    )
                } else {
                    val uniqueIds = remember(stagedAttachments) {
                        stagedAttachments.groupingBy { it.id }.eachCount().filterValues { it == 1 }.keys
                    }
                    val remove = if (!isSending) DraftPhotoRemoval(uniqueIds, onRemoveAttachment) else null
                    var expanded by remember { mutableStateOf(false) }
                    if (stagedAttachments.size > 1 && !expanded) {
                        Box(Modifier.weight(1f)) { DraftPhotoStack(stagedAttachments, remove) }
                    } else {
                        LazyRow(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs),
                            contentPadding = PaddingValues(horizontal = OrbitTheme.space.xxs)
                        ) {
                            itemsIndexed(stagedAttachments,
                                key = { index, item -> if (item.id in uniqueIds) item.id else index },
                                contentType = { _, _ -> "attachment" }
                            ) { index, _ ->
                                StagedPhoto(stagedAttachments, index, remove)
                            }
                        }
                    }
                    if (stagedAttachments.size > 1) {
                        IconButton(onClick = { expanded = !expanded }, modifier = Modifier.size(space.touch)) {
                            if (expanded) Icon(OrbitIcons.ChevronUp, uiResources.getString(R.string.ui_stack_photos))
                            else Icon(OrbitIcons.ChevronDown, uiResources.getString(R.string.ui_show_individual_photos))
                        }
                    }
                }
                if (stagedAttachments.size > 1 || importingPhotos) {
                    TextButton(
                        onClick = onClearAttachments,
                        enabled = !isSending,
                        shape = OrbitButtonShape,
                        contentPadding = PaddingValues(horizontal = OrbitTheme.space.s, vertical = 0.dp),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text(uiResources.getString(R.string.ui_clear_all), style = MaterialTheme.typography.labelSmall)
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
                Text(
                    text = if (readsInParts) {
                        com.hydrogen.ai.model.PhotoReadingPlan.trayText(
                            stagedAttachments.size, maxImagesPerRequest,
                            com.hydrogen.ai.model.PhotoReadingPlan.rounds(stagedAttachments.size, maxImagesPerRequest).size
                        )
                    } else {
                        stagedOverLimitText(stagedAttachments.size, maxImagesPerRequest, plan.singles.size,
                            plan.sheets.size, plan.dropped.size)
                    },
                    style = MaterialTheme.typography.labelSmall,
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
                        onDraftChange(PromptLibrary.insertIntoDraft(draftText, prompt.text))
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
                    onDraftChange(PromptLibrary.insertIntoDraft(draftText, filled))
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
                    modifier = Modifier.size(16.dp)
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
        val cardShape = OrbitTheme.shapes.xxl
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
            val fieldModifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = OrbitTheme.space.l, vertical = OrbitTheme.space.xs)
            if (dictation != null) {
                // Read-only while listening: what you already typed, the words heard so far, and the guess for the
                // word being said now in a softer color. Done keeps it all; X throws the new words away.
                val heard = buildAnnotatedString {
                    val committed = dictation.committed.trim()
                    val partial = dictation.partial.trim()
                    val before = draftText.trimEnd()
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
                    value = draftText,
                    onValueChange = onDraftChange,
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
                        .semantics { contentDescription = uiResources.getString(R.string.ui_message) }
                        .focusRequester(composerFocus)
                        .onFocusChanged { composerFocused = it.isFocused },
                    decorationBox = { inner ->
                        Box {
                            if (draftText.isEmpty()) {
                                Text(
                                    text = if (providerReady) uiResources.getString(R.string.ui_ask_anything) else uiResources.getString(R.string.ui_pick_a_service_to_start),
                                    style = fieldStyle.copy(color = orbit.faint)
                                )
                            }
                            inner()
                        }
                    }
                )
            }
            val modelControls: @Composable RowScope.() -> Unit = {
                // The model lives in the header pill only; one place to read it, one place to change it.
                Spacer(Modifier.weight(1f))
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
                                modifier = Modifier.size(16.dp))
                        }
                        OrbitMenu(expanded = showReasoningMenu, onDismissRequest = { showReasoningMenu = false }) {
                            Text(if (cleanApisBudget) uiResources.getString(R.string.ui_reply_length) else uiResources.getString(R.string.ui_reasoning_effort),
                                style = MaterialTheme.typography.titleSmall, color = orbit.text,
                                modifier = Modifier.padding(horizontal = OrbitTheme.space.l, vertical = OrbitTheme.space.s))
                            if (cleanApisBudget) Text(uiResources.getString(R.string.ui_this_service_sets_a_length_limit_not_a_thinking),
                                style = MaterialTheme.typography.labelSmall, color = orbit.muted,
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
                                                style = MaterialTheme.typography.labelSmall, color = orbit.muted)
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
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(orbit.surface2)
                            .border(1.dp, orbit.line, CircleShape)
                            .clickable(
                                enabled = !isSending,
                                role = Role.Button,
                                onClickLabel = uiResources.getString(R.string.ui_open_the_attach_menu)
                            ) { showAttachMenu = true }
                            .semantics { contentDescription = uiResources.getString(
                                if (onStartVoiceChat != null) R.string.ui_add_photos_files_or_voice_chat else R.string.ui_add_photos_and_files
                            ) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            OrbitIcons.Add,
                            contentDescription = null,
                            tint = if (isSending) orbit.faint else orbit.text,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    if (showAttachMenu) {
                        AttachSheet(
                            onDismiss = { showAttachMenu = false },
                            onCamera = onTakePhoto?.let { take -> { showAttachMenu = false; take() } },
                            onPhotos = { showAttachMenu = false; onPickImages() },
                            onScreenshots = screenshotShelf?.let { shelf -> { showAttachMenu = false; shelf.choose() } },
                            onFiles = { showAttachMenu = false; onPickFile() },
                            onVoiceChat = onStartVoiceChat?.let { start -> { showAttachMenu = false; keyboardController?.hide(); start() } },
                            voiceChatReady = !importingPhotos && VoiceInputPolicy.canStartVoiceChat(
                                voiceAvailable, isSending, draftText, stagedAttachments.isNotEmpty()
                            ),
                            onPictures = onPictures?.let { open -> { showAttachMenu = false; keyboardController?.hide(); open() } },
                            onSavedPrompts = { showAttachMenu = false; showPrompts = true }
                        )
                    }
                }
                if (searchProvider != null && !isSending) {
                    WebSearchButton(
                        provider = searchProvider,
                        enabled = webSearch,
                        paused = contextUsage?.webSearchPaused == true,
                        iconOnly = largeFont || !compactControls || reasoningChoices.size > 1,
                        onChange = onWebSearch
                    )
                }
                if (photoReading != null) {
                    // Unlike the reply row, this stays visible when notices or the keyboard take space.
                    PhotoReadingIndicator(photoReading, Modifier.weight(1f))
                    Spacer(Modifier.width(space.s))
                } else if (compactControls && !isSending && reasoningChoices.size > 1) {
                    modelControls()
                } else {
                    Spacer(Modifier.weight(1f))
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
                        when {
                            isSending -> onCancelSend()
                            else -> {
                                haptics.lightTick()
                                onSend()
                            }
                        }
                    }
                )
            }
        }
        // Keep actions in view instead of requiring a scroll past the reminder on short windows. Large text on a
        // small phone is as tight: the reminder stays on the start screen and gives way once there are replies.
        if (photoReading == null && !short && !(tight && chatOpen) && !WindowInsets.isImeVisible) {
            Text(
                text = uiResources.getString(R.string.ui_answers_can_be_wrong_double_check_anything_important),
                style = OrbitTheme.type.bodySmall,
                color = orbit.faint,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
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
        val compactControls = maxWidth >= 420.dp && !largeFont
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PromptLibraryDialog(
    prompts: List<SavedPrompt>,
    canSaveDraft: Boolean,
    onInsert: (SavedPrompt) -> Unit,
    onSaveDraft: () -> Unit,
    onDelete: (SavedPrompt) -> Unit,
    onDismiss: () -> Unit,
    onAddExamples: () -> Unit = {},
    onShare: () -> Unit = {},
    onImport: () -> Unit = {},
    ready: Boolean = true,
    busy: Boolean = false,
    error: String? = null,
    onReload: () -> Unit = {}
) {
    val uiResources = LocalResources.current
    var search by rememberSaveable { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<SavedPrompt?>(null) }
    val filtered = remember(prompts, search) { PromptLibrary.search(prompts, search) }
    val editable = ready && !busy
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(uiResources.getString(R.string.ui_saved_prompts)) },
        text = {
            val listState = rememberLazyListState()
            LaunchedEffect(filtered.firstOrNull()?.id, search) { listState.scrollToItem(0) }
            LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
                        if (ready && error == null) Text(
                            text = uiResources.getString(R.string.ui_tap_a_prompt_to_insert_it_use_topic_for),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (busy) Text(stringResource(if (ready) R.string.saved_prompts_saving else R.string.saved_prompts_loading),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodySmall)
                        error?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                        if ((!ready || error != null) && !busy) TextButton(onClick = onReload) { Text(stringResource(R.string.saved_prompts_retry)) }
                        if (prompts.isNotEmpty() || search.isNotBlank()) {
                            OrbitSearchField(search, { search = it }, stringResource(R.string.saved_prompts_search),
                                stringResource(R.string.saved_prompts_clear_search))
                        }
                        if (ready && !busy && error == null && filtered.isEmpty()) {
                            Text(if (prompts.isEmpty()) uiResources.getString(R.string.ui_no_saved_prompts_yet_save_a_message_or_add) else stringResource(R.string.saved_prompts_no_results),
                                style = MaterialTheme.typography.bodyMedium)
                        }
                        val missingExamples = PromptTemplate.EXAMPLES.any { ex -> prompts.none { it.text.trim() == ex.trim() } }
                        if (ready && missingExamples) {
                            TextButton(onClick = onAddExamples, enabled = editable) { Text(uiResources.getString(R.string.ui_add_fill_in_the_blank_templates)) }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)) {
                            TextButton(onClick = onShare, enabled = ready && prompts.isNotEmpty()) {
                                Text(if (prompts.size > PromptPackCodec.MAX_PROMPTS) uiResources.getString(R.string.ui_share_first, PromptPackCodec.MAX_PROMPTS) else uiResources.getString(R.string.ui_share_all))
                            }
                            TextButton(onClick = onImport, enabled = editable) { Text(uiResources.getString(R.string.ui_import_pack)) }
                        }
                    }
                }
                items(filtered, key = { it.id }, contentType = { "prompt" }) { prompt ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = { onInsert(prompt) },
                            enabled = ready,
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xxs)) {
                                Text(prompt.title, style = OrbitTheme.type.titleSmall)
                                Text(PromptLibrary.preview(prompt),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        IconButton(onClick = { deleteTarget = prompt }, enabled = editable) {
                            Icon(
                                imageVector = OrbitIcons.Delete,
                                contentDescription = uiResources.getString(R.string.ui_delete_prompt, prompt.title)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onSaveDraft, enabled = editable && canSaveDraft) {
                Text(uiResources.getString(R.string.ui_save_current_message))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(uiResources.getString(R.string.ui_close)) }
        }
    )
    deleteTarget?.let { target ->
        AlertDialog(onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.saved_prompts_delete_title)) },
            text = { Text(target.title) },
            confirmButton = { TextButton(onClick = { deleteTarget = null; onDelete(target) }, enabled = editable) {
                Text(stringResource(R.string.saved_prompts_delete))
            } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.saved_prompts_cancel)) } })
    }
}

@Composable
private fun readinessColor(readiness: ProviderReadiness) = when {
    readiness.textGeneration == VerificationState.PASS -> MaterialTheme.colorScheme.tertiary
    readiness.authenticated == VerificationState.FAIL || readiness.relayReachable == VerificationState.FAIL ->
        MaterialTheme.colorScheme.error
    !readiness.configured -> OrbitTheme.colors.warning
    else -> MaterialTheme.colorScheme.onSurfaceVariant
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
                        style = OrbitTheme.type.labelSmall, color = colors.text)
                }
            }
        }
        IconButton(modifier = Modifier.size(space.touch), onClick = { remove?.invoke() }, enabled = remove != null) {
            Icon(OrbitIcons.Close, uiResources.getString(R.string.ui_remove_46a5cb, label), Modifier.size(space.xl))
        }
    }
}

@Composable
internal fun AttachmentThumbnail(
    localUri: String,
    contentDescription: String,
    maxDimensionPx: Int,
    modifier: Modifier = Modifier
) {
    val uiResources = LocalResources.current
    val preview = rememberPhotoPreview(localUri, maxDimensionPx)
    val bitmap = preview?.bitmap
    val shape = OrbitTheme.shapes.thumb
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(shape)
        )
    } else {
        Box(
            modifier = modifier
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (preview == null) OrbitIcons.Image else OrbitIcons.EyeOff,
                contentDescription = if (preview == null) uiResources.getString(R.string.ui_loading_preview_for, contentDescription)
                    else uiResources.getString(R.string.ui_preview_unavailable_for, contentDescription),
                tint = OrbitTheme.colors.muted,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes <= 0L -> "unknown size"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
    else -> String.format(java.util.Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
}



/** What happens to staged photos beyond the service's per-message limit. */
internal fun stagedOverLimitText(total: Int, cap: Int, singles: Int, sheets: Int, dropped: Int): String {
    if (cap <= 0) return "This connection can't take photos."
    val grids = if (sheets == 1) "1 numbered grid" else "$sheets numbered grids"
    val lead = "$total photos. Each request fits up to $cap, so photos ${singles + 1} to " +
        "${total - dropped} will go in $grids."
    return if (dropped > 0) "$lead $dropped more won't fit. Remove some, or send them in another message." else lead
}
