package com.hydrogen.ai.ui

import android.net.Uri
import android.os.Looper
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.input.TextFieldValue
import androidx.core.app.ActivityOptionsCompat
import com.hydrogen.ai.data.BackupNotice
import com.hydrogen.ai.data.ChatBackupCodec
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class ChatBackupPickerTest {
    @get:Rule val compose = createComposeRule()

    @Test fun settingsOpensThePickerOnlyForVerifiedJsonAndReadsTheWrittenFileBack() {
        val output = ByteArrayOutputStream()
        val uri = Uri.parse("content://backup-test/document")
        val resolver = shadowOf(RuntimeEnvironment.getApplication().contentResolver)
        resolver.registerOutputStream(uri, output)
        resolver.registerInputStreamSupplier(uri) { output.toByteArray().inputStream() }
        var launches = 0
        val picker = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?
                ) {
                    assertTrue(contract is ActivityResultContracts.CreateDocument)
                    assertEquals("orbit-chats-backup.json", input)
                    launches++
                    dispatchResult(requestCode, uri)
                }
            }
        }
        val row = ChatMessage("m", "c", MessageRole.USER, "fixture", 1L)
        val chat = Conversation("saved", "Notes", 1L, 2L, messages = listOf(row))
        val state = ChatUiState(isLoading = false, conversations = listOf(chat))
        val session = ChatBackupExport({ state }) { 2L }
        compose.atLargeType {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                StudioSettingsScreen(
                    TextFieldValue("JSON"), {}, onPersonal = {}, onMemory = {}, onModels = {},
                    onAppearance = null, onPrivacy = {}, onDesktop = {},
                    onAbout = {}, onBackup = rememberBackupExporter(session), onRestore = {},
                    onExportMarkdown = {}, onDismiss = {}
                )
            }
        }
        compose.onNodeWithText("Save chat text and versions as JSON.", substring = true, useUnmergedTree = true)
            .performScrollTo().assertTextFits()
        compose.onNodeWithText("Back up chats").performScrollTo().assertHasClickAction().performClick()
        val main = shadowOf(Looper.getMainLooper())
        compose.waitUntil(10_000) {
            main.idle()
            ShadowToast.getTextOfLatestToast() != null
        }
        assertEquals("Chats backed up.", ShadowToast.getTextOfLatestToast())
        assertEquals(1, launches)
        val read = ChatBackupCodec.readText(output.toByteArray().inputStream()) as ChatBackupCodec.ReadResult.Success
        val result = ChatBackupCodec.decode(read.text) as ChatBackupCodec.DecodeResult.Success
        assertEquals("fixture", result.conversations.single().messages.single().content)
    }

    @Test fun everyBackupNoticeKeepsItsEnglishCopy() = assertNotices(
        BackupNotice.ALREADY_RUNNING to "Finish the current backup or restore first.",
        BackupNotice.CHATS_UPDATING to "Wait for your chats to finish updating.",
        BackupNotice.REPLY_RUNNING to "Wait for the reply to finish or tap Stop before backing up.",
        BackupNotice.NOTHING_TO_SAVE to "No saved messages to back up yet.",
        BackupNotice.NOT_PORTABLE to "Orbit couldn’t verify this backup. Save individual chats as Markdown.",
        BackupNotice.TOO_LARGE to "Backup exceeds 20 MB. Save chats as Markdown for reading instead.",
        BackupNotice.OUT_OF_MEMORY to "Not enough memory for a backup. Close other apps and try again.",
        BackupNotice.PICKER_UNAVAILABLE to "Couldn’t open the file picker. Try again.",
        BackupNotice.LOCATION_REFUSED to "Choose a different backup location.",
        BackupNotice.EXPIRED to "Backup expired. Start a new backup.",
        BackupNotice.CHATS_CHANGED to "Your chats changed. Start a new backup.",
        BackupNotice.NOT_VERIFIED to "Couldn’t verify this backup. Try saving to another location.",
        BackupNotice.NOT_SAVED to "Couldn’t save and verify this backup. Try another location.",
        BackupNotice.SAVED to "Chats backed up."
    )

    @Test @Config(qualifiers = "zh-rCN-w320dp-h568dp-mdpi")
    fun everyBackupNoticeKeepsItsChineseCopy() = assertNotices(
        BackupNotice.ALREADY_RUNNING to "请先等当前备份或恢复完成。",
        BackupNotice.CHATS_UPDATING to "请等对话更新完成。",
        BackupNotice.REPLY_RUNNING to "请等回复完成，或点「停止」，再备份。",
        BackupNotice.NOTHING_TO_SAVE to "还没有已保存的消息可备份。",
        BackupNotice.NOT_PORTABLE to "Orbit 没能验证这份备份。请将对话逐条另存为 Markdown。",
        BackupNotice.TOO_LARGE to "备份超过 20 MB。若只是查阅，可以改为将对话保存为 Markdown。",
        BackupNotice.OUT_OF_MEMORY to "内存不足，无法备份。请关闭其他应用后再试。",
        BackupNotice.PICKER_UNAVAILABLE to "无法打开文件选择器，请重试。",
        BackupNotice.LOCATION_REFUSED to "请为备份选择其他位置。",
        BackupNotice.EXPIRED to "备份请求已过期，请重新开始备份。",
        BackupNotice.CHATS_CHANGED to "对话已有变化，请重新开始备份。",
        BackupNotice.NOT_VERIFIED to "没能验证这份备份，请试着保存到其他位置。",
        BackupNotice.NOT_SAVED to "没能保存并验证备份，请试试其他位置。",
        BackupNotice.SAVED to "对话已备份。"
    )

    private fun assertNotices(vararg expected: Pair<BackupNotice, String>) {
        val resources = RuntimeEnvironment.getApplication().resources
        assertEquals(expected.toMap(), BackupNotice.entries.associateWith { it.localizedText(resources) })
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h568dp-mdpi")
    fun aRefusedBackupExplainsWhyInChineseWithoutOpeningThePicker() {
        val session = ChatBackupExport({ ChatUiState(isLoading = false, conversations = emptyList()) }) { 2L }
        compose.setContent {
            val backUp = rememberBackupExporter(session)
            TextButton(onClick = backUp) { Text("Start") }
        }
        compose.onNodeWithText("Start").performClick()
        val main = shadowOf(Looper.getMainLooper())
        compose.waitUntil(10_000) {
            main.idle()
            ShadowToast.getTextOfLatestToast() != null
        }
        assertEquals("还没有已保存的消息可备份。", ShadowToast.getTextOfLatestToast())
        assertFalse(session.active)
    }
}
