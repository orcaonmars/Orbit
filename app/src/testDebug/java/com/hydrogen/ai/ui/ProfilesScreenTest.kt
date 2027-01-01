package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.BuildConfig
import com.hydrogen.ai.data.FileChatDraftStore
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.InMemoryAppVersionStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.Profile
import com.hydrogen.ai.data.Profiles
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Adding and opening profiles on the real screens. Ending the app is replaced by a count. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h740dp-mdpi")
class ProfilesScreenTest {
    @get:Rule(order = 0) val folder = TemporaryFolder()
    @get:Rule(order = 1) val compose = createNamedComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private var restarts = 0
    /** What the next start would open, by name. */
    private val next get() = Profiles(app).run { list().first { it.id == chosen() }.name }

    private fun until(ready: () -> Boolean) = compose.waitUntil(15_000) {
        shadowOf(Looper.getMainLooper()).idle()
        ready()
    }

    private fun chat(steps: (ChatViewModel) -> Unit) {
        val model = ChatViewModel(
            FileConversationStore(folder.root),
            object : RelayConfigStore {
                override fun loadConfig() = RelayConfig()
                override fun saveConfig(config: RelayConfig) = Unit
            },
            InMemoryRelayCredentialStore(),
            object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("No service")
                override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit) = error("No service")
            },
            draftStore = FileChatDraftStore(folder.root),
            appVersionStore = InMemoryAppVersionStore(BuildConfig.VERSION_CODE)
        )
        try {
            compose.setContent {
                HydrogenAITheme(darkTheme = true) {
                    CompositionLocalProvider(
                        LocalRestart provides { restarts++ },
                        LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)
                    ) { ChatScreen(model) }
                }
            }
            until { !model.uiState.value.isLoading }
            compose.waitForIdle()
            steps(model)
        } finally {
            model.viewModelScope.cancel()
        }
    }

    private fun openMenu() {
        compose.onNodeWithContentDescription("Open conversations").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Profile and settings").performClick()
        compose.waitForIdle()
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun keep(name: String) {
        val out = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "profiles").apply { mkdirs() } } ?: return
        val view = (compose.onAllNodes(isRoot()).onLast().fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun twoTapsOpenAnotherProfileAndTheDraftIsSavedFirst() {
        Profiles(app).create("Work")
        chat { model ->
            model.updateDraft("half a thought")
            openMenu()
            keep("menu")
            compose.onNodeWithText("Profile: Main").assertIsSelected()
            compose.onNodeWithText("Profile: Work").performClick()
            until { restarts > 0 }
            assertEquals("Work", next)
            val saved = runBlocking { FileChatDraftStore(folder.root).load() }
            assertEquals("half a thought", saved.values.single().text)
        }
        assertEquals(1, restarts)
    }

    @Test fun oneProfileAddsNothingToTheMenu() = chat {
        openMenu()
        assertFalse(shown("Profile: Main"))
        compose.onNodeWithText("Memory").assertIsDisplayed()
    }

    @Test fun settingsAddsRenamesAndDeletesAProfile() = chat {
        openMenu()
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("Profiles").performScrollTo().performClick()
        compose.onNodeWithText("New profile").performScrollTo().performTextInput("Work")
        compose.onNodeWithText("Add profile").performScrollTo().performClick()
        until { shown("Work") && !shown("Open now, Work") && Profiles(app).list().size == 2 }
        until { compose.onAllNodes(hasText("Tap to open")).fetchSemanticsNodes().size == 1 }
        compose.onNodeWithText("Tap to open").assertIsNotSelected()
        compose.onNodeWithText("Open now").assertIsSelected()
        keep("window")

        compose.onNodeWithText("New profile").performScrollTo().performTextInput("work")
        compose.onNodeWithText("Add profile").performScrollTo().performClick()
        until { shown("Another profile already has this name.") }

        compose.onNodeWithContentDescription("Rename Work").performScrollTo().performClick()
        compose.onNodeWithText("Profile name").performScrollTo().performTextInput("Home ")
        compose.onNodeWithText("Save").performScrollTo().performClick()
        until { Profiles(app).list().last().name.contains("Home") && !shown("Profile name") }

        val name = Profiles(app).list().last().name
        compose.onNodeWithContentDescription("Delete $name").performScrollTo().performClick()
        compose.onNodeWithText("Delete $name?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(2, Profiles(app).list().size)
        assertEquals(0, restarts)
    }

    private fun switcher(busy: Boolean, saved: Boolean) = ProfileSwitcher(Profiles(app), CoroutineScope(Dispatchers.Main),
        { busy }, { saved }, { restarts++ })

    @Test fun runningWorkIsOnlyStoppedAfterAYes() {
        val work = Profiles(app).create("Work")
        val switcher = switcher(busy = true, saved = true)
        switcher.open(work)
        assertEquals(work, switcher.asking)
        assertEquals(0, restarts)
        switcher.open(work, agreed = true)
        until { restarts == 1 }
        assertEquals("Work", next)
    }

    @Test fun aProfileThatCouldNotBeSavedStaysOpen() {
        val work = Profiles(app).create("Work")
        val switcher = switcher(busy = false, saved = false)
        switcher.open(work)
        until { !switcher.working }
        assertEquals(com.hydrogen.ai.R.string.profile_problem_unsaved, switcher.problem)
        assertEquals("", next)
        assertEquals(0, restarts)
        // The open profile only closes the menu.
        switcher.open(Profile(Profiles.MAIN, ""))
        assertEquals(0, restarts)
    }
}
