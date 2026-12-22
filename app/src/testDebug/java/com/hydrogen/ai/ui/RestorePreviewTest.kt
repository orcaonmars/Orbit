package com.hydrogen.ai.ui

import android.content.res.Configuration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.util.Locale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w411dp-h875dp-mdpi")
@OptIn(ExperimentalCoroutinesApi::class)
class RestorePreviewTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()

    private fun show(preview: RestorePreview) = RestoreReview(preview).also { review ->
        compose.setContent { HydrogenAITheme(darkTheme = true) { RestorePreviewDialog(review) } }
    }

    @Test fun everyCountIsShownBeforeAnythingIsRestored() {
        val review = show(RestorePreview(3, 42, alreadyHere = 2, damagedChats = 1, damagedMessages = 1, emptyChats = 1, missingFiles = 5))
        for (text in listOf("Restore 3 chats?", "42 messages will be added. Your current chats stay as they are.",
            "2 chats are already on this phone and won’t change.", "1 chat in this file is damaged and can’t be restored.",
            "1 damaged message will be left out.", "1 empty or repeated chat was skipped.",
            "5 photos or files from these chats aren’t in the backup. The text comes back without them.",
            "Backups never hold photos, files, drafts or keys.")) {
            compose.onNodeWithText(text).assertIsDisplayed()
        }
        assertFalse(review.answer.isCompleted)
        compose.onNodeWithText("Restore").performClick()
        assertTrue(review.answer.getCompleted())
    }

    @Test fun aBackupWithNothingNewSaysWhyAndOffersNoRestore() {
        val review = show(RestorePreview(0, 0, alreadyHere = 1))
        compose.onNodeWithText("Nothing to restore").assertIsDisplayed()
        compose.onNodeWithText("1 chat is already on this phone and won’t change.").assertIsDisplayed()
        compose.onNodeWithText("Restore").assertDoesNotExist()
        compose.onNodeWithText("OK").performClick()
        assertFalse(review.answer.getCompleted())
    }

    @Test fun anEmptyBackupIsNamedAndChineseHasEveryLine() {
        assertTrue("This backup has no chats in it." in RestorePreview(0, 0).lines(app.resources))
        val chinese = app.createConfigurationContext(Configuration(app.resources.configuration).apply { setLocale(Locale.SIMPLIFIED_CHINESE) }).resources
        val preview = RestorePreview(1, 2, 3, 4, 5, 6, 7)
        assertEquals("要恢复 1 个对话吗？", preview.title(chinese))
        assertTrue(preview.lines(chinese).none { line -> line.any { it in 'a'..'z' } })
        assertEquals(8, preview.lines(chinese).size)
    }
}
