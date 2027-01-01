package com.hydrogen.ai.ui.lecture

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import com.hydrogen.ai.lecture.LectureFlashcard
import com.hydrogen.ai.lecture.LectureNote
import com.hydrogen.ai.lecture.LectureSegment
import com.hydrogen.ai.lecture.StudyMaterials
import com.hydrogen.ai.ui.createNamedComposeRule
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w411dp-h891dp-mdpi")
class LectureScreenTest {
    @get:Rule val compose = createNamedComposeRule()

    private val calls = mutableListOf<String>()
    private var scene by mutableStateOf(LectureScreenState(supported = true, modelReady = false))
    private val actions = object : LectureActions {
        override fun close() { calls += "close" }
        override fun select(id: String) { calls += "select" }
        override fun startRecording() { calls += "record" }
        override fun stopRecording() { calls += "stop" }
        override fun downloadModel() { calls += "download" }
        override fun cancelDownload() { calls += "cancel-download" }
        override fun transcribe() { calls += "transcribe" }
        override fun cancelTranscription() { calls += "cancel-transcribe" }
        override fun generateStudy() { calls += "study" }
        override fun updateNote(index: Int, text: String) { calls += "note" }
        override fun updateCard(index: Int, question: String, answer: String) { calls += "card" }
        override fun deleteLecture() { calls += "delete" }
    }

    private fun show() = compose.setContent { HydrogenAITheme(darkTheme = true) { LectureScreen(scene, actions) } }
    private fun scrollTo(text: String) {
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))
    }

    @Test fun explicitConsentPrecedesRecordingAndStopStaysVisible() {
        show()
        compose.onNodeWithText("Audio uses about 115 MB per hour.").assertIsDisplayed()
        compose.onNodeWithText("Record lecture").performClick()
        compose.onNodeWithText("Before recording").assertExists()
        compose.runOnIdle { assertEquals(emptyList<String>(), calls) }
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(emptyList<String>(), calls) }

        compose.onNodeWithText("Record lecture").performClick()
        compose.onNodeWithText("I have permission").performClick()
        compose.runOnIdle {
            assertEquals(listOf("record"), calls)
            scene = scene.copy(recording = true, elapsedMs = 62_000L)
        }
        compose.onNodeWithText("Recording").assertIsDisplayed()
        compose.onNodeWithText("Stop recording").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("record", "stop"), calls) }
    }

    @Test fun unsupportedPhoneCannotStartAndDownloadRequiresAnExplicitAction() {
        scene = scene.copy(supported = false)
        show()
        compose.onNodeWithText("Record lecture").assertIsNotEnabled()
        compose.runOnIdle {
            assertEquals(emptyList<String>(), calls)
            scene = scene.copy(supported = true)
        }
        scrollTo("Download speech model")
        compose.onNodeWithText("About 59.7 MB. MIT license. Downloads only over Wi-Fi.").assertExists()
        compose.onNodeWithText("Download speech model").performClick()
        compose.runOnIdle {
            assertEquals(listOf("download"), calls)
            scene = scene.copy(modelProgress = 0)
        }
        scrollTo("Cancel download")
        compose.onNodeWithText("Downloading speech model: 0%").assertExists()
        compose.onNodeWithText("Cancel download").performClick()
        compose.runOnIdle { assertEquals(listOf("download", "cancel-download"), calls) }
    }

    @Test fun studyAnswersStartHiddenAndDeletionAsksBeforeRemovingAnything() {
        val item = LectureItem("saved", 1000, 4000, LectureViewStatus.TRANSCRIBED)
        scene = scene.copy(modelReady = true, recordings = listOf(item), current = item,
            transcript = listOf(LectureSegment(1000, 4000, "Plants use sunlight.")),
            material = StudyMaterials(
                listOf(LectureNote(1000, "Plants use sunlight.")),
                listOf(LectureFlashcard(1000, "Plants use ….", "sunlight"))
            ))
        show()
        scrollTo("Show answer")
        compose.onNodeWithText("sunlight").assertDoesNotExist()
        compose.onNodeWithText("Show answer").performClick()
        compose.onNodeWithText("sunlight").assertExists()
        compose.onNodeWithText("Hide answer").performClick()
        compose.onNodeWithText("sunlight").assertDoesNotExist()

        scrollTo("Delete recording")
        compose.onNodeWithText("Delete recording").performClick()
        compose.onNodeWithText("Delete this recording?").assertExists()
        compose.runOnIdle { assertEquals(emptyList<String>(), calls) }
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(emptyList<String>(), calls) }
    }
}
