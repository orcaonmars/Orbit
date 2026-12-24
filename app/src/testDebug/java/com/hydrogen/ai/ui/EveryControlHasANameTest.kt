package com.hydrogen.ai.ui

import android.os.Looper
import androidx.activity.ComponentDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.R
import com.hydrogen.ai.data.DocumentImporter
import com.hydrogen.ai.data.FileChatDraftStore
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.LocalAttachmentStorage
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.data.RelayOrder
import com.hydrogen.ai.model.ErrorLogEntry
import com.hydrogen.ai.model.MemoryItem
import com.hydrogen.ai.model.PersonalProfile
import com.hydrogen.ai.model.Project
import com.hydrogen.ai.model.ProjectFile
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SavedConnection
import com.hydrogen.ai.model.SavedPrompt
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.voice.VoiceModeDialog
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** What the check itself accepts and refuses. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h875dp-mdpi")
class NamedControlsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun controlsWithoutANameFailAndTheMessageSaysWhereTheyAre() {
        compose.setContent {
            HydrogenAITheme(darkTheme = true) {
                Column {
                    Row {
                        Text("Gallery seven")
                        IconButton({}, Modifier.testTag("close")) { Icon(OrbitIcons.Close, null) }
                    }
                    Box(Modifier.size(48.dp).toggleable(true, role = Role.Switch) {})
                    Box(Modifier.size(48.dp).selectable(true, role = Role.RadioButton) {})
                    Box(Modifier.size(48.dp).clickable(onClickLabel = "Open") {}) { Text("×") }
                    OutlinedTextField("Typed words", {}, placeholder = { Text("Gone once typed") })
                    OutlinedTextField("Typed words", {}, supportingText = { Text("11 / 4000") })
                }
            }
        }
        val found = compose.unnamedControls()
        assertEquals(found.toString(), 6, found.size)
        for (part in listOf("Button with no name", "tag \"close\"", "near \"Gallery seven\"")) {
            assertTrue("$part missing from ${found.first()}", part in found.first())
        }
        val failure = runCatching { compose.assertEveryControlHasAName("Museum") }.exceptionOrNull()
        assertTrue(failure is AssertionError && "Museum: Button with no name" in failure.message.orEmpty())
    }

    @Test fun iconsBesideTextAndControlsHiddenOnPurposePass() {
        compose.setContent {
            HydrogenAITheme(darkTheme = true) {
                Column {
                    TextButton({}) { Icon(OrbitIcons.Copy, null); Text("Copy") }
                    IconButton({}) { Icon(OrbitIcons.Close, "Close") }
                    Box(Modifier.size(48.dp).clickable {}.semantics { contentDescription = "End" }) { Icon(OrbitIcons.Close, null) }
                    Box(Modifier.size(48.dp).semantics { hideFromAccessibility() }.clickable {})
                    OutlinedTextField("Typed words", {}, label = { Text("Title") })
                    Icon(OrbitIcons.Lock, null)
                }
            }
        }
        compose.assertEveryControlHasAName("Museum")
    }
}

/**
 * Opens the pages, sheets and menus other tests pass by, and fills in their fields. The rule checks
 * each state. Nothing leaves the test: the only service is the one below.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w320dp-h568dp-mdpi")
class EveryControlHasANameTest {
    @get:Rule(order = 0) val folder = TemporaryFolder()
    @get:Rule(order = 1) val compose = createNamedComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var model: ChatViewModel
    private val backend = object : ChatBackend {
        override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = RelayHealthResult.Reachable(true, "Ready")
        override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
            onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
            onStreamDelta(StreamDelta(textDelta = REPLY))
            return ChatDispatchResult.Success(REPLY, request.modelId, wasStreamed = true)
        }
    }

    private fun chat(steps: () -> Unit) {
        model = ChatViewModel(FileConversationStore(folder.root), object : RelayConfigStore {
            override fun loadConfig() = RelayConfig(baseUrl = "http://127.0.0.1:11434", modelId = "museum-demo")
            override fun saveConfig(config: RelayConfig) = Unit
        }, InMemoryRelayCredentialStore(), backend, draftStore = FileChatDraftStore(folder.root))
        try {
            compose.setContent { HydrogenAITheme(darkTheme = true) { ChatScreen(model) } }
            until("saved chats") { !model.uiState.value.isLoading }
            compose.runOnIdle { if (model.uiState.value.whatsNew) model.dismissWhatsNew() }
            steps()
        } finally {
            model.viewModelScope.cancel()
        }
    }

    private fun until(what: String, ready: () -> Boolean) = compose.waitUntil(what, 15_000) {
        shadowOf(Looper.getMainLooper()).idle()
        ready()
    }

    private fun shown(matcher: SemanticsMatcher) =
        until(matcher.description) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(label: Int, vararg args: Any) {
        val words = app.getString(label, *args)
        val target = (hasText(words) or hasContentDescription(words)) and hasClickAction()
        shown(target)
        val control = compose.onAllNodes(target).onLast()
        val parents = generateSequence(control.fetchSemanticsNode().parent) { it.parent }
        if (parents.any { SemanticsActions.ScrollBy in it.config }) control.performScrollTo()
        control.performClick()
        compose.waitForIdle()
    }

    /** Types into every field of the open dialog or sheet: a hint that only shows while a field is empty isn't a name. */
    private fun fill() {
        val field = hasSetTextAction() and isEnabled() and hasAnyAncestor(isDialog())
        shown(field)
        repeat(compose.onAllNodes(field).fetchSemanticsNodes().size) { compose.onAllNodes(field)[it].performTextReplacement("1") }
        compose.waitForIdle()
    }

    private fun back() {
        compose.runOnIdle { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun send() {
        compose.onNode(hasContentDescription("Message") and hasSetTextAction()).performTextInput(QUESTION)
        tap(R.string.ui_send_message)
        shown(hasText(REPLY))
        until("reply finished") { !model.uiState.value.isSending }
    }

    @Test fun aChatItsMenusAndItsInstructions() = chat {
        send()
        tap(R.string.ui_more_options)
        tap(R.string.ui_chat_instructions)
        fill()
        tap(R.string.saved_prompts_cancel)
        tap(R.string.ui_more_options)
        tap(R.string.ui_find_in_conversation)
        compose.onNode(hasText(app.getString(R.string.ui_find_in_chat)) and hasSetTextAction()).performTextInput("sundial")
        tap(R.string.ui_close_search)
        compose.onNode(SemanticsMatcher("switches the model") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == app.getString(R.string.ui_switch_model)
        }).performClick()
        shown(isDialog())
        back()
        tap(R.string.reply_more_actions)
    }

    @Test fun readingAloudAndASecondVersion() = chat {
        send()
        tap(R.string.reply_more_actions)
        tap(R.string.reply_read_aloud)
        tap(R.string.reply_play_pause)
        tap(R.string.reply_play_resume)
        tap(R.string.reply_play_stop)
        tap(R.string.reply_try_again)
        shown(hasContentDescription(app.getString(R.string.ui_previous_version)))
        until("second reply finished") { !model.uiState.value.isSending }
    }

    @Test fun theDrawerItsMenusAndANewProject() = chat {
        send()
        val title = requireNotNull(model.uiState.value.activeConversation).title
        tap(R.string.ui_open_conversations)
        tap(R.string.ui_options_for, title)
        tap(R.string.ui_rename)
        fill()
        tap(R.string.saved_prompts_cancel)
        compose.onNode(hasContentDescription(app.getString(R.string.ui_search_chats)) and hasSetTextAction()).performTextInput("sundial")
        compose.waitForIdle()
        compose.onNode(hasContentDescription(app.getString(R.string.ui_search_chats)) and hasSetTextAction()).performTextReplacement("")
        tap(R.string.ui_new_project)
        fill()
    }

    @Test fun assistantsAndTheirCodes() = chat {
        tap(R.string.ui_choose_an_assistant)
        tap(R.string.ui_create)
        fill()
        tap(R.string.ui_have_a_code_import_an_assistant)
        fill()
    }

    @Test fun attachmentsAndSavedPrompts() = chat {
        tap(R.string.ui_add_photos_files_or_voice_chat)
        tap(R.string.ui_saved_prompts)
        fill()
        tap(R.string.saved_prompts_clear_search)
        tap(R.string.ui_import_pack)
        fill()
    }

    @Test fun settingsAndEveryPageItOpens() {
        val pages = listOf(
            R.string.studio_settings_personal, R.string.studio_settings_memory, R.string.studio_settings_models,
            R.string.studio_settings_backups, R.string.studio_settings_desktop, R.string.studio_settings_privacy,
            R.string.studio_settings_about
        )
        chat {
            tap(R.string.ui_more_options)
            tap(R.string.studio_settings)
            for (page in pages) {
                tap(page)
                shown(isDialog())
                back()
                until("Back to settings from ${app.getString(page)}") {
                    compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty()
                }
            }
        }
    }

    @Test fun panelsWithSavedContent() {
        val models = listOf("small", "large").map {
            SavedConnection(ProviderPreset.OPENAI.route, ProviderPreset.OPENAI.defaultBaseUrl, "museum-$it", needsKey = true, pinned = true)
        }
        val notes = listOf(MemoryItem("1", "Likes sundials", 1, pinned = true), MemoryItem("2", "Prefers metric", 2))
        val panels = listOf<@Composable () -> Unit>(
            { PersonalSheet(PersonalProfile("Demo", "Guide", "Short answers"), {}, {}) },
            { MemorySheet(notes, true, {}, { true }, { _, _ -> true }, {}, { _, _ -> }, {}, {}) },
            {
                ProjectSheet(Project("p", "Museum", "Be brief", listOf(ProjectFile("f", "map.txt", "West wing"))), 1,
                    DocumentImporter(LocalAttachmentStorage(folder.root)), { _, _ -> }, { _, _, _ -> }, { _, _, _, _ -> true },
                    { _, _, _ -> }, { _, _ -> }, {}, {})
            },
            { CompareModelsDialog(ModelListUiState(modelIds = listOf("museum-small", "museum-large")), emptySet(), {}, {}, {}) },
            { PromptTemplateDialog(SavedPrompt("t", "Tour", "Tell me about {{room}}"), {}, {}) },
            {
                DiagnosticsSheet(listOf(ErrorLogEntry("e", 1, ProviderErrorCategory.NETWORK_TIMEOUT, message = "No answer.")), {}, {})
            },
            {
                ConnectionSwitcherSheet(RelayConfig(baseUrl = models[0].baseUrl, modelId = models[0].modelId), models, false, null,
                    {}, {}, {}, { _, _ -> }, { _, _ -> }, {}, {}, {}, {}, {})
            },
            { RelayOrderDialog(RelayOrder(enabled = true), models, {}, {}) },
            { VoiceModeDialog("Speech stays on this phone.", {}, {}) }
        )
        val open = mutableIntStateOf(0)
        compose.setContent { HydrogenAITheme(darkTheme = true) { key(open.intValue) { panels[open.intValue]() } } }
        for (index in panels.indices) {
            compose.runOnIdle { open.intValue = index }
            shown(isDialog())
            val field = hasSetTextAction() and isEnabled()
            if (compose.onAllNodes(field).fetchSemanticsNodes().isNotEmpty()) fill()
        }
    }

    private companion object {
        const val QUESTION = "What is in the west gallery?"
        const val REPLY = "The west gallery has the sundial."
    }
}
