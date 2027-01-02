package com.hydrogen.ai.ui

import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.hydrogen.ai.model.EmulatorHostRule
import com.hydrogen.ai.model.PrivacyFacts
import com.hydrogen.ai.model.PrivacyPhrase
import com.hydrogen.ai.model.PrivacySummary
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.SpendReceipt
import com.hydrogen.ai.network.RelayCarry
import com.hydrogen.ai.network.RelayReason
import java.io.File
import org.junit.Assert.assertEquals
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
@Config(sdk = [35], qualifiers = "zh-rCN-w320dp-h568dp-mdpi")
class LeftoverCopyLayoutTest {
    @get:Rule val emulatorHost = EmulatorHostRule()
    @get:Rule val compose = createNamedComposeRule()

    @Test fun compareExplainsWhatHappensWithoutAskingEitherModel() {
        var requests = 0
        compose.atLargeType {
            CompareModelsDialog(ModelListUiState(isLoading = true), emptySet(),
                onLoadModels = { requests++ }, onDismiss = {}, onAsk = { requests++ })
        }
        fits("Pagoda 会把同一个问题发给你选的模型，并在第一个回答下方显示它的回答。")
        details("之后的消息会接着第一个回答继续。")
        compose.runOnIdle { assertEquals(0, requests) }
    }

    @Test fun memoryOverviewExplainsTheExistingEnglishShortcut() {
        compose.atLargeType {
            MemorySheet(emptyList(), enabled = true, onSetEnabled = {}, onAdd = { false },
                onUpdate = { _, _ -> false }, onRemove = {}, onSetPinned = { _, _ -> },
                onClearAll = {}, onDismiss = {})
        }
        fits("Pagoda 会把这些笔记加入每个对话，你不用反复说明。")
        details("笔记保存在此手机上，只发送给当前对话使用的模型。要添加笔记，可以在对话中输入「remember that …」。")
    }

    @Test fun privacySheetExplainsDeletionBeforeTheUserChoosesIt() {
        var deletions = 0
        compose.atLargeType {
            PrivacySheet(facts = null, loadFailed = false, onRetry = {}, onDeleteAll = { deletions++ }, onDismiss = {})
        }
        fits("从这部手机删除所有对话、草稿、文件、笔记和已保存的模型，以及 API 密钥和电脑配对。")
        details("已保存的提示词、助手和服务器设置也会删除。外观设置会保留。")
        compose.runOnIdle { assertEquals(0, deletions) }
    }

    @Test fun chatInfoLabelsActualUsageAndDoesNotTurnMissingCountsIntoZero() {
        val user = ChatMessage("question", "turn", MessageRole.USER, "Route?", 1)
        val reply = ChatMessage("reply", "turn", MessageRole.ASSISTANT, "Demo route", 2, spend = listOf(
            SpendReceipt("Demo service", input = 1, output = 0, cacheRead = 10, cacheWrite = 20),
            SpendReceipt("Another service", input = 3),
            SpendReceipt("Unreported service")
        ))
        compose.atLargeType {
            ChatSpendDialog(Conversation("trip", "Trip", 1, 2, messages = listOf(user, reply))) {}
        }
        fun inReceipt(label: String) {
            compose.onNode(hasScrollToIndexAction() and hasAnyAncestor(isDialog())).performScrollToNode(hasText(label))
            compose.onNodeWithText(label).assertIsDisplayed().assertTextFits()
        }
        inReceipt("token 用量：输入 1、输出 0、缓存读取 10、缓存写入 20")
        inReceipt("token 用量：输入 3")
        inReceipt("未提供 token 用量")
        inReceipt("回复 1，Unreported service")
    }

    @Test fun openingAnActualPhotoSpeaksItsNumberInChineseAndKeepsItsName() {
        val directory = File(RuntimeEnvironment.getApplication().filesDir, "hydrogen_attachments").apply { mkdirs() }
        val file = File(directory, "demo-receipt.png")
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        try {
            file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            bitmap.recycle()
        }
        val photo = AttachmentManifestItem("photo", "Demo receipt.png", "image/png", file.length(), file.toURI().toString())
        val message = ChatMessage("message", "turn", MessageRole.USER, "", 1, attachments = listOf(photo))
        compose.atLargeType { MessageAttachments(message) }
        compose.onNodeWithText("Demo receipt.png").assertIsDisplayed().performClick()
        val label = "第 1 张照片的完整图像"
        compose.waitUntil(5_000) {
            compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription(label).assertIsDisplayed()
        compose.onNodeWithContentDescription("Full photo 1").assertDoesNotExist()
    }

    @Config(qualifiers = "en-rUS-w320dp-h568dp-mdpi")
    @Test fun relayPhotoDisclosureUsesSingularPluralAndOmitsZero() {
        val count = mutableStateOf(0)
        val decisions = mutableListOf<Boolean>()
        compose.atLargeType {
            RelayHandoffDialog(RelayReviewPrompt("demo", "Demo A", "Demo B", "Demo model",
                RelayReason.RATE.label, RelayCarry.LIGHT.label, 1, 10, false, count.value, false,
                listOf(MessageRole.USER to "demo"))) { decisions += it }
        }
        fun receipt(text: String) {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text, substring = true))
            compose.onNodeWithText(text, substring = true).assertIsDisplayed().assertTextFits()
        }
        receipt("about 10 tokens")
        compose.onNodeWithText("no images", substring = true).assertDoesNotExist()
        compose.runOnIdle { count.value = 1 }
        receipt("1 photo as text notes, no images")
        compose.runOnIdle { count.value = 2 }
        receipt("2 photos as text notes, no images")
        compose.runOnIdle { assertTrue(decisions.isEmpty()) }
    }

    @Test fun privacyCardsShowTheDestinationWithoutExposingTheUrlPathOrSuggestingOtherChatsAreSent() {
        val facts = PrivacyFacts(ProviderRoute.GEMINI_HYDROGEN_RELAY, "https://museum.invalid/public-demo",
            false, 1, 2, true, 1, hasPersonalProfile = true)
        var deletes = 0
        compose.atLargeType { PrivacySheet(facts, false, {}, { deletes++ }, {}) }
        fits("消息的发送去向")
        fits("消息、照片和文件会通过互联网发送到 museum.invalid，并适用该服务商的隐私条款。")
        fits("只会发送当前对话，不会发送其他对话。")
        fits("已保存的对话在不使用网页搜索时会附上你的 2 条记忆笔记。")
        fits("在已保存的对话中，个人资料也会发送到那里。网页搜索不包含它，临时对话默认也不包含。")
        fits("未配对电脑，因此 Pagoda 不会与任何电脑通信。")
        fits("Pagoda 没有分析统计或广告，也不会自行向开发者发送任何内容。崩溃报告会留在手机上，直到你发送或删除。")
        compose.onNodeWithText("public-demo", substring = true).assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, deletes) }
    }

    @Test fun catalogAndPrivacyBranchesPreserveTheEnglishPolicyAndLocalizeOnlyThePresentation() {
        val context = RuntimeEnvironment.getApplication()
        fun resources(locale: java.util.Locale) = context.createConfigurationContext(
            android.content.res.Configuration(context.resources.configuration).apply { setLocale(locale) }
        ).resources
        val en = resources(java.util.Locale.US)
        val zh = resources(java.util.Locale.SIMPLIFIED_CHINESE)
        for (phrase in PrivacyPhrase.entries) {
            assertEquals(phrase.name, phrase.english, en.getString(phrase.id))
            assertTrue(phrase.name, zh.getString(phrase.id) != phrase.english)
        }
        val base = PrivacyFacts(ProviderRoute.GEMINI_HYDROGEN_RELAY, "", false, 0, 0, false, 0)
        fun lines(facts: PrivacyFacts) = PrivacySummary.sections(facts, zh).also {
            assertEquals(PrivacySummary.sections(facts), PrivacySummary.sections(facts, en))
        }
        assertEquals(listOf("尚未设置模型服务商，因此不会向任何地方发送消息。"), lines(base).first().lines)
        assertEquals(listOf("尚未安装设备端模型，因此不会向任何地方发送消息。"),
            lines(base.copy(route = ProviderRoute.LOCAL_OFFLINE)).first().lines)
        val local = lines(base.copy(endpointUrl = "http://127.0.0.1", chatCount = 2))
        assertTrue(local.first().lines.first().contains("会继续发送到电脑"))
        assertTrue(local[1].lines.contains("2 个对话，包括附带的照片和文件。"))
        assertTrue(local[1].lines.contains("没有记忆笔记（记忆功能已关闭）。"))
        val emulator = lines(base.copy(endpointUrl = "http://10.0.2.2"))
        assertTrue(emulator.first().lines.first().contains("运行此模拟器的电脑"))
        val lanFacts = base.copy(endpointUrl = "http://192.168.1.20:11434/v1", companionPaired = true, desktopPaired = true)
        val lan = lines(lanFacts)
        assertTrue(lan.first().lines.first().contains("除非该服务器转发"))
        assertTrue(lan.first().lines.first().contains("HTTP 明文传输不加密"))
        assertTrue(lan.first().lines.first().contains("不会向该地址发送访问密钥"))
        assertEquals(3, lan[2].lines.size)
        assertTrue(lan[2].lines.last().contains("先在电脑上获准"))
        val encrypted = lines(lanFacts.copy(endpointUrl = "https://museum.home.arpa"))
        assertTrue(!encrypted.first().lines.first().contains("明文"))
        val google = lines(base.copy(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT,
            endpointUrl = "https://example.invalid/demo", memoryCount = 1, memoryEnabled = false))
        assertTrue(google.first().lines.first().contains("Google（example.invalid）"))
        assertTrue(google.first().lines.contains("记忆功能已关闭，不会发送记忆笔记。"))
    }

    private fun details(rest: String) {
        compose.onNodeWithText("详情").performScrollTo().performClick()
        fits(rest)
    }

    private fun fits(label: String) {
        compose.onNodeWithText(label, useUnmergedTree = true).performScrollTo().assertIsDisplayed().assertTextFits()
    }
}
