package com.hydrogen.ai.desktop

import com.hydrogen.ai.ui.components.orbitChoice
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.activity.compose.LocalActivity
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import com.hydrogen.ai.model.AdaptiveLayout
import com.hydrogen.ai.ui.OrbitIndicator
import com.hydrogen.ai.ui.theme.OrbitIcons
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hydrogen.ai.ui.orbitArrival
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.theme.OrbitTheme
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal object DesktopEntry {
    const val enabled = true

    /** What was open when the screen turned. The next screen takes it, and leaving Orbit never sets it. */
    internal var turned: DeskResume? = null
    fun forget(context: Context) {
        DesktopAlertService.stop(context, clearNotices = true)
        DeskVault(context).forget()
        DeskFix.waiting = null
        DeskFix.offer(context, false)
    }

    /** Whether an Orbit Desktop pairing is saved. Used by the privacy page, which must not decrypt anything. */
    fun isPaired(context: Context): Boolean = DeskVault(context).hasPairing()

    /** Names the saved pairing without keeping its keys. Null when no PC is paired. */
    suspend fun pairingId(context: Context): String? = withContext(Dispatchers.IO) {
        DeskVault(context).load()?.use { it.alertPairingId() }
    }

    /** Runs while Orbit is on screen. Nothing connects until the owner turned sync on. */
    suspend fun syncChats(context: Context, sync: ChatSync) {
        val vault = DeskVault(context)
        sync.run({ pairingId(context) }) { events, use -> ChatSync.connect(vault, events, use) }
    }

    @Composable
    fun Panel(
        onClose: () -> Unit,
        alertToken: String? = null,
        onOpenPcFiles: (() -> Unit)? = null,
        onModelDraft: ((DeskModelDraft) -> Unit)? = null,
        chatSync: ChatSync? = null,
        chatTitle: (String) -> String? = { null }
    ) {
        val uiResources = LocalResources.current
        val context = LocalContext.current.applicationContext
        val scope = rememberCoroutineScope()
        val alert = remember(alertToken) { alertToken?.let(DesktopAlertNotifications(context)::lookup) }
        val controller = remember(alert) { DeskController(scope, DeskVault(context), initialAlert = alert) }
        val activity = LocalActivity.current
        val resume = remember(controller) { turned.takeIf { alert == null }.also { turned = null } }
        var resumed by remember(controller) { mutableStateOf(false) }
        val owner = LocalLifecycleOwner.current
        var active by remember { mutableStateOf(false) }
        var attemptedAlert by remember { mutableStateOf(false) }
        LaunchedEffect(active, controller.saved, controller.busy, alert) {
            if (alert != null && active && controller.saved != null && !controller.busy && !attemptedAlert) {
                attemptedAlert = true
                controller.connect()
            }
        }
        LaunchedEffect(active, controller.saved, controller.busy, resume) {
            if (resume != null && active && controller.saved != null && !controller.busy && !resumed) {
                resumed = true
                controller.resume(resume)
            }
        }
        // A shared screenshot waits here until a goal page has it. Connecting only reads.
        val fix = DeskFix.waiting.takeIf { alertToken == null }
        var tried by remember(controller) { mutableStateOf<DeskGoalPicture?>(null) }
        LaunchedEffect(active, controller.saved, controller.busy, fix) {
            if (fix != null && active && controller.saved != null && !controller.busy && tried !== fix) {
                tried = fix
                controller.openFix(fix, uiResources.getString(R.string.fleet_fix_goal)) { if (DeskFix.waiting === fix) DeskFix.waiting = null }
            }
        }
        val connected = controller.info
        val unpaired = !controller.busy && controller.saved == null && !controller.unreadable
        LaunchedEffect(connected, unpaired) {
            if (connected != null) DeskFix.offer(context, connected.fleetLeadPicture)
            else if (unpaired) DeskFix.offer(context, false)
        }
        DisposableEffect(owner, controller) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> {
                        active = true
                        controller.load()
                    }
                    Lifecycle.Event.ON_STOP -> {
                        active = false
                        tried = null
                        if (activity?.isChangingConfigurations == true) turned = controller.resumePoint()
                        controller.disconnect()
                    }
                    else -> Unit
                }
            }
            owner.lifecycle.addObserver(observer)
            onDispose {
                owner.lifecycle.removeObserver(observer)
                controller.disconnect()
            }
        }
        AskAfterPairing(controller)
        val shownTask = controller.task?.summary?.id
        val fleetShown = controller.showingFleet && shownTask == null
        DisposableEffect(active, shownTask, fleetShown) {
            DesktopAlertService.onScreen = { key ->
                active && if (key.area == AlertArea.PROJECT) key.id == shownTask else fleetShown
            }
            onDispose { DesktopAlertService.onScreen = { false } }
        }
        val close = { controller.disconnect(); DeskFix.waiting = null; onClose() }
        val task = controller.task
        // A turn can move the same task between the full screen and the detail pane.
        val reviews = task?.let { rememberDeskTaskReviews(it) }
        val info = controller.info
        val files = controller.filePage
        val back: () -> Unit = when {
            files != null -> ({ controller.closeFiles(files) })
            task != null && !controller.busy -> controller::backToTasks
            else -> close
        }
        Dialog(
            onDismissRequest = back,
            properties = DialogProperties(
                usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
                securePolicy = SecureFlagPolicy.SecureOn, dismissOnClickOutside = false
            )
        ) {
            val space = OrbitTheme.space
            val wide = info != null && files == null && isDeskWide()
            val widest = if (wide) Modifier.fillMaxWidth() else Modifier.widthIn(max = OrbitTheme.width.chat).fillMaxWidth()
            Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg) {
                Column(
                    Modifier.fillMaxSize().safeDrawingPadding().imePadding(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    DeskTopBar(controller, back, close, wide)
                    // A refresh must not push the entire task or pairing form down.
                    androidx.compose.foundation.layout.Box(widest.height(space.xs)) {
                        if (controller.busy && info != null) {
                            LinearProgressIndicator(Modifier.fillMaxWidth().semantics {
                                contentDescription = if (files != null) uiResources.getString(R.string.ui_checking_files) else uiResources.getString(R.string.ui_updating_desktop)
                            })
                        }
                    }
                    val page = when {
                        wide -> if (controller.showingFleet) "fleet" else "tasks"
                        task != null -> task.summary.id
                        files != null -> "shared-files"
                        info == null -> "pair"
                        controller.showingFleet -> "fleet"
                        else -> "tasks"
                    }
                    Column(widest.weight(1f).orbitArrival(page)) {
                        when {
                            info != null && controller.showingFleet -> DeskFleetPanel(controller, wide)
                            info != null && wide -> DeskProjects(controller, info, onOpenPcFiles, onModelDraft,
                                offerFileReview = alertToken == null, reviews = reviews)
                            task != null -> DeskTaskPanel(controller, task, reviews = reviews)
                            info != null && files != null -> DeskFilePanel(
                                info.name, files, controller.busy, back, { controller.rootFolders(files) },
                                controller::requestFile, controller::checkFile
                            )
                            info != null -> DeskTasks(controller, info, onOpenPcFiles, onModelDraft,
                                offerFileReview = alertToken == null)
                            else -> DeskPairPanel(
                                controller, active,
                                onOpenPcFiles = onOpenPcFiles,
                                onForget = { if (chatSync != null) scope.launch { runCatching { chatSync.clear() } } },
                                chatSync = chatSync?.let { sync -> { ChatSyncSection(sync, chatTitle) { pairingId(context) } } },
                                alertHint = when {
                                    fix != null && unpaired -> uiResources.getString(R.string.fleet_fix_pair)
                                    alertToken == null -> null
                                    alert == null -> "This alert expired. Open the task list to see the latest status."
                                    !controller.busy && controller.saved == null ->
                                        "This alert needs the PC it came from. Pair your desktop to see its current tasks."
                                    else -> null
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The title of the PC window, with Back on a task or a file page. */
@Composable
internal fun DeskTopBar(controller: DeskController, back: () -> Unit, close: () -> Unit, wide: Boolean = false) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    val task = controller.task
    val info = controller.info
    val files = controller.filePage
    Row(
        (if (wide) Modifier else Modifier.widthIn(max = OrbitTheme.width.chat)).fillMaxWidth()
            .padding(horizontal = space.xs, vertical = space.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // With the list beside it, a task has nothing to go back to.
        if ((task != null && !wide) || files != null) {
            IconButton(onClick = back, enabled = !controller.busy) {
                Icon(OrbitIcons.ArrowBack, if (files != null) uiResources.getString(R.string.ui_return_to_projects) else uiResources.getString(R.string.ui_all_desktop_tasks))
            }
        } else {
            Icon(OrbitIcons.Computer, null, Modifier.padding(space.m), tint = OrbitTheme.colors.accent)
        }
        Text(uiResources.getString(R.string.studio_settings_desktop), Modifier.weight(1f).semantics { heading() },
            style = OrbitTheme.type.titleMedium)
        if (info != null && files == null) IconButton(onClick = controller::refresh, enabled = !controller.busy) {
            Icon(OrbitIcons.Refresh, uiResources.getString(R.string.ui_refresh_desktop))
        }
        IconButton(onClick = close) { Icon(OrbitIcons.Close, uiResources.getString(R.string.ui_close_desktop)) }
    }
}

/** The same rule as for the chat list: wide enough for both, and tall enough for the keyboard. */
@Composable
internal fun isDeskWide(): Boolean {
    val window = LocalWindowInfo.current.containerDpSize
    return AdaptiveLayout.isTwoPane(window.width.value.toInt(), window.height.value.toInt(), LocalDensity.current.fontScale)
}

/** A list with what is chosen in it beside it, each scrolling on its own. */
@Composable
internal fun DeskPanes(list: @Composable () -> Unit, detail: @Composable () -> Unit) {
    Row(Modifier.fillMaxSize()) {
        Box(Modifier.width(AdaptiveLayout.CHAT_LIST_PANE_WIDTH_DP.dp).fillMaxHeight()) { list() }
        VerticalDivider(color = OrbitTheme.colors.line)
        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = OrbitTheme.width.chat).fillMaxSize()) { detail() }
        }
    }
}

/** One row of a list beside its detail. The chosen one is filled, and read out as chosen. */
@Composable
internal fun DeskPaneRow(selected: Boolean, enabled: Boolean, choose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val space = OrbitTheme.space
    Column(
        Modifier.fillMaxWidth().clip(OrbitTheme.shapes.m)
            .background(if (selected) OrbitTheme.colors.surface2 else Color.Transparent)
            .orbitChoice(selected, enabled = enabled, role = Role.Tab, onClick = choose)
            .heightIn(min = space.touch).padding(space.m),
        verticalArrangement = Arrangement.spacedBy(space.xs), content = content
    )
}

@Composable
internal fun DeskCard(highlight: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = OrbitTheme.shapes.xl, color = OrbitTheme.colors.surface,
        border = BorderStroke(1.dp, if (highlight) OrbitTheme.colors.warning else OrbitTheme.colors.line)) {
        Column(Modifier.padding(OrbitTheme.space.l), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s), content = content)
    }
}

@Composable
internal fun DeskHeading(text: String) {
    Text(text, Modifier.semantics { heading() }, style = OrbitTheme.type.titleMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
internal fun DeskHint(text: String) {
    Text(text, color = OrbitTheme.colors.muted, style = OrbitTheme.type.bodyMedium)
}

/** Keep changing content in the scrolling pane, not above it. This also leaves space for the keyboard. */
@Composable
internal fun DeskNavigation(controller: DeskController, tabs: Boolean = controller.task == null) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    val name = controller.info?.name ?: return
    Column(verticalArrangement = Arrangement.spacedBy(space.m)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(space.s)) {
            Icon(OrbitIcons.Lock, null, Modifier.size(space.l), tint = colors.positive)
            Text(uiResources.getString(R.string.ui_connected_to, name), style = OrbitTheme.type.bodySmall, color = colors.muted)
        }
        if (tabs) {
            Row(
                Modifier.fillMaxWidth().selectableGroup().background(colors.surface2, OrbitTheme.shapes.l)
                    .padding(space.xs),
                horizontalArrangement = Arrangement.spacedBy(space.xs)
            ) {
                listOf("Projects", "Fleet").forEachIndexed { index, label ->
                    val fleet = index == 1
                    val selected = controller.showingFleet == fleet
                    Box(
                        Modifier.weight(1f).clip(OrbitTheme.shapes.m)
                            .background(if (selected) colors.surface else Color.Transparent)
                            .orbitChoice(selected, enabled = !controller.busy, role = Role.Tab) { controller.showFleet(fleet) }
                            .heightIn(min = space.touch).padding(vertical = space.s),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(label, style = OrbitTheme.type.bodyMedium, textAlign = TextAlign.Center,
                            color = if (selected) colors.accent else colors.muted)
                    }
                }
            }
        }
        DeskConnectionNotice(controller.previousTaskNotListed, controller.problem,
            if (controller.busy) null else controller::refresh)
        if (tabs) DeskSettingsNotice(controller)
    }
}

@Composable
internal fun DeskConnectionNotice(previousTaskNotListed: Boolean, problem: String?, retry: (() -> Unit)? = null) {
    val resources = LocalResources.current
    val notice = listOfNotNull(
        if (previousTaskNotListed) resources.getString(R.string.ui_previous_desktop_task_not_listed) else null,
        problem?.let { deskProblemCopy(resources, it) }
    )
    if (notice.isNotEmpty()) DeskProblem(notice.joinToString(" "), retry)
}

@Composable
internal fun DeskProblem(message: String, retry: (() -> Unit)? = null) {
    val uiResources = LocalResources.current
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    Column(
        Modifier.fillMaxWidth().background(colors.surface2, OrbitTheme.shapes.m).padding(space.m),
        verticalArrangement = Arrangement.spacedBy(space.xs)
    ) {
        OrbitProblem(message)
        if (retry != null) TextButton(retry) { Text(uiResources.getString(R.string.ui_refresh_tasks)) }
    }
}

@Composable
internal fun DeskLoading(message: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = OrbitTheme.space.m)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)
    ) {
        OrbitIndicator(spinning = true, size = OrbitTheme.space.xxl)
        DeskHint(message)
    }
}

/** One visual anchor per page. The overline describes the current connection or step. */
@Composable
internal fun DeskIntro(
    icon: ImageVector, overline: String, title: String, detail: String,
    action: (@Composable () -> Unit)? = null
) {
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    Column(
        Modifier.fillMaxWidth().background(colors.accentSoft, OrbitTheme.shapes.xl).padding(space.xl),
        verticalArrangement = Arrangement.spacedBy(space.s)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(space.s)) {
            Icon(icon, null, Modifier.size(space.xl), tint = colors.accent)
            Text(overline, style = OrbitTheme.type.labelMedium, color = colors.text)
        }
        Text(title, Modifier.fillMaxWidth().semantics { heading() }, style = OrbitTheme.type.headlineSmall, color = colors.text)
        Text(detail, style = OrbitTheme.type.bodyMedium, color = colors.text)
        if (action != null) {
            Spacer(Modifier.height(space.xs))
            action()
        }
    }
}
