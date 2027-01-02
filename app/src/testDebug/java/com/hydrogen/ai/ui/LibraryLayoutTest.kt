package com.hydrogen.ai.ui

import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.FileProvider
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationMarkdownExporter
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.Project
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class LibraryLayoutTest {
    @get:Rule val compose = createNamedComposeRule()

    @Before fun newFolders() = forgetSharedFileRoots()

    private val project = Project("p", "Habitat notebook")
    private val message = ChatMessage("m", "turn", MessageRole.USER, "Where to find redwoods", 1L)
    private val chat = Conversation("one", "Winter field notes", 1L, 2L, projectId = project.id, messages = listOf(message))

    private fun drawer(
        state: ChatUiState,
        onMatch: (String, String) -> Unit = { _, _ -> },
        export: (String) -> Unit = {},
        move: (String, String?) -> Unit = { _, _ -> },
        retry: () -> Unit = {},
        delete: (String) -> Unit = {},
        synced: Set<String>? = null,
        sync: (String, Boolean) -> Unit = { _, _ -> }
    ) {
        compose.atLargeType {
            var view by remember { mutableStateOf(DrawerView.MAIN) }
            ConversationDrawerContent(
                state, view = view, backEnabled = true, onViewChange = { view = it },
                onNewChat = {}, onNewChatInProject = {}, onSelect = {},
                onDelete = delete, onRename = { _, _ -> }, onTogglePin = {}, onArchive = { _, _ -> },
                onMoveToProject = move, onEditProject = {}, onNewProject = {}, onRetryProjects = retry,
                onOpenSettings = {}, onSelectMatch = onMatch, onExportProject = export,
                synced = synced, onSync = sync
            )
        }
    }

    private fun await(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun archivedSearchResultKeepsItsProjectAndRoutesToTheMatchingPassage() {
        var opened: Pair<String, String>? = null
        drawer(ChatUiState(isLoading = false, projects = listOf(project), conversations = listOf(chat.copy(archived = true))),
            onMatch = { id, term -> opened = id to term })
        val input = compose.onNodeWithContentDescription("Search chats")
        input.performTextInput("missing")
        await("No matches")
        input.performTextReplacement("redwoods")
        await("Chats (1)")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(chat.title))
        compose.onNodeWithText(project.name + ", archived", useUnmergedTree = true).performScrollTo().assertTextFits()
        compose.onNodeWithText(message.content, useUnmergedTree = true).performScrollTo().assertTextFits()
        compose.onNodeWithText(chat.title).assertHasClickAction().performClick()
        compose.runOnIdle { assertEquals(chat.id to "redwoods", opened) }
    }

    @Test fun projectFromSearchOpensItsOwnExportAndBackReturnsToResults() {
        var exported: String? = null
        drawer(ChatUiState(isLoading = false, projects = listOf(project), conversations = listOf(chat)),
            export = { exported = it })
        compose.onNodeWithContentDescription("Search chats").performTextInput("habitat")
        await("Projects")
        compose.onNode(hasText(project.name) and hasClickAction() and hasText("1")).performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Export project chats"))
        compose.onNodeWithText("Export project chats", useUnmergedTree = true).performScrollTo().assertTextFits()
        compose.onNodeWithText("Export project chats").assertHasClickAction().performClick()
        compose.runOnIdle { assertEquals(project.id, exported) }
        compose.onNodeWithContentDescription("Back to all chats").performClick()
        await("Projects")
        compose.onNodeWithContentDescription("Clear search").performClick()
        compose.onNodeWithContentDescription("Clear search").assertDoesNotExist()
    }

    @Test fun drawerActionsOpenRenameAndAskBeforeDeleting() {
        val deleted = mutableListOf<String>()
        drawer(ChatUiState(isLoading = false, conversations = listOf(chat.copy(projectId = null))),
            delete = { deleted.add(it) })
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(chat.title))
        fun actions() = compose.onNodeWithText(chat.title).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        val initial = actions()
        assertFalse(initial.any { it.label == "Sync with PC" || it.label == "Stop syncing with PC" })
        compose.runOnIdle { assertTrue(initial.single { it.label == "Rename" }.action()) }
        compose.onNodeWithText("Rename conversation").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        val remove = actions().single { it.label == "Delete" }
        compose.runOnIdle { assertTrue(remove.action()) }
        compose.onNodeWithText("Delete conversation?").assertExists()
        compose.runOnIdle { assertTrue(deleted.isEmpty()) }
        compose.onNodeWithText("Delete").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf(chat.id), deleted) }
    }

    @Test fun drawerSyncActionsUseTheSelectedChatAndItsCurrentSetting() {
        val first = chat.copy(projectId = null)
        val second = first.copy(id = "two", title = "Summer notebook")
        val changes = mutableListOf<Pair<String, Boolean>>()
        drawer(ChatUiState(isLoading = false, conversations = listOf(first, second)),
            synced = setOf(first.id), sync = { id, on -> changes.add(id to on) })
        for ((row, label) in listOf(first to "Stop syncing with PC", second to "Sync with PC")) {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(row.title))
            val actions = compose.onNodeWithText(row.title).fetchSemanticsNode().config[SemanticsActions.CustomActions]
            compose.runOnIdle { assertTrue(actions.single { it.label == label }.action()) }
        }
        compose.runOnIdle { assertEquals(listOf(first.id to false, second.id to true), changes) }
    }

    @Config(qualifiers = "zh-rCN")
    @Test fun foundChatsAreCountedInChinese() {
        drawer(ChatUiState(isLoading = false, projects = listOf(project), conversations = listOf(chat)))
        compose.onNodeWithContentDescription("搜索对话").performTextInput("redwoods")
        await("对话（1）")
        compose.onNodeWithText("Chats (1)").assertDoesNotExist()
    }

    @Test fun anArchivedHitCanBeFiledFromItsAccessibilityAction() {
        val other = Project("next", "Spring collection")
        var destination: Pair<String, String?>? = null
        drawer(
            ChatUiState(isLoading = false, projects = listOf(project, other),
                conversations = listOf(chat.copy(archived = true))),
            move = { id, folder -> destination = id to folder }
        )
        compose.onNodeWithContentDescription("Search chats").performTextInput("redwoods")
        await("Chats (1)")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(chat.title))
        val actions = compose.onNodeWithText(chat.title).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        compose.runOnIdle { assertTrue(actions.single { it.label == "Move to project" }.action()) }
        compose.onNodeWithText(other.name).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(chat.id to other.id, destination) }
    }

    @Test fun moveRespectsUnavailableProjectStorageAndOffersRetryInstead() {
        var retried = false
        drawer(
            ChatUiState(isLoading = false, conversations = listOf(chat),
                panelProblems = mapOf(SavedPanel.PROJECTS to PanelProblem.UNREADABLE)),
            retry = { retried = true }
        )
        compose.onNodeWithContentDescription("Search chats").performTextInput("redwoods")
        await("Chats (1)")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(chat.title))
        val actions = compose.onNodeWithText(chat.title).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        compose.runOnIdle { assertTrue(actions.single { it.label == "Move to project" }.action()) }
        compose.onNodeWithText("New project").assertDoesNotExist()
        compose.onNodeWithText("Try again").performClick()
        compose.runOnIdle { assertTrue(retried) }
    }

    @Test fun menuExportsOnlyTheChosenChatThroughTheSystemPicker() {
        val output = ByteArrayOutputStream()
        val uri = Uri.parse("content://export-test/document")
        shadowOf(RuntimeEnvironment.getApplication().contentResolver).registerOutputStream(uri, output)
        val picker = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?
                ) {
                    assertTrue(contract is ActivityResultContracts.CreateDocument)
                    assertEquals("orbit-chat.md", input)
                    dispatchResult(requestCode, uri)
                }
            }
        }
        var closed = false
        compose.atLargeType {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                val docs = rememberChatDocuments(listOf(chat, chat.copy(id = "other", title = "Not selected")))
                Column(Modifier.fillMaxSize()) {
                    ChatDocumentMenuItems(chat, docs) { closed = true }
                }
            }
        }
        compose.onNodeWithText("Export chat as Markdown", useUnmergedTree = true).assertIsDisplayed().assertTextFits()
        compose.onNodeWithText("Export chat as Markdown").assertHasClickAction().performClick()
        // The IO completion posts through Android's main queue, separate from the Compose frame clock.
        val main = shadowOf(Looper.getMainLooper())
        compose.waitUntil(10_000) {
            main.idle()
            latestNotice() != null
        }
        assertEquals("Saved as Markdown.", latestNotice())
        assertTrue(closed)
        assertEquals(ConversationMarkdownExporter.exportAll(listOf(chat)), output.toString("UTF-8"))
        assertFalse(output.toString("UTF-8").contains("Not selected"))
    }

    @Test fun shareMenuOpensTheChooserWithOnlyTheSelectedConversation() {
        var chooser: Intent? = null
        compose.atLargeType {
            val base = LocalContext.current
            val receiver = remember(base) {
                object : ContextWrapper(base) {
                    override fun startActivity(intent: Intent) {
                        assertEquals(Looper.getMainLooper(), Looper.myLooper())
                        chooser = intent
                    }
                }
            }
            CompositionLocalProvider(LocalContext provides receiver) {
                val docs = rememberChatDocuments(listOf(chat, chat.copy(id = "other", title = "Not selected")))
                Column(Modifier.fillMaxSize()) { ChatDocumentMenuItems(chat, docs) {} }
            }
        }
        compose.onNodeWithText("Share chat", useUnmergedTree = true).assertIsDisplayed().assertTextFits()
        compose.onNodeWithText("Share chat").assertHasClickAction().performClick()
        val main = shadowOf(Looper.getMainLooper())
        compose.waitUntil(10_000) {
            main.idle()
            chooser != null
        }
        assertEquals(Intent.ACTION_CHOOSER, chooser?.action)
        val send = requireNotNull(chooser?.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals(ConversationMarkdownExporter.export(chat), send.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Config(shadows = [SharedFilePaths::class])
    @Test fun shortShareIsTextAndLargeShareGrantsOnlyOneReadOnlyDocument() {
        val context = RuntimeEnvironment.getApplication()
        assertFalse(isExternalDocument(Uri.parse("file:///unavailable"), context.packageName))
        val short = requireNotNull(ChatShare.prepare(context, chat))
        assertEquals(Intent.ACTION_SEND, short.action)
        assertEquals("text/plain", short.type)
        assertTrue(short.getStringExtra(Intent.EXTRA_TEXT).orEmpty().contains(message.content))
        assertNull(short.clipData)
        val large = chat.copy(messages = listOf(message.copy(content = "field notes ".repeat(4000))))
        val sent = requireNotNull(ChatShare.prepare(context, large))
        assertEquals("text/markdown", sent.type)
        assertNull(sent.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, sent.flags)
        assertEquals(1, sent.clipData?.itemCount)
        val uri = requireNotNull(sent.clipData?.getItemAt(0)?.uri)
        assertEquals(uri, sent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        assertEquals(context.packageName + ".fileprovider", uri.authority)
        assertFalse(isExternalDocument(uri, context.packageName))
        val folder = File(context.cacheDir, "documents/shared-chats")
        val path = File(folder, requireNotNull(uri.lastPathSegment))
        assertEquals(listOf("documents", "shared-chats", path.name), uri.pathSegments)
        assertThrows(IllegalArgumentException::class.java) {
            FileProvider.getUriForFile(context, context.packageName + ".fileprovider", File(context.cacheDir, "documents-other/notes.md"))
        }
        assertEquals(ConversationMarkdownExporter.export(large), path.readText())
        assertTrue(path.readText().contains(large.messages.single().content.trim()))
        assertNull(ChatShare.prepare(context, large.copy(temporary = true)))
        assertEquals(1, folder.listFiles()?.size)
        ChatShare.clearOld(context, path.lastModified() + 25L * 60 * 60 * 1000)
        assertFalse(path.exists())
    }
}
