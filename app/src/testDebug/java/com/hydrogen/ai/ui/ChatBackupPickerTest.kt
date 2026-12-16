package com.hydrogen.ai.ui

import android.net.Uri
import android.os.Looper
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.input.TextFieldValue
import androidx.core.app.ActivityOptionsCompat
import com.hydrogen.ai.data.ChatBackupCodec
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import java.io.ByteArrayOutputStream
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
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class ChatBackupPickerTest {
    @get:Rule val compose = createComposeRule()

    @Test fun settingsOpensThePickerOnlyForVerifiedJsonAndReadsTheWrittenFileBack() {
        val output = ByteArrayOutputStream()
        val uri = Uri.parse("content://backup-test/document")
        val resolver = shadowOf(RuntimeEnvironment.getApplication().contentResolver)
        resolver.registerOutputStream(uri, output)
        resolver.registerInputStreamSupplier(uri) { output.toByteArray().inputStream() }
        var launches = 0
        val picker = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?
                ) {
                    assertTrue(contract is ActivityResultContracts.CreateDocument)
                    assertEquals("orbit-chats-backup.json", input)
                    launches++
                    dispatchResult(requestCode, uri)
                }
            }
        }
        val row = ChatMessage("m", "c", MessageRole.USER, "fixture", 1L)
        val chat = Conversation("saved", "Notes", 1L, 2L, messages = listOf(row))
        val state = ChatUiState(isLoading = false, conversations = listOf(chat))
        val session = ChatBackupExport({ state }) { 2L }
        compose.atLargeType {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                StudioSettingsScreen(
                    TextFieldValue("JSON"), {}, onPersonal = {}, onMemory = {}, onModels = {},
                    onAppearance = null, onPrivacy = {}, onDesktop = {}, onCompanion = {},
                    onAbout = {}, onBackup = rememberBackupExporter(session), onRestore = {},
                    onExportMarkdown = {}, onDismiss = {}
                )
            }
        }
        compose.onNodeWithText("Save chat text and versions as JSON.", substring = true, useUnmergedTree = true)
            .performScrollTo().assertTextFits()
        compose.onNodeWithText("Back up chats").performScrollTo().assertHasClickAction().performClick()
        val main = shadowOf(Looper.getMainLooper())
        compose.waitUntil(10_000) {
            main.idle()
            ShadowToast.getTextOfLatestToast() != null
        }
        assertEquals("Chats backed up.", ShadowToast.getTextOfLatestToast())
        assertEquals(1, launches)
        val read = ChatBackupCodec.readText(output.toByteArray().inputStream()) as ChatBackupCodec.ReadResult.Success
        val result = ChatBackupCodec.decode(read.text) as ChatBackupCodec.DecodeResult.Success
        assertEquals("fixture", result.conversations.single().messages.single().content)
    }
}
