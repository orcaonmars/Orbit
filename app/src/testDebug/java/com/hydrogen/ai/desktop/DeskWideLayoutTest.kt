package com.hydrogen.ai.desktop

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.hydrogen.ai.ui.createNamedComposeRule
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A paired PC on a tablet: the list stays beside what is open. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w1280dp-h800dp-mdpi")
class DeskWideLayoutTest {
    @get:Rule val compose = createNamedComposeRule()

    private object NoStorage : DeskStorage {
        override val generation = 0L
        override fun load(): DeskPair? = null
        override fun save(pair: DeskPair, expectedGeneration: Long) = Unit
        override fun forget() = Unit
    }

    private fun summary(id: String, title: String, state: String) =
        """"id":"$id","title":"$title","folder":"clock-app","mode":"plan","state":"$state","pending":0,"updated":1"""

    private fun task(id: String, title: String, text: String) =
        """{"task":{${summary(id, title, "finished")},"planReady":false,"messages":[{"id":"m-$id","role":"assistant","text":"$text","status":"done"}],"steps":[]},"seq":5}"""

    private fun paired(host: DeskEndpoint.() -> Unit, test: suspend (DeskController, suspend () -> Unit) -> Unit) = runBlocking {
        withTimeout(30_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, NoStorage, fleetRefreshMs = 60_000)
                suspend fun ready() {
                    while (controller.busy) delay(10)
                    assertNull(controller.problem)
                }
                val pc = async(Dispatchers.IO) { peer.accept { answerHeartbeats = true; host() } }
                try {
                    controller.load(); ready()
                    controller.connect(peer.offer, peer.target.address); ready()
                    test(controller) { ready(); compose.waitForIdle() }
                } finally {
                    controller.disconnect()
                }
                pc.await()
            }
        }
    }

    private fun show(controller: DeskController, dark: Boolean = true) = compose.setContent {
        HydrogenAITheme(darkTheme = dark) {
            Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg) {
                Column {
                    val wide = isDeskWide()
                    DeskTopBar(controller, {}, {}, wide)
                    if (controller.showingFleet) DeskFleetPanel(controller, wide)
                    else controller.info?.let { DeskProjects(controller, it, null, null, offerFileReview = false) }
                }
            }
        }
    }

    private fun keep(name: String) {
        compose.waitForIdle()
        val out = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "wide").apply { mkdirs() } } ?: return
        val view = (compose.onRoot().fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun row(title: String) = compose.onNode(hasText(title, substring = true) and hasClickAction())

    private fun projects(dark: Boolean, name: String) = paired({
        read("tasks.list")
        reply("[{${summary("t1", "Show 24 hours", "finished")}},{${summary("t2", "Fix the alarm", "finished")}}]")
        assertEquals("t1", read("task.get").string("task"))
        reply(task("t1", "Show 24 hours", "The clock now shows 24 hours."))
        assertEquals("t1", read("task.unsubscribe").string("task"))
        reply("{}")
        assertEquals("t2", read("task.get").string("task"))
        reply(task("t2", "Fix the alarm", "The alarm rings again."))
        assertEquals("t2", read("task.unsubscribe").string("task"))
        reply("{}")
        read("tasks.list")
        reply("[]")
        expectClose()
    }) { controller, ready ->
        show(controller, dark)
        keep("$name-start")
        row("Start a plan").assertIsSelected()
        row("Show 24 hours").performClick(); ready()
        compose.onNodeWithText("The clock now shows 24 hours.").assertIsDisplayed()
        row("Show 24 hours").assertIsSelected()
        compose.onNodeWithContentDescription("All desktop tasks").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performTextInput("Also the alarm")
        keep("$name-task")

        row("Fix the alarm").performClick(); ready()
        compose.onNodeWithText("The alarm rings again.").assertIsDisplayed()
        compose.onNodeWithText("The clock now shows 24 hours.").assertDoesNotExist()
        // Words typed for one task never reach the next.
        compose.runOnIdle { assertEquals("", controller.draft) }
        row("Start a plan").performClick(); ready()
        compose.runOnIdle { assertNull(controller.task) }
    }

    @Test fun tasksOpenBesideTheirList() = projects(dark = true, name = "projects-dark")
    @Test fun tasksOpenBesideTheirListInLight() = projects(dark = false, name = "projects-light")

    private fun fleet(dark: Boolean, name: String) = paired({
        read("tasks.list"); reply("[]")
        read("fleet.list")
        reply("""[{"id":"docs","title":"Check the docs links","status":"running","turns":4,"maxTurns":12,"healthNote":"","actions":["pause","stop"]},""" +
            """{"id":"notes","title":"Write the release notes","status":"done","turns":6,"maxTurns":12,"healthNote":""}]""")
        expectClose()
    }) { controller, ready ->
        controller.showFleet(true); ready()
        show(controller, dark)
        // Only the open task's bar and turns are drawn. The list names each task once.
        compose.onNodeWithText("4 of 12 turns", substring = true).assertIsDisplayed()
        keep("$name-first")
        row("Write the release notes").performClick(); ready()
        row("Write the release notes").assertIsSelected()
        compose.onNodeWithText("6 of 12 turns", substring = true).assertIsDisplayed()
        compose.onNodeWithText("4 of 12 turns", substring = true).assertDoesNotExist()
        compose.onNodeWithText("New task").performClick(); ready()
        compose.onNodeWithText("New text task").assertIsDisplayed()
        row("Check the docs links").performClick(); ready()
        compose.onNodeWithText("New text task").assertDoesNotExist()
        compose.onNodeWithText("4 of 12 turns", substring = true).assertIsDisplayed()
    }

    @Test fun fleetTasksOpenBesideTheirList() = fleet(dark = true, name = "fleet-dark")
    @Test fun fleetTasksOpenBesideTheirListInLight() = fleet(dark = false, name = "fleet-light")

    @Test fun whatNeedsAnAnswerIsShownFirst() {
        val done = FleetItem("done", "Done", "done", 1L, 20L, "")
        val asks = FleetItem("asks", "Asks", "needs-attention", 1L, 20L, "")
        val items = listOf(done, asks)
        assertEquals(asks, items.shownInDetail(null, null))
        assertEquals(done, items.shownInDetail("done", "run"))
        assertEquals(done, listOf(done).shownInDetail(null, null))
        // Without a question the lead's own run comes first, and a task that is gone is forgotten.
        assertNull(listOf(done).shownInDetail("gone", "run"))
        assertNull(items.shownInDetail("run", "run"))
        assertTrue(emptyList<FleetItem>().shownInDetail(null, null) == null)
    }
}
