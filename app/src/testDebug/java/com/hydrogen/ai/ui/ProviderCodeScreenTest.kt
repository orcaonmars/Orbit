package com.hydrogen.ai.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.Canvas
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
import androidx.compose.ui.test.performTextReplacement
import com.hydrogen.ai.desktop.readDeskQr
import com.hydrogen.ai.model.OpenAiProtocol
import com.hydrogen.ai.model.ProviderCode
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SavedConnection
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h740dp-mdpi")
class ProviderCodeScreenTest {
    @get:Rule val compose = createNamedComposeRule()
    private class Save(val route: ProviderRoute, val url: String, val model: String, val token: String?, val protocol: OpenAiProtocol)
    private val saves = mutableListOf<Save>()
    private var checks = 0

    private fun show(config: RelayConfig = RelayConfig(), dark: Boolean = false, saved: List<SavedConnection> = emptyList()) = compose.setContent {
        HydrogenAITheme(darkTheme = dark) {
            RelaySettingsSheet(
                relayConfig = config, hasToken = config.isConfigured, maskedTokenLabel = "", capabilities = config.capabilities(),
                readiness = ProviderReadiness(), isCheckingHealth = false, onDismiss = {},
                onSave = { route, url, model, token, _, _, _, _, _, _, _, protocol -> saves += Save(route, url, model, token, protocol) },
                onCheckHealth = { checks++ }, startWithCatalog = !config.isConfigured, savedConnections = saved
            )
        }
    }
    private fun shown(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun tap(label: String) = compose.onNodeWithText(label).performScrollTo().performClick()
    private fun paste(json: String) {
        val clipboard = RuntimeEnvironment.getApplication().getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("code", json))
        tap("Scan a provider code")
        tap("Paste it as text")
    }
    private fun keep(name: String) {
        val out = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "provider-code").apply { mkdirs() } } ?: return
        compose.waitForIdle()
        val view = (compose.onAllNodes(isRoot()).onLast().fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun fillsInThePageButSavesAndSendsNothing() {
        show()
        paste("""${ProviderCode.PREFIX}{"url":"https://llm.example.com/v1","name":"Team","models":["small","large"],"key":"sk-not-yours-1","format":"openai-responses"}""")
        assertTrue(shown("This code contains an API key."))
        assertFalse(shown("sk-not-yours-1") || shown("Fill in") || shown("https://llm.example.com"))
        assertTrue(saves.isEmpty() && checks == 0)
        press("Cancel")
        paste("""${ProviderCode.PREFIX}{"url":"https://llm.example.com/v1","name":"Team","models":["small","large"],"format":"openai-responses"}""")
        compose.onNodeWithText("https://llm.example.com").assertExists()
        assertTrue(shown("Pagoda doesn’t know this address"))
        compose.onNodeWithText("The key is mine, use it").assertDoesNotExist()
        keep("review")
        tap("large")
        press("Fill in")
        compose.onNode(hasText("https://llm.example.com") and hasSetTextAction()).assertExists()
        compose.onNode(hasText("large") and hasSetTextAction()).assertExists()
        compose.onNodeWithText("small").performScrollTo().assertExists()
        assertTrue(saves.isEmpty() && checks == 0)
        tap("Save and close")
        assertTrue("Without a key of your own it can't be saved", saves.isEmpty())
        assertTrue(shown("API key for"))
    }

    @Test fun usesTheKeyOnlyWhenItIsYours() {
        show(dark = true)
        paste("""${ProviderCode.PREFIX}{"url":"https://llm.example.com","models":["m"],"key":"sk-mine-12345"}""")
        compose.onNodeWithText("The key is mine, use it").assertDoesNotExist()
        assertTrue(shown("This code contains an API key."))
        assertTrue(saves.isEmpty() && checks == 0)
        press("Cancel")
        val local = ProviderCode.write("Team", "https://llm.example.com", ProviderCode.Format.CHAT, listOf("m"))!!
        paste(local.text)
        press("Fill in")
        compose.onNode(hasSetTextAction() and hasText("API key")).performScrollTo().performTextReplacement("sk-mine-12345")
        tap("Save and close")
        val save = saves.single()
        assertEquals("sk-mine-12345", save.token)
        assertEquals("https://llm.example.com", save.url)
        assertEquals("m", save.model)
    }

    @Test fun aPhotographedCodeCannotClaimOwnership() {
        val text = ProviderCode.PREFIX + """{"url":"https://llm.example.com","own":true,"key":"example-only"}"""
        val small = qrPicture(text)
        val picture = Bitmap.createScaledBitmap(small, small.width * 6, small.height * 6, false)
        val result = ProviderCode.read(readDeskQr(picture))
        assertEquals(ProviderCode.Problem.KEY, (result as ProviderCode.Reading.Refused).problem)
    }

    @Test fun aCodeForSomethingElseChangesNothing() {
        show()
        paste("https://example.com/menu")
        assertTrue(shown("This isn’t a Pagoda provider code."))
        keep("refused")
        press("Cancel")
        assertTrue(shown("Choose a provider"))
    }

    @Test @Config(qualifiers = "zh-rCN-w360dp-h740dp-mdpi") fun anImportedKeyIsRefusedBeforeReviewInChinese() {
        show()
        val clipboard = RuntimeEnvironment.getApplication().getSystemService(ClipboardManager::class.java)
        val text = ProviderCode.PREFIX + """{"url":"https://llm.example.com","apiKey":"example-only"}"""
        clipboard.setPrimaryClip(ClipData.newPlainText("Provider", text))
        tap("扫描服务商代码")
        tap("以文字粘贴")
        assertTrue(shown("此二维码包含 API 密钥。"))
        assertFalse(shown("example-only") || shown("https://llm.example.com"))
        assertTrue(saves.isEmpty() && checks == 0)
    }

    @Test @Config(qualifiers = "zh-rCN-w360dp-h740dp-mdpi") fun thePictureReadsBackWithoutTheKey() {
        val config = RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = "https://llm.example.com", modelId = "large")
        val saved = listOf("large", "small").map { SavedConnection(config.route, config.baseUrl, it, needsKey = true) } +
            SavedConnection(config.route, "https://other.example.com", "elsewhere")
        show(config, dark = true, saved = saved)
        tap("显示为二维码")
        compose.onNodeWithContentDescription("https://llm.example.com 的二维码").assertExists()
        keep("share")
        val shared = sharedProviderCode(config, saved, "llm.example.com")!!
        val small = qrPicture(shared.text)
        val photo = Bitmap.createScaledBitmap(small, small.width * 6, small.height * 6, false)
        val code = (ProviderCode.read(readDeskQr(photo)) as ProviderCode.Reading.Read).code
        assertEquals(listOf("large", "small"), code.models)
        assertFalse(ProviderCode.write(code.name, code.baseUrl, code.format, code.models)!!.text.contains("\"key\""))
        assertEquals(ProviderPreset.CUSTOM, code.preset)
        assertFalse(shared.text.contains("elsewhere"))
    }

    private fun press(label: String) = compose.onNodeWithText(label).performClick()
}
