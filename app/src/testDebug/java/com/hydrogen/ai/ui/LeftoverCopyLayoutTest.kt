package com.hydrogen.ai.ui

import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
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
    @get:Rule val compose = createComposeRule()

    @Test fun compareExplainsWhatHappensWithoutAskingEitherModel() {
        var requests = 0
        compose.atLargeType {
            CompareModelsDialog(ModelListUiState(isLoading = true), emptySet(),
                onLoadModels = { requests++ }, onDismiss = {}, onAsk = { requests++ })
        }
        fits("Orbit 会把同一个问题发给你选择的模型，并把新回复放在原回复下方，方便对比。后续对话仍以原回复为准。")
        compose.runOnIdle { assertEquals(0, requests) }
    }

    @Test fun memoryOverviewExplainsTheExistingEnglishShortcut() {
        compose.atLargeType {
            MemorySheet(emptyList(), enabled = true, onSetEnabled = {}, onAdd = { false },
                onUpdate = { _, _ -> false }, onRemove = {}, onSetPinned = { _, _ -> },
                onClearAll = {}, onDismiss = {})
        }
        fits("Orbit 会在对话中附上这些笔记，不用你重复说明。笔记保存在此手机上，只发送给当前对话使用的模型。要添加笔记，可以在对话中输入「remember that …」。")
    }

    @Test fun privacySheetExplainsDeletionBeforeTheUserChoosesIt() {
        var deletions = 0
        compose.atLargeType {
            PrivacySheet(facts = null, loadFailed = false, onRetry = {}, onDeleteAll = { deletions++ }, onDismiss = {})
        }
        fits("此操作会删除此手机上的所有对话、未发送的草稿、附件、记忆笔记、已保存的提示词、助手和连接，并清除服务器设置、已保存的 API 密钥和电脑配对。外观设置会保留。")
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

    private fun fits(label: String) {
        compose.onNodeWithText(label, useUnmergedTree = true).performScrollTo().assertIsDisplayed().assertTextFits()
    }
}
