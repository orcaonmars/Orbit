package com.hydrogen.ai.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.hydrogen.ai.BuildConfig
import com.hydrogen.ai.R
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h700dp-mdpi")
class AboutSheetLocalizationTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun englishAboutAndLicensesKeepTheExistingCopyAndBackAction() = assertAboutAndLicenses(
        version = "Version ${BuildConfig.VERSION_NAME}",
        tagline = "Open-source AI chat for your phone and your PC.",
        whatsNew = "What's new",
        privacy = "Privacy and data",
        licenses = "Open source licenses",
        backup = "Back up your chats from time to time.",
        attribution = "Orbit itself is free software under the MIT License.",
        intro = "Orbit is built on these open source libraries. Thank you to the people who make them.",
        fonts = "Typefaces",
        readLicense = "Read the Apache License 2.0",
        back = "Back to About Orbit"
    )

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h700dp-mdpi")
    fun chineseAboutAndLicensesUseChineseLabelsAndRetainTheBackAction() = assertAboutAndLicenses(
        version = "版本 ${BuildConfig.VERSION_NAME}",
        tagline = "在手机和电脑上使用的开源 AI 聊天应用。",
        whatsNew = "更新内容",
        privacy = "隐私与数据",
        licenses = "开源许可证",
        backup = "记得定期备份对话。",
        attribution = "Orbit 是采用 MIT 许可证发布的自由软件。",
        intro = "Orbit 使用了以下开源库。感谢开发和维护这些库的每一位贡献者。",
        fonts = "字体",
        readLicense = "查看 Apache 许可证 2.0",
        back = "返回“关于 Orbit”"
    )

    private fun assertAboutAndLicenses(
        version: String,
        tagline: String,
        whatsNew: String,
        privacy: String,
        licenses: String,
        backup: String,
        attribution: String,
        intro: String,
        fonts: String,
        readLicense: String,
        back: String
    ) {
        val resources = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().resources
        val couldNotOpen = resources.getString(R.string.ui_couldn_t_open_the_license_on_this_phone)
        val tryAgain = resources.getString(R.string.reply_try_again)
        compose.setContent {
            HydrogenAITheme {
                var licensesOpen by remember { mutableStateOf(false) }
                if (licensesOpen) {
                    LicensesSheet(onDismiss = { error("Unexpected dismiss") }, onBack = { licensesOpen = false })
                } else {
                    AboutSheet(
                        onDismiss = { error("Unexpected dismiss") },
                        onWhatsNew = { error("Wrong About action") },
                        onPrivacy = { error("Wrong About action") },
                        onLicenses = { licensesOpen = true }
                    )
                }
            }
        }

        listOf(version, tagline, whatsNew, privacy, backup, attribution).forEach { line ->
            compose.onNodeWithText(line, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithText(licenses).performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText(intro).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(fonts).performScrollTo().assertIsDisplayed()
        // License text is read from the packaged raw resource on IO. A read can fail on a busy runner and offer
        // Try again, so retry once before checking the label; the label, not the IO read, is what this test covers.
        waitForLicense(readLicense, couldNotOpen, tryAgain)
        compose.onNodeWithText(readLicense).performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription(back).performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText(tagline).performScrollTo().assertIsDisplayed()
    }

    private fun waitForLicense(readLicense: String, couldNotOpen: String, tryAgain: String) {
        repeat(2) { attempt ->
            compose.waitUntil(15_000) {
                compose.onAllNodesWithText(readLicense).fetchSemanticsNodes().isNotEmpty() ||
                    compose.onAllNodesWithText(couldNotOpen).fetchSemanticsNodes().isNotEmpty()
            }
            if (compose.onAllNodesWithText(readLicense).fetchSemanticsNodes().isNotEmpty()) return
            if (attempt == 0) compose.onNodeWithText(tryAgain).performScrollTo().performClick()
        }
        compose.waitUntil(15_000) { compose.onAllNodesWithText(readLicense).fetchSemanticsNodes().isNotEmpty() }
    }
}
