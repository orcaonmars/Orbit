package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageBranch
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.SpendReceipt
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h740dp-mdpi")
class UsageScreenTest {
    @get:Rule val compose = createNamedComposeRule()
    private val now = 1_798_000_000_000
    private val day = 24 * 60 * 60 * 1000L
    private fun reply(id: String, usd: Long?, daysAgo: Int, model: String, service: String = "OpenAI") = ChatMessage(id, id, MessageRole.ASSISTANT,
        "Answer", now - daysAgo * day, modelId = model, spend = listOf(SpendReceipt(service, input = 10, output = 20, estimatedNanoUsd = usd)))
    private val chats = listOf(
        Conversation("a", "Trip to Lisbon", 1, 2, messages = listOf(reply("1", 12_300_000, 1, "gpt-5-mini"),
            reply("2", 200_000_000, 0, "gpt-5.2").copy(otherVersions = listOf(MessageBranch(listOf(reply("0", 5_000_000, 0, "gpt-5.2")))), versionIndex = 1))),
        Conversation("b", "Tax questions", 1, 2, messages = listOf(reply("3", 1_000_000_000, 60, "gpt-5.2"))))

    private fun until(ready: () -> Boolean) = compose.waitUntil(15_000) { shadowOf(Looper.getMainLooper()).idle(); ready() }
    private fun shown(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun reach(text: String) = compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text, substring = true))

    private fun keep(name: String) {
        val out = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "usage").apply { mkdirs() } } ?: return
        compose.waitForIdle()
        val view = (compose.onAllNodes(isRoot()).onLast().fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    private fun show(dark: Boolean = false, list: List<Conversation> = chats) =
        compose.setContent { HydrogenAITheme(darkTheme = dark) { UsageDialog(list, { now }) {} } }

    @Test fun totalsFollowTheChosenTime() {
        show()
        until { shown("Estimated token cost: US$0.2123") }
        compose.onNodeWithText("30 days").assertIsSelected()
        keep("month")
        assertFalse(shown("Tax questions"))
        reach("US$0.005")
        reach("Trip to Lisbon")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("All time"))
        compose.onNodeWithText("All time").performClick()
        until { shown("Estimated token cost: US$1.2123") }
        reach("Tax questions")
        reach("This isn’t a bill")
    }

    @Test fun partialCountsAndUnknownCountsAreNotPresentedAsZero() {
        val first = reply("a", null, 0, "model").copy(spend = listOf(SpendReceipt("Local", input = 42)))
        val second = reply("b", null, 0, "other").copy(spend = listOf(SpendReceipt("Other")))
        show(list = listOf(Conversation("one", "Garden", 1, 2, messages = listOf(first, second))))
        until { shown("Partial token count · 42 (42 input)") }
        reach("Tokens not reported")
        assertFalse(shown("0 output"))
    }

    @Test fun saysWhenNothingWasSent() {
        show(list = emptyList())
        until { shown("No requests in this time.") }
    }

    @Test @Config(qualifiers = "zh-rCN-w360dp-h740dp-mdpi") fun chineseScreen() {
        show(dark = true)
        until { shown("0.2123") }
        keep("month-zh")
        reach("按月")
        compose.onNodeWithText("按月").performClick()
        until { shown("选择日期") }
        reach("年")
        reach("Token 用量")
    }
}
