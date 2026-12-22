package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitTextField
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import com.hydrogen.ai.model.Project
import com.hydrogen.ai.model.ReplyPart
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.model.ModelDisplayName
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.SavedConnection
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class SettingsLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test fun deleteTextSaysWhatHappensAndFollowsTheCopyRules() {
        val resources = org.robolectric.RuntimeEnvironment.getApplication().resources
        val texts = listOf(
            deleteModelText(resources, "Gemma 3", inUse = false, replacement = null),
            deleteModelText(resources, "Gemma 3", inUse = true, replacement = "Qwen 2.5"),
            deleteModelText(resources, "Gemma 3", inUse = true, replacement = null),
            deleteProviderText(resources, "LM Studio, 10.0.2.2", count = 1, inUse = false, replacement = null),
            deleteProviderText(resources, "LM Studio, 10.0.2.2", count = 3, inUse = true, replacement = "Gemini 2.5 Flash"),
            deleteProviderText(resources, "LM Studio, 10.0.2.2", count = 3, inUse = true, replacement = null)
        )
        assertTrue(texts[0], texts[0].contains("chats and the saved key stay"))
        assertTrue(texts[1], texts[1].contains("switch to Qwen 2.5 first"))
        assertTrue(texts[2], texts[2].contains("Add another model first"))
        assertTrue(texts[3], texts[3].contains("its saved model and any API key saved for LM Studio, 10.0.2.2"))
        assertTrue(texts[4], texts[4].contains("its 3 saved models") && texts[4].endsWith("switch to Gemini 2.5 Flash first."))
        assertTrue(texts[5], texts[5].contains("Add a model from another provider first"))
        for (t in texts) {
            assertFalse(t, t.contains('—') || t.contains('–') || t.contains('!') || t.contains('·') || t.contains('&'))
        }
    }


    private fun fits(text: String) {
        compose.onNodeWithText(text, useUnmergedTree = true).performScrollTo().assertIsDisplayed().assertTextFits()
    }

    @Test fun emptySearchCanBeClearedAndDestinationsRemainReachable() {
        var opened = 0
        val query = mutableStateOf(TextFieldValue("unmatched"))
        compose.atLargeType {
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                StudioSettingsScreen(
                    query.value, { query.value = it }, onPersonal = {}, onMemory = {}, onModels = {},
                    onAppearance = {}, onPrivacy = {}, onDesktop = { opened++ },
                    onAbout = {}, onBackup = {}, onRestore = {}, onExportMarkdown = {}, onDismiss = {}
                )
            }
        }
        fits("No settings match that.")
        fits("Try a different word.")
        compose.onNodeWithContentDescription("Clear settings search").assertIsDisplayed().performClick()
        compose.onNodeWithText("PC file sharing").assertDoesNotExist()
        compose.runOnIdle { query.value = TextFieldValue("PC file sharing") }
        fits("Orbit Desktop")
        fits("PC pairing, tasks, PC files and local servers")
        compose.onNodeWithText("Orbit Desktop").performScrollTo().assertHasClickAction().performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test fun failedReadNeverShowsABlankEditorAndRetryAnnouncesItsProgress() {
        val issue = mutableStateOf<PanelProblem?>(PanelProblem.UNREADABLE)
        val panel = SavedPanel.MEMORY
        var retries = 0
        compose.atLargeType {
            SavedPanelHost(panel, issue.value, { retries++; issue.value = PanelProblem.READING }, {}) {
                androidx.compose.material3.Text("Saved notes", Modifier.fillMaxWidth())
            }
        }
        fits(panel.openError)
        fits("Your saved data hasn’t been changed. Try opening it again.")
        compose.onNodeWithText("Try again", useUnmergedTree = true).assertTextFits()
        compose.onNodeWithText("Close", useUnmergedTree = true).assertTextFits()
        compose.onNodeWithText("Saved notes").assertDoesNotExist()
        compose.onNodeWithText("Try again").assertIsDisplayed().performClick()
        fits(panel.status(PanelProblem.READING))
        compose.onNodeWithText(panel.status(PanelProblem.READING)).assert(SemanticsMatcher.expectValue(
            SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.onNodeWithText("Try again").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, retries); issue.value = null }
        compose.onNodeWithText("Saved notes").assertIsDisplayed().assertTextFits()
    }

    @Test fun formErrorsWrapAndAreAnnouncedWithoutChangingFocus() {
        val problem = "Enter a project name before adding files."
        compose.atLargeType {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(OrbitTheme.space.l)) {
                OrbitTextField(value = "", onValueChange = {}, label = "Project",
                    isError = true, supportingText = problem)
            }
        }
        fits(problem)
        compose.onNodeWithText(problem, useUnmergedTree = true).assert(SemanticsMatcher.expectValue(
            SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
    }

    @Test fun projectDrawerStillScrollsToItsChatsOnAShortWindow() {
        val project = Project(id = "field", name = "Summer collection of field notes and interviews",
            instructions = "Group observations by date and describe each habitat. ".repeat(24))
        val message = "Chats you start here use this project's instructions and files."
        var edit = ""
        compose.atLargeType {
            Column(Modifier.fillMaxWidth().height(320.dp)) {
                ConversationDrawerContent(
                    ChatUiState(isLoading = false, projects = listOf(project)),
                    view = DrawerView.project(project.id), backEnabled = false,
                    onViewChange = {}, onNewChat = {}, onNewChatInProject = {}, onSelect = {},
                    onDelete = {}, onRename = { _, _ -> }, onTogglePin = {}, onArchive = { _, _ -> },
                    onMoveToProject = { _, _ -> }, onEditProject = { edit = it },
                    onNewProject = {}, onRetryProjects = {}, onOpenSettings = {}
                )
            }
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(message))
        fits(message)
        compose.onNodeWithContentDescription("Edit project").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(project.id, edit) }
    }

    @Test fun projectBannerKeepsTheWholeProjectNameAndOneSpokenAction() {
        val name = "Summer collection of field notes and interviews"
        var opened = 0
        compose.atLargeType {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                ProjectChatBanner(name, { opened++ })
            }
        }
        fits(name)
        compose.onNodeWithContentDescription("Project $name. Open project")
            .assertHasClickAction().assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test fun longServiceNicknameAndModelIdWrapWithoutHidingOtherActions() {
        val model = SavedConnection(
            ProviderRoute.GEMINI_HYDROGEN_RELAY, "https://models.example.org",
            modelId = "mountain-collection-long-model-identifier", label = "Documentation and writing workspace",
            pinned = true
        )
        val caption = "Office workstation upstairs"
        var opened = 0
        compose.atLargeType {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(OrbitTheme.space.l)) {
                ModelRow(model, true, caption, { opened++ }, {}, {}, {}, {})
            }
        }
        fits(model.label)
        fits(ModelDisplayName.friendly(model.modelId) + ", " + caption)
        compose.onNodeWithContentDescription("Options for " + model.label)
            .performScrollTo().assertHasClickAction().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText(model.label).assertIsSelected().performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test fun aModelCanBeHiddenFromItsMenuAndHiddenOnesOpenAtLargeType() {
        val model = SavedConnection(ProviderRoute.GEMINI_HYDROGEN_RELAY, "https://models.example.org", "quiet-model",
            label = "Quiet model")
        var hides = 0
        var toggles = 0
        compose.atLargeType {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(OrbitTheme.space.l)) {
                ModelRow(model, false, null, {}, {}, {}, {}, { hides++ })
                ModelRow(model.copy(label = "Tucked away", hidden = true), false, "Office", {}, {}, {}, {}, {})
                HiddenModelsRow(2, false) { toggles++ }
            }
        }
        fits("Show 2 hidden models")
        compose.onNodeWithText("Office, Hidden", substring = true).assertExists()
        compose.onNodeWithText("Show 2 hidden models").performScrollTo().assertHasClickAction()
            .assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithContentDescription("Options for Quiet model").performScrollTo().performClick()
        compose.onNodeWithText("Hide from this list").performClick()
        compose.runOnIdle { assertEquals(1, toggles); assertEquals(1, hides) }
    }

    @Test fun modelPickerAnnouncesLoadingAndFailureThenRetriesOnce() {
        val message = "Couldn’t load models. Check your connection and try again."
        val catalog = mutableStateOf(ModelListUiState(isLoading = true))
        var requests = 0
        compose.atLargeType {
            CompareModelsDialog(catalog.value, emptySet(), { requests++ }, {}, {})
        }
        fits("Ask another model")
        fits("Loading models…")
        compose.onNodeWithText("Try again").assertDoesNotExist()
        compose.runOnIdle { catalog.value = ModelListUiState(message = message, failed = true) }
        fits(message)
        compose.onNodeWithText(message).assert(SemanticsMatcher.expectValue(
            SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.onNodeWithText("Try again").performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, requests) }
    }

    @Test fun documentTitlesWrapAndDoNotExposeActionsBeforeTheFileIsReady() {
        val title = "Research notes from the first three weeks of summer"
        compose.atLargeType {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(OrbitTheme.space.l)) {
                DocumentCard(ReplyPart.Document(title, "", complete = false), streaming = true)
            }
        }
        fits(title)
        fits("Writing the document…")
        compose.onNodeWithText("Writing the document…").assert(SemanticsMatcher.expectValue(
            SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.onNodeWithText("Open").assertDoesNotExist()
        compose.onNodeWithText("Share").assertDoesNotExist()
        compose.onNodeWithText("Save").assertDoesNotExist()
    }

    @Test fun switcherNeverOffersAnEmptyLibraryWhileLoadingOrAfterAFailedRead() {
        val loading = mutableStateOf(true)
        val problem = mutableStateOf<String?>(null)
        var retries = 0
        compose.atLargeType {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(OrbitTheme.space.l)) {
                SwitcherStatus(loading.value, problem.value, empty = true) { retries++ }
            }
        }
        fits("Opening saved models…")
        compose.onNodeWithText("No saved models").assertDoesNotExist()
        compose.runOnIdle { loading.value = false; problem.value = "Couldn’t open saved models." }
        fits("Couldn’t open saved models.")
        compose.onNodeWithText("No saved models").assertDoesNotExist()
        compose.onNodeWithText("Reload saved models").performScrollTo().assertHasClickAction().performClick()
        compose.runOnIdle { assertEquals(1, retries); problem.value = null }
        fits("No saved models")
    }
}
