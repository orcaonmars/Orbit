package com.hydrogen.ai.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.hydrogen.ai.model.ProviderCode
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ProviderImportLayoutTest(private val dark: Boolean, private val scale: Float) {
    @get:Rule(order = 0) val setup = object : ExternalResource() {
        override fun before() {
            RuntimeEnvironment.setQualifiers("en-rUS-w360dp-h740dp-" + (if (dark) "night" else "notnight") + "-xhdpi")
            RuntimeEnvironment.setFontScale(scale)
        }
    }

    @get:Rule(order = 1) val compose = createNamedComposeRule()

    @Test fun aCodeCannotSilentlyApplyAKey() {
        val clip = RuntimeEnvironment.getApplication().getSystemService(ClipboardManager::class.java)
        val text = ProviderCode.PREFIX + """{"url":"https://llm.example.com","models":["notes"],"key":"example-only"}"""
        clip.setPrimaryClip(ClipData.newPlainText("Provider", text))
        compose.setContent {
            HydrogenAITheme(darkTheme = dark) {
                ProviderCodeImport { _, _ -> error("Unexpected import") }
            }
        }
        compose.onNodeWithText("Scan a provider code").performClick()
        compose.onNodeWithText("Paste it as text").performScrollTo().performClick()
        compose.onNodeWithText("example-only", substring = true).assertDoesNotExist()
        compose.onNodeWithText("The key is mine, use it").assertDoesNotExist()
        compose.onNodeWithText("Fill in").assertDoesNotExist()
        compose.onNodeWithText("This code contains an API key.", substring = true).performScrollTo().assertIsDisplayed()
        capture("key")
    }

    private fun capture(stage: String) {
        val reports = File("../ci-results")
        if (!reports.isDirectory) return
        val folder = File(reports, "provider-codes").apply { mkdirs() }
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
