package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonSize
import com.hydrogen.ai.ui.components.OrbitListRow
import com.hydrogen.ai.ui.components.OrbitNotices
import com.hydrogen.ai.ui.components.OrbitPanel
import com.hydrogen.ai.ui.components.OrbitPanelTitle
import android.content.res.Resources
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.R
import com.hydrogen.ai.data.CustomPersonaStore
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.CustomPersonaLibrary
import com.hydrogen.ai.model.ModelDisplayName
import com.hydrogen.ai.model.Persona
import com.hydrogen.ai.model.Personas
import com.hydrogen.ai.model.Project
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.RecentChats
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.LocalOrbitShapeTokens
import com.hydrogen.ai.ui.theme.LocalOrbitSpacing
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun personaDisplayName(resources: Resources, id: String, name: String): String = when (id) {
    "tutor" -> resources.getString(R.string.ui_tutor)
    "coder" -> resources.getString(R.string.ui_coder)
    "writer" -> resources.getString(R.string.ui_writer)
    "translator" -> resources.getString(R.string.ui_translator)
    "coach" -> resources.getString(R.string.ui_coach)
    "brainstorm" -> resources.getString(R.string.ui_brainstorm)
    else -> name
}

private class OnboardingRow(val title: Int, val detail: Int, val icon: ImageVector, val onClick: () -> Unit)

/** The other ways to start, as neutral rows in one card. Only the button above them has the accent. */
@Composable
private fun OnboardingRows(onOpenRouter: () -> Unit, onPc: (() -> Unit)?, onMore: () -> Unit, modifier: Modifier = Modifier) {
    val uiResources = LocalResources.current
    val orbit = OrbitTheme.colors
    val shape = LocalOrbitShapeTokens.current.l
    val rows = listOfNotNull(
        OnboardingRow(R.string.setup_openrouter, R.string.setup_openrouter_detail, OrbitIcons.Key, onOpenRouter),
        // A temporary chat can't move to the PC.
        onPc?.let { OnboardingRow(R.string.setup_pc, R.string.setup_pc_detail, OrbitIcons.Computer, it) },
        OnboardingRow(R.string.ui_more_providers, R.string.setup_more_detail, OrbitIcons.Cloud, onMore)
    )
    Column(
        modifier.clip(shape).background(orbit.surface).border(BorderStroke(1.dp, orbit.line), shape).semantics {
            isTraversalGroup = true
            collectionInfo = CollectionInfo(rowCount = rows.size, columnCount = 1)
        }
    ) {
        rows.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider(color = orbit.line, thickness = 1.dp)
            OrbitListRow(uiResources.getString(row.title), row.onClick, leadingIcon = row.icon, showChevron = true,
                subtitle = uiResources.getString(row.detail),
                modifier = Modifier.semantics { collectionItemInfo = CollectionItemInfo(index, 1, 0, 1) })
        }
    }
}

/** The three ways to use a model on the PC, in one sheet. */
@Composable
private fun PcModelSheet(onDesktop: () -> Unit, onLocalPreset: (ProviderPreset) -> Unit, onDismiss: () -> Unit) {
    val uiResources = LocalResources.current
    fun pick(open: () -> Unit) { onDismiss(); open() }
    OrbitPanel(onDismiss = onDismiss) {
        Column {
            OrbitPanelTitle(uiResources.getString(R.string.setup_pc), uiResources.getString(R.string.ui_close), onDismiss)
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = OrbitTheme.space.l)) {
                OrbitListRow("Pagoda Desktop", { pick(onDesktop) }, leadingIcon = OrbitIcons.Computer, showChevron = true,
                    subtitle = uiResources.getString(R.string.first_pc_desktop_hint))
                OrbitListRow("LM Studio", { pick { onLocalPreset(ProviderPreset.LM_STUDIO) } }, leadingIcon = OrbitIcons.Computer,
                    showChevron = true, subtitle = uiResources.getString(R.string.first_pc_lm_hint))
                OrbitListRow("Ollama", { pick { onLocalPreset(ProviderPreset.OLLAMA) } }, leadingIcon = OrbitIcons.Computer,
                    showChevron = true, subtitle = uiResources.getString(R.string.first_pc_ollama_hint))
            }
        }
    }
}

/** First questions for someone with no chats yet. A tap only fills the message box. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StarterChips(onUsePrompt: (String) -> Unit) {
    val uiResources = LocalResources.current
    val orbit = OrbitTheme.colors
    val spacing = LocalOrbitSpacing.current
    val shape = LocalOrbitShapeTokens.current.l
    FlowRow(Modifier.fillMaxWidth().padding(top = spacing.l), horizontalArrangement = Arrangement.spacedBy(spacing.s),
        verticalArrangement = Arrangement.spacedBy(spacing.s)) {
        for (prompt in listOf(R.string.starter_explain, R.string.starter_write, R.string.starter_plan).map(uiResources::getString)) {
            Row(Modifier.heightIn(min = spacing.touch).clip(shape).border(BorderStroke(1.dp, orbit.line), shape)
                .clickable(role = Role.Button) { onUsePrompt(prompt) }.padding(horizontal = spacing.m, vertical = spacing.s),
                verticalAlignment = Alignment.CenterVertically) {
                Text(prompt, style = MaterialTheme.typography.bodyMedium, color = orbit.text)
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
            // Once a model is set up the screen is for starting work, so the mark only sits above the title.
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
            Icon(icon, contentDescription = null, tint = orbit.muted, modifier = Modifier.size(OrbitTheme.icon.m))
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
    val shape = LocalOrbitShapeTokens.current.l
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = spacing.touch)
            .clip(shape)
            .drawBehind {
                drawOutline(
                    outline = shape.createOutline(size, layoutDirection, this),
                    color = orbit.line,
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
        Icon(OrbitIcons.Image, contentDescription = null, tint = orbit.muted, modifier = Modifier.size(OrbitTheme.icon.m))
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
    /** A temporary chat keeps its privacy label. */
    temporary: Boolean = false,
    /** A new chat in a project keeps its project label above the title. */
    project: Project? = null,
    /** The model that answers this chat. Its name is the title once a model is set up. */
    modelId: String = "",
    onPickPersona: ((Persona?) -> Unit)? = null,
    /** Saved chats to pick up again; the empty chat lists the newest two. */
    recentChats: List<Conversation> = emptyList(),
    onOpenChat: ((String) -> Unit)? = null,
    onPickImages: (() -> Unit)? = null,
    /** How many photos the chosen service gets in one request before Pagoda reads them in parts; 0 hides the line. */
    photosPerRequest: Int = 0,
    /** Set while this screen still offers to pair a PC. Hiding the row moves it to the chat list. */
    onHidePairing: (() -> Unit)? = null,
    onOpenPrivacy: (() -> Unit)? = null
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
                        OrbitNotices.show(uiResources.getString(R.string.ui_imported, imported.name))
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
                            OrbitNotices.show(if (editing == null) uiResources.getString(R.string.ui_created, shared.name) else uiResources.getString(R.string.ui_saved, shared.name))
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
                !configured -> null
                temporary -> uiResources.getString(R.string.ui_temporary_chat)
                else -> project?.name
            }
            EmptyChatTitle(
                title = when {
                    !configured -> uiResources.getString(R.string.ui_welcome_to_orbit)
                    else -> ModelDisplayName.friendly(modelId).ifBlank { "Pagoda" }
                },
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
                    // An ordinary chat goes straight from the title to what you can do.
                    else -> ""
                }
                if (subline.isNotEmpty()) Text(
                    text = subline,
                    style = MaterialTheme.typography.bodyLarge,
                    color = orbit.muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = spacing.s).widthIn(max = OrbitTheme.width.prose).fillMaxWidth()
                )
            }
            Spacer(Modifier.height(if (shortScreen) spacing.l else spacing.xxl))
            if (layout.showPromptCards) {
                // A whole stack of screenshots first, then the chats you were in, then what one request can carry.
                // Nothing here sends anything.
                Column(modifier = Modifier.widthIn(max = OrbitTheme.width.prose).fillMaxWidth()) {
                    if (onPickImages != null) PhotoDropRow(onPickImages)
                    if (recentChats.isEmpty()) StarterChips(onUsePrompt)
                    if (recentChats.isNotEmpty() && onOpenChat != null) {
                        Spacer(Modifier.height(spacing.xl))
                        Text(
                            text = uiResources.getString(R.string.start_recent),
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
                        loadingAssistants -> if (showAssistants) NoticeCard(NoticeKind.INFO, uiResources.getString(R.string.ui_loading_assistants))
                        assistantLoadFailed -> NoticeCard(
                            NoticeKind.ERROR, uiResources.getString(R.string.ui_couldn_t_open_your_saved_assistants_nothing_was_changed),
                            ChatNoticeAction(uiResources.getString(R.string.reply_try_again)) { assistantAttempt++ }
                        )
                        !showEditor && !showImport && savingAssistant -> NoticeCard(NoticeKind.INFO, uiResources.getString(R.string.ui_saving_assistants))
                        !showEditor && !showImport -> assistantSaveError?.let { NoticeCard(NoticeKind.ERROR, it) }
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
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Icon(
                            if (showAssistants) OrbitIcons.ChevronUp else OrbitIcons.ChevronDown,
                            contentDescription = null,
                            modifier = Modifier.size(OrbitTheme.icon.s)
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
                                Icon(OrbitIcons.Share, contentDescription = null, modifier = Modifier.size(OrbitTheme.icon.s))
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
                Column(Modifier.widthIn(max = OrbitTheme.width.prose).fillMaxWidth()) {
                    PhoneFirstRunEntry(onHosted = { question ->
                        if (question.isNotBlank()) onUsePrompt(question)
                        onOpenSettings()
                    }) {
                        OrbitButton(uiResources.getString(R.string.setup_gemini), onClick = { onSetupProvider(ProviderPreset.GOOGLE_GEMINI) },
                            modifier = Modifier.fillMaxWidth(), size = OrbitButtonSize.L)
                        Text(
                            text = uiResources.getString(R.string.setup_gemini_detail),
                            style = MaterialTheme.typography.bodySmall,
                            color = orbit.muted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = spacing.s, bottom = spacing.l).fillMaxWidth()
                        )
                    }
                    var showPc by rememberSaveable { mutableStateOf(false) }
                    FirstRouterSignIn(onPasteKey = { onSetupProvider(ProviderPreset.OPENROUTER) }) { signIn ->
                        OnboardingRows(onOpenRouter = signIn, onPc = { showPc = true }.takeUnless { temporary }, onMore = onOpenSettings)
                    }
                    if (showPc && !temporary) PcModelSheet(onOpenDesktop, onSetupProvider, onDismiss = { showPc = false })
                }
                if (onOpenPrivacy != null) {
                    TextButton(onClick = onOpenPrivacy, modifier = Modifier.heightIn(min = spacing.touch)) {
                        Text(uiResources.getString(R.string.studio_settings_privacy))
                    }
                }
                if (!temporary) {
                    var showExample by rememberSaveable { mutableStateOf(false) }
                    TextButton(
                        onClick = { showExample = true },
                        modifier = Modifier.heightIn(min = spacing.touch),
                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = orbit.muted)
                    ) {
                        Text(uiResources.getString(R.string.example_see), style = MaterialTheme.typography.labelMedium)
                    }
                    if (showExample) FirstRunExample(onTry = { showExample = false; onTryPhotos() }, onDismiss = { showExample = false })
                }
                Text(
                    text = uiResources.getString(R.string.ui_answers_can_be_wrong_double_check_anything_important),
                    style = MaterialTheme.typography.bodySmall,
                    color = orbit.muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = spacing.s).fillMaxWidth()
                )
            } else if (!temporary && onHidePairing != null) {
                Spacer(Modifier.height(spacing.m))
                Row(Modifier.widthIn(max = OrbitTheme.width.prose), verticalAlignment = Alignment.CenterVertically) {
                    EmptyRow(
                        icon = OrbitIcons.Computer,
                        title = uiResources.getString(R.string.ui_pair_orbit_desktop),
                        detail = uiResources.getString(R.string.ui_scan_the_code_in_orbit_desktop_on_your_pc),
                        onClick = onOpenDesktop,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onHidePairing, modifier = Modifier.size(spacing.touch)) {
                        Icon(OrbitIcons.Close, contentDescription = uiResources.getString(R.string.start_hide_pairing),
                            tint = orbit.muted, modifier = Modifier.size(OrbitTheme.icon.s))
                    }
                }
            }
        }
    }
}
