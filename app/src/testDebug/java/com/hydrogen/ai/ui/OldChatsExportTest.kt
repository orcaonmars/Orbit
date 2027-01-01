package com.hydrogen.ai.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.input.TextFieldValue
import androidx.core.app.ActivityOptionsCompat
import com.hydrogen.ai.data.FileConversationStore
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h700dp-mdpi")
class OldChatsExportTest {
    @get:Rule val compose = createNamedComposeRule()
    private val app = RuntimeEnvironment.getApplication()
    private val chats = File(app.filesDir, FileConversationStore.FOLDER)

    @After fun clean() { chats.deleteRecursively() }

    private fun settings(registry: ActivityResultRegistryOwner? = null) = compose.setContent {
        val content = @androidx.compose.runtime.Composable {
            StudioSettingsScreen(TextFieldValue(""), {}, onPersonal = {}, onMemory = {}, onModels = {}, onAppearance = null,
                onPrivacy = {}, onDesktop = {}, onAbout = {}, onBackup = {}, onRestore = {}, onExportMarkdown = {},
                oldChats = rememberOldChats(), onDismiss = {})
        }
        if (registry == null) content() else CompositionLocalProvider(LocalActivityResultRegistryOwner provides registry) { content() }
    }

    @Test fun theRowIsOnlyThereWhenAFileWasKept() {
        settings()
        compose.waitForIdle()
        compose.onNodeWithText("Back up chats").assertExists()
        compose.onNodeWithText("Export old chats file").assertDoesNotExist()
    }

    @Test fun theKeptFileIsSavedByteForByte() {
        chats.mkdirs()
        val bytes = "{\"conversations\":[{\"id\":\"broken ".toByteArray() + byteArrayOf(0, -1, 7)
        val kept = File(chats, "conversations.unreadable-5.json").apply { writeBytes(bytes) }
        val uri = Uri.parse("content://documents.example/old")
        val written = ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStream(uri, written)
        shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { written.toByteArray().inputStream() }
        var asked = ""
        settings(object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                    asked = input.toString()
                    dispatchResult(requestCode, Activity.RESULT_OK, Intent().setData(uri))
                }
            }
        })
        compose.waitUntil(10_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Export old chats file")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Export old chats file").performScrollTo().assertHasClickAction().performClick()
        compose.waitUntil(10_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestNotice() != null
        }
        assertEquals("Old chats file saved.", latestNotice())
        assertEquals("orbit-old-chats.json", asked)
        assertArrayEquals(bytes, written.toByteArray())
        assertTrue(kept.isFile)
    }
}
