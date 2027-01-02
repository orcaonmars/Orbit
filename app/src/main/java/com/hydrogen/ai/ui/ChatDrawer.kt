package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.theme.lightTick
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import com.hydrogen.ai.ui.components.OrbitNoticesOver
import com.hydrogen.ai.ui.components.OrbitTextField
import android.content.res.Resources
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.R
import com.hydrogen.ai.model.AdaptiveLayout
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationListTools
import com.hydrogen.ai.model.Project
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitDialogAction
import com.hydrogen.ai.ui.components.OrbitEmptyState
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.File
import java.text.BreakIterator
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.launch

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
    /** Set once the start screen no longer offers to pair a PC. */
    onOpenDesktop: (() -> Unit)? = null,
    /** The chats kept the same on a paired PC, or null while sync is off. */
    synced: Set<String>? = null,
    onSync: (String, Boolean) -> Unit = { _, _ -> }
) {
    val haptics = LocalHapticFeedback.current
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
    // A deleted project (or one gone since the view was saved) falls back to all chats.
    val page = view.takeIf { v -> v == DrawerView.ARCHIVED || projects.any { DrawerView.project(it.id) == v } } ?: DrawerView.MAIN
    LaunchedEffect(view, page) { if (view != page) onViewChange(page) }
    // Back inside the archive or a project returns to all chats before it closes the drawer.
    BackHandler(enabled = backEnabled && page != DrawerView.MAIN) { onViewChange(DrawerView.MAIN) }

    renameTarget?.let { target ->
        OrbitDialog(
            title = uiResources.getString(R.string.ui_rename_conversation),
            onDismiss = { renameTarget = null },
            confirm = OrbitDialogAction(uiResources.getString(R.string.reply_code_save), enabled = ConversationListTools.normalizeTitle(renameText) != null) {
                onRename(target.id, renameText)
                renameTarget = null
            },
            dismiss = OrbitDialogAction(uiResources.getString(R.string.saved_prompts_cancel)) { renameTarget = null }
        ) {
            OrbitTextField(
                value = renameText,
                onValueChange = { renameText = it.take(ConversationListTools.MAX_TITLE_LENGTH) },
                singleLine = true,
                label = uiResources.getString(R.string.ui_title)
            )
        }
    }

    deleteTarget?.let { target ->
        OrbitDialog(
            title = uiResources.getString(R.string.ui_delete_conversation),
            onDismiss = { deleteTarget = null },
            confirm = OrbitDialogAction(uiResources.getString(R.string.saved_prompts_delete), destructive = true) {
                onDelete(target.id)
                deleteTarget = null
            },
            dismiss = OrbitDialogAction(uiResources.getString(R.string.saved_prompts_cancel)) { deleteTarget = null }
        ) {
            Text(uiResources.getString(R.string.ui_and_its_messages_will_be_removed_from_this_device, target.title, target.messages.size))
        }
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
        OrbitDialog(
            title = uiResources.getString(R.string.ui_move_to_project),
            onDismiss = { moveTarget = null },
            dismiss = OrbitDialogAction(uiResources.getString(R.string.saved_prompts_cancel)) { moveTarget = null }
        ) {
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
    }

    val drawerMotion = OrbitTheme.motion
    val slide = with(LocalDensity.current) { OrbitTheme.space.l.roundToPx() }
    val scope = rememberCoroutineScope()

    ChatListSheet(permanent = permanent) {
        // Going into a project or the archive moves forward, and Back moves the other way.
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                val way = if (targetState == DrawerView.MAIN) -slide else slide
                (slideInHorizontally(drawerMotion.panel()) { way } + fadeIn(drawerMotion.panel()))
                    .togetherWith(slideOutHorizontally(drawerMotion.panel()) { -way } + fadeOut(drawerMotion.tap()))
            },
            modifier = Modifier.fillMaxWidth().weight(1f),
            label = "drawer-page"
        ) { shown ->
            Column(Modifier.fillMaxSize().leaving(shown != page)) {
                val openProject = DrawerView.projectId(shown)?.let { id -> projects.firstOrNull { it.id == id } }
                val openProjectId = openProject?.id
                val inArchive = shown == DrawerView.ARCHIVED
                val inMain = !inArchive && openProject == null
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
                val sections: List<Pair<String, List<Conversation>>> = remember(chats, searching, inArchive, uiResources) {
                    when {
                        searching -> if (chats.isEmpty()) emptyList() else listOf(uiResources.getString(R.string.drawer_chats_found, chats.size) to chats)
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
                val listState = rememberLazyListState()
                // Each list starts at its top.
                LaunchedEffect(query) { listState.scrollToItem(0) }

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
                                    modifier = Modifier.size(OrbitTheme.icon.m)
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
                                        Icon(OrbitIcons.Close, contentDescription = uiResources.getString(R.string.ui_clear_search), modifier = Modifier.size(OrbitTheme.icon.m))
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
                            Column(Modifier.animateItem(fadeInSpec = null, placementSpec = drawerMotion.enter(), fadeOutSpec = null)) {
                                DrawerSectionTitle(uiResources.getString(R.string.ui_projects))
                                if (mainList && projects.isEmpty() && state.panelProblems[SavedPanel.PROJECTS] == null) Text(
                                    uiResources.getString(R.string.ui_projects_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = OrbitTheme.space.xxl, vertical = OrbitTheme.space.xs)
                                )
                            }
                        }
                        items(shownProjects, key = { "project-${it.id}" }, contentType = { "nav" }) { project ->
                            val count = projectChatCounts[project.id] ?: 0
                            DrawerNavRow(
                                icon = OrbitIcons.Folder,
                                label = project.name,
                                trailing = if (count > 0) count.toString() else null,
                                onClick = { haptics.lightTick(); onViewChange(DrawerView.project(project.id)) },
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
                                    haptics.lightTick()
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
                                onClick = { haptics.lightTick(); onViewChange(DrawerView.ARCHIVED) },
                                modifier = Modifier
                                    .animateItem(fadeInSpec = null, placementSpec = drawerMotion.enter(), fadeOutSpec = null)
                                    .padding(top = OrbitTheme.space.s)
                            )
                        }
                    }
                }
                if (inMain) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    if (onOpenDesktop != null) DrawerNavRow(
                        icon = OrbitIcons.Computer,
                        label = uiResources.getString(R.string.studio_settings_desktop),
                        onClick = onOpenDesktop,
                        modifier = Modifier.padding(horizontal = OrbitTheme.space.s).padding(top = OrbitTheme.space.xs)
                    )
                    DrawerSettingsFooter(state.personal.name, onOpenSettings, profileMenu, openProfile)
                }
            }
        }
    }
}

/** One entry in the sidebar's profile menu. */
internal data class DrawerMenuAction(val label: String, val icon: ImageVector, val onClick: () -> Unit, val selected: Boolean = false)

/** Up to two initials from the name in Settings, Personal. Blank when no name is set. */
internal fun profileInitials(name: String): String {
    if (name.isBlank()) return ""
    val letters = BreakIterator.getCharacterInstance(Locale.ROOT)
    return name.trim().split(Regex("[\\s\\p{Z}]+")).take(2).joinToString("") { word ->
        letters.setText(word)
        val first = word.codePointAt(0)
        // Uppercase one code point and keep any marks that belong to the same letter.
        String(Character.toChars(Character.toUpperCase(first))) + word.substring(Character.charCount(first), letters.next())
    }
}

/**
 * The footer is a local profile, not a simulated signed-in account. Tapping it opens a short menu of the places people
 * look for from here (personalization, memory, appearance, models) with Settings last; with no menu it opens Settings.
 */
@Composable
private fun DrawerSettingsFooter(name: String, onClick: () -> Unit, menu: List<DrawerMenuAction> = emptyList(), openProfile: String? = null) {
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    val title = name.trim().ifBlank { stringResource(com.hydrogen.ai.R.string.studio_profile_and_settings) }
    val initials = remember(name) { profileInitials(name) }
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
                        Text(initials, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                            color = colors.text)
                    } else {
                        Icon(OrbitIcons.Person, contentDescription = null, tint = colors.muted, modifier = Modifier.size(OrbitTheme.icon.m))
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
                    contentDescription = null, tint = colors.muted, modifier = Modifier.size(OrbitTheme.icon.m)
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
            Icon(icon, contentDescription = null, modifier = Modifier.size(OrbitTheme.icon.m))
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
                text = project.instructions.ifBlank { uiResources.getString(R.string.project_no_instructions) },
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
                    modifier = Modifier.size(OrbitTheme.icon.s)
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
                modifier = Modifier.size(OrbitTheme.icon.m)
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
                        .size(OrbitTheme.icon.m)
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
    // TalkBack reaches the same actions and confirmation dialogs as the row menu.
    val pinLabel = if (conversation.pinned) uiResources.getString(R.string.ui_unpin) else uiResources.getString(R.string.ui_pin)
    val archiveLabel = if (conversation.archived) uiResources.getString(R.string.ui_unarchive) else uiResources.getString(R.string.ui_archive)
    val accessibilityActions = buildList {
        if (!conversation.archived) add(CustomAccessibilityAction(pinLabel) { onTogglePin(); true })
        add(CustomAccessibilityAction(uiResources.getString(R.string.ui_rename)) { onRename(); true })
        add(CustomAccessibilityAction(uiResources.getString(R.string.ui_move_to_project)) { onMove(); true })
        if (synced != null) {
            val label = uiResources.getString(if (synced) R.string.chat_sync_stop else R.string.chat_sync_start)
            add(CustomAccessibilityAction(label) { onSync(!synced); true })
        }
        add(CustomAccessibilityAction(archiveLabel) { onArchive(); true })
        add(CustomAccessibilityAction(uiResources.getString(R.string.saved_prompts_delete)) { onDelete(); true })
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
                if (conversation.syncConflict) {
                    Text(
                        text = uiResources.getString(R.string.chat_sync_conflict_copy),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = OrbitTheme.space.xxs)
                    )
                }
                contextLabel?.let { label ->
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall,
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
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = OrbitTheme.space.xxs)
                    )
                }
            }
            if (conversation.pinned) {
                PinIcon(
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
                        modifier = Modifier.size(OrbitTheme.icon.m)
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
                                Text(it, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (!conversation.archived) {
                        OrbitMenuItem(
                            text = { Text(pinLabel) },
                            leadingIcon = {
                                PinIcon(contentDescription = null)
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

/** The chat list beside the chat on wide windows, or as a slide-in drawer over it on phones. */
@Composable
internal fun ChatPanes(
    twoPane: Boolean,
    drawerState: DrawerState,
    openerFocus: FocusRequester,
    chatList: @Composable () -> Unit,
    chatPane: @Composable () -> Unit
) {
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
                if (hadOpenDrawer && keyboard && drawerHasFocus) openerFocus.requestFocus()
                hadOpenDrawer = false
            }
        }
        ModalNavigationDrawer(drawerState = drawerState, drawerContent = {
            Box(Modifier.focusRequester(drawerEntry).onFocusChanged { drawerHasFocus = it.hasFocus }.focusProperties {
                onEnter = { if (drawerState.isClosed && drawerState.targetValue == DrawerValue.Closed) cancelFocusChange() }
            }.focusGroup()) { OrbitNoticesOver(shown = drawerState.isOpen) { chatList() } }
        }) {
            Box(Modifier.focusProperties {
                onEnter = { if (modalOnTop) cancelFocusChange() }
            }.focusGroup().semantics { if (modalOnTop) hideFromAccessibility() }) { chatPane() }
        }
    }
}
