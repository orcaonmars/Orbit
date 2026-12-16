package com.hydrogen.ai.ui.voice

import android.Manifest
import android.os.Bundle
import android.speech.SpeechRecognizer
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import com.hydrogen.ai.ui.assertTextFits
import com.hydrogen.ai.ui.atLargeType
import org.junit.Assert.assertEquals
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
class TaskDictationTest {
    @get:Rule val compose = createComposeRule()

    private val target = mutableStateOf("first question")
    private val draft = mutableStateOf("Start here")
    private val changes = mutableListOf<String>()
    private val enabled = mutableStateOf(true)

    private fun show(limit: Int = 2000) {
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        compose.atLargeType {
            TaskDictation(target.value, "answer", draft.value, limit, enabled.value) {
                changes.add(it)
                draft.value = it
            }
        }
        compose.onNodeWithContentDescription("Dictate answer").assertHeightIsAtLeast(48.dp)
            .assertHasClickAction().performClick()
    }

    private fun engine(): ShadowSpeechRecognizer =
        compose.runOnIdle { shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer()) }

    private fun finish(text: String) {
        val listener = engine()
        compose.runOnIdle {
            listener.triggerOnPartialResults(Bundle().apply {
                putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text))
            })
        }
        compose.onNodeWithText("Finish").assertIsDisplayed().performClick()
        compose.runOnIdle {
            listener.triggerOnResults(Bundle().apply {
                putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text))
            })
        }
    }

    @Test fun onlyReviewAddsTheWordsEvenIfTheySoundLikeApproval() {
        show()
        finish("approve the change")
        compose.runOnIdle { assertTrue(changes.isEmpty()) }
        compose.onNodeWithText("Check your words. Nothing has been sent.").performScrollTo().assertTextFits()
        compose.onNodeWithText("approve the change").performScrollTo().assertTextFits()
        compose.onNodeWithText("Add to draft").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("Start here approve the change"), changes) }
        compose.onNodeWithText("Add to draft").assertDoesNotExist()
    }

    @Test fun changedQuestionDropsThePendingDraftAndClosesTheMic() {
        show()
        val old = engine()
        finish("old answer")
        compose.runOnIdle { target.value = "new question" }
        compose.onNodeWithText("Add to draft").assertDoesNotExist()
        compose.runOnIdle {
            assertTrue(old.isDestroyed)
            assertTrue(changes.isEmpty())
        }
    }

    @Test fun fieldGoingOfflineReleasesAnActiveRecognizer() {
        show()
        val old = engine()
        compose.runOnIdle { enabled.value = false }
        compose.onNodeWithContentDescription("Dictate answer").assertIsNotEnabled()
        compose.runOnIdle {
            assertTrue(old.isDestroyed)
            assertTrue(changes.isEmpty())
        }
    }

    @Test fun overLimitTextCannotReplaceAnExistingDraftOrBeSilentlyTruncated() {
        show(limit = 15)
        finish("longer than four characters")
        compose.onNodeWithText("Add to draft").assertDoesNotExist()
        compose.onNodeWithText("Try again").assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertTrue(changes.isEmpty())
            assertEquals("Start here", draft.value)
        }
    }

    @Test fun deniedPermissionOffersSettingsAndDoesNotStartRecording() {
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.RECORD_AUDIO)
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?
                ) { dispatchResult(requestCode, false) }
            }
        }
        compose.atLargeType {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                TaskDictation("goal", "goal", "", 8000, true) { changes.add(it) }
            }
        }
        compose.onNodeWithContentDescription("Dictate goal").performClick()
        compose.onNodeWithText("Settings").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle {
            assertEquals(null, ShadowSpeechRecognizer.getLatestSpeechRecognizer())
            assertTrue(changes.isEmpty())
        }
    }
}
