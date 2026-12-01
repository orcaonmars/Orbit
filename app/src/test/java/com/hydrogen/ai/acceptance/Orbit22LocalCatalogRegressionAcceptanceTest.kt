package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.LocalServerPreset
import com.hydrogen.ai.model.LocalServerPresets
import com.hydrogen.ai.model.ModelDisplayName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class Orbit22LocalCatalogRegressionAcceptanceTest {

    private inline fun withPcHost(host: String, block: () -> Unit) {
        val before = LocalServerPresets.pcHost
        try {
            LocalServerPresets.pcHost = host
            block()
        } finally {
            LocalServerPresets.pcHost = before
        }
    }

    @Test
    fun matchingPresetRemapsFixedPcHostsToTheCurrentPcHost() {
        withPcHost("10.0.3.2") {
            assertEquals(
                listOf(
                    LocalServerPreset("LM Studio", "http://10.0.3.2:1234"),
                    LocalServerPreset("Ollama", "http://10.0.3.2:11434")
                ),
                LocalServerPresets.presets
            )
            assertEquals(
                LocalServerPreset("LM Studio", "http://10.0.3.2:1234"),
                LocalServerPresets.matchingPreset("http://10.0.2.2:1234")
            )
            assertEquals(
                LocalServerPreset("Ollama", "http://10.0.3.2:11434"),
                LocalServerPresets.matchingPreset("http://127.0.0.1:11434")
            )
        }
    }

    @Test
    fun matchingPresetRejectsOtherHostsAndTrailingPunctuation() {
        assertNotNull(LocalServerPresets.matchingPreset("http://10.0.2.2:1234"))
        listOf(
            "http://127.0.0.2:1234",
            "http://10.0.2.3:11434",
            "http://10.0.2.2:1234\\",
            "http://127.0.0.1:11434\\/",
            "http://10.0.2.2:1234.",
            "http://10.0.2.2.:1234"
        ).forEach { url -> assertNull(url, LocalServerPresets.matchingPreset(url)) }
    }

    @Test
    fun wifiPresetsIgnorePcHostAndRejectBlankOrPublicHosts() {
        val expected = listOf(
            LocalServerPreset("LM Studio (Wi-Fi)", "http://192.168.1.20:1234"),
            LocalServerPreset("Ollama (Wi-Fi)", "http://192.168.1.20:11434")
        )
        listOf(LocalServerPresets.EMULATOR_HOST, LocalServerPresets.DEVICE_HOST).forEach { host ->
            withPcHost(host) {
                assertEquals(host, expected, LocalServerPresets.wifiPresets(" 192.168.1.20 "))
            }
        }
        listOf(null, "", "   ", "8.8.8.8").forEach { host ->
            assertEquals(host.toString(), emptyList<LocalServerPreset>(), LocalServerPresets.wifiPresets(host))
        }
    }

    @Test
    fun modelIdsWithFolderOrUrlPrefixesKeepOnlyTheFileNameInLabels() {
        val windowsPath = "C:\\Users\\synthetic\\models\\gemma-3-4b-it-q4_k_m"
        assertEquals("gemma-3-4b-it-q4_k_m", ModelDisplayName.of(windowsPath))
        assertEquals("Gemma 3 4B", ModelDisplayName.friendly(windowsPath))
        assertEquals("Gemma 3 4B", ModelDisplayName.short(windowsPath))

        val urlPrefixed = "http://10.0.2.2:1234/v1/gemma-3-4b-it"
        assertEquals("gemma-3-4b-it", ModelDisplayName.of(urlPrefixed))
        assertEquals("Gemma 3 4B", ModelDisplayName.friendly(urlPrefixed))

        val framed = "\\models\\gemma-3-4b-it\\"
        assertEquals("gemma-3-4b-it", ModelDisplayName.of(framed))
        assertEquals("Gemma 3 4B", ModelDisplayName.friendly(framed))

        listOf(windowsPath, urlPrefixed, framed).forEach { id ->
            listOf(ModelDisplayName.of(id), ModelDisplayName.friendly(id), ModelDisplayName.short(id)).forEach { label ->
                assertFalse(label, label.contains('\\') || label.contains('/') || label.contains(':'))
                assertFalse(label, label.contains("10.0.2.2") || label.contains("synthetic"))
            }
        }
    }

    @Test
    fun quantizationVariantsOfOneOllamaTagShareAFriendlyLabelButKeepDistinctIds() {
        val ids = listOf(
            "llama3.1:8b",
            "llama3.1:8b-instruct-q4_K_M",
            "llama3.1:8b-instruct-q8_0",
            "llama3.1:8b-instruct-fp16"
        )
        ids.forEach { id ->
            assertEquals(id, "Llama3.1 8B", ModelDisplayName.friendly(id))
            assertEquals(id, "Llama3.1 8B", ModelDisplayName.short(id))
            assertEquals(id, id, ModelDisplayName.of(id))
        }
        assertEquals(ids.size, ids.map(ModelDisplayName::of).toSet().size)
    }

    @Test
    fun sameModelFromLmStudioAndOllamaReadsAsOneProviderNeutralLabel() {
        val ids = listOf(
            "lmstudio-community/Qwen2.5-7B-Instruct-GGUF",
            "Qwen/Qwen2.5-7B-Instruct",
            "qwen2.5:7b-instruct-q4_K_M"
        )
        ids.forEach { id ->
            val friendly = ModelDisplayName.friendly(id)
            assertEquals(id, "Qwen2.5 7B", friendly)
            assertEquals(id, friendly, ModelDisplayName.short(id))
            assertFalse(friendly, friendly.contains("lmstudio", ignoreCase = true))
            assertFalse(friendly, friendly.contains("community", ignoreCase = true))
            assertFalse(friendly, friendly.contains('/'))
        }
    }
}
