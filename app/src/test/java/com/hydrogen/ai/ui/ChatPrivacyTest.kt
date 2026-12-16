package com.hydrogen.ai.ui

import com.hydrogen.ai.model.PersonalProfile
import com.hydrogen.ai.model.PrivacySummary
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatPrivacyTest {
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
        assertTrue(PersonalCopy.EXPLAINER.contains("off unless you turn it on"))
        assertTrue(text.contains("web search", ignoreCase = true))
        assertFalse(text.contains(profile.replyStyle))
        assertTrue(PersonalCopy.EXPLAINER.contains("model"))
        assertTrue(PersonalCopy.EXPLAINER.contains("web search", ignoreCase = true))
    }

    @Test
    fun clearingTheProfileRemovesTheDisclosure() {
        val state = ChatUiState(personal = PersonalProfile(about = "  "))
        val facts = state.privacyFacts(promptCount = 0, desktopPaired = false)
        assertFalse(facts.hasPersonalProfile)
        assertFalse(PrivacySummary.asText(facts).contains("personal profile"))
    }
}
