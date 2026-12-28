package com.hydrogen.ai.desktop

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import com.hydrogen.ai.ui.ChatUiState
import com.hydrogen.ai.ui.ConversationDrawerContent
import com.hydrogen.ai.ui.DrawerView
import com.hydrogen.ai.ui.assertTextFits
import com.hydrogen.ai.ui.createNamedComposeRule
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ChatConflictLayoutTest(private val dark: Boolean, private val scale: Float) {
    @get:Rule(order = 0) val setup = object : ExternalResource() {
        override fun before() {
            RuntimeEnvironment.setQualifiers("en-rUS-w360dp-h724dp-" + (if (dark) "night" else "notnight") + "-xhdpi")
            RuntimeEnvironment.setFontScale(scale)
        }
    }

    @get:Rule(order = 1) val compose = createNamedComposeRule()

    @Test fun aCompetingEditGetsItsOwnLabeledDrawerRow() {
        val original = chatOf(said("u1", "Beans?"))
        val local = chatOf(said("u1", "Peas?"))
        val remote = chatOf(said("u1", "Corn?")).copy(title = "Balcony")
        val view = SyncedView(remote.id, remote.title, "e".repeat(32), ChatSyncRules.view(remote))
        val base = ChatLink(original.id, "d".repeat(32), ChatSyncRules.digest(original), original.title)
        val merged = ChatSyncRules.combine(local, view, 2L, base)
        var chats by mutableStateOf(listOf(ChatSyncRules.merge(local, view, 2L)))
        compose.setContent {
            HydrogenAITheme(darkTheme = dark) {
                ConversationDrawerContent(
                    ChatUiState(isLoading = false, conversations = chats), view = DrawerView.MAIN, backEnabled = true, onViewChange = {},
                    onNewChat = {}, onNewChatInProject = {}, onSelect = {}, onDelete = {}, onRename = { _, _ -> }, onTogglePin = {},
                    onArchive = { _, _ -> }, onMoveToProject = { _, _ -> }, onEditProject = {}, onNewProject = {}, onRetryProjects = {},
                    onOpenSettings = {}, synced = setOf(original.id)
                )
            }
        }
        val label = "Sync conflict · Phone copy"
        val drawer = compose.onNode(hasScrollToIndexAction())
        drawer.performScrollToNode(hasText(remote.title))
        compose.onNodeWithText(label).assertDoesNotExist()
        capture("before")
        compose.runOnIdle { chats = listOf(merged.current, checkNotNull(merged.conflict)) }
        drawer.performScrollToNode(hasText(label))
        val text = compose.onNodeWithText(label, useUnmergedTree = true)
        text.assertIsDisplayed()
        if (scale == 2f) text.assertTextFits()
        compose.onNodeWithText(local.title).assertIsDisplayed()
        capture("after")
    }

    private fun capture(stage: String) {
        val reports = File("../ci-results")
        if (!reports.isDirectory) return
        val folder = File(reports, "chat-conflicts").apply { mkdirs() }
        val view = (compose.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        compose.runOnIdle {
            val mode = if (dark) "dark" else "light"
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File(folder, "$stage-$mode-$scale.png").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
        }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0}, scale={1}")
        fun views(): List<Array<Any>> = buildList {
            for (dark in listOf(true, false)) for (scale in listOf(1f, 1.3f, 2f)) add(arrayOf(dark, scale))
        }
    }
}
