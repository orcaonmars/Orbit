package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.model.VerificationState
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** One notice and "N more" over a chat, and the words in the top bar. ORBIT_CAPTURE_DIR keeps the pictures. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h640dp-xhdpi")
class ChatNoticesTest {
    @get:Rule val compose = createNamedComposeRule()

    private var pressed = 0
    private val warning = ChatNotice(NoticeKind.WARNING, "This chat has no saved model.", ChatNoticeAction("Keep Gemini") { pressed++ })
    private val info = ChatNotice(NoticeKind.INFO, "This chat is shown as plain text.")
    private val error = ChatNotice(NoticeKind.ERROR, "The key was refused.")
    private var notices by mutableStateOf(listOf(warning, info, error))

    private fun show(dark: Boolean = true) = compose.setContent {
        HydrogenAITheme(darkTheme = dark) {
            Column(Modifier.background(OrbitTheme.colors.bg).fillMaxWidth().height(480.dp)) {
                ChatNotices { room -> NoticeStack(notices, room) }
            }
        }
    }

    @Test fun oneNoticeShowsAndTheOthersOpenOnRequest() {
        show()
        compose.onNodeWithText("This chat has no saved model.").assertIsDisplayed()
        compose.onNodeWithText("This chat is shown as plain text.").assertDoesNotExist()
        compose.onNodeWithText("2 more").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("This chat is shown as plain text.").assertIsDisplayed()
        compose.onNodeWithText("The key was refused.").assertIsDisplayed()
        compose.onNodeWithText("Show fewer").performClick()
        compose.onNodeWithText("The key was refused.").assertDoesNotExist()
        compose.onNodeWithText("Keep Gemini").performClick()
        assertEquals(1, pressed)
    }

    @Test fun oneNoticeHasNothingMoreAndANewSetStartsClosed() {
        show()
        compose.onNodeWithText("2 more").performClick()
        compose.runOnIdle { notices = listOf(info) }
        compose.onNodeWithText("Show fewer").assertDoesNotExist()
        compose.onNodeWithText("This chat is shown as plain text.").assertIsDisplayed()
        compose.runOnIdle { notices = listOf(info, error) }
        compose.onNodeWithText("1 more").assertIsDisplayed()
        compose.onNodeWithText("The key was refused.").assertDoesNotExist()
    }

    @Test fun theTopBarSaysNotConnectedInWords() {
        var readiness by mutableStateOf(ProviderReadiness(configured = true))
        compose.setContent { HydrogenAITheme { TopBarModel("Gemini", readiness) } }
        compose.onNodeWithContentDescription("Not connected").assertDoesNotExist()
        compose.runOnIdle { readiness = readiness.copy(authenticated = VerificationState.FAIL) }
        compose.onNodeWithText("Gemini").assertIsDisplayed()
        compose.onNodeWithContentDescription("Not connected").assertIsDisplayed()
    }

    @Test fun largeTextKeepsTheWarningInOneLine() {
        RuntimeEnvironment.setFontScale(2f)
        compose.setContent { HydrogenAITheme { TopBarModel("Gemini", ProviderReadiness()) } }
        compose.onNodeWithContentDescription("Not connected, Gemini").assertIsDisplayed()
    }

    private fun picture(dark: Boolean, scale: Float) {
        RuntimeEnvironment.setFontScale(scale)
        compose.setContent {
            HydrogenAITheme(darkTheme = dark) {
                Column(Modifier.background(OrbitTheme.colors.bg).fillMaxWidth().height(480.dp)) {
                    TopBarModel("Gemini 2.5 Flash", ProviderReadiness(configured = true, authenticated = VerificationState.FAIL),
                        Modifier.fillMaxWidth().padding(OrbitTheme.space.s))
                    ChatNotices { room -> NoticeStack(notices, room) }
                }
            }
        }
        save("closed", dark, scale)
        compose.onNodeWithText("2 more").performClick()
        save("open", dark, scale)
    }

    private fun save(name: String, dark: Boolean, scale: Float) {
        compose.waitForIdle()
        val view = (compose.onNode(isRoot()).fetchSemanticsNode().root as ViewRootForTest).view
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "chat-notices").apply { mkdirs() } }?.let { out ->
                File(out, "$name-${if (dark) "dark" else "light"}-${(scale * 100).toInt()}.png").outputStream()
                    .use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }
    @Test fun dark() = picture(true, 1f)
    @Test fun light() = picture(false, 1f)
    @Test fun darkLarger() = picture(true, 1.3f)
    @Test fun lightLarger() = picture(false, 1.3f)
}
