package com.hydrogen.ai.ui

import com.hydrogen.ai.model.PersonalProfile
import com.hydrogen.ai.model.PrivacySummary
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatPrivacyTest {
    private fun read(path: String) = String(Files.readAllBytes(Paths.get(path)), Charsets.UTF_8)

    @Test
    fun aReplyPreferenceAloneIsDisclosedWithoutShowingItsContents() {
        val profile = PersonalProfile(replyStyle = "Use metric units.")
        val state = ChatUiState(
            personal = profile,
            relayConfig = RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT)
        )
        val facts = state.privacyFacts(promptCount = 0, desktopPaired = false)
        assertTrue(facts.hasPersonalProfile)
        val text = PrivacySummary.asText(facts)
        assertTrue(text.contains("personal profile"))
        assertTrue(text.contains("temporary chats"))
        assertTrue(text.contains("off unless you turn it on"))
        assertTrue(text.contains("web search", ignoreCase = true))
        assertFalse(text.contains(profile.replyStyle))
    }

    @Test
    fun profileSheetExplainsTheSamePrivacyLimitsInBothLanguages() {
        val resource = "locale_orbit_saves_your_profile_on_this_phone_and"
        val sheet = read("src/main/java/com/hydrogen/ai/ui/PersonalSheet.kt")
        assertTrue(sheet.contains("getString(R.string.$resource)"))
        fun disclosure(folder: String): String {
            val catalogue = read("src/main/res/$folder/strings.xml")
            return catalogue.substringAfter("<string name=\"$resource\">", "").substringBefore("</string>")
        }
        val english = disclosure("values")
        assertTrue(english.contains("off unless you turn it on"))
        assertTrue(english.contains("sends it to the model in saved chats"))
        assertTrue(english.contains("Web search always leaves it out."))
        val chinese = disclosure("values-zh-rCN")
        assertTrue(chinese.contains("在已保存的对话中将其发送给模型"))
        assertTrue(chinese.contains("临时对话默认不使用，除非你主动开启"))
        assertTrue(chinese.contains("网页搜索始终不会发送这些资料"))
    }

    @Test
    fun clearingTheProfileRemovesTheDisclosure() {
        val state = ChatUiState(personal = PersonalProfile(about = "  "))
        val facts = state.privacyFacts(promptCount = 0, desktopPaired = false)
        assertFalse(facts.hasPersonalProfile)
        assertFalse(PrivacySummary.asText(facts).contains("personal profile"))
    }
}
