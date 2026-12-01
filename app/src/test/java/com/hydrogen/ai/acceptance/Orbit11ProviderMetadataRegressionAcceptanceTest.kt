package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.GoogleModelCatalog
import com.hydrogen.ai.model.HydrogenDefaults
import com.hydrogen.ai.model.ModelCatalogSearch
import com.hydrogen.ai.model.ProviderCatalog
import com.hydrogen.ai.model.ProviderPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit11ProviderMetadataRegressionAcceptanceTest {

    /** Presets whose host label has the same shape the existing pasted-URL test proves resolvable. */
    private fun hostPresets(): List<ProviderPreset> =
        ProviderPreset.entries.filter { preset ->
            val label = preset.hostLabel.trim()
            val host = label.substringBefore(':')
            val port = if (':' in label) label.substringAfter(':') else null
            val validPort = port == null || (port.isNotEmpty() && port.all { it.isDigit() } && port.toIntOrNull() in 1..65535)
            validPort && !host.any { it.isWhitespace() } && (host.equals("localhost", ignoreCase = true) || '.' in host)
        }

    private fun isIpv4Like(host: String): Boolean = host.split('.').all { part -> part.all(Char::isDigit) }

    private fun body(vararg ids: String): String =
        ids.joinToString(prefix = "{\"models\": [", postfix = "]}", separator = ",") { id ->
            "{\"name\": \"models/$id\", \"supportedGenerationMethods\": [\"generateContent\"]}"
        }

    @Test
    fun lookalikeHostWithoutLabelBoundaryNeverReturnsThePresetCard() {
        val dotted = hostPresets().filter { preset ->
            val host = preset.hostLabel.trim().substringBefore(':')
            '.' in host && !isIpv4Like(host)
        }
        assertTrue("expected at least one preset with a dotted hostname", dotted.isNotEmpty())
        for (preset in dotted) {
            val label = preset.hostLabel.trim()
            assertTrue(preset in ProviderCatalog.search("https://$label/v1"))
            assertFalse(
                "lookalike host must not resolve to ${preset.name}",
                preset in ProviderCatalog.search("https://zqx$label/v1")
            )
        }
    }

    @Test
    fun outOfRangeOrMalformedPortIsNeverTreatedAsAHost() {
        val presets = hostPresets()
        assertTrue(presets.isNotEmpty())
        for (preset in presets) {
            val label = preset.hostLabel.trim()
            val host = label.substringBefore(':')
            for (badPort in listOf("0", "65536", "", "8o", "80:80")) {
                assertEquals(
                    "port '$badPort' on $host",
                    emptyList<ProviderPreset>(),
                    ProviderCatalog.search("https://$host:$badPort/zqxsecret")
                )
            }
            if (':' !in label) {
                assertTrue(preset in ProviderCatalog.search("https://$host:1/v1"))
                assertTrue(preset in ProviderCatalog.search("https://$host:65535/v1"))
            }
        }
    }

    @Test
    fun portlessAndPortedQueriesMatchAcrossPortDeclarations() {
        val presets = hostPresets()
        assertTrue(presets.isNotEmpty())
        for (preset in presets) {
            val label = preset.hostLabel.trim()
            val host = label.substringBefore(':')
            if (':' in label) {
                assertTrue(preset in ProviderCatalog.search("http://$host/v1"))
            } else {
                assertTrue(preset in ProviderCatalog.search("https://$host:8443/v1"))
            }
        }
    }

    @Test
    fun trailingDotHostAndSchemelessEndpointPathResolveToThePreset() {
        for (preset in hostPresets()) {
            val label = preset.hostLabel.trim()
            val host = label.substringBefore(':')
            val portSuffix = if (':' in label) ":" + label.substringAfter(':') else ""
            assertTrue(preset in ProviderCatalog.search("https://$host.$portSuffix/v1"))
            assertTrue(preset in ProviderCatalog.search("$label/v1/chat/completions"))
        }
    }

    @Test
    fun everyNonChatMarkerDropsGenerateContentModelsIgnoringCase() {
        val parsed = GoogleModelCatalog.parse(
            body(
                "aqa",
                "TEXT-EMBEDDING-GECKO-001",
                "gemini-2.0-flash-exp-image-generation",
                "gemini-2.5-flash-native-audio-dialog",
                "Gemini-2.0-Flash-LIVE-001",
                "gemma-3-27b-it",
                "gemini-2.5-flash-lite"
            )
        )
        assertEquals(listOf("gemini-2.5-flash-lite", "gemma-3-27b-it"), parsed)
    }

    @Test
    fun mixedCaseNamespacedIdsRankExactModelAheadOfQuantizedVariant() {
        val ids = listOf(
            "Qwen/Qwen2.5-7B-Instruct-GGUF",
            "Qwen/Qwen2.5-14B-Instruct",
            "Qwen/Qwen2.5-7B-Instruct"
        )
        val expected = listOf("Qwen/Qwen2.5-7B-Instruct", "Qwen/Qwen2.5-7B-Instruct-GGUF")
        assertEquals(expected, ModelCatalogSearch.filter(ids, "qwen2.5-7b-instruct"))
        assertEquals(expected, ModelCatalogSearch.filter(ids, "QWEN2.5 7B INSTRUCT"))
    }

    @Test
    fun fullNamespacedIdQueryRanksWholeIdAheadOfNameOnlyMatches() {
        val ids = listOf(
            "openai/gpt-4o-mini",
            "proxy/openai-gpt-4o-latest",
            "openai/gpt-4o",
            "google/gemini-2.5-pro"
        )
        val expected = listOf("openai/gpt-4o", "proxy/openai-gpt-4o-latest", "openai/gpt-4o-mini")
        assertEquals(expected, ModelCatalogSearch.filter(ids, "openai/gpt-4o"))
        assertEquals(expected, ModelCatalogSearch.filter(ids, "OpenAI/GPT-4o"))
    }

    @Test
    fun primaryModelPreviewBuildDoesNotInheritPrimaryRank() {
        val primary = HydrogenDefaults.PRIMARY_MODEL_ID
        val preview = "$primary-preview-11-20"
        val parsed = GoogleModelCatalog.parse(body(preview, "gemini-2.5-pro", primary))
        assertEquals(listOf(primary, "gemini-2.5-pro", preview), parsed)
        assertEquals(listOf(primary, preview), ModelCatalogSearch.filter(parsed, "gemini 4 hydrogen"))
    }
}
