package com.hydrogen.ai.ui

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import com.hydrogen.ai.desktop.DeskController
import com.hydrogen.ai.desktop.DeskFleetPanel
import com.hydrogen.ai.desktop.DeskPair
import com.hydrogen.ai.desktop.DeskStorage
import com.hydrogen.ai.desktop.DeskTaskPanel
import com.hydrogen.ai.desktop.DeskTestPeer
import com.hydrogen.ai.desktop.DeskTopBar
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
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
class RunningTaskLayoutTest(private val dark: Boolean, private val scale: Float, private val fleet: Boolean) {
    @get:Rule(order = 0) val setup = object : ExternalResource() {
        override fun before() {
            RuntimeEnvironment.setQualifiers("en-rUS-w360dp-h724dp-" + (if (dark) "night" else "notnight") + "-xhdpi")
            RuntimeEnvironment.setFontScale(scale)
            shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    @get:Rule(order = 1) val compose = createNamedComposeRule()

    private fun settle() = repeat(5) {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    /** Android verification retains this directory. Draw only app content, without the status bar. */
    private fun saveReviewImage() {
        val reports = File("../ci-results")
        if (!reports.isDirectory) return
        val view = (compose.onAllNodes(isRoot()).fetchSemanticsNodes().first().root as ViewRootForTest).view
        compose.runOnIdle {
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val area = if (fleet) "fleet" else "project"
            val mode = if (dark) "dark" else "light"
            val target = File(reports, "running-tasks/$area-$mode-$scale.png")
            checkNotNull(target.parentFile).mkdirs()
            target.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
        }
    }

    @Test fun runningTaskKeepsItsControlsOnScreen() = runBlocking {
        val summary = """"id":"links","title":"Check the guide links","folder":"handbook","mode":"act","state":"working","pending":0"""
        DeskTestPeer().use { pc ->
            val controller = DeskController(this, object : DeskStorage {
                override val generation = 0L
                override fun load(): DeskPair? = null
                override fun save(pair: DeskPair, expectedGeneration: Long) = Unit
                override fun forget() = Unit
            }, fleetRefreshMs = 60_000)
            suspend fun ready() {
                while (controller.busy) delay(10)
                check(controller.problem == null) { controller.problem.orEmpty() }
            }
            val host = async(Dispatchers.IO) {
                pc.accept {
                    answerHeartbeats = true
                    read("tasks.list")
                    reply("[{$summary}]")
                    if (fleet) {
                        read("fleet.list")
                        reply("""[{"id":"docs","title":"Check the guide links","status":"running","turns":4,"maxTurns":12,"healthNote":"On track","updated":1}]""")
                    } else {
                        read("task.get")
                        reply("""{"seq":1,"task":{$summary,"messages":[],"steps":[],"planReady":false}}""")
                    }
                    expectClose()
                }
            }
            try {
                controller.load()
                ready()
                controller.connect(pc.offer, pc.target.address)
                ready()
                if (fleet) controller.showFleet(true) else controller.open("links")
                ready()
                val selected = controller.task
                compose.setContent {
                    HydrogenAITheme(darkTheme = dark) {
                        Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg) {
                            Column {
                                DeskTopBar(controller, {}, {})
                                if (fleet) DeskFleetPanel(controller)
                                else DeskTaskPanel(controller, checkNotNull(selected))
                            }
                        }
                    }
                }
                settle()
                if (fleet) compose.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToIndex(3)
                settle()
                val stop = compose.onNodeWithText(if (fleet) "Stop" else "Stop task", useUnmergedTree = true)
                stop.assertIsDisplayed()
                if (scale == 2f) stop.assertTextFits()
                saveReviewImage()
            } finally { controller.disconnect() }
            host.await()
        }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0}, scale={1}, fleet={2}")
        fun views(): List<Array<Any>> = buildList {
            for (dark in listOf(true, false)) for (scale in listOf(1f, 1.3f, 2f)) for (fleet in listOf(true, false))
                add(arrayOf(dark, scale, fleet))
        }
    }
}
