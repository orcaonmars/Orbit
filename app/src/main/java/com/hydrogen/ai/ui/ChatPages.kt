package com.hydrogen.ai.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.platform.LocalDensity
import com.hydrogen.ai.ui.components.OrbitNotices
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydrogen.ai.R
import com.hydrogen.ai.backup.OnlineBackup
import com.hydrogen.ai.data.DeletionAttempts
import com.hydrogen.ai.data.LocalDataCleanup
import com.hydrogen.ai.data.PromptLibraryStore
import com.hydrogen.ai.desktop.ChatSync
import com.hydrogen.ai.desktop.DesktopEntry
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.PromptLibrary
import com.hydrogen.ai.schedule.ScheduledPrompts
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.theme.LocalAppearanceController
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Settings and the pages opened from it or from the chat list's menu. */
internal enum class ChatPage {
    PERSONAL, MEMORY, APPEARANCE, PRIVACY, ABOUT, LICENSES, WHATS_NEW, TOOLS, USAGE, SCHEDULE, ONLINE_BACKUP, BACKUPS
}

/** Which of those pages are open. Kept over a rotation, and when Android closes Orbit in the background. */
internal class ChatPages(
    settingsOpen: MutableState<Boolean>,
    query: MutableState<TextFieldValue>,
    open: MutableState<List<ChatPage>>,
    privacyFromAbout: MutableState<Boolean>
) {
    var settings by settingsOpen
    var query by query
    private var pages by open
    var privacyFromAbout by privacyFromAbout

    /** Something covers the chat. */
    val any get() = settings || pages.isNotEmpty()

    operator fun contains(page: ChatPage) = page in pages
    fun open(page: ChatPage) { if (page !in pages) pages = pages + page }
    fun close(page: ChatPage) { pages = pages - page }

    fun openSettings() {
        query = TextFieldValue()
        settings = true
    }

    fun closeSettings() {
        // The search stays while the page slides away; opening Settings again clears it.
        settings = false
    }

    fun closePrivacy() {
        close(ChatPage.PRIVACY)
        if (privacyFromAbout) open(ChatPage.ABOUT)
        privacyFromAbout = false
    }
}

@Composable
internal fun rememberChatPages(): ChatPages {
    val settings = rememberSaveable { mutableStateOf(false) }
    val query = rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    val open = rememberSaveable(
        stateSaver = listSaver<List<ChatPage>, String>({ pages -> pages.map { it.name } }, { names -> ChatPage.entries.filter { it.name in names } })
    ) { mutableStateOf(emptyList()) }
    val privacyFromAbout = rememberSaveable { mutableStateOf(false) }
    return remember { ChatPages(settings, query, open, privacyFromAbout) }
}

/**
 * Settings stays drawn under its child sheets (they are composed after it, so they stack on top), so a sheet
 * opened from Settings sits over Settings rather than over the chat, and closing it lands back there.
 */
@Composable
internal fun ChatPagesHost(
    pages: ChatPages,
    viewModel: ChatViewModel,
    state: ChatUiState,
    saved: SavedModels,
    profiles: ProfileSwitcher,
    chatSync: ChatSync,
    schedule: ScheduledPrompts?,
    copy: ProviderCopy,
    onImportHistory: () -> Unit,
    onExportMarkdown: () -> Unit,
    onModels: () -> Unit,
    onDesktop: () -> Unit
) {
    val context = LocalContext.current
    val appearance = LocalAppearanceController.current
    val toolServers = viewModel.toolServers
    val onlineBackup = (context.applicationContext as? com.hydrogen.ai.OrbitApp)?.onlineBackup
    val backupExporter = rememberBackupExporter(viewModel.backupExport)
    val restoreBackup = rememberBackupPicker(viewModel, copy)
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val motion = OrbitTheme.motion
    val slide = with(LocalDensity.current) { OrbitTheme.space.xxl.roundToPx() }
    AnimatedVisibility(
        visible = pages.settings && !state.whatsNew,
        enter = slideInHorizontally(motion.panel()) { slide } + fadeIn(motion.panel()),
        exit = slideOutHorizontally(motion.panel()) { slide } + fadeOut(motion.panel())
    ) {
        val leaving = transition.targetState == EnterExitState.PostExit
        Box(Modifier.leaving(leaving)) {
            StudioSettingsScreen(
                query = pages.query, onQueryChange = { pages.query = it },
                onProfiles = { profiles.managing = true },
                onTools = toolServers?.let { { pages.open(ChatPage.TOOLS) } },
                onPersonal = { pages.open(ChatPage.PERSONAL) },
                onMemory = { pages.open(ChatPage.MEMORY) },
                onModels = onModels,
                onBackups = { pages.open(ChatPage.BACKUPS) },
                onAppearance = if (appearance != null) ({ pages.open(ChatPage.APPEARANCE) }) else null,
                onPrivacy = { pages.privacyFromAbout = false; pages.open(ChatPage.PRIVACY) },
                onDesktop = onDesktop,
                onAbout = { pages.open(ChatPage.ABOUT) },
                onBackup = backupExporter,
                onOnlineBackup = onlineBackup?.let { { pages.open(ChatPage.ONLINE_BACKUP) } },
                onUsage = { pages.open(ChatPage.USAGE) },
                onSchedule = schedule?.let { { pages.open(ChatPage.SCHEDULE) } },
                onImportHistory = onImportHistory,
                onPasteChatCode = { viewModel.historyImport.pasted(clipboard.getText()?.text) },
                onRestore = restoreBackup,
                onExportMarkdown = onExportMarkdown,
                backEnabled = !leaving,
                onDismiss = pages::closeSettings
            )
        }
    }
    ProfileDialogs(profiles)
    if (ChatPage.TOOLS in pages && toolServers != null) ToolServersDialog(toolServers) { pages.close(ChatPage.TOOLS) }
    if (ChatPage.USAGE in pages) UsageDialog(state.conversations) { pages.close(ChatPage.USAGE) }
    if (ChatPage.SCHEDULE in pages && schedule != null) {
        ScheduledPromptsDialog(schedule, ChatConnectionPreference.capture(state.relayConfig)) { pages.close(ChatPage.SCHEDULE) }
    }
    if (ChatPage.ONLINE_BACKUP in pages && onlineBackup != null) OnlineBackupDialog(onlineBackup, viewModel::chatsForBackup, onOpened = { bytes ->
        // The restore preview is drawn under Settings' own pages, so this one makes room for it.
        pages.close(ChatPage.ONLINE_BACKUP)
        viewModel.importBackup({ bytes.inputStream() }) { message ->
            OrbitNotices.show(copy.restoreResult(message))
        }
    }) { pages.close(ChatPage.ONLINE_BACKUP) }
    if (ChatPage.APPEARANCE in pages && appearance != null) {
        AppearanceSheet(controller = appearance, onDismiss = { pages.close(ChatPage.APPEARANCE) })
    }
    if (ChatPage.BACKUPS in pages) {
        RelayOrderDialog(order = state.relayOrder, connections = saved.list,
            save = viewModel::setRelayOrder, close = { pages.close(ChatPage.BACKUPS) })
    }
    if (ChatPage.ABOUT in pages) {
        AboutSheet(
            onDismiss = { pages.close(ChatPage.ABOUT) },
            onWhatsNew = { pages.close(ChatPage.ABOUT); pages.open(ChatPage.WHATS_NEW) },
            onPrivacy = { pages.close(ChatPage.ABOUT); pages.privacyFromAbout = true; pages.open(ChatPage.PRIVACY) },
            onLicenses = { pages.close(ChatPage.ABOUT); pages.open(ChatPage.LICENSES) }
        )
    }
    if (ChatPage.LICENSES in pages) {
        val returnToAbout: () -> Unit = { pages.close(ChatPage.LICENSES); pages.open(ChatPage.ABOUT) }
        LicensesSheet(onDismiss = returnToAbout, onBack = returnToAbout)
    }
    if (ChatPage.WHATS_NEW in pages) {
        WhatsNewSheet(onDismiss = { pages.close(ChatPage.WHATS_NEW); pages.open(ChatPage.ABOUT) })
    }
    PrivacyPage(pages, viewModel, state, saved, chatSync, schedule, onlineBackup, otherProfiles = profiles.list.size > 1)
}

@Composable
private fun PrivacyPage(
    pages: ChatPages,
    viewModel: ChatViewModel,
    state: ChatUiState,
    saved: SavedModels,
    chatSync: ChatSync,
    schedule: ScheduledPrompts?,
    onlineBackup: OnlineBackup?,
    otherProfiles: Boolean
) {
    val context = LocalContext.current
    val uiResources = LocalResources.current
    val crashGuard = LocalChatCrashGuard.current
    val crashReports = com.hydrogen.ai.data.LocalCrashReports.current
    val toolServers = viewModel.toolServers
    val showPrivacy = ChatPage.PRIVACY in pages
    // The privacy page names the folder's use, also when Online backup was not opened since Orbit started.
    val backupFolder = onlineBackup?.state?.collectAsStateWithLifecycle()?.value?.address
    LaunchedEffect(showPrivacy) { if (showPrivacy) onlineBackup?.load() }
    val syncView by chatSync.view.collectAsStateWithLifecycle()
    val scheduleState = schedule?.state?.collectAsStateWithLifecycle()?.value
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
                com.hydrogen.ai.lecture.LectureRecording.cancelFor(context.filesDir)
                com.hydrogen.ai.lecture.LectureWork.cancelFor(context.filesDir)
                pages.close(ChatPage.PRIVACY)
                pages.closeSettings()
                pages.privacyFromAbout = false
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
                                LocalDataCleanup.deleteScreenFiles(context, saved::deleteFile)
                            }
                            attempts.run { com.hydrogen.ai.network.PhoneModelSpeedTest.discardLegacyNanoRate(context) }
                            attempts.run { crashGuard?.clear() }
                            attempts.run { crashReports?.allow(false) }
                            attempts.finish()
                        }
                    } finally {
                        saved.clear()
                    }
                })
            },
            otherProfiles = otherProfiles,
            onDismiss = pages::closePrivacy
        )
    }
    if (state.isDeletingLocalData) {
        OrbitDialog(
            title = uiResources.getString(R.string.ui_deleting_local_data),
            onDismiss = {},
            properties = androidx.compose.ui.window.DialogProperties(
                dismissOnBackPress = false, dismissOnClickOutside = false
            )
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OrbitIndicator(spinning = true, size = 24.dp)
                Spacer(Modifier.width(OrbitTheme.space.l))
                Text(uiResources.getString(R.string.ui_clearing_orbit_s_private_storage_keep_the_app_open))
            }
        }
    }
}

@Composable
internal fun PersonalPage(pages: ChatPages, viewModel: ChatViewModel, state: ChatUiState) {
    SavedPanelHost(
        SavedPanel.PERSONAL, state.panelProblems[SavedPanel.PERSONAL], viewModel::retryPanel,
        onClose = { pages.close(ChatPage.PERSONAL) }
    ) {
        PersonalSheet(
            profile = state.personal,
            onSave = { profile ->
                viewModel.savePersonal(profile)
                pages.close(ChatPage.PERSONAL)
            },
            onDismiss = { pages.close(ChatPage.PERSONAL) }
        )
    }
}

@Composable
internal fun MemoryPage(pages: ChatPages, viewModel: ChatViewModel, state: ChatUiState) {
    SavedPanelHost(
        SavedPanel.MEMORY, state.panelProblems[SavedPanel.MEMORY], viewModel::retryPanel,
        onClose = { pages.close(ChatPage.MEMORY) }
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
            onDismiss = { pages.close(ChatPage.MEMORY) }
        )
    }
}

@Composable
internal fun PcFilesPage(viewModel: ChatViewModel, state: ChatUiState, onInserted: () -> Unit, onDismiss: () -> Unit) {
    DisposableEffect(viewModel) { onDispose { viewModel.cancelCompanionConnection() } }
    CompanionPairingSheet(
        companionState = state.companion,
        onDismiss = onDismiss,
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
            if (viewModel.insertCompanionResultIntoDraft()) onInserted()
        }
    )
}
