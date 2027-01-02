package com.hydrogen.ai.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performScrollToNode
import com.hydrogen.ai.companion.CompanionCapabilities
import com.hydrogen.ai.companion.CompanionHealthSnapshot
import com.hydrogen.ai.companion.CompanionStatusText
import com.hydrogen.ai.R
import com.hydrogen.ai.network.PreflightValidator
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.data.AttachmentImportResult
import com.hydrogen.ai.data.ChatsLoadProblem
import com.hydrogen.ai.data.LocalAttachmentStorage
import com.hydrogen.ai.model.DocxTextExtractor
import com.hydrogen.ai.model.FileAttachPolicy
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.runBlocking
import com.hydrogen.ai.desktop.DeskFilePage
import com.hydrogen.ai.desktop.deskProblemCopy
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.model.VerificationState
import com.hydrogen.ai.desktop.DeskFilePanel
import com.hydrogen.ai.desktop.DeskFileChoice
import com.hydrogen.ai.desktop.DeskFolder
import com.hydrogen.ai.desktop.FleetItem
import com.hydrogen.ai.desktop.FleetTaskHeading
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.Personal
import com.hydrogen.ai.model.ReasoningMode
import com.hydrogen.ai.model.ScreenshotPreset
import com.hydrogen.ai.ui.voice.localizedRecordingLabel
import com.hydrogen.ai.model.VoiceConversation
import com.hydrogen.ai.network.PhotoBatchReader
import com.hydrogen.ai.network.RelayCarry
import com.hydrogen.ai.network.RelayErrorClassifier
import com.hydrogen.ai.network.RetryAfterPolicy
import com.hydrogen.ai.network.RelayReason
import com.hydrogen.ai.ui.voice.VoiceChatScreen
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.RequestStep
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.NetworkErrorClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
class ChineseSettingsLayoutTest {
    @get:Rule val compose = createNamedComposeRule()

    @Test fun phoneLocaleSelectsChineseAndSearchRemainsUsableAtDoubleTextSize() {
        var opened = 0
        var imported = 0
        var pasted = 0
        val query = mutableStateOf(TextFieldValue("nothing-matches"))
        compose.atLargeType {
            StudioSettingsScreen(query.value, { query.value = it },
                onPersonal = {}, onMemory = {}, onModels = {}, onAppearance = {}, onPrivacy = {},
                onDesktop = { opened++ }, onAbout = {}, onBackup = {}, onRestore = {},
                onExportMarkdown = {}, onDismiss = {}, onImportHistory = { imported++ }, onPasteChatCode = { pasted++ })
        }
        compose.onNodeWithText("没有匹配的设置。", useUnmergedTree = true).performScrollTo().assertIsDisplayed().assertTextFits()
        compose.onNodeWithContentDescription("清除设置搜索内容").performClick()
        compose.onNodeWithText("Pagoda Desktop").performScrollTo().performClick()
        compose.runOnIdle { query.value = TextFieldValue("导入") }
        compose.onNodeWithText("导入对话", useUnmergedTree = true).performScrollTo().assertTextFits()
        compose.onNodeWithText("导入对话").performScrollTo().performClick()
        compose.runOnIdle { query.value = TextFieldValue("分享") }
        compose.onNodeWithText("粘贴分享码", useUnmergedTree = true).performScrollTo().assertTextFits()
        compose.onNodeWithText("粘贴分享码").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, opened); assertEquals(1, imported); assertEquals(1, pasted) }
    }
    @Test fun aLongModelNameFitsAtDoubleTextSize() {
        compose.atLargeType { EmptyChatTitle("Harbour Atlas 4.5 Large", "临时对话", 36.dp) }
        compose.onNodeWithText("Harbour Atlas 4.5 Large", useUnmergedTree = true).assertIsDisplayed().assertTextFits()
    }

    @Test fun voiceStatusAndScreenReaderActionRespectThePhoneLanguage() {
        var interrupted = 0
        compose.atLargeType {
            VoiceChatScreen(VoiceConversation.Phase.SPEAKING, false, 0f, false, null, "",
                onOrbTap = { interrupted++ }, onToggleMute = {}, onEnd = {})
        }
        compose.onNodeWithText("正在朗读。点按可打断。", useUnmergedTree = true).assertIsDisplayed().assertTextFits()
        compose.onNodeWithContentDescription("打断朗读并说话").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, interrupted) }
    }

    @Test fun handoffDisclosureKeepsTheReasonAndRequiresAnExplicitAnswer() {
        val decisions = mutableListOf<Boolean>()
        val prompt = RelayReviewPrompt("demo", "Demo A", "Demo B", "demo-model", RelayReason.RATE.label,
            RelayCarry.LIGHT.label, 3, 120, false, 5, false, listOf(MessageRole.USER to "Opaque original text"))
        compose.atLargeType { RelayHandoffDialog(prompt) { decisions += it } }
        val expected = "Demo A：请求次数已达上限。Pagoda 可以改用 Demo B（demo-model），只传递这次对话的文字。你点「发送」后才会传过去。"
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(expected))
        compose.onNodeWithText(expected, useUnmergedTree = true).assertIsDisplayed().assertTextFits()
        compose.runOnIdle { assertEquals(emptyList<Boolean>(), decisions) }
    }

    @Test fun fleetStageShowsAChineseTaskAndWatchStatusAtDoubleTextSize() {
        val item = FleetItem("demo", "", "paused", 1L, 20L, "")
        compose.atLargeType { FleetTaskHeading(item) }
        compose.onNodeWithText("未命名任务", useUnmergedTree = true).assertIsDisplayed().assertTextFits()
        compose.onNodeWithText("已暂停").assertIsDisplayed()
        compose.onNodeWithContentDescription("状态：已暂停。任务已暂停。选择「继续」可接着运行。")
            .assertIsDisplayed()
    }

    @Test fun localizedOfflineMessageDoesNotPromiseToSaveATemporaryChatOrAlterProviderText() {
        val app = RuntimeEnvironment.getApplication()
        val copy = ProviderCopy(app, app.resources)
        val appMessage = "This phone is offline. Connect to Wi-Fi or mobile data, then try again. Your message is saved."
        assertEquals("手机未联网。请连接 Wi-Fi 或移动数据后重试。离开此次临时对话前，消息只保留在这里。",
            copy.message(appMessage, temporary = true))
        assertEquals("Vendor diagnostic text stays exact", copy.message("Vendor diagnostic text stays exact"))
    }

    @Test fun aReplyThatWasCutOffIsExplainedInChineseAlsoInOlderChats() {
        val app = RuntimeEnvironment.getApplication()
        val copy = ProviderCopy(app, app.resources)
        for (word in listOf("reply", "answer")) assertEquals(
            "DeepSeek的回复在完成前中断了。已收到的部分保留在上方。点按“重试”可获取完整回复。",
            copy.message("The reply from DeepSeek was cut off before it finished. What arrived is kept above. Tap Try again for a full $word."))
        assertEquals("DeepSeek的回复在给出答案前就结束了。请点按“重试”。",
            copy.message("The reply from DeepSeek ended before an answer was ready. Tap Try again."))
    }

    @Test fun messagesSavedWhenTheAppWasCalledOrbitAreStillInChinese() {
        val app = RuntimeEnvironment.getApplication()
        val copy = ProviderCopy(app, app.resources)
        val english = app.createConfigurationContext(android.content.res.Configuration(app.resources.configuration)
            .apply { setLocale(java.util.Locale.US) }).resources
        val now = english.getString(com.hydrogen.ai.R.string.locale_orbit_isn_t_connected_to_an_ai_yet)
        val before = now.replace("Pagoda", "Orbit")
        assertTrue(before != now)
        assertEquals(app.getString(com.hydrogen.ai.R.string.locale_orbit_isn_t_connected_to_an_ai_yet), copy.message(before))
        assertEquals("The provider wrote about Orbit.", copy.message("The provider wrote about Orbit."))
        assertTrue("Orbit Desktop" in com.hydrogen.ai.model.ImportedChats.SOURCES)
    }

    @Test fun noticesAboutWhatIsSentAreInChinese() {
        val app = RuntimeEnvironment.getApplication()
        val copy = ProviderCopy(app, app.resources)
        fun photos(from: Int, count: Int, bytes: Long = 64) = (from until from + count).map {
            AttachmentManifestItem("photo-$it", "photo-$it.png", "image/png", bytes, "content://test/$it")
        }
        fun asked(id: String, photos: List<AttachmentManifestItem>, text: String = "?") =
            ChatMessage(id, id, MessageRole.USER, text, 1L, attachments = photos)
        fun said(config: RelayConfig, vararg messages: ChatMessage) = PreflightValidator.assess(messages.toList(), config).let {
            it.warnings + listOfNotNull(it.blockingError?.userMessage)
        }.map(copy::message)
        val eight = RelayConfig(maxImagesPerRequest = 8)
        assertEquals(listOf("这条消息有 40 张照片，一次请求放不下清晰的原图。Pagoda 会先分 2 批读取，再回答。"), said(eight, asked("a", photos(1, 40))))
        assertEquals(listOf("这条消息有 10 张照片，每次请求最多 8 张，因此其中 4 张会拼成带编号的网格图。").map { it.substringBefore("其中") },
            said(eight, asked("a", photos(1, 10))).map { it.substringBefore("其中") })
        assertEquals("本次请求未包含 1 张较早的照片，每次最多 8 张。照片仍保存在本机。",
            said(eight, asked("a", photos(1, 1)), asked("b", photos(2, 8))).first())
        assertEquals("无法发送“photo-1.png”：图片格式不受支持，或大小超过 1 MB。文件仍保存在本机。",
            said(eight.copy(maxImageBytes = 1024 * 1024), asked("a", photos(1, 1, 5_000_000))).last())
        val small = eight.copy(maxContextTokensBudget = 4_096)
        val long = said(small, asked("a", emptyList(), "word ".repeat(9_000)))
        assertTrue(long.last(), long.last().startsWith("这次请求太长，模型无法一次读完（约 "))
        val old = said(small, asked("a", emptyList(), "word ".repeat(3_000)), asked("b", emptyList()))
        assertEquals(listOf("对话较长，最早的 1 条消息不会发给此模型，但仍保留在对话中。"), old)
        assertEquals("对话较长，最早的 12 条消息不会发给此模型，但仍保留在对话中。",
            copy.message("Long chat: the oldest 12 messages aren't sent to this model. They stay in the chat."))
        assertEquals("这条消息有 90 张照片。其中 3 张即使拼图也放不下，不会发送；照片仍保存在本机。",
            copy.message("This message has 90 photos. 3 of them won't fit even in grids and will not be sent; they stay saved on this phone."))
    }

    @Test fun importErrorsAreInChineseAndKeepTheFileName() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val copy = ProviderCopy(app, app.resources)
        val storage = LocalAttachmentStorage(File(app.filesDir, "import-errors"), maxPersistBytes = 2L * 1024 * 1024)
        suspend fun reason(mime: String = "image/png", size: Long = 0, open: () -> InputStream?) =
            (storage.importFromStream("tour.x", mime, size, open) as AttachmentImportResult.Failure).reason
        val named = listOf(
            reason("text/plain") { null }, reason(size = 9L * 1024 * 1024) { null }, reason { null },
            reason { throw IOException("offline") }, reason { ByteArrayInputStream(ByteArray(0)) },
            "Cannot open 'tour.x'.", "'tour.x' looks like a binary file, not text.", "'tour.x' has no pages.", "Could not read the file: tour.x",
            "'tour.x' is password-protected and cannot be opened.", "'tour.x' is not a readable PDF.",
            "'tour.x' is too big. Attach a Word file under 24 MB.", "'tour.x' is too big. Add a Word file under 24 MB.",
            "'tour.x' has no text Pagoda can read, so it can't go in a project. A scanned PDF can still be attached to a message.",
            "Projects keep text, code, PDF and Word files. 'tour.x' is not one of those."
        ) + listOf("tour.doc", "tour.docx", "tour.pdf", "tour.x").map(FileAttachPolicy::unsupportedMessage) +
            listOf(DocxTextExtractor.REASON_ENCRYPTED, DocxTextExtractor.REASON_NO_TEXT, DocxTextExtractor.REASON_TOO_BIG, DocxTextExtractor.REASON_ERROR)
                .map { FileAttachPolicy.wordFailureMessage("tour.x", it) }
        for (english in named) {
            val shown = copy.message(english)
            assertTrue("$english -> $shown", shown.contains("tour.") && shown.any { it in '\u4e00'..'\u9fff' })
        }
        for (english in listOf(
            "Couldn’t open this photo. Choose it again or check file access.", "Couldn't make room for attachments on this phone.",
            "This file is too large to attach, or it can't be read.", "That screenshot changed or is no longer available. Choose it again.",
            "Pagoda was not given access to that file."
        )) assertNotEquals(english, copy.message(english))
        assertEquals("有 4 张照片未能添加：a.png, b, c.png, d.png…。请检查文件访问权限和可用存储空间。",
            copy.message("Couldn’t add 4 photos: a.png, b, c.png, d.png…. Check file access and available storage."))
        assertEquals("有 2 张照片未能添加。请检查文件访问权限和可用存储空间。",
            copy.message("Couldn’t add 2 photos. Check file access and available storage."))
    }

    @Test fun photoReadingFailuresSayWhatMayBeCountedInChinese() {
        val app = RuntimeEnvironment.getApplication()
        val copy = ProviderCopy(app, app.resources)
        val count = PhotoBatchReader.MAY_STILL_COUNT
        val part = "This happened while Pagoda was reading photos 21 to 40 of 60."
        assertEquals("服务商没有返回第 21–40 张照片的读取结果。服务商仍可能把未完成的请求计入用量。问题发生在 Pagoda 读取第 21–40 张照片时（共 60 张）。",
            copy.message("The service sent back no notes for photos 21 to 40. $count $part"))
        val offline = copy.message("This phone is offline. Connect to Wi-Fi or mobile data, then try again. Your message is saved.")
        assertEquals(offline + "问题发生在 Pagoda 读取全部 40 张照片时。", copy.message(
            "This phone is offline. Connect to Wi-Fi or mobile data, then try again. Your message is saved." +
                " This happened while Pagoda was reading all 40 photos."))
        val opaque = "Vendor text stays exact. $count $part"
        assertEquals(opaque, copy.message(opaque))
    }

    @Test fun aConnectionLostAfterSendingIsExplainedInChinese() {
        val app = RuntimeEnvironment.getApplication()
        val copy = ProviderCopy(app, app.resources)
        val counts = "服务商仍可能计算这次用量。"
        val sent = "你的消息已发出，但没有收到回复。"
        fun lost(step: RequestStep, hosted: Boolean) = NetworkErrorClassifier.afterSending(
            NetworkErrorClassifier.classify(java.net.SocketException("Connection reset"), "https://api.example.com", null, forChat = true)
                .copy(lastStep = step), hosted).userMessage
        val saved = app.getString(R.string.ui_your_message_is_saved)
        for ((step, text) in listOf(RequestStep.SENT to sent, RequestStep.REPLY_STARTED to "回复已经开始，但在完成前中断了。")) {
            assertEquals(text + saved, copy.message(lost(step, hosted = false)))
            assertEquals(text + counts + saved, copy.message(lost(step, hosted = true)))
        }
        val read = ProviderError(ProviderErrorCategory.NETWORK_TIMEOUT, userMessage = lost(RequestStep.SENT, hosted = true) +
            " ${PhotoBatchReader.MAY_STILL_COUNT} This happened while Pagoda was reading photos 21 to 40 of 60.")
        val photos = copy.message(NetworkErrorClassifier.countedOnce(ChatDispatchResult.Failure(read)).error.userMessage)
        assertTrue(photos, photos.startsWith(sent))
        assertEquals(photos, 1, Regex("服务商仍可能").findAll(photos).count())
        // A busy error inside a reply that had begun, with and without a long wait asked for.
        val busy = "Example is busy right now. Try again in a minute, or pick another model."
        assertEquals(copy.message(busy) + counts, copy.message(busy + NetworkErrorClassifier.MAY_COUNT_IT))
        val waited = copy.message("$busy${NetworkErrorClassifier.MAY_COUNT_IT} The server asked Pagoda to wait about 45 seconds before trying again.")
        assertTrue(waited, waited.startsWith(copy.message(busy) + counts) && !waited.contains("The server"))
    }

    @Test @Config(qualifiers = "en-rUS")
    fun theEnglishPhotoStringsMatchWhatTheReaderWrites() {
        val res = RuntimeEnvironment.getApplication().resources
        assertEquals(PhotoBatchReader.MAY_STILL_COUNT, res.getString(R.string.photo_may_still_count))
    }

    @Config(qualifiers = "zh-rTW-w320dp-h568dp-mdpi")
    @Test fun traditionalChineseUsesTheEnglishFallbackWithoutJoiningSentences() {
        val app = RuntimeEnvironment.getApplication()
        val message = "This phone is offline. Connect to Wi-Fi or mobile data, then try again. Your message is saved."
        assertEquals(message, ProviderCopy(app, app.resources).message(message))
    }

    @Test fun connectionReadinessAndTheLocalFailureWrapAtDoubleTextSize() {
        val readiness = ProviderReadiness(configured = true, authenticated = VerificationState.FAIL,
            statusDetail = "Add your Anthropic-compatible API key to start chatting.")
        compose.atLargeType { ConnectionStatusRow(readiness, isCurrent = true) }
        compose.onNodeWithText("需要处理", useUnmergedTree = true).assertIsDisplayed().assertTextFits()
        compose.onNodeWithText("添加兼容 Anthropic 的 API 密钥后即可开始对话。", useUnmergedTree = true)
            .assertIsDisplayed().assertTextFits()
    }

    @Test fun pairingAndRestoreCopyKeepOpaqueDataAndCorrectCounts() {
        val app = RuntimeEnvironment.getApplication()
        val failure = "This request expired or sharing changed. Choose a folder again."
        val opaque = "An external diagnostic stays exact"
        assertEquals("请求已过期，或共享设置已更改。请重新选择文件夹。", deskProblemCopy(app.resources, failure))
        assertEquals(opaque, deskProblemCopy(app.resources, opaque))
        val copy = ProviderCopy(app, app.resources)
        assertEquals("已恢复 1 个对话。另有 2 个对话已在此手机上。", copy.restoreResult("Restored 1 chat. 2 already on this phone."))
        assertEquals("已恢复 1 个对话。另有 2 个对话已在此手机上。已从备份添加 3 个副本。",
            copy.restoreResult("Restored 1 chat. 2 already on this phone. Added 3 copies from the backup."))
        assertEquals("已从备份添加 1 个副本。", copy.restoreResult("Added 1 copy from the backup."))
        assertEquals("文件过大，无法导入。", copy.restoreResult("The file is too large to import."))
        assertEquals("已设为 Example:model。尚未测试。",
            copy.message("Set to Example:model. Not tested yet."))
        assertEquals("记忆中已有：Demo note", copy.message("Already in memory: Demo note"))
        assertEquals("PDF，共 6 页", app.resources.getQuantityString(R.plurals.locale_pdf_pages, 6, 6))
        assertEquals("无法打开笔记。", app.resources.getString(SavedPanel.MEMORY.statusResource(PanelProblem.UNREADABLE)))
    }

    @Test fun modelCatalogAndImportCopyPreserveIdsAndUserText() {
        val app = RuntimeEnvironment.getApplication()
        val copy = ProviderCopy(app, app.resources)
        val models = listOf("Demo-A", "Demo-B")
        val result = ModelListUiState(modelIds = models, message = "2 models available.")
        assertEquals("有 2 个可用模型。", result.localizedMessage(app.resources, copy))
        assertEquals(models, result.modelIds)
        assertEquals("Opaque service diagnostic", result.copy(failed = true, message = "Opaque service diagnostic")
            .localizedMessage(app.resources, copy))
        assertEquals("无法打开「Report.docx」。", copy.message("Cannot open 'Report.docx'."))
        assertEquals("项目中的 2 个对话会移回对话列表。项目的指令和文件会从此手机中删除。",
            app.resources.getQuantityString(R.plurals.locale_project_delete_disclosure, 2, 2))
        assertEquals("配对码已过期。请在电脑上显示新的配对码。",
            deskProblemCopy(app.resources, "This code expired. Show a new code on your computer."))
        assertEquals("2 条提示词：Demo name, Another title",
            app.resources.getQuantityString(R.plurals.locale_prompt_pack_preview, 2, 2, "Demo name, Another title"))
    }

    @Test fun deletionAndRelayDisclosuresRetainTheNamesAndActualChoices() {
        val resources = RuntimeEnvironment.getApplication().resources
        assertEquals("Demo-A 是唯一已保存的模型。Pagoda 需要一个模型才能对话，请先添加另一个模型，再删除此模型。",
            deleteModelText(resources, "Demo-A", inUse = true, replacement = null))
        assertEquals("这会移除 Demo server 的 3 个已保存模型和 API 密钥。对话会保留。Pagoda 会先切换到 Demo-B。",
            deleteProviderText(resources, "Demo server", 3, inUse = true, replacement = "Demo-B"))
        assertEquals(listOf(
            "LIGHT" to "精简：发送最近 4 轮对话，以及更早内容的简要摘要",
            "BALANCED" to "均衡：发送最近 10 轮对话，以及更早内容的简要摘要",
            "FULL" to "完整：发送全部对话",
        ), relayCarryChoices(resources))
    }

    @Test fun realProviderErrorsLocalizeWithoutRewritingTheServiceOrRawDiagnostic() {
        val app = RuntimeEnvironment.getApplication()
        val copy = ProviderCopy(app, app.resources)
        fun classified(code: Int, body: String, wait: String? = null) =
            RelayErrorClassifier.classifyHttpError(code, body, retryAfterHeader = wait, serviceName = "Demo service")
        val auth = classified(401, """{"error":"opaque auth diagnostic"}""")
        assertEquals("Demo service 未接受你的 API 密钥。请在「模型与服务商」中检查或更换密钥。", copy.message(auth.userMessage))
        assertEquals("opaque auth diagnostic", auth.technicalDetail)
        val rate = classified(429, """{"error":"Too many requests per minute"}""", "30")
        assertEquals("短时间内向 Demo service 发出的请求太多。请在 30 秒后重试。", copy.message(rate.userMessage))
        val unknown = classified(429, "{}")
        assertEquals("Demo service 目前正在限制请求次数，但未确认你的额度是否已用完。请等一分钟后重试。",
            copy.message(unknown.userMessage))
        val region = classified(403, """{"error":"unsupported_country"}""")
        assertEquals("Demo service 在你所在的国家或地区不可用。请选择其他服务商。", copy.message(region.userMessage))
        val unavailable = RetryAfterPolicy.withWaitExplained(classified(503, "{}"), 130)
        assertEquals("Demo service 暂时出现故障，请稍后重试。服务器要求 Pagoda 等待约 3 分钟后再重试。",
            copy.message(unavailable.userMessage))
        val billing = classified(402, """{"error":{"message":"Billing verification failed. Demo provider detail"}}""")
        assertEquals("Demo service 无法验证你的付款方式，因此没有产生用量。请在 Demo service 网站检查。Demo service 返回的消息：“Billing verification failed. Demo provider detail”",
            copy.message(billing.userMessage))
        val unrelated = "A provider diagnostic should not be translated even if it mentions Try again in 5 seconds."
        assertEquals(unrelated, copy.message(unrelated))
    }

    @Test fun AndroidFeedbackKeepsCountsPrivacyAndOpaqueNames() {
        val app = RuntimeEnvironment.getApplication()
        val copy = ProviderCopy(app, app.resources)
        assertEquals("服务商正忙，将在 22 秒后重试。", copy.message(RetryAfterPolicy.waitNotice(22)))
        assertEquals("第 3 张，共 12 张，4 KB，仅保留在此设备", attachmentCardDetail(app.resources, 3, 12, "4 KB", local = true))
        assertEquals("第 3 张，共 12 张，4 KB", attachmentCardDetail(app.resources, 3, 12, "4 KB", local = false))
        assertEquals("已移至 Demo project。", copy.message("Moved to Demo project."))
        assertEquals("分享内容：文字已添加到草稿，正在将照片添加到草稿，已跳过 2 项不支持的内容。",
            copy.message("Shared: text added to your draft, adding photos to the draft, 2 unsupported item(s) skipped."))
        assertEquals("分享内容：正在将照片添加到草稿，已略过 2 张重复的照片。",
            copy.message("Shared: adding photos to the draft, 2 repeated photo(s) left out."))
        assertEquals("分享内容：正在将照片添加到草稿，已跳过超出 500 张上限的 3 张照片。",
            copy.message("Shared: adding photos to the draft, 3 photo(s) over the 500-photo limit skipped."))
        assertEquals("部分本机数据无法删除：API 密钥、未发送的草稿、已保存的模型、提示词、助手或缓存文件。请在「隐私和数据」中重试。",
            copy.message("Some local data couldn't be deleted: API keys, unsent drafts, saved models, prompts, assistants or cached files. Retry in Privacy and data."))
        assertEquals("Demo service 的主密钥暂时受限，因此这条消息使用了备用密钥 3。主密钥保持不变。",
            copy.message("Your main key for Demo service was briefly rate-limited, so Pagoda used backup key 3 for this message. Your main key was kept."))
    }

    @Test fun connectionResultsAreInThePhoneLanguageAndKeepTheModelName() {
        val app = RuntimeEnvironment.getApplication()
        val copy = ProviderCopy(app, app.resources)
        assertEquals("已找到服务器，列出 2 个模型。其中有“demo-model”。此处不检查密钥。请先发送一条简短的文字消息来测试回复。",
            copy.message("Server found with 2 models; 'demo-model' is listed. The key isn't checked here. Send a message to test a reply."))
        assertEquals("已在你的 Wi-Fi 上找到模型服务器，列出 1 个模型。其中没有“demo-model”，请从列表中选择一个模型。不会通过未加密的 Wi-Fi 发送密钥。请先发送一条简短的文字消息来测试回复。",
            copy.message("Model server found on your Wi-Fi with 1 model; 'demo-model' isn't listed. No key is sent over plain Wi-Fi. Send a message to test a reply."))
        assertEquals("已连接，服务商列出 0 个模型。首次对话成功后才能确认密钥有效。",
            copy.message("Connected. The provider lists 0 models; model list is empty. Your key is confirmed by your first chat."))
        assertEquals("Google AI Studio 已接受用于“demo-model”的密钥（HTTP 200）。请发送一条消息来测试回复。",
            copy.message("Google AI Studio key accepted for 'demo-model' (HTTP 200). Send a message to test a reply."))
        assertEquals("此检查只确认能否访问，不确认剩余额度。请发送一条简短的文字消息来测试回复。",
            copy.message(com.hydrogen.ai.model.ConnectionResultNotes.QUOTA_CAVEAT))
        val unknown = "Server found with 2 models; something new. Try it."
        assertEquals(unknown, copy.message(unknown))
    }

    @Test fun actualRecoveryAndRetriedClassifierExplainWhatWasKept() {
        val app = RuntimeEnvironment.getApplication()
        val copy = ProviderCopy(app, app.resources)
        val auth = RelayErrorClassifier.classifyHttpError(401, "demo diagnostic", serviceName = "Demo")
        assertEquals("Demo 未接受你的 API 密钥。请在「模型与服务商」中检查或更换密钥。Pagoda 还尝试了 2 个备用密钥。",
            copy.message(auth.userMessage + " Pagoda also tried your 2 backup keys."))
        assertEquals("Unknown text. Pagoda also tried your 1 backup key.",
            copy.message("Unknown text. Pagoda also tried your 1 backup key."))
        assertEquals("Pagoda 无法读取全部已保存的对话。旧的对话文件已保留，可以在设置中导出。",
            copy.message(ChatsLoadProblem(recoveryLimited = true).notice))
        assertEquals("有 2 个已保存的对话和 1 条消息无法读取，未予载入。副本保留在此手机上。",
            copy.message(ChatsLoadProblem(skippedChats = 2, skippedMessages = 1).notice))
        assertEquals("有 1 条消息无法读取，未予载入。副本保留在此手机上。",
            copy.message(ChatsLoadProblem(skippedMessages = 1).notice))
    }

    @Test fun screenshotPresetLabelFitsAndStillSelectsTheSameProtocolAtDoubleTextSize() {
        var chosen: ScreenshotPreset? = null
        compose.atLargeType { ScreenshotActions("") { chosen = it } }
        compose.onNodeWithText("收据", useUnmergedTree = true).assertIsDisplayed().assertTextFits()
        compose.onNodeWithText("收据").performClick()
        compose.runOnIdle { assertEquals(ScreenshotPreset.RECEIPTS, chosen) }
    }

    @Test fun localizedPersonalAndReasoningLabelsDoNotChangeStoredInstructionsOrReceiptColumns() {
        val resources = RuntimeEnvironment.getApplication().resources
        val chip = Personal.STYLE_CHIPS.first { it.label == "Short" }
        assertEquals("简短", personalChipLabel(resources, chip))
        assertEquals("Demo custom text Keep answers short unless I ask for more.", Personal.toggleChip("Demo custom text", chip))
        assertEquals("自动", reasoningLabel(resources, ReasoningMode.AUTO))
        assertEquals("每条回复最多 2048 个词元", localizedReasoningDetail(resources, ReasoningMode.LOW, cleanApisBudget = true))
        assertEquals("2 张收据", screenshotResultCount(resources, ScreenshotPreset.RECEIPTS, 2))
        assertEquals(listOf("Photo", "Merchant", "Date", "Total", "Currency"), ScreenshotPreset.RECEIPTS.columns)
        assertEquals("正在录音，1 分钟 5 秒", localizedRecordingLabel(resources, 65_000))
    }

    @Test fun localizedPairingNeverPromisesProtectionWhenTheComputerDoesNotReportIt() {
        val resources = RuntimeEnvironment.getApplication().resources
        val health = CompanionHealthSnapshot(status = "paired", workEnabled = true, approvalRequired = true,
            allowlistRootCount = 3, capabilities = CompanionCapabilities(encryptedTransport = true, explicitApprovals = true))
        assertEquals("连接使用端到端加密。每次请求都要在电脑上批准。", CompanionStatusText.safetyNote(health, resources))
        assertEquals(listOf("已连接到电脑。", "Pagoda 可申请只读查看 3 个共享文件夹。"),
            CompanionStatusText.summary(true, health, resources))
        val noApproval = health.copy(approvalRequired = false)
        assertNull(CompanionStatusText.safetyNote(noApproval, resources))
        assertEquals("这台电脑没有报告加密和逐次审批功能。只与自己的电脑配对。", CompanionStatusText.safetyWarning(noApproval, resources))
    }

    @Test fun photoRangeAndAnnouncementKeepTheCountAndFit() {
        compose.atLargeType { PhotoReadingIndicator(PhotoReadingStatus("sample", 81, 120, 214, .4f)) }
        compose.onNodeWithText("正在读取第 81 至 120 张，共 214 张", useUnmergedTree = true).assertIsDisplayed().assertTextFits()
        compose.onNodeWithContentDescription("Pagoda 正在读取第 81 至 120 张照片，共 214 张").assertIsDisplayed()
    }

    @Test fun pcApprovalExplainsWhoMustActWithoutChangingTheSharedName() {
        var checked = 0
        val name = "Folder from PC"
        val page = DeskFilePage.Waiting(DeskFileChoice(DeskFolder("folder", name)), "sample-ticket")
        compose.atLargeType { DeskFilePanel("Demo PC", page, false, {}, {}, { _, _ -> }, { checked++ }) }
        fun reveal(text: String) {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text))
            compose.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed().assertTextFits()
        }
        reveal(name)
        reveal("在电脑上批准")
        reveal("查询请求状态")
        compose.onNodeWithText("查询请求状态").performClick()
        reveal("仍在等待电脑响应。")
        compose.runOnIdle { assertEquals(1, checked) }
    }
}
