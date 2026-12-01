package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.LocalServerPreset
import com.hydrogen.ai.model.LocalServerPresets
import com.hydrogen.ai.model.ModelDisplayName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Release acceptance flows that combine the local server catalog ([LocalServerPresets]) with model labels
 * ([ModelDisplayName]). A catalog row is "server label · short model name". Only URLs that match a USB or
 * Wi-Fi preset get a row. All data is synthetic.
 */
class Orbit22LocalCatalogWorkflowAcceptanceTest {

    private data class SavedConfig(val baseUrl: String, val modelId: String)

    private data class CatalogRow(val serverLabel: String, val modelLabel: String) {
        val text: String get() = "$serverLabel · $modelLabel"
    }

    private fun presetFor(baseUrl: String): LocalServerPreset? =
        LocalServerPresets.matchingPreset(baseUrl) ?: LocalServerPresets.matchingWifiPreset(baseUrl)

    private fun rowFor(config: SavedConfig): CatalogRow? =
        presetFor(config.baseUrl)?.let { CatalogRow(it.label, ModelDisplayName.short(config.modelId)) }

    private fun catalog(configs: List<SavedConfig>): List<CatalogRow> =
        configs.filter { LocalServerPresets.isPrivateServer(it.baseUrl) }
            .mapNotNull(::rowFor)
            .sortedWith(compareBy<CatalogRow>({ it.serverLabel }, { it.modelLabel }))

    private fun <T> withPcHost(host: String, block: () -> T): T {
        val before = LocalServerPresets.pcHost
        LocalServerPresets.pcHost = host
        try {
            return block()
        } finally {
            LocalServerPresets.pcHost = before
        }
    }

    @Test
    fun savedUsbConfigsRenderServerLabelWithFriendlyModelName() {
        withPcHost(LocalServerPresets.EMULATOR_HOST) {
            val lmStudio = LocalServerPresets.matchingPreset(" HTTP://10.0.2.2:1234/ ")
            assertNotNull(lmStudio)
            assertEquals("LM Studio", lmStudio!!.label)
            assertEquals("http://10.0.2.2:1234", lmStudio.baseUrl)
            assertEquals("Gemma 4 26B A4B", ModelDisplayName.friendly("local-private/gemma-4-26b-a4b-it"))

            val row = rowFor(SavedConfig("http://127.0.0.1:11434", "llama3.2:latest"))
            assertEquals(CatalogRow("Ollama", "Llama3.2"), row)
            assertEquals("Ollama · Llama3.2", row!!.text)
        }
    }

    @Test
    fun mixedSavedConfigsAreFilteredToPrivateServersWithPresets() {
        withPcHost(LocalServerPresets.EMULATOR_HOST) {
            val configs = listOf(
                SavedConfig("http://10.0.2.2:1234", "qwen2.5:7b-instruct-q4_K_M"),
                SavedConfig("https://relay.example.com", "models/gemini-2.5-flash"),
                SavedConfig("http://192.168.1.20:1234", "deepseek-r1"),
                SavedConfig("http://admin:secret@127.0.0.1:1234", "gpt-4o-mini"),
                SavedConfig("ftp://127.0.0.1:1234", "o3-mini")
            )
            val rows = catalog(configs)
            assertEquals(
                listOf(CatalogRow("LM Studio", "Qwen2.5 7B"), CatalogRow("LM Studio (Wi-Fi)", "DeepSeek R1")),
                rows
            )
            assertFalse(LocalServerPresets.isPrivateServer("https://relay.example.com"))
            assertFalse(LocalServerPresets.isPrivateServer("http://admin:secret@127.0.0.1:1234"))
            assertEquals(rows, catalog(configs))
        }
    }

    @Test
    fun catalogOrderIsIndependentOfSavedConfigOrder() {
        withPcHost(LocalServerPresets.EMULATOR_HOST) {
            val configs = listOf(
                SavedConfig("http://10.0.2.2:11434", "llama3.2:latest"),
                SavedConfig("http://127.0.0.1:1234/", "qwen2.5:7b-instruct-q4_K_M"),
                SavedConfig("http://192.168.1.20:11434", "mixtral-8x7b-instruct"),
                SavedConfig("http://10.0.2.2:1234", "deepseek-r1"),
                SavedConfig("https://relay.example.com", "gpt-4o-mini")
            )
            val expected = listOf(
                "LM Studio · DeepSeek R1",
                "LM Studio · Qwen2.5 7B",
                "Ollama · Llama3.2",
                "Ollama (Wi-Fi) · Mixtral 8x7B"
            )
            assertEquals(expected, catalog(configs).map { it.text })
            assertEquals(expected, catalog(configs.reversed()).map { it.text })
        }
    }

    @Test
    fun composedCatalogRowsCarryNoHostSchemeOrOverlongModelName() {
        withPcHost(LocalServerPresets.EMULATOR_HOST) {
            val wifiHost = "192.168.1.20"
            val servers = LocalServerPresets.presets + LocalServerPresets.wifiPresets(wifiHost)
            assertEquals(4, servers.size)
            val modelIds = listOf("local-private/gemma-4-26b-a4b-it", "x".repeat(500), "openai/gpt-oss-20b")
            val forbidden = listOf("://", "http", LocalServerPresets.EMULATOR_HOST, LocalServerPresets.DEVICE_HOST, wifiHost)
            for (server in servers) {
                for (id in modelIds) {
                    val row = CatalogRow(server.label, ModelDisplayName.short(id))
                    forbidden.forEach { assertFalse("${row.text} leaks $it", row.text.contains(it)) }
                    assertTrue(row.modelLabel.length <= ModelDisplayName.MAX_CHARS)
                }
            }
        }
    }

    @Test
    fun rowForSavedUsbConfigStaysStableAcrossPcHostSwitch() {
        val saved = SavedConfig("http://10.0.2.2:11434", "llama3.2:LATEST")
        val onEmulator = withPcHost(LocalServerPresets.EMULATOR_HOST) {
            val preset = LocalServerPresets.matchingPreset(saved.baseUrl)!!
            assertEquals("http://10.0.2.2:11434", preset.baseUrl)
            assertTrue(LocalServerPresets.hintFor(preset.baseUrl)!!.contains("token optional"))
            rowFor(saved)
        }
        val onPhone = withPcHost(LocalServerPresets.DEVICE_HOST) {
            val preset = LocalServerPresets.matchingPreset(saved.baseUrl)!!
            assertEquals("http://127.0.0.1:11434", preset.baseUrl)
            assertTrue(LocalServerPresets.hintFor(preset.baseUrl)!!.contains("token optional"))
            rowFor(saved)
        }
        assertEquals(CatalogRow("Ollama", "Llama3.2"), onEmulator)
        assertEquals(onEmulator, onPhone)
    }

    @Test
    fun wifiCatalogRowsRoundTripAndKeepTheTypedUrl() {
        withPcHost(LocalServerPresets.EMULATOR_HOST) {
            for (preset in LocalServerPresets.wifiPresets("192.168.1.20")) {
                val reloaded = LocalServerPresets.matchingWifiPreset(preset.baseUrl + "/")
                assertEquals(preset, reloaded)
                assertNull(LocalServerPresets.matchingPreset(preset.baseUrl))
                assertTrue(LocalServerPresets.hintFor(preset.baseUrl)!!.contains("no key is sent"))
                val row = rowFor(SavedConfig(preset.baseUrl, "Meta-Llama-3.1-8B-Instruct-Q8_0"))
                assertEquals(CatalogRow(preset.label, "Llama 3.1 8B"), row)
            }
        }
    }

    @Test
    fun privateServerOnUnknownPortIsKeptOutOfTheCatalog() {
        withPcHost(LocalServerPresets.EMULATOR_HOST) {
            val wifiUnknownPort = "http://192.168.1.20:8080"
            val usbUnknownPort = "http://10.0.2.2:18757"
            assertTrue(LocalServerPresets.isPrivateServer(wifiUnknownPort))
            assertTrue(LocalServerPresets.isPrivateServer(usbUnknownPort))
            assertNull(presetFor(wifiUnknownPort))
            assertNull(presetFor(usbUnknownPort))
            assertTrue(LocalServerPresets.hintFor(wifiUnknownPort)!!.contains("no key is sent"))
            assertTrue(LocalServerPresets.hintFor(usbUnknownPort)!!.contains("token optional"))
            assertEquals(
                emptyList<CatalogRow>(),
                catalog(listOf(SavedConfig(wifiUnknownPort, "deepseek-r1"), SavedConfig(usbUnknownPort, "o3-mini")))
            )
        }
    }

    @Test
    fun blankUrlAndModelFallBackToPlaceholdersWithoutAnyPreset() {
        withPcHost(LocalServerPresets.EMULATOR_HOST) {
            val blank = SavedConfig("   ", "  ")
            assertNull(LocalServerPresets.matchingPreset(blank.baseUrl))
            assertNull(LocalServerPresets.matchingWifiPreset(blank.baseUrl))
            assertNull(rowFor(blank))
            assertTrue(LocalServerPresets.hintFor(blank.baseUrl)!!.contains("Tap a preset"))
            assertTrue(LocalServerPresets.wifiPresets(blank.baseUrl).isEmpty())
            assertEquals(ModelDisplayName.PLACEHOLDER, ModelDisplayName.short(blank.modelId))
            assertEquals(ModelDisplayName.PLACEHOLDER, ModelDisplayName.friendly(blank.modelId))
            assertEquals(emptyList<CatalogRow>(), catalog(listOf(blank)))
        }
    }
}
