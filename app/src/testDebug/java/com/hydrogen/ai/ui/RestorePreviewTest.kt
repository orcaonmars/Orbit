package com.hydrogen.ai.ui

import android.content.res.Configuration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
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
            "5 photos or files from these chats aren’t in the backup. Only their names come back.",
            "Backups never hold photos, files, drafts or keys.")) {
            compose.onNodeWithText(text).assertIsDisplayed()
        }
        assertFalse(review.answer.isCompleted)
        compose.onNodeWithText("Restore").performClick()
        assertEquals(RestoreChoice(), review.answer.getCompleted())
    }

    @Test fun aSeparateCopyIsOffUntilChosenAndNamesItsTitle() {
        val review = show(RestorePreview(0, 0, alreadyHere = 1, fullerChats = 1, fullerMessages = 4))
        compose.onNodeWithText("This backup has more messages").assertIsDisplayed()
        compose.onNodeWithText("1 chat on this phone lacks messages that this backup has: 4 messages.").assertIsDisplayed()
        compose.onNodeWithText("Its title ends with “(from backup)”. The chat on this phone stays as it is.", substring = true).assertExists()
        compose.onNodeWithText("Restore").assertIsNotEnabled()
        compose.onNodeWithText("Add the backup’s version as a separate copy").assertIsOff().performClick().assertIsOn()
        compose.onNodeWithText("Restore").performClick()
        assertEquals(RestoreChoice(" (from backup)"), review.answer.getCompleted())
    }

    @Test fun newChatsCanBeRestoredWithoutTheCopies() {
        val review = show(RestorePreview(1, 2, alreadyHere = 1, fullerChats = 1, fullerMessages = 1))
        compose.onNodeWithText("Restore 1 chat?").assertIsDisplayed()
        compose.onNodeWithText("Restore").performClick()
        assertEquals(RestoreChoice(), review.answer.getCompleted())
    }

    @Test fun aBackupWithNothingNewSaysWhyAndOffersNoRestore() {
        val review = show(RestorePreview(0, 0, alreadyHere = 1))
        compose.onNodeWithText("Nothing to restore").assertIsDisplayed()
        compose.onNodeWithText("1 chat is already on this phone and won’t change.").assertIsDisplayed()
        compose.onNodeWithText("Restore").assertDoesNotExist()
        compose.onNodeWithText("OK").performClick()
        assertEquals(null, review.answer.getCompleted())
    }

    @Test fun anEmptyBackupIsNamedAndChineseHasEveryLine() {
        assertTrue("This backup has no chats in it." in RestorePreview(0, 0).lines(app.resources))
        val chinese = app.createConfigurationContext(Configuration(app.resources.configuration).apply { setLocale(Locale.SIMPLIFIED_CHINESE) }).resources
        val preview = RestorePreview(1, 2, 3, 4, 5, 6, 7, 8, 9)
        assertEquals("要恢复 1 个对话吗？", preview.title(chinese))
        assertTrue(preview.lines(chinese).none { line -> line.any { it in 'a'..'z' } })
        assertEquals(9, preview.lines(chinese).size)
        assertEquals("这份备份里有更多消息", preview.copy(chats = 0).title(chinese))
        assertEquals("（来自备份）", chinese.getString(com.hydrogen.ai.R.string.restore_copy_suffix))
    }
}
