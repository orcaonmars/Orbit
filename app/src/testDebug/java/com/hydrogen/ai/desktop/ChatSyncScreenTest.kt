package com.hydrogen.ai.desktop

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.ui.ChatUiState
import com.hydrogen.ai.ui.ConversationDrawerContent
import com.hydrogen.ai.ui.DrawerView
import com.hydrogen.ai.ui.assertTextFits
import com.hydrogen.ai.ui.atLargeType
import com.hydrogen.ai.ui.createNamedComposeRule
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The switch on the Desktop page and the choice in a chat's menu. ORBIT_CAPTURE_DIR keeps the pictures. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class ChatSyncScreenTest {
    @get:Rule val compose = createNamedComposeRule()

    private fun capture(name: String) {
        val folder = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "sync").apply { mkdirs() } } ?: return
        val view = (compose.onRoot().fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private var view by mutableStateOf(ChatSyncView())
    private var refused by mutableStateOf(emptyList<String>())
    private var failed by mutableStateOf(false)

    private fun card(dark: Boolean = false, large: Boolean = true, onSwitch: (Boolean) -> Unit = {}) {
        val content = @androidx.compose.runtime.Composable {
            HydrogenAITheme(darkTheme = dark) {
                androidx.compose.material3.Surface(color = com.hydrogen.ai.ui.theme.OrbitTheme.colors.bg) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) { ChatSyncCard(view, refused, failed, onSwitch) }
                }
            }
        }
        if (large) compose.atLargeType(content) else compose.setContent(content)
    }

    @Test fun theSwitchStartsOffAndSaysWhatTravels() {
        val asked = mutableListOf<Boolean>()
        card { asked += it }
        compose.onNodeWithText("Details").performScrollTo().performClick()
        compose.onNodeWithText("Only the messages travel", substring = true).performScrollTo().assertTextFits()
        compose.onNode(isToggleable()).performScrollTo().assertIsOff().performClick()
        compose.runOnIdle { assertEquals(listOf(true), asked); view = ChatSyncView(true, SyncState.CONNECTING) }
        compose.onNode(isToggleable()).assertIsOn()
        capture("large-type")
    }

    @Test fun everyStateIsNamed() {
        card(dark = true, large = false)
        fun says(state: SyncState, text: String, vararg chosen: String) {
            compose.runOnIdle { view = ChatSyncView(true, state, chosen.toSet(), refused.toSet()) }
            compose.onNodeWithText(text, substring = true).performScrollTo().assertIsDisplayed()
        }
        says(SyncState.CONNECTING, "Connecting to your PC")
        says(SyncState.ON, "No chats chosen yet")
        says(SyncState.ON, "1 chat stays the same", "a")
        says(SyncState.OFF_ON_PC, "turn on Sync the chats I choose", "a")
        says(SyncState.UPDATE_PC, "Update Pagoda on your PC", "a")
        says(SyncState.OFFLINE, "Can’t reach your PC", "a")
        refused = listOf("Winter field notes")
        says(SyncState.ON, "2 chats stay the same", "a", "b", "Winter field notes")
        says(SyncState.ON, "Not syncing: Winter field notes", "a", "b", "Winter field notes")
        capture("dark-refused")
        failed = true
        compose.onNodeWithText("Couldn’t save this choice", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h568dp-mdpi") fun chineseFits() {
        view = ChatSyncView(true, SyncState.ON, setOf("a"))
        card()
        compose.onNodeWithText("与这台电脑同步所选聊天").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("1 个聊天在两台设备上保持一致", substring = true).performScrollTo().assertTextFits()
        capture("chinese")
    }

    @Test fun theChatMenuOffersTheChoiceOnlyWhileSyncIsOn() {
        var synced by mutableStateOf<Set<String>?>(null)
        val asked = mutableListOf<Pair<String, Boolean>>()
        val chat = chatOf(said("u1", "Beans?")).copy(id = "garden")
        compose.setContent {
            HydrogenAITheme {
                ConversationDrawerContent(
                    ChatUiState(isLoading = false, conversations = listOf(chat)), view = DrawerView.MAIN, backEnabled = true, onViewChange = {},
                    onNewChat = {}, onNewChatInProject = {}, onSelect = {}, onDelete = {}, onRename = { _, _ -> }, onTogglePin = {},
                    onArchive = { _, _ -> }, onMoveToProject = { _, _ -> }, onEditProject = {}, onNewProject = {}, onRetryProjects = {},
                    onOpenSettings = {}, synced = synced, onSync = { id, on -> asked += id to on }
                )
            }
        }
        fun menu() {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(chat.title))
            compose.onNodeWithContentDescription("Options for", substring = true).performClick()
        }
        menu()
        compose.onNodeWithText("Rename").assertIsDisplayed()
        compose.onNodeWithText("Sync with PC").assertDoesNotExist()
        compose.runOnIdle { synced = emptySet() }
        compose.onNodeWithText("Sync with PC").performScrollTo().performClick()
        compose.runOnIdle { synced = setOf("garden") }
        menu()
        compose.onNodeWithText("Stop syncing with PC").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("garden" to true, "garden" to false), asked) }
    }
}
