package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.hydrogen.ai.backup.BackupCopy
import com.hydrogen.ai.backup.FakeFolder
import com.hydrogen.ai.backup.OnlineBackup
import com.hydrogen.ai.data.FakeAndroidKeyStore
import com.hydrogen.ai.mcp.KeystoreMcpVault
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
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
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h740dp-mdpi")
class OnlineBackupScreenTest {
    @get:Rule val compose = createNamedComposeRule()
    private val folder = FakeFolder()
    private val app get() = RuntimeEnvironment.getApplication()
    private val chats = listOf(Conversation("c", "Notes", 1, 2, messages = listOf(ChatMessage("m", "m", MessageRole.USER, "Private words", 2))))
    private var opened: ByteArray? = null

    @Before fun keys() = FakeAndroidKeyStore.install()
    @After fun close() { folder.close(); FakeAndroidKeyStore.remove() }

    private fun until(ready: () -> Boolean) = compose.waitUntil(15_000) { shadowOf(Looper.getMainLooper()).idle(); ready() }
    private fun shown(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun type(label: String, text: String) =
        compose.onNode(hasText(label) and hasSetTextAction()).performScrollTo().performTextInput(text)
    private fun tap(label: String) = compose.onNodeWithText(label).performScrollTo().performClick()

    private fun keep(name: String) {
        val out = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "online-backup").apply { mkdirs() } } ?: return
        compose.waitForIdle()
        val view = (compose.onAllNodes(isRoot()).onLast().fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun show(dark: Boolean = false): OnlineBackup {
        val backup = OnlineBackup(KeystoreMcpVault(app, "orbit_online_backup"), { 1_766_500_000_000 }, rounds = 1_000)
        compose.setContent { HydrogenAITheme(darkTheme = dark) { OnlineBackupDialog(backup, { chats }, { opened = it }) {} } }
        return backup
    }

    private fun connect(secret: String = "correct horse") {
        until { shown("Folder address") }
        type("Folder address", folder.url)
        type("Username", "ann")
        type("Server password", "app-pass")
        type("Backup password", secret)
        type("Backup password again", secret)
    }

    @Test fun connectsBacksUpAndOpensTheBackupAgain() {
        show()
        connect("correct horse")
        keep("connect")
        tap("Connect")
        until { shown("No backup from this phone yet.") }
        assertTrue("Nothing is sent before the tap", folder.files.isEmpty())
        tap("Back up now")
        until { shown("Last backup from this phone") && !shown("No backup from this phone yet.") }
        keep("saved")
        assertFalse("Private words" in folder.files.getValue(BackupCopy.LATEST.file).toString(Charsets.ISO_8859_1))
        tap("Restore latest")
        until { opened != null }
        assertTrue("Private words" in opened!!.decodeToString())
        tap("Restore the one before")
        until { shown("There is no such backup in this folder.") }
        tap("Disconnect")
        until { shown("The backups stay in the folder.") }
        compose.onAllNodesWithText("Disconnect").onLast().performClick()
        until { shown("Folder address") }
        assertEquals(1, folder.files.size)
    }

    @Test fun aBackupFromAnotherPhoneIsNotReplacedWithoutAYes() {
        folder.files[BackupCopy.LATEST.file] = com.hydrogen.ai.backup.SealedBackup.seal(
            "old".byteInputStream(), com.hydrogen.ai.backup.SealedBackup.newKey("their password", 1_000))
        val old = folder.files.getValue(BackupCopy.LATEST.file)
        show(dark = true)
        connect()
        tap("Connect")
        until { shown("No backup from this phone yet.") }
        tap("Restore latest")
        until { shown("This backup was made with another password. Enter that one.") }
        keep("asks")
        type("Backup password", "their password")
        tap("Open backup")
        until { opened != null }
        assertEquals("old", opened!!.decodeToString())
        tap("Back up now")
        until { shown("Replace the backup in this folder?") }
        assertTrue(old.contentEquals(folder.files[BackupCopy.LATEST.file]))
        compose.onNodeWithText("Replace").performClick()
        until { shown("Last backup from this phone") }
        assertTrue(old.contentEquals(folder.files[BackupCopy.EARLIER.file]))
    }

    @Test fun aMistypedBackupPasswordCannotBeUsed() {
        show()
        connect()
        compose.onNodeWithText("Connect").performScrollTo().assertIsEnabled()
        type("Backup password again", "x")
        compose.onNodeWithText("The two backup passwords don’t match.").performScrollTo()
        compose.onNodeWithText("Connect").performScrollTo().assertIsNotEnabled()
        assertTrue(folder.seen.isEmpty())
    }

    @Test @Config(qualifiers = "zh-rCN-w360dp-h740dp-mdpi") fun chineseScreen() {
        show(dark = true)
        until { shown("文件夹地址") }
        keep("connect-zh")
    }
}
