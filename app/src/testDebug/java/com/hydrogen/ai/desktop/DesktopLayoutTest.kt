package com.hydrogen.ai.desktop

import android.Manifest
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.ui.createNamedComposeRule
import com.hydrogen.ai.ui.assertTextFits
import com.hydrogen.ai.ui.atLargeType
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSpeechRecognizer
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class DesktopLayoutTest {
    @get:Rule val compose = createNamedComposeRule()

    private fun show(content: @Composable () -> Unit) {
        compose.atLargeType {
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(OrbitTheme.space.l),
                    verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)
                ) { content() }
            }
        }
        compose.onRoot().assertWidthIsEqualTo(320.dp)
    }

    private fun fits(label: String) {
        compose.onNodeWithText(label, useUnmergedTree = true).performScrollTo().assertIsDisplayed().assertTextFits()
    }

    private fun press(label: String) {
        compose.onNodeWithText(label).performScrollTo().assertHeightIsAtLeast(48.dp)
            .assertHasClickAction().performClick()
    }

    @Test fun pairingDoesNotOfferCameraWhenMissingAndBothButtonsWorkWhenAvailable() {
        val camera = mutableStateOf(false)
        var photos = 0
        var picked = 0
        show { PairingStart(camera.value, { photos++ }, { picked++ }) }
        compose.onNodeWithText("Photograph QR code").assertDoesNotExist()
        fits("Pair with your PC")
        compose.onNodeWithText("Pair with your PC").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        fits("Choose QR image")
        press("Choose QR image")
        compose.runOnIdle { camera.value = true }
        fits("Photograph QR code")
        press("Photograph QR code")
        compose.runOnIdle { assertEquals(1, photos); assertEquals(1, picked) }
    }

    @Test fun aPhotographedOfferNeedsOnlyALookAtTheFingerprint() {
        val offer = DeskOffer.read(pairingInput(hosts = """["100.64.1.2"]"""), TEST_NOW)
        val paired = mutableListOf<DeskAddress>()
        show { DeskOfferReview(offer, photographed = true, onPair = { paired += it }, onReset = {}) }
        fits("Step 2 of 2: Verify")
        fits(offer.fingerprint)
        fits("Check that this matches the fingerprint next to the QR code on your PC.")
        compose.onNodeWithContentDescription("Last four characters").assertDoesNotExist()
        // The only address is chosen already, even when it is a Tailscale one.
        press("Pair this phone")
        compose.runOnIdle { assertEquals(offer.addresses, paired) }
    }

    @Test fun aPastedOfferStillNeedsTheLastGroupFromThePc() {
        val offer = DeskOffer.read(pairingInput(hosts = """["100.64.1.2","100.64.1.3"]"""), TEST_NOW)
        val paired = mutableListOf<DeskAddress>()
        show { DeskOfferReview(offer, photographed = false, onPair = { paired += it }, onReset = {}) }
        compose.onNodeWithText(offer.fingerprint).assertDoesNotExist()
        compose.onNodeWithContentDescription("Last four characters").performScrollTo().performTextInput(offer.fingerprint.takeLast(4))
        compose.onNodeWithText("Pair this phone").performScrollTo().assertIsNotEnabled()
        press("Tailscale 100.64.1.3")
        press("Pair this phone")
        compose.runOnIdle { assertEquals(listOf("100.64.1.3"), paired.map { it.host }) }
    }

    @Test fun reconnectingExplainsWhatWillHappenAndCanBeCancelled() {
        var cancelled = false
        show { DeskConnectionProgress(reconnecting = true) { cancelled = true } }
        fits("Reconnecting to your PC…")
        fits("Check Wi-Fi or Tailscale and keep Pagoda Desktop open. Pagoda won’t resend any actions.")
        press("Cancel pairing")
        compose.runOnIdle { assertEquals(true, cancelled) }
    }

    @Test fun missingTaskNoticeAndUncertainWarningFitAtLargeType() {
        showMissingTaskNotice()
        assertMissingTaskNotice(
            "Your last task is not in the recent list. Check Pagoda Desktop. " +
                "Your last action may have reached the PC. Check the task before sending again."
        )
    }

    @Test
    @Config(qualifiers = "zh-rCN-w320dp-h568dp-mdpi")
    fun missingTaskNoticeAndUncertainWarningAreLocalized() {
        showMissingTaskNotice()
        assertMissingTaskNotice(
            "最近任务列表中没有上次打开的任务。请在 Pagoda Desktop 中查看。 " +
                "上一项操作可能已发送到电脑。请先检查任务，再次发送。"
        )
    }

    private fun showMissingTaskNotice() = show {
        DeskConnectionNotice(
            previousTaskNotListed = true,
            problem = "Your last action may have reached the PC. Check the task before sending again.",
            retry = {}
        )
    }

    private fun assertMissingTaskNotice(expected: String) {
        fits(expected)
        compose.onNodeWithText(expected).assert(
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        )
    }

    @Test fun taskDraftLabelsLeaveRoomForTheMicAndKeepInputLimits() {
        val session = Any()
        val field = mutableStateOf(DeskDraft.Plan)
        val subject = mutableStateOf<String?>("task")
        val draft = mutableStateOf("")
        show {
            DeskCard { DeskDraftField(session, field.value, subject.value, draft.value, true) { draft.value = it } }
        }
        for (kind in DeskDraft.entries) {
            compose.runOnIdle { field.value = kind }
            fits(kind.label)
            compose.onNodeWithContentDescription("Dictate " + kind.spokenLabel).performScrollTo()
                .assertHeightIsAtLeast(48.dp).assertHasClickAction().assertIsDisplayed()
        }
        compose.runOnIdle { field.value = DeskDraft.Plan; subject.value = null }
        compose.onNodeWithContentDescription("Dictate task prompt").assertIsNotEnabled()
        compose.runOnIdle { field.value = DeskDraft.Guidance; subject.value = "task"; draft.value = "x".repeat(2_000) }
        compose.onNodeWithContentDescription("Dictate guidance").assertIsNotEnabled()
    }

    @Test fun aNewConnectionOrQuestionDiscardsSpeechBeforeItCanChangeTheAnswer() {
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val session = mutableStateOf(Any())
        val question = mutableStateOf(FleetPrompt("task", "Which week?", "e912d538-af81-44a0-8bb5-5d29df810c47"))
        var edits = 0
        show { DeskCard { DeskDraftField(session.value, DeskDraft.Answer, question.value, "", true) { edits++ } } }
        for (reconnect in listOf(false, true)) {
            compose.onNodeWithContentDescription("Dictate answer").performScrollTo().performClick()
            compose.onNodeWithText("Listening").assertIsDisplayed()
            val listener = compose.runOnIdle { shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer()) }
            compose.runOnIdle {
                if (reconnect) session.value = Any()
                else question.value = question.value.copy(revision = "e912d538-af81-44a0-8bb5-5d29df810c48")
            }
            compose.onNodeWithText("Listening").assertDoesNotExist()
            compose.runOnIdle {
                assertTrue(listener.isDestroyed)
                assertEquals(0, edits)
            }
        }
    }

    private val question = FleetItem(
        "week", "Notes", "needs-attention", 1, 5, "", question = "Which week?",
        questionRevision = "e912d538-af81-44a0-8bb5-5d29df810c47"
    )

    @Test fun answerReviewRequiresAnExplicitTapOnTheDisplayedRevisionAndKeepsStopInReach() {
        val item = mutableStateOf(question.copy(questionRevision = null))
        val session = mutableStateOf(Any())
        val events = mutableListOf<String>()
        val visible = mutableStateOf(true)
        show {
            val row = item.value
            val answers = rememberFleetAnswers(session.value, listOf(row))
            if (visible.value) DeskCard {
                FleetAnswerReview(row, session.value, answers, true) { text, clear -> events.add(text); clear() }
                FleetControls(row, true, false, { error("Guidance offered") }) { events.add(it) }
            }
        }
        fits("Which week?")
        fits("Open this task on your PC to review and answer it.")
        compose.onNodeWithContentDescription("Your answer").assertDoesNotExist()
        compose.onNodeWithContentDescription("Dictate answer").assertDoesNotExist()
        compose.onNodeWithText("Send answer").assertDoesNotExist()
        compose.onNodeWithContentDescription("Stop: Notes").performScrollTo().performClick()
        compose.runOnIdle { item.value = question }
        compose.onNodeWithText("Which week?").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        )
        val field = compose.onNodeWithContentDescription("Your answer")
        val send = compose.onNodeWithContentDescription("Send answer: Notes")
        send.assertIsNotEnabled()
        fits("Send answer")
        field.performScrollTo().performTextInput("Next week")
        compose.runOnIdle { visible.value = false }
        compose.onNodeWithContentDescription("Your answer").assertDoesNotExist()
        compose.runOnIdle { visible.value = true }
        field.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("Next week")))
        compose.runOnIdle { item.value = question.copy(questionRevision = "e912d538-af81-44a0-8bb5-5d29df810c48") }
        send.assertIsNotEnabled()
        field.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        field.performTextInput("Tomorrow")
        compose.runOnIdle { session.value = Any() }
        send.assertIsNotEnabled()
        field.performScrollTo().performTextInput("Friday")
        send.performScrollTo().assertHeightIsAtLeast(48.dp).assertHasClickAction().performClick()
        send.assertIsNotEnabled()
        compose.runOnIdle { assertEquals(listOf("stop", "Friday"), events) }
    }

    private val agentStep = DeskStep(
        id = "ask-1", kind = "run_command", status = "pending", title = "npm test", command = "npm test", diff = null,
        diffTruncated = false, risks = listOf("The agent runs this itself"), output = null, exitCode = null
    )

    private fun asking(step: DeskStep?) = FleetItem("one", "Notes", "needs-attention", 1, 5, "", ask = FleetAsk("one", "ask-1", step))

    @Test fun anAgentRequestIsReviewedWholeAndAnIncompleteOneCanOnlyBeDeclined() {
        val item = mutableStateOf(asking(agentStep))
        val events = mutableListOf<Pair<String, FleetAsk>>()
        show { FleetAskReview(item.value, true, { events.add("review" to it) }, { events.add("decline" to it) }) }
        fits("The agent asks for permission.")
        fits("Review request")
        compose.onNodeWithText("Decline").assertDoesNotExist()
        compose.onNodeWithContentDescription("Review request: Notes").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { item.value = asking(null) }
        fits("The agent asks for something your phone can't show in full. Review it on your PC, or decline it here.")
        fits("Decline")
        compose.onNodeWithText("Review request").assertDoesNotExist()
        compose.onNodeWithContentDescription("Decline request: Notes").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle {
            assertEquals(listOf("review" to asking(agentStep).ask, "decline" to asking(null).ask), events.toList())
            item.value = asking(null).copy(ask = null)
        }
        compose.onNodeWithText("Decline").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "zh-rCN-w320dp-h568dp-mdpi")
    fun anAgentRequestIsLocalized() {
        show { FleetAskReview(asking(agentStep), true, {}, {}) }
        fits("代理程序请求许可。")
        fits("查看请求")
    }

    @Test fun anAgentCommandNeedsASecondYesAndANoNeedsNoReason() {
        val answers = mutableListOf<Triple<Boolean, Boolean, String>>()
        val valid = mutableStateOf(true)
        compose.atLargeType {
            DeskStepPanel(agentStep, valid.value, "Agent request", "What the agent says", busy = false, withNote = false, dismiss = {}) { approve, risk, note ->
                answers.add(Triple(approve, risk, note))
            }
        }
        compose.onNodeWithText("Agent request").assertIsDisplayed()
        compose.onNodeWithText("npm test").assertIsDisplayed()
        compose.onNodeWithText("Edit once").assertDoesNotExist()
        compose.onNodeWithText("Run once").performClick()
        compose.runOnIdle { assertTrue(answers.isEmpty()) }
        compose.onAllNodesWithText("Run once").onLast().performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Don't run").performClick()
        compose.onNodeWithText("Tell Pagoda what to do instead (optional)").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf(Triple(true, true, ""), Triple(false, false, "")), answers.toList())
            valid.value = false
        }
        compose.onNodeWithText("npm test").assertDoesNotExist()
        compose.onNodeWithText("Run once").assertDoesNotExist()
        compose.onNodeWithText("Don't run").assertDoesNotExist()
    }

    @Test fun privateAnswerDoesNotSurviveSavedStateRecreationOrSubmitItself() {
        val restore = StateRestorationTester(compose)
        val session = Any()
        restore.setContent {
            HydrogenAITheme(darkTheme = true) {
                val answers = rememberFleetAnswers(session, listOf(question))
                DeskCard {
                    FleetAnswerReview(question, session, answers, true) { _, _ -> error("Unexpected send") }
                }
            }
        }
        compose.onNodeWithContentDescription("Your answer").performTextInput("Unsent draft")
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithContentDescription("Your answer").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(""))
        )
        compose.onNodeWithContentDescription("Send answer: Notes").assertIsNotEnabled()
    }

    @Test fun sharedFleetShowsOneExactLabelAtLargeTypeAndNeverChangesModeOnItsOwn() {
        val label = "Receipt " + "W".repeat(72)
        val folder = DeskFolder("copy", label, true)
        val choices = listOf(DeskFolder("older", "Legacy"), folder)
        val review = mutableStateOf<FleetFolderReview?>(null)
        val ready = mutableStateOf(true)
        val complete = mutableStateOf(false)
        val starts = mutableListOf<String>()
        show {
            DeskCard {
                FleetStartActions(review.value, ready.value, complete.value,
                    loadFolders = { review.value = FleetFolderReview(choices) },
                    useText = { review.value = null }, startText = { starts.add("text") },
                    startShared = { starts.add(it.id) })
            }
        }
        compose.onNodeWithText("Start task").assertIsNotEnabled()
        press("Use a PC folder")
        compose.onNodeWithText("Legacy").assertDoesNotExist()
        compose.onNodeWithText("Start task").assertDoesNotExist()
        press(label)
        fits(label)
        val start = compose.onNodeWithContentDescription("Start task in $label")
        start.assertIsNotEnabled()
        compose.runOnIdle { complete.value = true; ready.value = false }
        start.assertIsNotEnabled()
        compose.runOnIdle { ready.value = true }
        press("Change folder")
        start.assertDoesNotExist()
        press(label)
        compose.runOnIdle { assertTrue(starts.isEmpty()) }
        start.performScrollTo().assertHeightIsAtLeast(48.dp).assertHasClickAction().performClick()
        compose.runOnIdle { review.value = FleetFolderReview(listOf(DeskFolder("older", "Legacy"))) }
        compose.onNodeWithText("Start task").assertDoesNotExist()
        fits("No folders available for Fleet. Update Pagoda Desktop and share a folder again on your PC.")
        press("Refresh folders")
        compose.onNodeWithText("Start task").assertDoesNotExist()
        press("Use text only")
        press("Start task")
        compose.runOnIdle { assertEquals(listOf("copy", "text"), starts) }
    }

    @Test fun startFromTheFleetPanelUsesOnlyTheReviewedFolder() = runBlocking {
        withTimeout(30_000) {
            DeskTestPeer().use { peer ->
                val storage = object : DeskStorage {
                    override val generation = 0L
                    override fun load(): DeskPair? = null
                    override fun save(pair: DeskPair, expectedGeneration: Long) = Unit
                    override fun forget() = Unit
                }
                val controller = DeskController(this, storage, fleetRefreshMs = 60_000)
                suspend fun awaitReady() {
                    while (controller.busy) delay(10)
                    assertEquals(null, controller.problem)
                }
                val host = async(Dispatchers.IO) {
                    peer.accept {
                        answerHeartbeats = true
                        read("tasks.list")
                        reply("[]")
                        read("fleet.list")
                        reply("[]")
                        repeat(2) {
                            read("folders.list")
                            reply("""[{"id":"f1","name":"Observatory","fleet":true}]""")
                        }
                        val start = read("fleet.startShared")
                        assertEquals("Observatory", start.string("folderName"))
                        assertEquals("f1", start.string("folder"))
                        assertEquals("Review notes", start.string("goal"))
                        assertEquals("local", start.string("model"))
                        val task = """{"id":"run","title":"Review notes","status":"queued","turns":0,"maxTurns":12,"healthNote":""}"""
                        reply(task)
                        read("fleet.list")
                        reply("[$task]")
                        expectClose()
                    }
                }
                try {
                    controller.load()
                    awaitReady()
                    controller.connect(peer.offer, peer.target.address)
                    awaitReady()
                    controller.showFleet(true)
                    awaitReady()
                    compose.atLargeType { DeskFleetPanel(controller) }
                    compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("New task"))
                    press("New task")
                    compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("New text task"))
                    compose.onAllNodes(hasSetTextAction())[0].performScrollTo().performTextInput("local")
                    compose.onNodeWithContentDescription("Goal").performScrollTo().performTextInput("Review notes")
                    press("Use a PC folder")
                    awaitReady()
                    compose.onNodeWithText("Start task").assertDoesNotExist()
                    compose.onNodeWithText("Observatory").assertIsDisplayed()
                    press("Observatory")
                    fits("Observatory")
                    compose.runOnIdle { assertEquals("Observatory", controller.fleetFolderReview?.selected?.name) }
                    compose.onNodeWithContentDescription("Start task in Observatory").performScrollTo().performClick()
                    awaitReady()
                    assertEquals("run", controller.fleetItems.single().id)
                    compose.onNodeWithContentDescription("Goal").assertDoesNotExist()
                } finally {
                    controller.disconnect()
                }
                host.await()
            }
        }
    }

    @Test fun aRestoredFolderFormNeitherResendsNorReusesTheOldChoice() {
        val restore = StateRestorationTester(compose)
        val choices = listOf(DeskFolder("one", "Desk notes", true))
        var starts = 0
        restore.setContent {
            HydrogenAITheme(darkTheme = true) {
                val review = androidx.compose.runtime.remember { FleetFolderReview(choices) }
                DeskCard {
                    FleetStartActions(review, ready = true, complete = true, loadFolders = {}, useText = {},
                        startText = { error("Text fallback") }, startShared = { starts++ })
                }
            }
        }
        compose.onNodeWithText("Desk notes").performClick()
        compose.onNodeWithContentDescription("Start task in Desk notes").performClick()
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithContentDescription("Start task in Desk notes").assertDoesNotExist()
        compose.onNodeWithText("Desk notes").assertHasClickAction()
        compose.runOnIdle { assertEquals(1, starts) }
    }

    @Test fun taskTitleStatusAndOverBudgetUsageWrapWithMeaningfulWatchLabel() {
        val item = FleetItem("one", "Review the documentation for the west coast storefront",
            "needs-attention", 11, 10, "", "2 hours 15 minutes left", "Which section should I use?",
            questionRevision = "e912d538-af81-44a0-8bb5-5d29df810c47")
        show {
            FleetOverview(listOf(item), creating = false, busy = false, problem = null) {}
            DeskCard(highlight = true) { FleetTaskHeading(item) }
        }
        fits("1 task, 1 needs you")
        fits("Progress updates while you’re here. Review file changes on your PC.")
        fits(item.title)
        fits("Waiting for your answer")
        fits("11 turns, limit 10, 2 hours 15 minutes left")
        compose.onNodeWithContentDescription(item.watch.accessibleLabel).performScrollTo().assertIsDisplayed()
    }

    @Test fun guidancePauseAndStopStayReachableAndRespectPendingWork() {
        val task = FleetItem("one", "Review storefront documentation", "running", 2, 5, "")
        val ready = mutableStateOf(true)
        val events = mutableListOf<String>()
        show {
            DeskCard { FleetControls(task, ready.value, false, { events.add("guide") }, { events.add(it) }) }
        }
        for (label in listOf("Add guidance", "Pause", "Stop")) {
            fits(label)
            val control = compose.onNodeWithContentDescription("$label: ${task.title}")
            control.performScrollTo().assertHeightIsAtLeast(48.dp).assertHasClickAction().performClick()
        }
        compose.runOnIdle {
            assertEquals(listOf("guide", "pause", "stop"), events)
            ready.value = false
        }
        compose.onNodeWithContentDescription("Stop: ${task.title}").assertIsNotEnabled()
    }

    @Test fun loadingAndErrorsDoNotPretendThatTheFleetIsEmpty() {
        val problem = mutableStateOf<String?>(null)
        val busy = mutableStateOf(true)
        var retries = 0
        var starts = 0
        val failure = "Couldn’t reach this PC. Check your local network, then refresh."
        show {
            problem.value?.let { DeskProblem(it) { retries++ } }
            FleetOverview(emptyList(), creating = false, busy = busy.value, problem = problem.value) { starts++ }
        }
        compose.onNodeWithText("Getting tasks from your PC…").assertIsDisplayed()
        compose.onNodeWithText("No tasks yet").assertDoesNotExist()
        compose.runOnIdle { busy.value = false; problem.value = failure }
        compose.onNodeWithText("No tasks yet").assertDoesNotExist()
        compose.onNodeWithText(failure).assert(SemanticsMatcher.expectValue(
            SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        fits(failure)
        press("Refresh tasks")
        compose.runOnIdle { problem.value = null }
        fits("No tasks yet")
        press("New task")
        compose.runOnIdle { assertEquals(1, retries); assertEquals(1, starts) }
    }

    private fun leadRun(change: (String) -> String = { it }) =
        checkNotNull(kotlinx.serialization.json.Json.parseToJsonElement(change(LEAD_REPLY)).leadRun())

    @Test fun leadPlanShowsWhatAnApprovalCoversAndNeverApprovesWithAWrittenChange() {
        val run = mutableStateOf(leadRun())
        val events = mutableListOf<Pair<DeskLeadAction, String>>()
        show { DeskLeadCard(run.value, "session", true) { action, note, _ -> events.add(action to note) } }
        for (text in listOf("Add a receipt column", "The plan is ready. Nothing starts until you approve it.", "Project: Observatory",
            "OpenAI: gpt-5-mini", "US$0.01 of US$2.00 used", "2 at once, up to 20 turns and 30 min each", "1. Write the column",
            "Folder: src", "2. Test the column", "After task 1", "Approve and start", "Decline", "Decision log (2)")) fits(text)
        press("Approve and start")
        press("Decline")
        compose.onNodeWithContentDescription("What should change? (optional)").performScrollTo().performTextInput("One task only")
        compose.onNodeWithText("Approve and start").assertIsNotEnabled()
        press("Ask for a new plan")
        compose.runOnIdle {
            assertEquals(listOf(DeskLeadAction.Approve to "", DeskLeadAction.Decline to "", DeskLeadAction.Decline to "One task only"), events)
            run.value = leadRun { it.replace("plan-1", "plan-2") }
        }
        // The note was about the earlier plan.
        fits("Decline")
        press("Decision log (2)")
        fits("Lead: drafted a plan")
    }

    private fun guidedCard(run: DeskLeadRun, events: MutableList<String>) = show {
        DeskLeadCard(run, "session", true, guide = { task, note, _ -> events.add("guide ${task?.number} $note") },
            retry = { note, _ -> events.add("retry $note") }, update = { events.add("update") }) { _, _, _ -> }
    }

    @Test fun leadCardSendsGuidanceToTheChosenWork() {
        val events = mutableListOf<String>()
        guidedCard(leadRun { it.replace("plan-review", "running").replace("\"log\":", "\"notes\":[{\"text\":\"Use CSV\",\"task\":2}],\"log\":") }, events)
        for (text in listOf("Your guidance", "2. Use CSV")) fits(text)
        press("Guide the work")
        compose.onNodeWithText("Send guidance").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithContentDescription("What should the workers know?").performScrollTo().performTextInput("Keep it short")
        press("Send guidance")
        compose.runOnIdle { assertEquals(listOf("guide null Keep it short"), events) }
    }

    @Test fun leadCardOffersAnotherTryAndTheFilesInTheWay() {
        val events = mutableListOf<String>()
        guidedCard(leadRun { it.replace("plan-review", "ready").replaceFirst("\"state\":\"waiting\"", "\"state\":\"done\"").replaceFirst("\"state\":\"waiting\"", "\"state\":\"failed\"")
            .replaceFirst("\"attempt\":0", "\"attempt\":1").replace("\"full\":", "\"canReview\":true,\"canRetry\":true,\"clash\":[\"src/a.md\"],\"full\":") }, events)
        for (text in listOf("Your branch changed these files too, so this result can’t be applied yet.", "src/a.md",
            "Finished tasks stay and aren’t paid for again. New attempts count toward the same cap.")) fits(text)
        press("Redo these on my version")
        press("Try unfinished work again")
        compose.runOnIdle { assertEquals(listOf("update", "retry "), events) }
    }

    private fun spending(amounts: String) = leadRun { it.replace("\"spentUsd\":0.01", amounts) }

    @Test fun leadCardSaysWhichPartOfTheSpendingIsUnknown() {
        val run = mutableStateOf(spending("\"spentUsd\":0.213,\"unknownUsd\":0.201"))
        show { DeskLeadCard(run.value, "session", true) { _, _, _ -> } }
        fits("US$0.22 of US$2.00 counted, of which US$0.21 is held for unknown costs")
        compose.runOnIdle { run.value = spending("\"spentUsd\":0.213") }
        fits("US$0.21 of US$2.00 used")
        // Unknown with no amount: only what is known is shown as an amount.
        compose.runOnIdle { run.value = spending("\"spentUsd\":0,\"unknownUsd\":0,\"problem\":\"It stopped. $COST_OPEN\"") }
        fits("$COST_OPEN The cap is US$2.00.")
        fits("It stopped.")
        compose.onNodeWithText("US$0.00", substring = true).assertDoesNotExist()
        compose.runOnIdle { run.value = spending("\"spentUsd\":0.213,\"unknownUsd\":0,\"problem\":\"$COST_OPEN\"") }
        fits("US$0.22 of US$2.00 used. $COST_OPEN")
        compose.onAllNodesWithText(COST_OPEN, substring = true).assertCountEquals(1)
        // A model on the PC costs nothing, whatever else is sent.
        compose.runOnIdle { run.value = leadRun { it.replace("\"capUsd\":2,\"spentUsd\":0.01,", "") } }
        fits("No cost")
    }

    @Test
    @Config(qualifiers = "zh-rCN-w320dp-h568dp-mdpi")
    fun leadCardSaysWhichPartOfTheSpendingIsUnknownInChinese() {
        val run = mutableStateOf(spending("\"spentUsd\":0.21,\"unknownUsd\":0.2"))
        show { DeskLeadCard(run.value, "session", true) { _, _, _ -> } }
        fits("已计入 US$0.21，上限 US$2.00，其中 US$0.20 为未知费用预留")
        compose.runOnIdle { run.value = spending("\"spentUsd\":0.21") }
        fits("已使用 US$0.21，上限 US$2.00")
        val open = "部分费用未知，可在电脑的“Fleet 负责人”标签页查看是哪个模型。"
        compose.runOnIdle { run.value = spending("\"spentUsd\":0,\"unknownUsd\":0,\"problem\":\"$COST_OPEN\"") }
        fits("${open}上限为 US$2.00。")
        compose.onNodeWithText("Part of the cost", substring = true).assertDoesNotExist()
        compose.runOnIdle { run.value = spending("\"spentUsd\":0.21,\"unknownUsd\":0") }
        fits("已使用 US$0.21，上限 US$2.00。$open")
        compose.runOnIdle { run.value = leadRun { it.replace("\"capUsd\":2,\"spentUsd\":0.01,", "") } }
        fits("无费用")
    }

    @Test fun programPlanSeparatesPlanApprovalFromTheChargeOnThePc() {
        val run = checkNotNull(kotlinx.serialization.json.Json.parseToJsonElement(
            PROGRAM_PLAN_REPLY.replace("\"capUsd\":2,\"spentUsd\":0.01,", "")
        ).leadRun(programReview = true))
        val actions = mutableListOf<DeskLeadAction>()
        show { DeskLeadCard(run, "session", true) { action, _, _ -> actions.add(action) } }
        fits("Installed program: Local tool")
        fits("Done when: Column exists")
        compose.onNodeWithText("No cost").assertDoesNotExist()
        compose.onNodeWithText("Approve and start").assertDoesNotExist()
        compose.onNodeWithText("each start still needs confirmation on the PC.", substring = true)
            .performScrollTo().assertIsDisplayed()
        press("Approve plan")
        compose.runOnIdle { assertEquals(listOf(DeskLeadAction.Approve), actions) }
    }

    @Test fun leadPlanShowsAndChangesEachTasksModel() {
        fun picks(change: (String) -> String = { it }) =
            checkNotNull(kotlinx.serialization.json.Json.parseToJsonElement(change(LEAD_PICKS_REPLY)).leadRun())
        val run = mutableStateOf(picks())
        val chosen = mutableListOf<Pair<Int, Int?>>()
        show { DeskLeadCard(run.value, "session", true, { task, model -> chosen.add(task.number to model) }) { _, _, _ -> } }
        for (text in listOf("Builder · OpenAI: gpt-5.5, high reasoning", "About US$0.16 to US$3.60", "Changes the export", "Tester · LM Studio: local/reader-7b", "Free on your PC",
            "OpenAI receives your goal, the folder names, the text files in each task’s folder and the changes made there.",
            "LM Studio on your PC reads your goal, the folder names, the text files in each task’s folder and the changes made there.")) fits(text)
        press("Change model for task 1")
        press("LM Studio: local/reader-7b")
        compose.runOnIdle {
            assertEquals(listOf<Pair<Int, Int?>>(1 to 0), chosen)
            run.value = picks { it.replace("plan-review", "running").replaceFirst("\"state\":\"waiting\"", "\"state\":\"asking\",\"raise\":1") }
        }
        fits("Needs your choice")
        press("Use gpt-5.5, high reasoning")
        press("Leave it out")
        compose.runOnIdle { assertEquals(listOf(1 to 0, 1 to 1, 1 to null), chosen) }
    }

    @Test fun leadCardSaysWhenAStrongerModelWouldTakeTheTaskOffThePc() {
        fun asking(from: String, to: String) = checkNotNull(kotlinx.serialization.json.Json.parseToJsonElement(LEAD_PICKS_REPLY
            .replace("\"provider\":\"LM Studio\"", "\"provider\":\"$from\"").replace("\"provider\":\"OpenAI\"", "\"provider\":\"$to\"")
            .replace("plan-review", "running").replaceFirst("\"model\":1", "\"model\":0")
            .replaceFirst("\"state\":\"waiting\"", "\"state\":\"asking\",\"raise\":1")).leadRun())
        val run = mutableStateOf(asking("LM Studio", "OpenAI"))
        show { DeskLeadCard(run.value, "session", true) { _, _, _ -> } }
        fits("This task failed twice. gpt-5.5, high reasoning is stronger, but OpenAI would receive its files, and it can cost money.")
        compose.runOnIdle { run.value = asking("LM Studio", "New service") }
        fits("This task failed twice. gpt-5.5, high reasoning is stronger, but New service could receive its files, and it can cost money.")
        compose.runOnIdle { run.value = asking("Anthropic", "OpenAI") }
        fits("This task failed twice. gpt-5.5, high reasoning is stronger, but it could use more than this task’s share of the cap.")
    }

    @Test fun leadPlanDoesNotCallAModelLocalWhenItMayNotBe() {
        val run = mutableStateOf(checkNotNull(kotlinx.serialization.json.Json.parseToJsonElement(LEAD_PICKS_REPLY
            .replace("LM Studio", "Ollama").replace("local/reader-7b", "gpt-oss:120b-cloud")).leadRun()))
        show { DeskLeadCard(run.value, "session", true) { _, _, _ -> } }
        fits("Cost unknown")
        fits("Ollama receives your goal, the folder names, the text files in each task’s folder and the changes made there.")
        compose.onNodeWithText("Free on your PC").assertDoesNotExist()
        compose.onNodeWithText("Ollama on your PC reads", substring = true).assertDoesNotExist()
    }

    @Test fun leadReviewNamesChangedCheckFilesOnlyNextToAPass() {
        val run = checkNotNull(kotlinx.serialization.json.Json.parseToJsonElement(LEAD_REPLY.replace("plan-review", "ready")).leadRun())
        val file = DeskLeadFile("src/a.md", "@@ -1 +1 @@\n-one\n+two\n")
        val plain = DeskLeadReview("run-1", "review-1", "main", "aaaaaaaaaaaa", "bbbbbbbbbbbb", false, "passed", listOf(file))
        val path = "src/features/export/receipt-column.test.ts"
        val review = mutableStateOf<DeskLeadReview?>(null)
        show { review.value?.let { DeskLeadReviewPanel(it, run, "session", true, null, {}, {}, { _, _, _ -> }) { _, _, _ -> } } }
        compose.runOnIdle { review.value = plain.copy(touched = listOf(path)) }
        val warning = "This work also changed files that decide what your checks do. Read these changes yourself before you rely on a pass:"
        fun end() = compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Approve and apply"))
        end()
        for (text in listOf(warning, path)) compose.onNodeWithText(text, useUnmergedTree = true).assertExists().assertTextFits()
        compose.onNodeWithText("Approve and apply").assertExists()
        for (other in listOf(plain, plain.copy(tested = "off", touched = listOf(path)))) {
            compose.runOnIdle { review.value = other }
            end()
            compose.onNodeWithText(warning).assertDoesNotExist()
        }
    }

    @Test fun leadCardLetsACappedTaskContinueWithTheAmountsShown() {
        fun capped(value: String) = checkNotNull(kotlinx.serialization.json.Json.parseToJsonElement(LEAD_PICKS_REPLY.replace("plan-review", "running")
            .replaceFirst("\"state\":\"waiting\"", "\"state\":\"capped\",\"capped\":$value")).leadRun())
        val run = mutableStateOf(capped("""{"spentMicros":90000,"capMicros":100000,"raise":{"addMicros":100000,"runCapMicros":2500000}}"""))
        val chosen = mutableListOf<Pair<Int, Int?>>()
        val allowed = mutableListOf<Pair<Int, DeskLeadRaise>>()
        show {
            DeskLeadCard(run.value, "session", true, { task, model -> chosen.add(task.number to model) },
                { task, raise -> allowed.add(task.number to raise) }) { _, _, _ -> }
        }
        fits("Paused near its cap")
        fits("This task has used US$0.09 of its US$0.10 cap.")
        press("Continue with US$0.10 more and raise the run’s cap to US$2.50")
        press("Change model for task 1")
        press("LM Studio: local/reader-7b")
        press("Leave it out")
        compose.runOnIdle {
            assertEquals(listOf(1 to DeskLeadRaise(100_000, 2_500_000)), allowed)
            assertEquals(listOf(1 to 0, 1 to null), chosen)
            run.value = capped("""{"spentMicros":0,"capMicros":0,"raise":{"addMicros":100000}}""")
        }
        fits("Too little of the run’s cap is left to start this task.")
        press("Continue with US$0.10 more")
        compose.runOnIdle { run.value = capped("""{"spentMicros":90000,"capMicros":100000}""") }
        fits("This run can’t get a higher cap.")
        compose.onNodeWithText("Continue", substring = true).assertDoesNotExist()
        fits("Leave it out")
    }

    @Test fun leadCardUsesPlainWordsForNewerStatesAndDecisions() {
        val kinds = mapOf("cap-asked" to "paused a task near the spending cap", "cap-raised" to "let a task spend more", "task-stopped" to "left a capped task out",
            "checks-started" to "started the checks on the combined result", "checks-passed" to "checked the combined result and everything passed",
            "checks-failed" to "found that the combined result fails a check", "checks-off" to "turned checks off for this project",
            "race-set" to "set up a race", "race-off" to "ended a race on the plan", "race-entered" to "finished one version in a race",
            "race-kept" to "kept one version of a raced task", "fix-started" to "had a worker fix what the review found",
            "sent-back" to "sent a finished task back",
            "no-changes" to "got no changes from a worker that said it was finished",
            "undone" to "undid the applied work on your branch",
            "whole-accepted" to "reviewed all changes together and found no problem",
            "whole-rejected" to "reviewed all changes together and found problems",
            "whole-unreviewed" to "finished without a review of all changes together",
            "future-kind" to "future-kind")
        val log = kinds.keys.withIndex().joinToString(",") { (index, kind) -> """{"seq":${index + 3},"at":3000,"by":"lead","kind":"$kind"}""" }
        val run = leadRun {
            it.replace("plan-review", "running").replaceFirst("\"state\":\"waiting\"", "\"state\":\"entered\"")
                .replaceFirst("\"state\":\"waiting\"", "\"state\":\"future-state\"").replace("\"log\":[", "\"log\":[$log,")
        }
        show { DeskLeadCard(run, "session", true) { _, _, _ -> } }
        fits("Finished, waiting to be compared")
        fits("future-state")
        press("Decision log (${kinds.size + 2})")
        for (text in kinds.values) fits("Lead: $text")
    }

    @Test fun finishedWorkShowsEveryChangeBeforeItCanBeApproved() {
        val run = leadRun {
            it.replace("plan-review", "ready").replace("\"full\":false", "\"full\":false,\"canReview\":true,\"check\":\"failed\"").replaceFirst("\"state\":\"waiting\"", "\"state\":\"done\"")
        }
        val file = DeskLeadFile("src/a.md", "--- a/src/a.md\n+++ b/src/a.md\n@@ -1 +1,2 @@\n-one\n+two\n+three\n")
        val whole = DeskLeadReview("run-1", "review-1", "main", "aaaaaaaaaaaa", "bbbbbbbbbbbb", false, "passed", listOf(file))
        val review = mutableStateOf<DeskLeadReview?>(null)
        val problem = mutableStateOf<String?>(null)
        val events = mutableListOf<Any?>()
        show {
            DeskLeadCard(run, "session", true, review = { events.add("open") }) { _, _, _ -> }
            review.value?.let {
                DeskLeadReviewPanel(it, run, "session", true, problem.value, { events.add("close") }, { events.add("approve") },
                    { path, line, note -> events.add(Triple(path, line, note)) }) { task, note, output -> events.add(Triple(task.number, note, output)) }
            }
        }
        fits("The work is on its own branch. Review it here or on your PC.")
        fits("A check failed on the PC.")
        press("Review changes")
        compose.runOnIdle { review.value = whole }
        fun reach(label: String) = compose.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasText(label)).let { compose.onNodeWithText(label, useUnmergedTree = true).assertIsDisplayed() }
        reach("Files changed: 1. Into main, aaaaaaaaaaaa → bbbbbbbbbbbb").assertTextFits()
        reach("-one")
        reach("+three").performClick()
        reach("Comment on line 2")
        compose.onNodeWithContentDescription("What should change here?").performTextInput("Say four")
        reach("Approve and apply")
        compose.onNodeWithText("Approve and apply").assertIsNotEnabled()
        reach("Send comment").performClick()
        reach("Cancel").performClick()
        reach("Approve and apply").performClick()
        compose.onNodeWithText("Apply to main?").assertIsDisplayed()
        compose.onNodeWithText("Apply").performClick()
        reach("Ask for a change").performClick()
        reach("What should change?")
        compose.onNodeWithContentDescription("What should change?").performTextInput("Shorter")
        reach("Include the end of the failed check’s output")
        reach("Send back").performClick()
        compose.runOnIdle {
            assertEquals(listOf("open", Triple("src/a.md", 2, "Say four"), "approve", Triple(1, "Shorter", true)), events)
            problem.value = LEAD_DENIED
            review.value = whole.copy(review = null, files = listOf(file, DeskLeadFile("logo.png", null)))
        }
        compose.onNodeWithText("Your PC didn’t accept this. Refresh, then review the latest plan or check the run there.").assertIsDisplayed()
        reach("This file can’t be shown here. Review it on your PC.")
        reach("Part of this can’t be shown or approved here. Finish the review on your PC.")
        compose.onNodeWithText("Approve and apply").assertDoesNotExist()
        compose.runOnIdle { review.value = whole.copy(review = null, tested = "needed") }
        reach("Run your checks on the PC, then open this again to approve it.")
        compose.onNodeWithText("Approve and apply").assertDoesNotExist()
    }

    @Test fun leadCardOffersNoDecisionForAnIncompletePlanOrFinishedWork() {
        val run = mutableStateOf(leadRun { it.replace("Add a receipt", "Add [hidden]") })
        show { DeskLeadCard(run.value, "session", true) { _, _, _ -> } }
        fits("Part of this plan can’t be shown here. Review it on your PC.")
        compose.onNodeWithText("Approve and start").assertDoesNotExist()
        fits("Stop run")
        compose.runOnIdle { run.value = leadRun { it.replace("plan-review", "ready").replace("\"full\":false", "\"full\":true,\"branch\":\"orbit/lead-1234\"") } }
        for (text in listOf("The work is on its own branch. Review and apply it on your PC.", "Branch: orbit/lead-1234", "Full autonomy on")) fits(text)
        for (text in listOf("Approve and start", "Decline", "Continue", "Stop run")) compose.onNodeWithText(text).assertDoesNotExist()
    }
}
