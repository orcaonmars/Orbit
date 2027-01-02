package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.input.TextFieldValue
import com.hydrogen.ai.data.CrashReports
import com.hydrogen.ai.data.LocalCrashReports
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
class CrashReportSettingTest(private val dark: Boolean, private val scale: Float) {
    @get:Rule(order = 0) val setup = object : ExternalResource() {
        override fun before() {
            RuntimeEnvironment.setQualifiers("en-rUS-w360dp-h740dp-" + (if (dark) "night" else "notnight") + "-xhdpi")
            RuntimeEnvironment.setFontScale(scale)
        }
    }

    @get:Rule(order = 1) val compose = createNamedComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private fun reports() = CrashReports(app, "Pagoda 1.0 (1), Android API 35")

    @Test fun savingCrashReportsIsAChoiceInDataControls() {
        val reports = reports()
        compose.setContent {
            HydrogenAITheme(darkTheme = dark) {
                CompositionLocalProvider(LocalCrashReports provides reports) {
                    StudioSettingsScreen(
                        query = TextFieldValue("Data controls"), onQueryChange = {}, onPersonal = {}, onMemory = {},
                        onModels = {}, onAppearance = {}, onPrivacy = {}, onDesktop = {}, onAbout = {},
                        onBackup = {}, onRestore = {}, onUsage = {}, onExportMarkdown = {}, onDismiss = {}
                    )
                }
            }
        }
        compose.onNodeWithText("Privacy and data").assertIsDisplayed()
        val row = isToggleable() and hasText("Save crash reports")
        compose.onNode(row).assertIsDisplayed().assertIsOff()
        capture("settings")
        compose.onNode(row).performClick().assertIsOn()
        assertTrue(reports().enabled)
        compose.onNode(row).performClick().assertIsOff()
        assertFalse(reports().enabled)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun theReportWaitsForAChoice() {
        val error = IllegalStateException().apply {
            stackTrace = arrayOf(StackTraceElement("com.example.Screen", "open", "Screen.kt", 42))
        }
        reports().apply { allow(true) }.record(error)
        val reports = reports()
        compose.setContent { HydrogenAITheme(darkTheme = dark) { CrashReportDialog(reports) } }
        compose.onNodeWithText("Pagoda closed unexpectedly").assertIsDisplayed()
        compose.onNodeWithText(checkNotNull(reports.pending)).assertExists()
        capture("report")
        assertNull(shadowOf(app).nextStartedActivity)
    }

    private fun capture(screen: String) {
        val root = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it) }
            ?: File("../ci-results").takeIf { it.isDirectory } ?: return
        val folder = File(root, "crash-setting").apply { mkdirs() }
        val view = (compose.onAllNodes(isRoot()).onLast().fetchSemanticsNode().root as ViewRootForTest).view
        compose.runOnIdle {
            val mode = if (dark) "dark" else "light"
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File(folder, "$screen-$mode-$scale.png").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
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
