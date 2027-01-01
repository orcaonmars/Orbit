package com.hydrogen.ai.desktop

import android.Manifest
import android.graphics.Bitmap
import android.os.Bundle
import android.speech.SpeechRecognizer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.ui.assertTextFits
import com.hydrogen.ai.ui.atLargeType
import com.hydrogen.ai.ui.createNamedComposeRule
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import java.io.ByteArrayOutputStream
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSpeechRecognizer

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class DeskGoalLayoutTest {
    @get:Rule val compose = createNamedComposeRule()

    private val form = DeskGoalForm(1)
    private val ready = mutableStateOf(true)
    private val hasRun = mutableStateOf(true)
    private val sent = mutableListOf<DeskGoalStart>()
    private val events = mutableListOf<String>()

    private fun show(offer: String? = GOAL_OFFER) {
        form.show(offer?.let { Json.parseToJsonElement(it).goalOffer() })
        compose.atLargeType {
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                DeskGoalPage(form, "session", ready.value, hasRun.value, { events.add("close") }, { events.add("run") }, { events.add("again") }) { sent.add(it) }
            }
        }
    }

    private fun fits(label: String) =
        compose.onNodeWithText(label, useUnmergedTree = true).performScrollTo().assertIsDisplayed().assertTextFits()
    private fun draft() = compose.onNodeWithText("Draft a plan").performScrollTo()
    private fun hear(vararg words: String) = Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(*words)) }

    @Test fun showsEverythingThatIsSentAndSendsItOnOnePress() {
        show()
        compose.onNodeWithContentDescription("Goal").performTextInput("Add a total")
        fits("Lead: OpenAI: gpt-5.5, high reasoning")
        fits("Worker: LM Studio: local/reader-7b, on the PC")
        fits("Choice for each task: balanced")
        fits("Models on the PC come first.")
        fits("Making the plan can cost money, within this cap.")
        fits("The lead makes a plan first. Workers wait until you approve it.")
        fits("Enter an amount from US$0.01 to US$1000.00.")
        draft().assertIsNotEnabled()
        compose.onNodeWithText("Spending cap (US$)").performScrollTo().performTextInput("2.5")
        fits("Your PC gets a cap of US$2.50 for this goal.")
        draft().assertHeightIsAtLeast(48.dp).assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(DeskGoalStart(form.offer!!.projects.first(), "Add a total", 2.5, null), sent.single())
        }
    }

    private fun withShot(offer: String) {
        form.goal = "Fix it"
        form.cap = "2"
        form.picture = DeskGoalPicture(ByteArrayOutputStream().also {
            Bitmap.createBitmap(90, 200, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 85, it)
        }.toByteArray())
        show(offer)
    }

    @Test fun showsTheScreenshotAndTheOneModelThatReadsIt() {
        withShot(GOAL_OFFER_LOOK)
        compose.onNodeWithContentDescription("The screenshot that goes with this goal").performScrollTo().assertIsDisplayed()
        fits("LM Studio: local/reader-7b, on the PC reads it and writes down what it sees.")
        fits("Your PC gets a smaller copy. Check that it shows nothing private.")
        draft().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(form.picture, sent.single().picture) }
        compose.onNodeWithText("Remove screenshot").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertNull(form.picture) }
    }

    @Test fun aScreenshotNobodyCanReadHoldsTheGoalUntilItIsRemoved() {
        withShot(GOAL_OFFER)
        fits("None of this project’s models can read a screenshot. Remove it, or choose other models on the PC.")
        draft().assertIsNotEnabled()
        compose.onNodeWithText("Remove screenshot").performScrollTo().performClick()
        draft().assertIsEnabled()
    }

    @Test fun aProjectWithoutModelsCanBeSeenButNotChosen() {
        show()
        fits("Greenhouse")
        fits("Start its first goal on the PC.")
        compose.onNodeWithText("Greenhouse").assertIsNotEnabled().performClick()
        compose.onNodeWithText("Observatory").performScrollTo().assertIsSelected()
        compose.runOnIdle { assertEquals("f1", form.project?.folder?.id) }
    }

    @Test fun namesEveryCopyAndAsksForItsDeletionSeparately() {
        form.goal = "Add a total"
        form.cap = "2"
        show(GOAL_OFFER_LAST)
        fits("A new goal deletes these copies. Their changes never joined the result.")
        fits("3 changed files")
        fits("src/receipt.ts")
        fits("And 2 more files")
        fits("The PC couldn’t read this copy.")
        fits("The branch orbit/receipts stays.")
        draft().assertIsNotEnabled()
        compose.onNodeWithText("Clear the last run and delete these copies").performScrollTo().assertIsOff().assertHeightIsAtLeast(48.dp).performClick()
        draft().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals("clear-1", sent.single().clear) }
    }

    @Test fun aRunOnlyThePcCanClearOffersNoAgreement() {
        form.goal = "Add a total"
        form.cap = "2"
        show(GOAL_OFFER_LAST.replace("\"clear\":\"clear-1\",", ""))
        fits("Clear the last run on the PC first.")
        compose.onAllNodesWithText("Clear the last run and delete these copies").assertCountEquals(0)
        draft().assertIsNotEnabled()
    }

    @Test fun aRunUnderWayLeadsToThatRunOrSaysWhereItIs() {
        show(GOAL_OFFER.dropLast(1) + ",\"busy\":true}")
        fits("A run is under way on the PC.")
        compose.onAllNodesWithText("Draft a plan").assertCountEquals(0)
        compose.onNodeWithText("Open the run").performClick()
        compose.runOnIdle { assertEquals(listOf("run"), events); hasRun.value = false }
        fits("Its project isn’t shared with this phone. Check it on the PC.")
        compose.onAllNodesWithText("Open the run").assertCountEquals(0)
    }

    @Test fun aFailedReadCanBeTriedAgain() {
        form.problem = GOAL_UNREAD
        show(null)
        fits("Your PC couldn’t say where a goal can start. Try again, or start it there.")
        compose.onNodeWithText("Try again").performClick()
        compose.onNodeWithContentDescription("Close the new goal").performClick()
        compose.runOnIdle { assertEquals(listOf("again", "close"), events) }
    }

    @Test fun aRefusalStaysAboveTheKeptWords() {
        form.goal = "Add a total"
        show()
        compose.runOnIdle { form.problem = "The models for this project changed. Look at them again." }
        compose.onNodeWithText("The models for this project changed. Look at them again.", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle { assertEquals("Add a total", form.goal) }
    }

    @Test fun aGoalThatIsTooLongSaysHowMuchHasToGo() {
        form.goal = "a".repeat(1002)
        form.cap = "2"
        show()
        fits("Shorten this goal by 2 characters.")
        draft().assertIsNotEnabled()
    }

    @Test fun heldWordsLandInTheFieldAndOnlyAPressSendsThem() {
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        form.goal = "Add a total"
        form.cap = "2"
        show()
        fits("Speech is turned into text on this phone.")
        compose.onNodeWithText("Hold to talk", useUnmergedTree = true).performScrollTo().performTouchInput { down(center) }
        compose.onNodeWithText("Release to add your words", useUnmergedTree = true).assertTextFits()
        val listener = compose.runOnIdle { shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer()) }
        compose.runOnIdle { listener.triggerOnPartialResults(hear("and send it now")) }
        // Nothing can be sent while words are still on their way.
        compose.onNodeWithText("Draft a plan").assertIsNotEnabled()
        compose.onNodeWithText("Release to add your words", useUnmergedTree = true).performTouchInput { advanceEventTime(1000); up() }
        compose.runOnIdle { listener.triggerOnResults(hear("and send it now")) }
        compose.runOnIdle {
            assertEquals("Add a total and send it now", form.goal)
            assertTrue(sent.isEmpty())
        }
        draft().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals("Add a total and send it now", sent.single().goal) }
    }

    @Test fun losingTheConnectionDropsTheRecording() {
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        show()
        compose.onNodeWithText("Hold to talk", useUnmergedTree = true).performScrollTo().performTouchInput { down(center) }
        val listener = compose.runOnIdle { shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer()) }
        compose.runOnIdle { ready.value = false }
        compose.runOnIdle {
            assertTrue(listener.isDestroyed)
            assertEquals("", form.goal)
        }
    }

    @Test fun withoutSpeechTheFieldStillWorks() {
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(false)
        show()
        compose.onAllNodesWithText("Hold to talk", useUnmergedTree = true).assertCountEquals(0)
        compose.onNode(hasContentDescription("Goal")).performTextInput("Typed")
        compose.runOnIdle { assertEquals("Typed", form.goal); assertNull(form.capUsd) }
    }

    @Test fun aNewProjectStartsWithThePcsDefaultModelsAndStillNeedsACap() {
        form.goal = "Add a total"
        show(GOAL_OFFER.replace("\"name\":\"Greenhouse\"", "\"name\":\"Greenhouse\",\"choice\":\"choice-d\",\"use\":" +
            "{\"lead\":{\"provider\":\"OpenAI\",\"model\":\"gpt-5.5\"},\"workers\":[{\"provider\":\"OpenAI\",\"model\":\"gpt-5.5\"}]," +
            "\"preset\":\"balanced\",\"paid\":true,\"defaults\":true}"))
        fits("Uses your PC’s default models.")
        compose.onNodeWithText("Greenhouse").performScrollTo().assertIsEnabled().performClick()
        fits("These are the models you last used for a goal on this PC. Start a goal there to choose others for this project.")
        draft().assertIsNotEnabled()
        compose.onNodeWithText("Spending cap (US$)").performScrollTo().performTextInput("2")
        draft().assertIsEnabled().performClick()
        compose.runOnIdle {
            val use = sent.single().project.use!!
            assertEquals("choice-d" to "balanced", use.choice to use.preset)
            assertTrue(use.defaults)
            assertEquals(2.0, sent.single().capUsd, 0.0)
        }
    }
}
