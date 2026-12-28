package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsDisplayed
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
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.SpendReceipt
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class UsageLayoutTest(private val dark: Boolean, private val scale: Float) {
    @get:Rule(order = 0) val setup = object : ExternalResource() {
        override fun before() {
            RuntimeEnvironment.setQualifiers("en-rUS-w360dp-h740dp-" + (if (dark) "night" else "notnight") + "-xhdpi")
            RuntimeEnvironment.setFontScale(scale)
        }
    }

    @get:Rule(order = 1) val compose = createNamedComposeRule()

    private fun noon(daysAgo: Long) = LocalDate.of(2026, 12, 3).minusDays(daysAgo)
        .atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun chat(id: String, title: String, daysAgo: Long, service: String, model: String, cost: Long) =
        Conversation(id, title, noon(daysAgo), noon(daysAgo), messages = listOf(
            ChatMessage(id, id, MessageRole.ASSISTANT, "Reply", noon(daysAgo), modelId = model,
                spend = listOf(SpendReceipt(service, input = 320, output = 80, estimatedNanoUsd = cost)))
        ))

    @Test fun savedChatsShowTheirCombinedCost() {
        val chats = listOf(
            chat("garden", "Garden plans", 0, "Google", "gemini-2.5-flash", 12_300_000),
            chat("trip", "Trip to Lisbon", 5, "OpenRouter", "qwen/qwen3-32b", 200_000_000)
        )
        compose.setContent { HydrogenAITheme(darkTheme = dark) { UsageDialog(chats, { noon(0) }) {} } }
        val total = "Estimated token cost: US$0.2123"
        compose.waitUntil(15_000) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.onAllNodesWithText(total).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(total).assertIsDisplayed()
        compose.onNodeWithText("Tokens · 800 (640 input, 160 output)").assertIsDisplayed()
        capture("usage")
        val list = compose.onNode(hasScrollToNodeAction())
        for ((choice, date) in listOf("Daily" to "Dec 3, 2026", "Monthly" to "December 2026")) {
            list.performScrollToNode(hasText(choice))
            compose.onNodeWithText(choice).performClick()
            compose.waitUntil(15_000) {
                shadowOf(Looper.getMainLooper()).idle()
                compose.onAllNodesWithText(date).fetchSemanticsNodes().isNotEmpty()
            }
            list.performScrollToNode(hasText(date))
            compose.onNodeWithText(date).performClick()
            list.performScrollToNode(hasText("Google"))
            compose.onNodeWithText("Google").assertIsDisplayed()
            capture(choice.lowercase())
            list.performScrollToNode(hasText("gemini-2.5-flash", substring = true))
            compose.onNodeWithText("gemini-2.5-flash", substring = true).assertIsDisplayed()
        }
    }

    private fun capture(stage: String) {
        val reports = File("../ci-results")
        if (!reports.isDirectory) return
        val folder = File(reports, "usage").apply { mkdirs() }
        val view = (compose.onAllNodes(isRoot()).onLast().fetchSemanticsNode().root as ViewRootForTest).view
        compose.runOnIdle {
            val mode = if (dark) "dark" else "light"
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File(folder, "$stage-$mode-$scale.png").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
        }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0}, scale={1}")
        fun views(): List<Array<Any>> = buildList {
            for (dark in listOf(true, false)) for (scale in listOf(1f, 1.3f)) add(arrayOf(dark, scale))
        }
    }
}
