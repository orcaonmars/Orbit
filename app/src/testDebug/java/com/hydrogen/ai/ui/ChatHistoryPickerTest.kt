package com.hydrogen.ai.ui

import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import com.hydrogen.ai.model.Conversation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class ChatHistoryPickerTest {
    @get:Rule val compose = createComposeRule()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val app = RuntimeEnvironment.getApplication()
    private val uri = Uri.parse("content://history-fixture/document")
    private var selected: Uri? = uri
    private var launches = 0
    private var reads = 0
    private var saves = 0
    private val saved = emptyList<Conversation>()
    private val session = ChatHistoryImport(scope, { saved }, { 1L }) {
        assertEquals("Old notes", it.additions.single().title)
        saves++
        true
    }

    @After fun close() = scope.cancel()

    private fun setup() {
        shadowOf(app.contentResolver).registerInputStreamSupplier(uri) {
            check(Looper.myLooper() != Looper.getMainLooper())
            reads++
            "[$EXPORT_CHAT,$EXPORT_CHAT,{}]".byteInputStream()
        }
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?
                ) {
                    val intent = contract.createIntent(app, input)
                    assertTrue(contract is ActivityResultContracts.OpenDocument)
                    assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
                    assertTrue(intent.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, false))
                    assertTrue("application/json" in (input as Array<*>))
                    launches++
                    dispatchResult(requestCode, selected)
                }
            }
        }
        compose.atLargeType {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                StudioSettingsScreen(TextFieldValue("chatgpt"), {}, onPersonal = {}, onMemory = {},
                    onAppearance = null, onPrivacy = {}, onDesktop = {}, onModels = {}, onAbout = {},
                    onBackup = {}, onRestore = {}, onExportMarkdown = {}, onDismiss = {},
                    onImportHistory = rememberHistoryImporter(session))
            }
        }
    }

    private fun choose() {
        compose.onNodeWithText("Import chats").performScrollTo().assertHasClickAction().performClick()
        compose.waitUntil(10_000) {
            shadowOf(Looper.getMainLooper()).idle()
            session.stage.value !is ChatHistoryImport.Stage.Reading
        }
        compose.waitForIdle()
    }

    @Test fun thePickerPreviewsCountsAtLargeTypeAndRequiresAnExplicitImport() {
        setup()
        compose.onNodeWithText("Import chats", useUnmergedTree = true).performScrollTo().assertTextFits()
        compose.onNodeWithText("Choose conversations.json", substring = true, useUnmergedTree = true)
            .performScrollTo().assertTextFits()
        assertEquals(0, reads)
        choose()
        compose.onNodeWithText("Import \u201cOld notes\u201d?").assertIsDisplayed().assertTextFits()
        compose.onNodeWithText("1 chat is already here and was left out.", substring = true).assertIsDisplayed().assertTextFits()
        compose.onNodeWithText(".\n\nNothing is sent", substring = true).assertExists()
        compose.onNodeWithText("Private text", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Cancel").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(0, saves)
        choose()
        compose.onNodeWithText("Import").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Imported \u201cOld notes\u201d.").assertIsDisplayed().assertTextFits()
        assertEquals(2, launches)
        assertEquals(2, reads)
        assertEquals(1, saves)
    }

    @Test fun cancellingOrSelectingAnInternalDocumentDoesNothing() {
        setup()
        selected = null
        choose()
        assertNull(session.stage.value)
        for (source in listOf(
            "content://${app.packageName}.fileprovider/private",
            "content://${app.packageName}.fileprovider./private",
            "content://${app.packageName}.other/private"
        )) {
            selected = Uri.parse(source)
            shadowOf(app.contentResolver).registerInputStreamSupplier(selected!!) {
                reads++
                "[$EXPORT_CHAT]".byteInputStream()
            }
            choose()
            compose.onNodeWithText("Orbit can’t import this file", substring = true).assertIsDisplayed().assertTextFits()
            compose.onNodeWithText("OK").performClick()
        }
        assertEquals(0, reads)
        assertEquals(0, saves)
    }
}
