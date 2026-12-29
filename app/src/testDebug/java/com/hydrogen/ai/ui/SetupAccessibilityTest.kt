package com.hydrogen.ai.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.model.AccentId
import com.hydrogen.ai.model.AppearancePrefs
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SavedConnection
import com.hydrogen.ai.model.ThemeMode
import com.hydrogen.ai.ui.theme.AppearanceController
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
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
class SetupAccessibilityTest {
    @get:Rule val compose = createNamedComposeRule()

    private val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
    private val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    private fun target(title: String, role: Role) = compose.onNode(
        hasText(title) and hasClickAction() and SemanticsMatcher.expectValue(SemanticsProperties.Role, role)
    ).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)

    @Test fun firstRunAnnouncesOnlyTheChoicesAvailableInOrder() {
        val temporary = mutableStateOf(false)
        compose.atLargeType {
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                EmptyChatPlaceholder(
                    configured = false, temporary = temporary.value,
                    onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {}, onUsePrompt = {}
                )
            }
        }
        compose.onNodeWithText("Welcome to Orbit").assert(heading)
        val pc = "A model on your PC"
        // The one filled button comes first, then the other ways as a list.
        target("Get a free Gemini key", Role.Button)
        val pcChoices = listOf(pc, "LM Studio on my PC", "Ollama on my PC")
        val all = listOf("Sign in with OpenRouter", "OpenRouter: free models") + pcChoices + "More providers"
        // A temporary chat has no PC row.
        for (choices in listOf(all, all - pcChoices.toSet())) {
            compose.runOnIdle { temporary.value = pc !in choices }
            val group = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.CollectionInfo))
                .fetchSemanticsNode().config
            assertEquals(choices.size, group[SemanticsProperties.CollectionInfo].rowCount)
            assertEquals(true, group[SemanticsProperties.IsTraversalGroup])
            choices.forEachIndexed { index, title ->
                val row = target(title, Role.Button).fetchSemanticsNode().config
                assertEquals(index, row[SemanticsProperties.CollectionItemInfo].rowIndex)
                assertEquals(2, row[SemanticsProperties.Text].size) // title and hint, one action
            }
        }
        pcChoices.forEach { compose.onNodeWithText(it).assertDoesNotExist() }
        compose.onNodeWithText("Use my PC").assertDoesNotExist()
    }

    @Config(qualifiers = "zh-rCN-w320dp-h568dp-mdpi")
    @Test fun firstRunChoicesFitInChinese() {
        compose.atLargeType {
            EmptyChatPlaceholder(configured = false, onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {}, onUsePrompt = {})
        }
        for (title in listOf("获取免费的 Gemini 密钥", "使用 OpenRouter 登录", "OpenRouter：免费模型", "电脑上的模型", "电脑上的 LM Studio", "电脑上的 Ollama", "更多服务商")) {
            target(title, Role.Button)
            compose.onNodeWithText(title, useUnmergedTree = true).assertTextFits()
        }
    }

    @Test fun theKeyStepFitsAndSaysWhatHappensToFreeChatsFirst() {
        val config = RelayConfig()
        compose.atLargeType {
            RelaySettingsSheet(
                relayConfig = config, hasToken = false, maskedTokenLabel = "", capabilities = config.capabilities(),
                readiness = ProviderReadiness(), isCheckingHealth = false, onDismiss = {},
                onSave = { _, _, _, _, _, _, _, _, _, _, _, _ -> }, onCheckHealth = {},
                initialPreset = ProviderPreset.GOOGLE_GEMINI, keyPageOnOpen = true
            )
        }
        val notice = compose.onNodeWithText("On the free tier, Google may use and review your messages", substring = true)
        val hint = "Copy your key on the page that opened. Then come back and tap Paste key."
        // In view on return, without scrolling.
        compose.onNodeWithText("Paste key").assertIsDisplayed()
        fun top(node: SemanticsNodeInteraction) = node.fetchSemanticsNode().positionInRoot.y
        assertTrue(top(notice) < top(compose.onNodeWithText("Paste key")))
        assertTrue(top(compose.onNodeWithText("Paste key")) < top(compose.onNodeWithText("Save and test")))
        notice.performScrollTo().assertTextFits()
        compose.onNodeWithText(hint).assert(polite).performScrollTo().assertTextFits()
        target("Paste key", Role.Button)
        target("Get a key from Google Gemini", Role.Button)
    }

    @Test fun aShortSettingsWindowLeavesRoomForSearchResultsAndDone() {
        var opened = 0
        var closed = 0
        val query = mutableStateOf(TextFieldValue("about"))
        compose.atLargeType {
            // Compact landscape or the area left above a keyboard.
            Box(Modifier.height(204.dp)) {
                StudioSettingsScreen(
                    query.value, { query.value = it }, onPersonal = {}, onMemory = {}, onModels = {},
                    onAppearance = {}, onPrivacy = {}, onDesktop = {},
                    onAbout = { opened++ }, onBackup = {}, onRestore = {}, onExportMarkdown = {},
                    onDismiss = { closed++ }
                )
            }
        }
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Settings")).assertExists()
        val result = compose.onNodeWithText("About Orbit").performScrollTo().assertIsDisplayed()
        val visibleHeight = result.fetchSemanticsNode().boundsInRoot.height
        assertTrue("Only $visibleHeight px visible at mdpi", visibleHeight >= 48f)
        result.performClick()
        compose.onNodeWithContentDescription("Clear settings search").performScrollTo().assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Done").performScrollTo().assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle {
            assertEquals(1, opened)
            assertEquals("", query.value.text)
            assertEquals(1, closed)
        }
    }

    @Test fun appearanceHasOneTargetPerChoiceAndKeepsTheSelectedState() {
        val prefs = mutableStateOf(AppearancePrefs())
        compose.atLargeType {
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                AppearancePanel(
                    AppearanceController(prefs.value) { prefs.value = it },
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = OrbitTheme.space.xl)
                )
            }
        }
        for (label in listOf("Appearance", "Theme", "Accent", "Display")) {
            compose.onNodeWithText(label).assert(heading).performScrollTo().assertTextFits()
        }
        target("Dark", Role.RadioButton).assertIsSelected()
        target("System", Role.RadioButton).assertIsNotSelected().performClick()
        target("System", Role.RadioButton).assertIsSelected()
        target("Dark", Role.RadioButton).assertIsNotSelected().performClick()
        for (label in listOf("Wallpaper", "Glacier", "Pure black", "Haptics")) {
            compose.onNodeWithText(label, useUnmergedTree = true).performScrollTo().assertTextFits()
        }
        target("Signal", Role.RadioButton).assertIsSelected()
        target("Tide", Role.RadioButton).assertIsNotSelected()
        target("Sun", Role.RadioButton).assertIsNotSelected()
        target("Glacier", Role.RadioButton).assertIsNotSelected().performClick()
        target("Glacier", Role.RadioButton).assertIsSelected()
        target("Pure black", Role.Switch).assertIsOff().performClick()
        target("Pure black", Role.Switch).assertIsOn()
        target("Haptics", Role.Switch).assertIsOn().performClick()
        target("Haptics", Role.Switch).assertIsOff()
        compose.runOnIdle {
            assertEquals(AppearancePrefs(ThemeMode.DARK, AccentId.GLACIER, pureBlack = true, haptics = false), prefs.value)
        }
    }

    @Test fun savedServiceAndModelAnnounceSelectionWithoutASecondCheckmark() {
        val old = "local-small"
        val next = "local-collection-detailed-visual-description-model"
        val config = RelayConfig(baseUrl = ProviderPreset.OLLAMA.defaultBaseUrl, modelId = old)
        val saved = SavedConnection(config.route, config.baseUrl, old, label = "Field notes")
        val reply = CompletableDeferred<ModelListUiState>()
        var requests = 0
        compose.atLargeType {
            RelaySettingsSheet(
                relayConfig = config, hasToken = false, maskedTokenLabel = "",
                capabilities = config.capabilities(), readiness = ProviderReadiness(configured = true),
                isCheckingHealth = false, startWithCatalog = true, onDismiss = {},
                onSave = { _, _, _, _, _, _, _, _, _, _, _, _ -> }, onCheckHealth = {},
                savedConnections = listOf(saved),
                onBrowseModels = { _, _, _, _ ->
                    requests++
                    if (requests == 1) reply.await()
                    else ModelListUiState(
                        baseUrl = config.effectiveBaseUrl,
                        modelIds = listOf(old, next) + (1..8).map { "local-$it" }
                    )
                }
            )
        }
        compose.onNodeWithText("Choose a provider").assert(heading)
        val noMatches = "No providers match. Try another name or add a custom server."
        compose.onNodeWithText("Find a provider").performTextInput(saved.label)
        target(saved.label, Role.Button)
        compose.onNodeWithText(noMatches).assertDoesNotExist()
        compose.onNodeWithContentDescription("Clear provider search").performScrollTo().performClick()
        compose.onNodeWithText("Find a provider").performTextInput("zxyxz")
        compose.onNodeWithText(noMatches).assert(polite).performScrollTo().assertTextFits()
        compose.onNodeWithContentDescription("Clear provider search").performScrollTo()
            .assertHeightIsAtLeast(48.dp).assertHasClickAction().performClick()
        compose.onNodeWithText("Find a provider").performTextInput("Ollama")
        target("Ollama", Role.Button).assertIsSelected().performClick()
        compose.onNodeWithText("1. Server address").assert(heading)
        compose.onNodeWithText("2. Choose a model").assert(heading)
        compose.onNodeWithText("Find models").performScrollTo().performClick()
        compose.onNodeWithText("Checking available models from this server…").assert(polite)
        val message = "Couldn’t load models. Check your network and try again."
        compose.runOnIdle {
            assertEquals(1, requests)
            reply.complete(ModelListUiState(baseUrl = config.effectiveBaseUrl, failed = true, message = message))
        }
        compose.onNodeWithText(message).assert(polite).performScrollTo().assertTextFits()
        compose.onNodeWithText("Try finding models again").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(2, requests) }
        compose.onNodeWithText("Search available models").performScrollTo().performTextInput("zxyxz")
        compose.onNodeWithText("No matching models. Try a shorter name.").assert(polite)
        compose.onNodeWithContentDescription("Clear model search").performScrollTo().performClick()
        target(old, Role.RadioButton).assertIsSelected()
        compose.onNodeWithText(next, useUnmergedTree = true).performScrollTo().assertTextFits()
        target(next, Role.RadioButton).assertIsNotSelected().performClick()
        target(next, Role.RadioButton).assertIsSelected()
        target(old, Role.RadioButton).assertIsNotSelected()
        compose.onNodeWithContentDescription("Selected").assertDoesNotExist()
        compose.onNodeWithText("Changed. Save or test to apply.").assert(polite)
    }
}
