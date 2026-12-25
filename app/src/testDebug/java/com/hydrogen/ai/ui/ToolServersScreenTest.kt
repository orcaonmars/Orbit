package com.hydrogen.ai.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.core.net.toUri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.hydrogen.ai.MainActivity
import com.hydrogen.ai.ToolSignInActivity
import com.hydrogen.ai.data.FakeAndroidKeyStore
import com.hydrogen.ai.data.ProfileContext
import com.hydrogen.ai.data.Profiles
import com.hydrogen.ai.mcp.FakeMcpServer
import com.hydrogen.ai.mcp.KeystoreMcpVault
import com.hydrogen.ai.mcp.McpServers
import com.hydrogen.ai.mcp.ToolChoice
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h740dp-mdpi")
class ToolServersScreenTest {
    @get:Rule val compose = createNamedComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()
    private val fake = FakeMcpServer()

    @Before fun keys() = FakeAndroidKeyStore.install()
    @After fun close() { fake.close(); FakeAndroidKeyStore.remove() }

    private fun until(ready: () -> Boolean) = compose.waitUntil(15_000) {
        shadowOf(Looper.getMainLooper()).idle()
        ready()
    }
    private fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun keep(name: String) {
        val out = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "tools").apply { mkdirs() } } ?: return
        val view = (compose.onAllNodes(isRoot()).onLast().fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun addsAServerAndChangesWhatItsToolMayDo() {
        val servers = McpServers.open(app)
        compose.setContent { HydrogenAITheme(darkTheme = true) { ToolServersDialog(servers) {} } }
        until { shown("Add a server") }
        compose.onNode(hasText("Server address") and hasSetTextAction()).performScrollTo().performTextInput("http://example.com")
        compose.onNodeWithText("Add server").performScrollTo().performClick()
        until { shown("Use an address that starts with https://. Plain http works only for this phone.") }

        compose.runOnUiThread { runBlocking { servers.add(fake.url, "Notes", "") } }
        until { shown("Notes") && shown("1 tool") }
        compose.onNodeWithText("Notes").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Echo: Ask").performScrollTo()
        compose.waitForIdle()
        keep("server")
        compose.onNodeWithContentDescription("Echo: Ask").performClick()
        compose.onNodeWithText("Always allow").performClick()
        until { servers.state.value.servers.single().tools.single().choice == ToolChoice.ALLOW }

        compose.onNodeWithText("Remove").performScrollTo().performClick()
        until { shown("Remove Notes?") }
        compose.onAllNodesWithText("Remove").onLast().performClick()
        until { servers.state.value.servers.isEmpty() }
    }

    @Test fun theQuestionShowsEverythingThatWouldBeSent() {
        val arguments = kotlinx.serialization.json.buildJsonObject {
            put("folder", kotlinx.serialization.json.JsonPrimitive("Notes"))
            put("text", kotlinx.serialization.json.JsonPrimitive("safe\u202Egnihton"))
        }
        var ask by androidx.compose.runtime.mutableStateOf(com.hydrogen.ai.mcp.ToolAsk("Notes", "write_note", "Write a note", arguments))
        val answers = mutableListOf<com.hydrogen.ai.mcp.ToolPermit>()
        compose.setContent { HydrogenAITheme(darkTheme = true) { ToolAskDialog(ask) { answers += it } } }
        until { shown("Use this tool?") }
        compose.onNodeWithText("The model wants to use Write a note (write_note) on the server Notes.").assertExists()
        // A character that turns the text around is spelled out.
        compose.onNodeWithText("\"text\": \"safe\\u202egnihton\"", substring = true).assertExists()
        keep("ask")
        // One under the other, as wide as each other, in the order of a question from the PC.
        val answered = listOf("Allow once", "Always allow", "Don’t allow").map { compose.onNodeWithText(it).fetchSemanticsNode().boundsInRoot }
        assertEquals(answered, answered.sortedBy { it.top })
        assertEquals(1, answered.map { it.width }.distinct().size)
        listOf("Don’t allow", "Always allow", "Allow once").forEach { compose.onNodeWithText(it).performClick() }
        assertEquals(listOf(com.hydrogen.ai.mcp.ToolPermit.NO, com.hydrogen.ai.mcp.ToolPermit.ALWAYS, com.hydrogen.ai.mcp.ToolPermit.ONCE), answers)

        compose.runOnUiThread { ask = ask.copy(mayRepeat = true) }
        until { shown("An earlier try at this reply already used tools. This could do the same thing a second time.") }
        assertFalse(shown("Always allow"))
    }

    @Test fun aSecondProfileHasItsOwnEncryptedList() {
        val main = KeystoreMcpVault(ProfileContext(app, Profiles.MAIN))
        val work = KeystoreMcpVault(ProfileContext(app, "0123456789abcdef"))
        main.write("main list")
        work.write("work list")
        assertEquals("main list" to "work list", main.read() to work.read())
        assertFalse(app.getSharedPreferences("orbit_tool_servers", 0).all.values.any { "main list" in it.toString() })
        work.clear()
        assertNull(work.read())
        assertEquals("main list", main.read())
    }

    @Test fun theBrowserOnlyBringsOrbitBack() {
        val answer = Intent(Intent.ACTION_VIEW, (app.packageName + ":/tool-sign-in?code=x&state=y").toUri())
        assertTrue(app.packageManager.queryIntentActivities(answer, 0).any { it.activityInfo.name == ToolSignInActivity::class.java.name })
        val activity = Robolectric.buildActivity(ToolSignInActivity::class.java, answer).create().get()
        val next = shadowOf(activity).nextStartedActivity
        assertEquals(MainActivity::class.java.name, next.component?.className)
        // The answer stays out of the chat screen's intent.
        assertNull(next.data)
        assertNull(next.extras)
        assertTrue(activity.isFinishing)
    }
}
