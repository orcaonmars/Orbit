package com.hydrogen.ai.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.hydrogen.ai.BuildConfig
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
    @get:Rule val compose = createNamedComposeRule()

    @Test
    fun englishAboutAndLicensesKeepTheExistingCopyAndBackAction() = assertAboutAndLicenses(
        version = "Version ${BuildConfig.VERSION_NAME}",
        tagline = "Open-source AI chat for your phone and your PC.",
        whatsNew = "What's new",
        privacy = "Privacy and data",
        licenses = "Open source licenses",
        backup = "Back up your chats from time to time.",
        attribution = "Pagoda itself is free software under the GNU Affero General Public License 3.0 (AGPL-3.0).",
        intro = "Pagoda is built on these open source libraries. Thank you to the people who make them.",
        fonts = "Typefaces",
        readOrbitLicense = "Read Pagoda’s license, AGPL-3.0",
        readFontLicense = "Read the SIL Open Font License 1.1",
        readLicense = "Read the Apache License 2.0",
        back = "Back to About Pagoda"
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
        attribution = "Pagoda 是采用 GNU Affero 通用公共许可证 3.0 版（AGPL-3.0）发布的自由软件。",
        intro = "Pagoda 使用了以下开源库。感谢开发和维护这些库的每一位贡献者。",
        fonts = "字体",
        readOrbitLicense = "查看 Pagoda 的许可证 AGPL-3.0",
        readFontLicense = "查看 SIL 开放字体许可证 1.1",
        readLicense = "查看 Apache 许可证 2.0",
        back = "返回“关于 Pagoda”"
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
        readOrbitLicense: String,
        readFontLicense: String,
        readLicense: String,
        back: String
    ) {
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
        // The row is a label and never waits for the license text, which loads only once it's opened.
        compose.onNodeWithText(readLicense).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(readFontLicense).performScrollTo().assertIsDisplayed().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Schibsted-Grotesk Project Authors", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Eigil Nikolajsen", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(readOrbitLicense).performScrollTo().assertIsDisplayed().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("GNU AFFERO GENERAL PUBLIC LICENSE", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription(back).performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText(tagline).performScrollTo().assertIsDisplayed()
    }
}
