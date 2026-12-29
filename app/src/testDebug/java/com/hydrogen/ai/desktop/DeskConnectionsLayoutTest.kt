package com.hydrogen.ai.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.hydrogen.ai.ui.createNamedComposeRule
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.ui.ModelListUiState
import com.hydrogen.ai.ui.RelaySettingsSheet
import com.hydrogen.ai.ui.theme.OrbitTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.companion.CompanionDefaults
import com.hydrogen.ai.companion.CompanionHealthSnapshot
import com.hydrogen.ai.companion.CompanionSession
import com.hydrogen.ai.ui.CompanionPairingSheet
import com.hydrogen.ai.ui.CompanionUiState
import com.hydrogen.ai.ui.assertTextFits
import com.hydrogen.ai.ui.atLargeType
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class DeskConnectionsLayoutTest {
    @get:Rule val compose = createNamedComposeRule()

    private fun show(dark: Boolean, content: @Composable () -> Unit) {
        compose.atLargeType {
            HydrogenAITheme(darkTheme = dark) {
                CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                    content()
                }
            }
        }
    }

    private fun press(text: String) {
        compose.onNodeWithText(text, useUnmergedTree = true).performScrollTo().assertIsDisplayed().assertTextFits()
        compose.onNodeWithText(text).performScrollTo().assertHasClickAction().assertHeightIsAtLeast(48.dp).performClick()
    }

    @Test fun fileReviewWithoutAnEligibleShareExplainsHowToRefreshInsteadOfOfferingADeadAction() {
        val folder = DeskFolder("f1", "Observatory", fleet = true)
        val info = mutableStateOf(DeskInfo("Studio PC", "1", listOf(folder), fileReview = true))
        val storage = object : DeskStorage {
            override val generation = 0L
            override fun load(): DeskPair? = null
            override fun save(pair: DeskPair, expectedGeneration: Long) = error("Unexpected save")
            override fun forget() = error("Unexpected removal")
        }
        show(dark = false) {
            val scope = rememberCoroutineScope()
            val controller = remember { DeskController(scope, storage) }
            LaunchedEffect(controller) { controller.load() }
            DeskTasks(controller, info.value, offerFileReview = true)
        }
        val hint = "Share a folder in Phone on your PC, then refresh. Older folders may need to be shared again."
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(hint))
        compose.onNodeWithText(hint).assertTextFits()
        compose.onNodeWithText("Browse shared files").assertDoesNotExist()
        compose.runOnIdle { info.value = info.value.copy(folders = listOf(folder.copy(browse = true))) }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Browse shared files"))
        compose.onNodeWithText("Browse shared files").assertHasClickAction().assertHeightIsAtLeast(48.dp)
        compose.runOnIdle { info.value = info.value.copy(fileReview = false) }
        compose.onNodeWithText("Browse shared files").assertDoesNotExist()
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test fun approvedFilesOpenFromProjectsWithoutASecondPairingOrSendingTextToChat() = runBlocking {
        withTimeout(30_000) {
            DeskTestPeer().use { peer ->
                val storage = object : DeskStorage {
                    override val generation = 0L
                    override fun load(): DeskPair? = null
                    override fun save(pair: DeskPair, expectedGeneration: Long) = Unit
                    override fun forget() = Unit
                }
                val controller = DeskController(this, storage)
                val listRequests = java.util.concurrent.atomic.AtomicInteger()
                val host = async(Dispatchers.IO) {
                    peer.accept(fileReview = true) {
                        answerHeartbeats = true
                        read("tasks.list"); reply("[]")
                        read("folders.list"); reply(REVIEW_ROOTS)
                        read("folders.list"); reply(REVIEW_ROOTS)
                        read("files.list")
                        listRequests.incrementAndGet()
                        reply(REVIEW_RECEIPT)
                        read("files.poll"); reply("""{"state":"pending"}""")
                        read("files.poll"); reply(REVIEW_LIST)
                        read("folders.list"); reply(REVIEW_ROOTS)
                        read("files.preview"); reply(REVIEW_RECEIPT)
                        read("files.poll"); reply(REVIEW_TEXT)
                        expectClose()
                    }
                }
                suspend fun ready() {
                    while (controller.busy) delay(10)
                    assertEquals(null, controller.problem)
                    compose.waitForIdle()
                }
                suspend fun tap(label: String) {
                    compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(label))
                    press(label)
                    ready()
                }
                try {
                    controller.load()
                    while (controller.busy) delay(10)
                    controller.connect(peer.offer, peer.target.address)
                    while (controller.busy) delay(10)
                    lateinit var display: android.view.View
                    show(dark = true) {
                        display = androidx.compose.ui.platform.LocalView.current
                        val info = controller.info ?: return@show
                        val files = controller.filePage
                        if (files == null) DeskTasks(controller, info,
                            onOpenPcFiles = { error("No access to the separate link") }, offerFileReview = true)
                        else DeskFilePanel(info.name, files, controller.busy, { controller.closeFiles(files) },
                            { controller.rootFolders(files) }, controller::requestFile, controller::checkFile)
                    }
                    compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Open PC files"))
                    compose.onNodeWithText("Open PC files", useUnmergedTree = true).assertTextFits()
                    tap("Browse shared files")
                    compose.onNodeWithText("Projects").assertDoesNotExist()
                    compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Observatory"))
                    val folder = compose.onNodeWithText("Observatory")
                    // Switch the test host out of touch mode before exercising keyboard focus.
                    compose.runOnIdle { display.rootView.requestFocusFromTouch() }
                    folder.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
                    folder.performKeyInput { pressKey(Key.Enter) }
                    ready()
                    assertEquals(1, listRequests.get())
                    compose.onNodeWithText("Read me.txt").assertDoesNotExist()
                    tap("Check request")
                    compose.onNodeWithText("Still waiting for your PC.").assertExists()
                    tap("Check request")
                    tap("Read me.txt")
                    compose.onNodeWithText("Friday\n10:00").assertDoesNotExist()
                    tap("Check request")
                    compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Friday\n10:00"))
                    compose.onNodeWithText("Friday\n10:00").assertIsDisplayed().assertTextFits()
                    compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
                    tap("Back to projects")
                    compose.onNodeWithText("Friday\n10:00").assertDoesNotExist()
                    assertEquals("", controller.draft)
                    assertEquals(1, listRequests.get())
                } finally {
                    controller.disconnect()
                }
                host.await()
            }
        }
    }

    @Test fun longNamesEmptyListsAndDeniedReadsRemainLegibleInLightMode() {
        val name = "Notebook".repeat(16)
        val choice = DeskFileChoice(DeskFolder("root", "Notes", browse = true), name, REVIEW_FILE, false)
        val page = mutableStateOf<DeskFilePage>(DeskFilePage.Options(null, emptyList(), false))
        val closed = mutableStateOf(false)
        show(dark = false) {
            DeskFilePanel("Studio PC", page.value, false, { closed.value = true }, {},
                { _, _ -> error("No automatic request") }, { error("No automatic check") })
        }
        compose.onNodeWithText("No folders are shared", substring = true).assertTextFits()
        compose.runOnIdle { page.value = DeskFilePage.Options(DeskFileChoice(choice.root), emptyList(), false) }
        compose.onNodeWithText("No items to show. Tap Shared folders to choose another folder.").assertTextFits()
        compose.onNodeWithText("Shared folders").assertHasClickAction()
        compose.runOnIdle { page.value = DeskFilePage.Options(DeskFileChoice(choice.root), listOf(choice), true) }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Request text preview"))
        compose.onNodeWithText(name, useUnmergedTree = true).assertTextFits()
        compose.runOnIdle { page.value = DeskFilePage.Problem("This request expired. Choose a folder again.") }
        compose.onNodeWithText("This request expired.", substring = true).assertTextFits()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Back to projects"))
        press("Back to projects")
        compose.runOnIdle { assertEquals(true, closed.value) }
    }

    @Test fun aFullPreviewScrollsInBoundedBlocksWithoutSplittingCharacters() {
        for (text in listOf("\n".repeat(16384), "\r".repeat(16384), "X".repeat(511) + "\uD83E\uDDED" + "x".repeat(8000))) {
            val blocks = text.previewBlocks()
            assertEquals(text, blocks.joinToString(""))
            check(blocks.all { it.length <= 513 && !it.last().isHighSurrogate() })
        }
    }

    @Test fun serverSelectionIsOnlyADraftAndDoesNotReuseSavedModelOrKey() {
        val previous = RelayConfig(baseUrl = "http://127.0.0.1:11434", modelId = "previous-model")
        val expected = "http://192.168.1.12:11434"
        val chosen = mutableStateOf<DeskModelDraft?>(null)
        var lookups = 0
        var saves = 0
        show(dark = false) {
            val draft = chosen.value
            if (draft == null) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(OrbitTheme.space.l)) {
                    DeskModelServers("192.168.1.12") { chosen.value = it }
                }
            } else {
                RelaySettingsSheet(
                    relayConfig = previous, hasToken = true, maskedTokenLabel = "",
                    capabilities = previous.capabilities(), readiness = ProviderReadiness(configured = true),
                    isCheckingHealth = false, onDismiss = {}, onCheckHealth = { error("Automatic check") },
                    onSave = { route, url, model, token, _, _, _, _, webSearch, _, _, _ ->
                        saves++
                        assertEquals(draft.preset.route, route)
                        assertEquals(expected, url)
                        assertEquals("local-model", model)
                        assertEquals(null, token)
                        assertEquals(false, webSearch)
                    },
                    initialPreset = draft.preset, initialPcServer = draft, pcWifiHost = draft.host,
                    savedKeyFor = { _, _ -> error("No saved key lookup") },
                    onBrowseModels = { _, url, model, token ->
                        lookups++
                        assertEquals(expected, url)
                        assertEquals("", model)
                        assertEquals(null, token)
                        ModelListUiState(baseUrl = url, modelIds = listOf("local-model"))
                    }
                )
            }
        }
        compose.onNodeWithText(expected).assertDoesNotExist()
        press("Local model server")
        compose.onNodeWithText(expected).performScrollTo().assertIsDisplayed().assertTextFits()
        press("Set up Ollama")
        compose.onNodeWithText(expected).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("previous-model").assertDoesNotExist()
        compose.onNodeWithText("Paste").assertDoesNotExist()
        compose.onNodeWithText("Remove saved API key").assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, lookups); assertEquals(0, saves) }
        compose.onNodeWithText("Find models").performScrollTo().performClick()
        compose.onNodeWithText("local-model").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, lookups); assertEquals(0, saves) }
        compose.onNodeWithText("Save and close").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, saves) }
    }

    @Test fun changingTheHostClosesThePreviousSuggestions() {
        val host = mutableStateOf<String?>("192.168.1.12")
        show(dark = true) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                DeskModelServers(host.value) { error("Unexpected model choice") }
            }
        }
        compose.onNodeWithText("Local model server")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        press("Local model server")
        compose.onNodeWithText("Hide server addresses")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
        compose.onNodeWithText("Set up LM Studio").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { host.value = null }
        compose.onNodeWithText("Set up LM Studio").assertDoesNotExist()
        press("Local model server")
        compose.onNodeWithText("Set up Ollama").assertDoesNotExist()
        compose.onNodeWithText("Connect over your home Wi-Fi", substring = true)
            .performScrollTo().assertIsDisplayed().assertTextFits()
    }

    @Test fun pairingAndProjectsOnlyOfferFilesForASavedFileLink() {
        val fileLink = mutableStateOf(false)
        val projects = mutableStateOf(false)
        var opens = 0
        val store = object : DeskStorage {
            override val generation = 0L
            override fun load(): DeskPair? = null
            override fun forget() = error("Unexpected forget")
            override fun save(pair: DeskPair, expectedGeneration: Long) = error("Unexpected write")
        }
        show(dark = true) {
            val scope = rememberCoroutineScope()
            val controller = remember { DeskController(scope, store) }
            LaunchedEffect(controller) { controller.load() }
            val files: (() -> Unit)? = if (fileLink.value) { { opens++ } } else null
            if (projects.value) DeskTasks(controller, DeskInfo("PC", "1", emptyList()), files)
            else DeskPairPanel(controller, active = true, onOpenPcFiles = files)
        }
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText("Pair with your PC").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Open PC files").assertDoesNotExist()
        compose.runOnIdle { fileLink.value = true }
        press("Open PC files")
        compose.runOnIdle { assertEquals(1, opens); projects.value = true }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Open PC files"))
        press("Open PC files")
        compose.runOnIdle { assertEquals(2, opens); fileLink.value = false }
        compose.onNodeWithText("Open PC files").assertDoesNotExist()
    }

    @Test fun rejectedAccessAllowsAReviewedRetryButNoAutomaticProbeOrFileRequest() {
        var attempts = 0
        val rejected = CompanionUiState(filePairingRejected = true, errorMessage = "Access was revoked.")
        show(dark = true) {
            CompanionPairingSheet(rejected, onDismiss = {},
                onCheckHealth = { _, _ -> error("Unexpected probe") },
                onPair = { _, _, _, _ -> attempts++ },
                onRevoke = { error("Unexpected revoke") }, onClearLocalSession = { error("Unexpected removal") },
                onRequestApproval = { _, _, _ -> error("Unexpected file request") })
        }
        compose.onNodeWithText("Access was revoked.").performScrollTo().assertIsDisplayed().assertTextFits()
        compose.onNodeWithText("Look at files on your PC").assertDoesNotExist()
        compose.onNodeWithText("Pairing ID").performScrollTo().performTextInput("test-id")
        compose.onNodeWithText("Pairing code").performScrollTo().performTextInput("123456")
        compose.runOnIdle { assertEquals(0, attempts) }
        press("Pair PC files")
        compose.runOnIdle { assertEquals(1, attempts) }
    }

    @Test fun replacingOrRemovingAFileLinkAlwaysTakesAnotherDeliberateStep() {
        val session = CompanionSession("http://127.0.0.1:18812", "device", "Phone", "test",
            ByteArray(32), CompanionDefaults.ENCRYPTED_TRANSPORT_ID, 1L)
        val state = mutableStateOf(CompanionUiState(session = session,
            health = CompanionHealthSnapshot(status = "paired", workEnabled = true)))
        var checks = 0
        var removals = 0
        show(dark = false) {
            CompanionPairingSheet(state.value, onDismiss = {},
                onCheckHealth = { url, _ -> assertEquals(session.baseUrl, url); checks++ },
                onPair = { _, _, _, _ -> error("Unexpected pairing") },
                onRevoke = { error("Unexpected revoke") }, onClearLocalSession = { removals++ },
                onRequestApproval = { _, _, _ -> error("Unexpected file request") })
        }
        compose.onNodeWithText("Look at files on your PC").performScrollTo().assertIsDisplayed().assertTextFits()
        compose.runOnIdle { state.value = state.value.copy(
            health = CompanionHealthSnapshot(status = "paired", workEnabled = false)) }
        compose.onNodeWithText("Look at files on your PC").assertDoesNotExist()
        press("Pair again")
        compose.onNodeWithText("Pair PC files").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Look at files on your PC").assertDoesNotExist()
        press("Keep current pairing")
        compose.onNodeWithText("Remove from phone").assertDoesNotExist()
        press("End file access")
        press("Remove from phone")
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(0, removals); assertEquals(1, checks) }
        press("Remove from phone")
        compose.onNodeWithText("Remove").performClick()
        compose.runOnIdle { assertEquals(1, removals); state.value = CompanionUiState() }
        compose.onNodeWithText("PC files").assertDoesNotExist()
    }
}
