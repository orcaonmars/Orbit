package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.ui.platform.ViewRootForTest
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
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.schedule.SCHEDULE_WORK
import com.hydrogen.ai.schedule.ScheduleConnection
import com.hydrogen.ai.schedule.ScheduledPrompts
import com.hydrogen.ai.schedule.WorkWakeUp
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.io.File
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h740dp-mdpi")
class ScheduledPromptsScreenTest {
    @get:Rule val compose = createNamedComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()
    private val config = RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = "https://api.openai.com/v1", modelId = "gpt-5-mini")
    private var key: String? = "sk-test-key"
    private val now = 1_798_000_000_000
    private val schedule by lazy {
        ScheduledPrompts(File(app.filesDir, ScheduledPrompts.FILE), object : ScheduleConnection {
            override fun config(chosen: ChatConnectionPreference) = chosen.applyTo(config)
            override fun key(config: RelayConfig) = key
        }, { error("Nothing is sent from the settings page") }, WorkWakeUp(app) { now }, now = { now })
    }

    private fun until(ready: () -> Boolean) = compose.waitUntil(15_000) { shadowOf(Looper.getMainLooper()).idle(); ready() }
    private fun shown(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun tap(label: String) = compose.onNodeWithText(label).performScrollTo().performClick()
    private fun jobs() = WorkManager.getInstance(app).getWorkInfosForUniqueWork(SCHEDULE_WORK).get().filter { it.state == WorkInfo.State.ENQUEUED }

    private fun keep(name: String) {
        val out = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "schedule").apply { mkdirs() } } ?: return
        compose.waitForIdle()
        val view = (compose.onAllNodes(isRoot()).onLast().fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    private fun show(dark: Boolean = false) =
        compose.setContent { HydrogenAITheme(darkTheme = dark) { ScheduledPromptsDialog(schedule, ChatConnectionPreference.capture(config)) {} } }

    @Test fun addsOneThatWaitsForNetworkAndBattery() {
        show()
        until { shown("Add a prompt") }
        tap("Add a prompt")
        compose.onNode(hasText("Message") and hasSetTextAction()).performScrollTo().performTextInput("What is in the news?")
        compose.onNode(hasText("Name") and hasSetTextAction()).performScrollTo().performTextInput("News")
        keep("edit")
        tap("Save")
        until { shown("Next:") }
        keep("list")
        val job = jobs().single()
        assertEquals(NetworkType.CONNECTED, job.constraints.requiredNetworkType)
        assertTrue(job.constraints.requiresBatteryNotLow())
        assertEquals(schedule.state.value.prompts.single().tryAt!! - now, job.initialDelayMillis)
        compose.onNodeWithText("News").performClick()
        until { shown("Off") }
        until { jobs().isEmpty() }
        tap("Remove")
        until { shown("Remove “News”?") }
        compose.onAllNodesWithText("Remove").onLast().performClick()
        until { schedule.state.value.prompts.isEmpty() }
    }

    @Test fun theBackgroundRunOpensTheAppsOwnList() {
        val orbit = app as com.hydrogen.ai.OrbitApp
        val worker = androidx.work.testing.TestListenableWorkerBuilder.from(orbit, com.hydrogen.ai.schedule.PromptWorker::class.java).build()
        assertEquals(androidx.work.ListenableWorker.Result.success(), kotlinx.coroutines.runBlocking { worker.doWork() })
        assertTrue(orbit.scheduledPrompts.state.value.loaded)
        assertTrue("Without prompts no job is made", jobs().isEmpty())
    }

    @Test fun saysWhenTheKeyIsNotOnThePhone() {
        key = null
        show(dark = true)
        until { shown("Add a prompt") }
        tap("Add a prompt")
        compose.onNode(hasText("Message") and hasSetTextAction()).performScrollTo().performTextInput("Hi")
        compose.onNodeWithText("This provider’s key isn’t saved", substring = true).performScrollTo()
        compose.onNodeWithText("Save").performScrollTo().assertIsNotEnabled()
        keep("no-key")
    }

    @Test @Config(qualifiers = "zh-rCN-w360dp-h740dp-mdpi") fun chineseScreen() {
        show()
        until { shown("添加定时消息") }
        tap("添加定时消息")
        keep("edit-zh")
    }
}
