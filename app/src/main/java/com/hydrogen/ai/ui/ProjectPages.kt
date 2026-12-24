package com.hydrogen.ai.ui

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.hydrogen.ai.data.DocumentImporter
import com.hydrogen.ai.model.ConversationListTools

/** The chat list's view (all chats, archived, or a project) and the project sheet. */
internal class ProjectPages(view: MutableState<String>) {
    var view by view
    /** The project being edited: "" is a new one, else its id. */
    var sheet by mutableStateOf<String?>(null)
    /** A chat waiting to go into the project being created from "Move to project". */
    var moveChat by mutableStateOf<String?>(null)

    fun close() {
        sheet = null
        moveChat = null
    }
}

@Composable
internal fun rememberProjectPages(): ProjectPages {
    val view = rememberSaveable { mutableStateOf(DrawerView.MAIN) }
    return remember { ProjectPages(view) }
}

@Composable
internal fun ProjectSheetHost(projects: ProjectPages, viewModel: ChatViewModel, state: ChatUiState, documentImporter: DocumentImporter) {
    projects.sheet?.let { sheetId ->
        SavedPanelHost(
            SavedPanel.PROJECTS, state.panelProblems[SavedPanel.PROJECTS], viewModel::retryPanel,
            onClose = { projects.close() }
        ) {
            val project = state.projects.firstOrNull { it.id == sheetId }
            if (sheetId.isNotEmpty() && project == null) {
                // Its project was deleted (or a restore replaced it): nothing left to edit.
                LaunchedEffect(sheetId) { projects.sheet = null }
            } else {
                ProjectSheet(
                    project = project,
                    chatCount = project?.let { p -> ConversationListTools.inProject(state.conversations, p.id).size } ?: 0,
                    importer = documentImporter,
                    onCreate = { name, instructions ->
                        viewModel.createProject(name, instructions)?.let { id ->
                            projects.moveChat?.let { chatId -> viewModel.moveToProject(chatId, id) }
                            projects.moveChat = null
                            // Stay open on the new project so files can be added, and show it in the chat list.
                            projects.sheet = id
                            projects.view = DrawerView.project(id)
                        }
                    },
                    onSave = viewModel::updateProject,
                    onAddFile = viewModel::addProjectFile,
                    onMoveFile = viewModel::moveProjectFile,
                    onRemoveFile = viewModel::removeProjectFile,
                    onDelete = { id ->
                        viewModel.deleteProject(id)
                        projects.sheet = null
                        if (DrawerView.projectId(projects.view) == id) projects.view = DrawerView.MAIN
                    },
                    onDismiss = projects::close
                )
            }
        }
    }
}
