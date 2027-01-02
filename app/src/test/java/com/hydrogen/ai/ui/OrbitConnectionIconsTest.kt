package com.hydrogen.ai.ui

import com.hydrogen.ai.model.ConnectionProblem

import com.hydrogen.ai.model.OpenAiProtocol
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.model.RelayConfig
import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Source guard for the connection switcher icon migration. The sheet is the first mixed-family screen moved to the
 * original Pagoda outline set: cloud/computer server labels, key, rename, delete, in-use check and manage connections.
 */
class OrbitConnectionIconsTest {
    @Test
    fun connectionChecksFollowTheTestedPathModelProtocolAndKey() {
        val saved = RelayConfig(baseUrl = "https://example.org/Team", modelId = "example")
        fun match(
            config: RelayConfig = saved, url: String = saved.baseUrl, model: String = saved.modelId,
            protocol: OpenAiProtocol = saved.openAiProtocol, newKey: Boolean = false,
            preset: ProviderPreset = ProviderPreset.CUSTOM
        ) = matchConnectionDraft(config, ProviderPreset.CUSTOM, preset, url, model, protocol, newKey)

        assertEquals(ConnectionMatch.CURRENT, match(url = "https://EXAMPLE.org/Team/v1/chat/completions", model = " example "))
        assertEquals(ConnectionMatch.DIFFERENT, match(config = saved.copy(modelId = "")))
        assertEquals(ConnectionMatch.DIFFERENT, match(url = "https://example.org/team"))
        assertEquals(ConnectionMatch.DIFFERENT, match(url = "https://example.org/Other"))
        assertEquals(ConnectionMatch.DIFFERENT, match(url = "https://example.net/Team"))
        assertEquals(ConnectionMatch.DIFFERENT, match(preset = ProviderPreset.OPENAI))
        assertEquals(ConnectionMatch.DIFFERENT, match(url = ""))
        assertEquals(ConnectionMatch.SAME_ENDPOINT, match(model = "other"))
        assertEquals(ConnectionMatch.SAME_ENDPOINT, match(newKey = true))
        assertEquals(ConnectionMatch.SAME_ENDPOINT, match(protocol = OpenAiProtocol.RESPONSES))
    }

    private fun source(name: String): String =
        String(Files.readAllBytes(Paths.get("src/main/java/com/hydrogen/ai/ui/$name")), Charsets.UTF_8)

    @Test
    fun sharedIconsAddNetworkKeyEditAndTuneVariants() {
        val icons = source("theme/OrbitIcons.kt")
        val expected = listOf(
            "Cloud" to "OrbitCloud",
            "Computer" to "OrbitComputer",
            "Key" to "OrbitKey",
            "Edit" to "OrbitEdit",
            "Tune" to "OrbitTune"
        )
        expected.forEach { (property, vectorName) ->
            assertTrue("Missing OrbitIcons.$property", icons.contains("val $property: ImageVector"))
            assertTrue("Missing vector name $vectorName", icons.contains("name = \"$vectorName\""))
        }
        assertTrue(icons.contains("strokeLineWidth = 1.75f"))
        assertTrue(icons.contains("strokeLineCap = StrokeCap.Round"))
        assertTrue(icons.contains("strokeLineJoin = StrokeJoin.Round"))
    }

    @Test
    fun connectionSwitcherUsesOnlyOrbitIcons() {
        val sheet = source("ConnectionSwitcherSheet.kt")
        listOf("Check", "Delete", "Cloud", "Computer", "Key", "Edit", "Tune").forEach { icon ->
            assertTrue("Missing OrbitIcons.$icon usage", sheet.contains("OrbitIcons.$icon"))
        }
        assertFalse("ConnectionSwitcherSheet must not import Material icons",
            sheet.contains("import androidx.compose.material.icons"))
        assertFalse("ConnectionSwitcherSheet must not reference Material Icons.*",
            Regex("(?<![A-Za-z])Icons\\.").containsMatchIn(sheet))
    }

    @Test
    fun replyActionsAndCodeCopyUseOrbitIcons() {
        val chat = source("ChatScreen.kt")
        val replies = source("ReplyActions.kt")
        listOf("Copy", "Stop", "Speaker", "Refresh", "Share", "Compare", "Branch").forEach { icon ->
            assertTrue("Missing OrbitIcons.$icon usage", replies.contains("OrbitIcons.$icon"))
        }
        assertTrue("Missing OrbitIcons.Pin usage", chat.contains("OrbitIcons.Pin"))
        listOf("Icons.Outlined.ContentCopy", "Icons.Default.MoreVert", "Icons.Filled.PushPin").forEach { old ->
            assertFalse("The chat still uses $old", chat.contains(old) || replies.contains(old))
        }
        assertFalse(source("MarkdownMessage.kt").contains("Icons.Default.ContentCopy"))
    }

    @Test
    fun chatScreenDrawsNoMaterialIcons() {
        val material = Regex("(?<![A-Za-z.])Icons\\.(Default|Filled|Outlined|Rounded|AutoMirrored)\\.")
        val chat = source("ChatScreen.kt")
        val controls = source("OrbitControls.kt")
        assertFalse("ChatScreen still draws Material icons", material.containsMatchIn(chat))
        assertFalse("Composer control still draws Material icons", material.containsMatchIn(controls))
        assertTrue(chat.contains("stopping = isSending"))
        assertTrue(controls.contains("label = \"composer-action\""))
    }

    @Test
    fun textButtonsAreNotPills() {
        val files = listOf(
            "AskPcCardView.kt", "CompanionPairingSheet.kt", "DiagnosticsSheet.kt", "DocumentCard.kt",
            "PersonalSheet.kt", "PrivacySheet.kt", "ProjectSheet.kt", "RelaySettingsSheet.kt", "WhatsNewSheet.kt"
        )
        val call = Regex("(?<![A-Za-z_.])(Button|OutlinedButton|FilledTonalButton|ElevatedButton)\\(")
        for (name in files) {
            val text = source(name)
            for (m in call.findAll(text)) {
                val head = text.substring(m.range.last + 1, minOf(text.length, m.range.last + 120))
                assertTrue("$name has a pill button at ${m.range.first}", head.contains("OrbitButtonShape"))
            }
        }
    }

    @Test
    fun settingsAndVoiceScreensDrawNoMaterialIcons() {
        val material = Regex("(?<![A-Za-z.])Icons\\.(Default|Filled|Outlined|Rounded|AutoMirrored)\\.")
        for (name in listOf("AboutSheet.kt", "RelaySettingsSheet.kt", "ReplyPlaybackBar.kt", "ProjectSheet.kt", "MemorySheet.kt", "DocumentCard.kt", "AskPcCardView.kt")) {
            assertTrue("$name still draws Material icons", material.findAll(source(name)).count() == 0)
        }
    }

    @Test
    fun connectionSwitcherKeepsActionsAndContentDescriptions() {
        val sheet = source("ConnectionSwitcherSheet.kt")
        assertTrue(sheet.contains("onSwitch(connection)"))
        assertTrue(sheet.contains("onRemove = { deletingModel = connection }"))
        assertTrue(sheet.contains("onRemove(target, replacement)"))
        assertTrue(sheet.contains("onRemoveProvider(models, replacement)"))
        // Row actions live in one overflow menu per row (two-level switcher redesign).
        assertTrue(sheet.contains("OrbitIcons.MoreHorizontal"))
        assertTrue(sheet.contains("onClick = { menuOpen = false; onRename() }"))
        assertTrue(sheet.contains("DeleteMenuItem(uiResources.getString(R.string.saved_prompts_delete), uiResources.getString(R.string.ui_delete_6f9c757, title)) { menuOpen = false; onRemove() }"))
        assertTrue(sheet.contains("DeleteMenuItem(uiResources.getString(R.string.ui_delete_provider), uiResources.getString(R.string.ui_delete_6f9c757, name)) { open = false; onDelete() }"))
        assertTrue(sheet.contains("onClick = { menuOpen = false; onPin() }"))
        assertTrue(sheet.contains("OrbitIcons.ArrowBack"))
        assertTrue(sheet.contains("onOpenSettings"))
        assertTrue(sheet.contains("onDismiss()"))
        assertTrue(sheet.contains("contentDescription = uiResources.getString(R.string.switcher_in_use)"))
        assertTrue(sheet.contains("contentDescription = uiResources.getString(R.string.ui_rename_9b09e0, title)"))
        assertTrue(sheet.contains("contentDescription = description"))
        assertTrue(sheet.contains("contentDescription = uiResources.getString(R.string.ui_uses_a_key)"))
        assertTrue(sheet.contains("contentDescription = if (local) uiResources.getString(R.string.ui_on_your_network) else uiResources.getString(R.string.ui_remote_server)"))
        assertTrue(sheet.contains("role = Role.RadioButton"))
        assertTrue(sheet.contains("role = Role.Button"))
    }

    @Test
    fun connectionFieldStatesHighlightMatchingField() {
        assertEquals(ConnectionFieldStates(), connectionFieldStates(null))
        assertEquals(
            ConnectionFieldStates(keyHasError = true),
            connectionFieldStates(ConnectionProblem.MISSING_KEY)
        )
        assertEquals(
            ConnectionFieldStates(urlHasError = true),
            connectionFieldStates(ConnectionProblem.INVALID_URL)
        )
        assertEquals(
            ConnectionFieldStates(modelHasError = true),
            connectionFieldStates(ConnectionProblem.FREE_ONLY)
        )
    }

    @Test
    fun modelDiscoveryGuidanceCoversPrerequisitesAndResults() {
        assertEquals(
            ConnectionGuidance(com.hydrogen.ai.R.string.ui_checking_available_models_from_this_server),
            modelDiscoveryGuidance(ProviderPreset.OPENAI, "https://api.openai.com/v1", true, true, false, 0, "")
        )
        assertEquals(
            ConnectionGuidance(com.hydrogen.ai.R.string.ui_enter_a_server_url_above_to_discover_available_models),
            modelDiscoveryGuidance(ProviderPreset.CUSTOM, "", false, false, false, 0, "")
        )
        assertEquals(
            ConnectionGuidance(com.hydrogen.ai.R.string.ui_add_your_api_key_above_to_discover_models_for, ProviderPreset.OPENAI),
            modelDiscoveryGuidance(ProviderPreset.OPENAI, "https://api.openai.com/v1", false, false, false, 0, "")
        )
        assertEquals(
            null,
            modelDiscoveryGuidance(ProviderPreset.OPENROUTER, "https://openrouter.ai/api/v1", false, false, false, 0, "openrouter/free")
        )
        assertEquals(
            ConnectionGuidance(com.hydrogen.ai.R.string.ui_tap_a_model_below_to_select_it_or_type),
            modelDiscoveryGuidance(ProviderPreset.OPENAI, "https://api.openai.com/v1", true, false, true, 5, "")
        )
        assertEquals(
            ConnectionGuidance(com.hydrogen.ai.R.string.ui_no_models_were_returned_you_can_still_enter_a),
            modelDiscoveryGuidance(ProviderPreset.CUSTOM, "https://api.example.com/v1", true, false, true, 0, "")
        )
    }

    @Test
    fun onlyCurrentTestedConnectionsShowVerificationResults() {
        val verified = ProviderReadiness(configured = true, lastVerifiedAtEpochMs = 100)
        assertEquals(verified, verifiedConnection(verified, true))
        assertEquals(null, verifiedConnection(verified, false))
        assertEquals(null, verifiedConnection(verified.copy(configured = false), true))
        assertEquals(null, verifiedConnection(ProviderReadiness(configured = true), true))
        assertTrue(source("RelaySettingsSheet.kt").contains("selected = relayConfig.isConfigured && option == savedPreset"))
    }

    @Test
    fun testVsActivateGuidanceDistinguishesActions() {
        assertEquals(com.hydrogen.ai.R.string.ui_testing_this_connection_now_wait_for_the_result_before, testVsActivateGuidance(false, true))
        assertEquals(com.hydrogen.ai.R.string.ui_this_provider_is_already_active_test_it_again_or, testVsActivateGuidance(true, false))
        assertEquals(com.hydrogen.ai.R.string.ui_save_and_test_checks_the_connection_now_save_and, testVsActivateGuidance(false, false))

    }

    @Test
    fun relaySettingsSheetWiresFieldStatesDiscoveryAndConnectGuidance() {
        val sheet = source("RelaySettingsSheet.kt")
        assertTrue(sheet.contains("connectionFieldStates(validationError)"))
        assertTrue(sheet.contains("isError = fieldStates.urlHasError"))
        assertTrue(sheet.contains("isError = fieldStates.keyHasError"))
        assertTrue(sheet.contains("isError = fieldStates.modelHasError"))
        assertTrue(sheet.contains("modelDiscoveryGuidance("))
        assertTrue(sheet.contains("testVsActivateGuidance(currentConnection, isCheckingHealth)"))
        assertTrue(sheet.contains("ConnectionStatusRow(readiness = readiness, isCurrent = false)"))
    }
}
