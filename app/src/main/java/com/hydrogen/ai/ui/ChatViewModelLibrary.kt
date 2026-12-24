package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.UserMemoryState
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ErrorLog
import com.hydrogen.ai.model.Personal
import com.hydrogen.ai.model.PersonalProfile
import com.hydrogen.ai.model.Project
import com.hydrogen.ai.model.ProjectFile
import com.hydrogen.ai.model.ProjectFileMove
import com.hydrogen.ai.model.Projects
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.UserMemory
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Memory, personal details, the error log and projects: what the person saves on this phone besides chats.

/** Adds a note (newest first; past [UserMemory.MAX_ITEMS] the oldest drops). False when blank or a duplicate. */
fun ChatViewModel.addMemory(text: String): Boolean {
    if (_uiState.value.panelProblems[SavedPanel.MEMORY]?.read == true) return false
    val before = _uiState.value.memoryItems
    val after = UserMemory.add(before, text, UUID.randomUUID().toString(), clock())
    if (after == before) return false
    _uiState.update { it.copy(memoryItems = after) }
    savePanel(SavedPanel.MEMORY)
    return true
}

fun ChatViewModel.updateMemory(id: String, text: String): Boolean {
    val before = _uiState.value.memoryItems
    val after = UserMemory.update(before, id, text)
    if (after == before) return false
    _uiState.update { it.copy(memoryItems = after) }
    savePanel(SavedPanel.MEMORY)
    return true
}

fun ChatViewModel.setMemoryPinned(id: String, pinned: Boolean) {
    val before = _uiState.value.memoryItems
    val after = UserMemory.setPinned(before, id, pinned)
    if (after == before) return
    _uiState.update { it.copy(memoryItems = after) }
    savePanel(SavedPanel.MEMORY)
}

fun ChatViewModel.removeMemory(id: String) {
    _uiState.update { it.copy(memoryItems = UserMemory.remove(it.memoryItems, id)) }
    savePanel(SavedPanel.MEMORY)
}

fun ChatViewModel.clearMemory() {
    _uiState.update { it.copy(memoryItems = emptyList()) }
    savePanel(SavedPanel.MEMORY)
}

fun ChatViewModel.setMemoryEnabled(enabled: Boolean) {
    _uiState.update { it.copy(memoryEnabled = enabled) }
    savePanel(SavedPanel.MEMORY)
}

/** Settings → Personal → Save. Blank fields are simply left out of the system message. */
fun ChatViewModel.savePersonal(profile: PersonalProfile) {
    if (_uiState.value.panelProblems[SavedPanel.PERSONAL]?.read == true) return
    val cleaned = Personal.clean(profile)
    _uiState.update { if (it.personal == cleaned) it else it.copy(personal = cleaned, temporaryProfileGrant = null) }
    savePanel(SavedPanel.PERSONAL)
}

/** Settings → Error log → Clear. */
fun ChatViewModel.clearErrorLog() {
    _uiState.update { it.copy(errorLog = emptyList()) }
    savePanel(SavedPanel.DIAGNOSTICS)
}

/**
 * Adds a failure to the error log. A temporary chat leaves no trace, so its failures are skipped; a stopped reply
 * isn't a problem, so it is skipped too. Keys this phone knows are hidden again on top of the pattern redaction.
 */
internal fun ChatViewModel.recordError(error: ProviderError, config: RelayConfig, modelId: String, temporary: Boolean) {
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

internal fun ChatViewModel.panelLock(panel: SavedPanel): Mutex = when (panel) {
    SavedPanel.MEMORY -> memorySaveLock
    SavedPanel.PERSONAL -> personalSaveLock
    SavedPanel.PROJECTS -> projectSaveLock
    SavedPanel.DIAGNOSTICS -> errorLogLock
}

/** Apply only the requested fields after I/O: a retry must not roll back a live draft or a reply. */
internal suspend fun ChatViewModel.readPanel(panel: SavedPanel): (ChatUiState) -> ChatUiState {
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

fun ChatViewModel.retryPanel(panel: SavedPanel) {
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
private fun ChatViewModel.savePanel(panel: SavedPanel) {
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

/** Creates a project and returns its id, or null when the name is blank or there are already too many. */
fun ChatViewModel.createProject(name: String, instructions: String = ""): String? {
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
fun ChatViewModel.updateProject(projectId: String, name: String, instructions: String) {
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
fun ChatViewModel.addProjectFile(projectId: String, name: String, text: String, truncated: Boolean): Boolean {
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

fun ChatViewModel.moveProjectFile(projectId: String, fileId: String, move: ProjectFileMove) {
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

fun ChatViewModel.removeProjectFile(projectId: String, fileId: String) {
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
fun ChatViewModel.deleteProject(projectId: String) {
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
fun ChatViewModel.moveToProject(conversationId: String, projectId: String?) {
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
