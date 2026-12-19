package com.hydrogen.ai.ui



import com.hydrogen.ai.ui.components.OrbitTextField
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.foundation.layout.FlowRow
import com.hydrogen.ai.ui.theme.OrbitIcons
import android.content.ActivityNotFoundException
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.hydrogen.ai.R
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.data.DocumentImporter
import com.hydrogen.ai.data.TextReadResult
import com.hydrogen.ai.model.Project
import com.hydrogen.ai.model.ProjectFileContext
import com.hydrogen.ai.model.ProjectFileMove
import com.hydrogen.ai.model.ProjectImportBudget
import com.hydrogen.ai.model.Projects
import com.hydrogen.ai.ui.components.OrbitSectionHeader
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.text.NumberFormat
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

/** Decides which part of the project context a new chat will use. */
internal data class ProjectStartLine(val label: Int, val files: Int? = null) {
    fun text(resources: android.content.res.Resources): String =
        if (files == null) resources.getString(label) else resources.getString(label, files)

    companion object {
        fun from(project: Project): ProjectStartLine {
            val files = project.files.size
            val instructions = project.instructions.isNotBlank()
            return when {
                instructions && files == 1 -> ProjectStartLine(R.string.ui_orbit_uses_this_project_s_instructions_and_1_file)
                instructions && files > 1 -> ProjectStartLine(R.string.ui_orbit_uses_this_project_s_instructions_and_1_d, files)
                instructions -> ProjectStartLine(R.string.ui_orbit_uses_this_project_s_instructions)
                files == 1 -> ProjectStartLine(R.string.ui_orbit_uses_this_project_s_1_file)
                files > 1 -> ProjectStartLine(R.string.ui_orbit_uses_this_project_s_1_d_files, files)
                else -> ProjectStartLine(R.string.ui_add_instructions_or_files_to_this_project_to_shape)
            }
        }
    }
}

/**
 * A quiet pill above a project chat's messages naming its project, so it's clear which instructions and files are
 * in play. Tapping it opens the project.
 */
@Composable
fun ProjectChatBanner(name: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val uiResources = LocalResources.current
    val orbit = OrbitTheme.colors
    Box(modifier.fillMaxWidth().padding(horizontal = OrbitTheme.space.l, vertical = OrbitTheme.space.xs), contentAlignment = Alignment.Center) {
        Surface(
            onClick = onClick,
            shape = OrbitTheme.shapes.m,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, orbit.line),
            modifier = Modifier.heightIn(min = OrbitTheme.space.touch).semantics(mergeDescendants = true) {
                contentDescription = uiResources.getString(R.string.ui_project_open_project, name)
            }
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = OrbitTheme.space.s, end = OrbitTheme.space.m, top = OrbitTheme.space.xs, bottom = OrbitTheme.space.xs)
            ) {
                Icon(
                    OrbitIcons.Folder,
                    contentDescription = null,
                    tint = orbit.muted,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(OrbitTheme.space.s))
                Text(
                    name,
                    style = MaterialTheme.typography.labelMedium,
                    color = orbit.muted
                )
            }
        }
    }
}

/**
 * Create or edit a project: name, instructions and reference files. A new project is created with Create; after
 * that the sheet stays open on it so files can be added straight away. For a project that exists, files are added
 * and removed at once, and name and instructions are saved with Done or when the sheet is closed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectSheet(
    project: Project?,
    chatCount: Int,
    importer: DocumentImporter,
    onCreate: (name: String, instructions: String) -> Unit,
    onSave: (projectId: String, name: String, instructions: String) -> Unit,
    onAddFile: (projectId: String, name: String, text: String, truncated: Boolean) -> Boolean,
    onMoveFile: (projectId: String, fileId: String, move: ProjectFileMove) -> Unit,
    onRemoveFile: (projectId: String, fileId: String) -> Unit,
    onDelete: (projectId: String) -> Unit,
    onDismiss: () -> Unit
) {
    val uiResources = LocalResources.current
    val context = LocalContext.current
    val emptyFileProblem = stringResource(R.string.project_file_empty)
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    // Keyed on the id, so the fields fill in when a just-created project opens here.
    var name by rememberSaveable(project?.id) { mutableStateOf(project?.name.orEmpty()) }
    var instructions by rememberSaveable(project?.id) { mutableStateOf(project?.instructions.orEmpty()) }
    var reading by remember(project?.id) { mutableStateOf(false) }
    var importError by remember(project?.id) { mutableStateOf<String?>(null) }
    var pickerTargetId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDiscard by remember(project?.id) { mutableStateOf(false) }
    var confirmDelete by remember(project?.id) { mutableStateOf(false) }
    val nameOk = Projects.normalizeName(name) != null
    val changed = project != null &&
        (Projects.normalizeName(name) != project.name || Projects.cleanInstructions(instructions) != project.instructions)

    val saveAndClose: () -> Unit = {
        if (reading) {
            Toast.makeText(context, R.string.project_import_in_progress, Toast.LENGTH_SHORT).show()
        } else if ((project == null && (name.isNotBlank() || instructions.isNotBlank())) ||
            (project != null && changed && !nameOk)) {
            confirmDiscard = true
        } else {
            if (project != null && changed && nameOk) onSave(project.id, name, instructions)
            onDismiss()
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        val targetId = pickerTargetId
        pickerTargetId = null
        val target = project ?: return@rememberLauncherForActivityResult
        if (targetId != target.id || uris.isEmpty()) return@rememberLauncherForActivityResult
        reading = true
        importError = null
        scope.launch {
            val problems = mutableListOf<String>()
            val budget = ProjectImportBudget(target.files.size, Projects.MAX_FILES)
            val uniqueUris = uris.distinct()
            try {
                for (uri in uniqueUris) {
                    if (!budget.beginRead()) break
                    when (val r = importer.readText(context, uri)) {
                        is TextReadResult.Ok -> {
                            if (r.text.isBlank()) {
                                problems += emptyFileProblem
                            } else if (onAddFile(target.id, r.displayName, r.text, r.truncated)) {
                                budget.recordAdded()
                            } else {
                                problems += resources.getString(R.string.project_file_add_failed)
                            }
                        }
                        is TextReadResult.Failure -> problems += r.reason
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                problems += resources.getString(R.string.project_file_add_failed)
            } finally {
                reading = false
            }
            val unprocessed = uniqueUris.size - budget.attempted
            val summary = buildList {
                add(resources.getQuantityString(R.plurals.project_import_added, budget.added, budget.added))
                if (problems.isNotEmpty()) add(resources.getString(R.string.project_import_failed_count, problems.size, problems.first()))
                if (unprocessed > 0) {
                    add(resources.getString(
                        if (budget.full) R.string.project_import_full_count else R.string.project_import_unprocessed_count,
                        unprocessed
                    ))
                }
            }.joinToString("\n")
            importError = if (problems.isNotEmpty() || unprocessed > 0) summary else null
            Toast.makeText(context, summary, Toast.LENGTH_LONG).show()
        }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.project_discard_title)) },
            text = { Text(stringResource(R.string.project_discard_body)) },
            confirmButton = {
                TextButton(onClick = { confirmDiscard = false; onDismiss() }) {
                    Text(stringResource(R.string.project_discard))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.project_keep_editing)) }
            }
        )
    }

    if (confirmDelete && project != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(uiResources.getString(R.string.ui_delete_this_project)) },
            text = {
                Text(
                    if (chatCount > 0) {
                        "Its ${chatCount} chat${if (chatCount == 1) "" else "s"} move back to your chat list. " +
                            "Its instructions and files are deleted from this phone."
                    } else {
                        "Its instructions and files are deleted from this phone."
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete(project.id)
                }) { Text(uiResources.getString(R.string.saved_prompts_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(uiResources.getString(R.string.saved_prompts_cancel)) } }
        )
    }

    ModalBottomSheet(
        modifier = Modifier.orbitLift(),
        onDismissRequest = saveAndClose,
        sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { next ->
                if (next != SheetValue.Hidden) true
                else if (reading) false
                else if ((project == null && (name.isNotBlank() || instructions.isNotBlank())) ||
                    (project != null && changed && !nameOk)) {
                    confirmDiscard = true
                    false
                } else true
            }
        ),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = OrbitTheme.space.xl)
                .padding(bottom = OrbitTheme.space.xxl),
            verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)
        ) {
            Text(
                project?.name ?: uiResources.getString(R.string.ui_new_project),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                uiResources.getString(R.string.ui_chats_in_a_project_share_its_instructions_and_files),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val showNameError = !nameOk && (name.isNotEmpty() || project != null)
            OrbitTextField(
                value = name,
                onValueChange = { name = it.replace('\n', ' ').take(Projects.MAX_NAME) },
                label = uiResources.getString(R.string.ui_name),
                isError = showNameError,
                supportingText = uiResources.getString(R.string.ui_enter_a_project_name).takeIf { showNameError },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Next
                ),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = instructions,
                onValueChange = { instructions = it.take(Projects.MAX_INSTRUCTIONS) },
                label = { Text(uiResources.getString(R.string.ui_instructions)) },
                placeholder = { Text(uiResources.getString(R.string.ui_how_orbit_should_help_here_for_example_i_m)) },
                minLines = 3,
                maxLines = 10,
                supportingText = {
                    val numbers = remember { NumberFormat.getIntegerInstance() }
                    Text("${numbers.format(instructions.length)} / ${numbers.format(Projects.MAX_INSTRUCTIONS)}")
                },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth()
            )

            if (project != null) {
                ProjectFilesSection(
                    project = project,
                    reading = reading,
                    importError = importError,
                    onDismissError = { importError = null },
                    onAdd = {
                        if (!reading && project.files.size < Projects.MAX_FILES) {
                            importError = null
                            pickerTargetId = project.id
                            try {
                                picker.launch(arrayOf("*/*"))
                            } catch (_: ActivityNotFoundException) {
                                pickerTargetId = null
                                importError = uiResources.getString(R.string.ui_no_file_picker_is_available_on_this_phone)
                            }
                        }
                    },
                    onMove = { fileId, move -> onMoveFile(project.id, fileId, move) },
                    onRemove = { fileId -> onRemoveFile(project.id, fileId) }
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(top = OrbitTheme.space.xs),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)
            ) {
                if (project != null) {
                    TextButton(onClick = { confirmDelete = true }, enabled = !reading) {
                        Text(uiResources.getString(R.string.ui_delete_project), color = MaterialTheme.colorScheme.error)
                    }
                }
                if (project == null) {
                    Button(shape = com.hydrogen.ai.ui.OrbitButtonShape, onClick = { onCreate(name, instructions) }, enabled = nameOk) { Text(uiResources.getString(R.string.ui_create_project)) }
                } else {
                    Button(shape = com.hydrogen.ai.ui.OrbitButtonShape, onClick = saveAndClose, enabled = nameOk && !reading) { Text(uiResources.getString(R.string.studio_settings_done)) }
                }
            }
        }
    }
}

@Composable
private fun ProjectFilesSection(
    project: Project,
    reading: Boolean,
    importError: String?,
    onDismissError: () -> Unit,
    onAdd: () -> Unit,
    onMove: (String, ProjectFileMove) -> Unit,
    onRemove: (String) -> Unit
) {
    val uiResources = LocalResources.current
    val numbers = remember { NumberFormat.getIntegerInstance() }
    val orbit = OrbitTheme.colors
    FlowRow(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        OrbitSectionHeader(label = uiResources.getString(R.string.ui_files_1_d_2_d, project.files.size, Projects.MAX_FILES))
        if (!reading) {
            TextButton(
                onClick = onAdd,
                enabled = project.files.size < Projects.MAX_FILES,
                modifier = Modifier.heightIn(min = OrbitTheme.space.touch)
            ) {
                Icon(OrbitIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(OrbitTheme.space.xs))
                Text(uiResources.getString(R.string.ui_add_files))
            }
        }
    }
    if (reading) {
        Surface(
            shape = OrbitTheme.shapes.m,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, orbit.line),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = OrbitTheme.space.m, vertical = OrbitTheme.space.m)
            ) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(OrbitTheme.space.s))
                Text(
                    uiResources.getString(R.string.ui_reading_selected_files),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    if (importError != null) {
        Surface(
            shape = OrbitTheme.shapes.m,
            color = MaterialTheme.colorScheme.errorContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = OrbitTheme.space.m, top = OrbitTheme.space.s, bottom = OrbitTheme.space.s, end = OrbitTheme.space.xs)
            ) {
                Text(
                    importError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }
                )
                IconButton(onClick = onDismissError) {
                    Icon(
                        OrbitIcons.Close,
                        contentDescription = uiResources.getString(R.string.ui_dismiss_import_error),
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
    if (project.files.isEmpty()) {
        if (reading || importError != null) return
        Surface(
            shape = OrbitTheme.shapes.m,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, orbit.line),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                uiResources.getString(R.string.ui_add_notes_specs_or_reference_files_orbit_reads_their),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(OrbitTheme.space.l)
            )
        }
        return
    }
    val entries = remember(project.files) { Projects.fileContext(project) }
    val used = entries.sumOf { it.sentChars }
    val stored = entries.sumOf { it.storedChars }
    val budget = Projects.FILES_BUDGET_CHARS
    var previewId by rememberSaveable(project.id) { mutableStateOf<String?>(null) }
    val preview = entries.firstOrNull { it.file.id == previewId }
    if (preview != null) {
        ProjectFilePreview(preview, numbers, onDismiss = { previewId = null })
    }
    Text(
        if (entries.size > 1) uiResources.getString(R.string.ui_move_important_files_up_web_searches_skip_project_files)
        else uiResources.getString(R.string.ui_web_searches_skip_project_files),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    // A plain meter: a visible track, no gap and no end dot, so a nearly empty project reads as "nearly empty".
    LinearProgressIndicator(
        progress = { (used.toFloat() / budget).coerceIn(0f, 1f) },
        color = if (stored > used) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.outlineVariant,
        strokeCap = StrokeCap.Round,
        gapSize = 0.dp,
        drawStopIndicator = {},
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(OrbitTheme.shapes.pill)
    )
    Text(
        if (stored > used) {
            stringResource(R.string.project_context_partial, numbers.format(used), numbers.format(stored))
        } else {
            stringResource(R.string.project_context_full, numbers.format(used), numbers.format(budget))
        },
        style = MaterialTheme.typography.bodySmall,
        color = if (stored > used) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    )
    var movedId by remember(project.id) { mutableStateOf<String?>(null) }
    entries.forEachIndexed { index, entry ->
        val id = entry.file.id
        key(id) {
            ProjectFileRow(
                entry, numbers, index, entries.size, reading, movedId == id,
                onOpen = { previewId = id },
                onMove = { move ->
                    movedId = id
                    onMove(id, move)
                },
                onRemove = {
                    movedId = null
                    onRemove(id)
                }
            )
        }
    }
}

@Composable
private fun ProjectFileRow(
    entry: ProjectFileContext,
    numbers: NumberFormat,
    index: Int,
    count: Int,
    reading: Boolean,
    moved: Boolean,
    onOpen: () -> Unit,
    onMove: (ProjectFileMove) -> Unit,
    onRemove: () -> Unit
) {
    val uiResources = LocalResources.current
    val name = entry.file.name
    val position = "${index + 1} of $count"
    val controls = remember { BringIntoViewRequester() }
    LaunchedEffect(index) {
        if (moved) controls.bringIntoView()
    }
    Surface(
        shape = OrbitTheme.shapes.m,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, OrbitTheme.colors.line),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = OrbitTheme.space.row)
                    .clickable(role = Role.Button, onClickLabel = stringResource(R.string.project_open_file), onClick = onOpen)
                    .semantics { stateDescription = uiResources.getString(R.string.ui_file, position) }
                    .padding(OrbitTheme.space.m),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)
            ) {
                Icon(OrbitIcons.File, null, tint = OrbitTheme.colors.muted, modifier = Modifier.size(20.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        when {
                            entry.omitted -> stringResource(R.string.project_file_omitted)
                            entry.partial -> stringResource(R.string.project_file_context_count, numbers.format(entry.sentChars), numbers.format(entry.storedChars))
                            else -> stringResource(R.string.project_file_included, numbers.format(entry.sentChars))
                        },
                        Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().bringIntoViewRequester(controls)
                    .padding(start = OrbitTheme.space.m, end = OrbitTheme.space.xs, bottom = OrbitTheme.space.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    position,
                    Modifier.weight(1f).semantics { if (moved) liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val target = Modifier.size(OrbitTheme.space.touch)
                if (count > 1) {
                    IconButton({ onMove(ProjectFileMove.UP) }, target, enabled = !reading && index > 0) {
                        Icon(OrbitIcons.ChevronUp, uiResources.getString(R.string.ui_move_up_file, name, position))
                    }
                    IconButton({ onMove(ProjectFileMove.DOWN) }, target, enabled = !reading && index < count - 1) {
                        Icon(OrbitIcons.ChevronDown, uiResources.getString(R.string.ui_move_down_file, name, position))
                    }
                }
                IconButton(onClick = onRemove, modifier = target, enabled = !reading) {
                    Icon(OrbitIcons.Close, uiResources.getString(R.string.ui_remove_file, name, position), modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun ProjectFilePreview(preview: ProjectFileContext, numbers: NumberFormat, onDismiss: () -> Unit) {
    val uiResources = LocalResources.current
    // Bound each paragraph layout even for 60,000 lines at large font sizes.
    val included = remember(preview) { projectPreviewChunks(preview.includedText) }
    val excluded = remember(preview) { projectPreviewChunks(preview.file.text.drop(preview.sentChars)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            LazyColumn(Modifier.fillMaxWidth()) {
                item {
                    Text(preview.file.name, Modifier.fillMaxWidth().semantics { heading() }, style = OrbitTheme.type.titleMedium)
                    Text(
                        stringResource(R.string.project_file_context_count, numbers.format(preview.sentChars), numbers.format(preview.storedChars)),
                        Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (preview.file.truncated) {
                        Text(stringResource(R.string.project_file_import_truncated), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (included.isNotEmpty()) {
                    item { OrbitSectionHeader(label = uiResources.getString(R.string.ui_included_without_web_search)) }
                    items(included) { text -> SelectionContainer { Text(text, Modifier.fillMaxWidth()) } }
                }
                if (preview.partial || preview.omitted) {
                    item { OrbitSectionHeader(label = uiResources.getString(R.string.ui_text_left_out)) }
                    items(excluded) { text -> SelectionContainer { Text(text, Modifier.fillMaxWidth()) } }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(uiResources.getString(R.string.studio_settings_done)) } }
    )
}

internal fun projectPreviewChunks(text: String): List<String> = buildList {
    var start = 0
    while (start < text.length) {
        var end = minOf(start + 768, text.length)
        if (end < text.length) {
            val boundary = (end downTo end - 128).firstOrNull { text[it - 1].isWhitespace() }
            if (boundary != null) end = boundary
            else if (text[end - 1].isHighSurrogate()) end--
        }
        add(text.substring(start, end))
        start = end
    }
}
