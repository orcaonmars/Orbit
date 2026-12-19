package com.hydrogen.ai.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performScrollToNode
import com.hydrogen.ai.desktop.DeskFilePage
import com.hydrogen.ai.desktop.DeskFilePanel
import com.hydrogen.ai.desktop.DeskFileChoice
import com.hydrogen.ai.desktop.DeskFolder
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w320dp-h568dp-mdpi")
class ChineseSettingsLayoutTest {
    @get:Rule val compose = createComposeRule()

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
        compose.onNodeWithText("Orbit Desktop").performScrollTo().performClick()
        compose.runOnIdle { query.value = TextFieldValue("导入") }
        compose.onNodeWithText("导入对话", useUnmergedTree = true).performScrollTo().assertTextFits()
        compose.onNodeWithText("导入对话").performScrollTo().performClick()
        compose.runOnIdle { query.value = TextFieldValue("分享") }
        compose.onNodeWithText("粘贴分享码", useUnmergedTree = true).performScrollTo().assertTextFits()
        compose.onNodeWithText("粘贴分享码").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, opened); assertEquals(1, imported); assertEquals(1, pasted) }
    }
    @Test fun photoRangeAndAnnouncementKeepTheCountAndFit() {
        compose.atLargeType { PhotoReadingIndicator(PhotoReadingStatus("sample", 81, 120, 214, .4f)) }
        compose.onNodeWithText("正在读取第 81 至 120 张，共 214 张", useUnmergedTree = true).assertIsDisplayed().assertTextFits()
        compose.onNodeWithContentDescription("Orbit 正在读取第 81 至 120 张照片，共 214 张").assertIsDisplayed()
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
        compose.runOnIdle { assertEquals(1, checked) }
    }
}
