package com.hydrogen.ai.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
        val query = mutableStateOf(TextFieldValue("nothing-matches"))
        compose.atLargeType {
            StudioSettingsScreen(query.value, { query.value = it },
                onPersonal = {}, onMemory = {}, onModels = {}, onAppearance = {}, onPrivacy = {},
                onDesktop = { opened++ }, onAbout = {}, onBackup = {}, onRestore = {},
                onExportMarkdown = {}, onDismiss = {})
        }
        compose.onNodeWithText("没有匹配的设置。", useUnmergedTree = true).performScrollTo().assertIsDisplayed().assertTextFits()
        compose.onNodeWithContentDescription("清除设置搜索内容").performClick()
        compose.onNodeWithText("Orbit Desktop").performScrollTo().performClick()
        assertEquals(1, opened)
    }
}
